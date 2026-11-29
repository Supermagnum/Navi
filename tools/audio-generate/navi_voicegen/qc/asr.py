"""ASR backends for QC transcript checks."""

from __future__ import annotations

import subprocess
import tempfile
import wave
from dataclasses import dataclass
from pathlib import Path
from typing import Any


@dataclass
class AsrResult:
    text: str
    language: str | None
    backend: str
    model: str
    notes: list[str]


_model_cache: dict[str, Any] = {}


def _device_str(prefer_cuda: bool) -> str:
    if not prefer_cuda:
        return "cpu"
    try:
        import torch

        return "cuda" if torch.cuda.is_available() else "cpu"
    except Exception:
        return "cpu"


def _load_mono_16k(audio: Path) -> Any:
    """Decode to float32 mono 16 kHz ndarray (bypasses PyAV metadata_errors clash)."""
    import numpy as np

    with tempfile.NamedTemporaryFile(suffix=".wav") as tmp:
        subprocess.run(
            [
                "ffmpeg",
                "-hide_banner",
                "-loglevel",
                "error",
                "-y",
                "-i",
                str(audio),
                "-ac",
                "1",
                "-ar",
                "16000",
                tmp.name,
            ],
            check=True,
        )
        with wave.open(tmp.name, "rb") as w:
            frames = w.readframes(w.getnframes())
            return np.frombuffer(frames, dtype=np.int16).astype(np.float32) / 32768.0


def _faster_whisper(
    audio: Path,
    *,
    model_name: str,
    language: str | None,
    prefer_cuda: bool,
    compute_cuda: str,
    compute_cpu: str,
) -> AsrResult:
    from faster_whisper import WhisperModel

    device = _device_str(prefer_cuda)
    compute = compute_cuda if device == "cuda" else compute_cpu
    key = f"fw:{model_name}:{device}:{compute}"
    notes: list[str] = []
    if key not in _model_cache:
        _model_cache[key] = WhisperModel(model_name, device=device, compute_type=compute)
    model = _model_cache[key]
    samples = _load_mono_16k(audio)
    segments, info = model.transcribe(
        samples,
        language=language,
        beam_size=1,
        vad_filter=True,
    )
    text = " ".join(seg.text.strip() for seg in segments).strip()
    return AsrResult(
        text=text,
        language=getattr(info, "language", language),
        backend="faster-whisper",
        model=model_name,
        notes=notes,
    )


def _transformers_whisper(
    audio: Path,
    *,
    model_id: str,
    language: str | None,
    prefer_cuda: bool,
) -> AsrResult:
    import torch
    from transformers import pipeline

    device = 0 if prefer_cuda and torch.cuda.is_available() else -1
    key = f"hf:{model_id}:{device}"
    if key not in _model_cache:
        _model_cache[key] = pipeline(
            "automatic-speech-recognition",
            model=model_id,
            device=device,
        )
    pipe = _model_cache[key]
    kwargs: dict[str, Any] = {"generate_kwargs": {}}
    if language:
        kwargs["generate_kwargs"]["language"] = language
    samples = _load_mono_16k(audio)
    out = pipe(samples, **kwargs)
    text = out["text"] if isinstance(out, dict) else str(out)
    return AsrResult(
        text=str(text).strip(),
        language=language,
        backend="transformers",
        model=model_id,
        notes=[],
    )


def transcribe_clip(
    audio: Path,
    lang_code: str,
    cfg: dict[str, Any],
    *,
    prefer_cuda: bool = True,
) -> AsrResult:
    asr_cfg = cfg.get("asr") or {}
    lang_asr = asr_cfg.get(lang_code) or asr_cfg.get("default") or {}
    backend = str(lang_asr.get("backend") or "faster-whisper")
    model = str(lang_asr.get("model") or "large-v3")
    notes: list[str] = []

    whisper_lang = {"nb": "no", "zh": "zh", "ja": "ja", "ar": "ar", "en": "en"}.get(
        lang_code, lang_code
    )

    try:
        if backend == "nb-whisper":
            candidates = [model]
            oom_fb = lang_asr.get("oom_fallback_model") or lang_asr.get("preferred_nb_whisper")
            if oom_fb and str(oom_fb) not in candidates:
                # Prefer configured medium, then small on OOM — never beta (CC-BY).
                if "medium" in model and "small" not in str(oom_fb):
                    candidates.append("NbAiLab/nb-whisper-small")
                candidates.append(str(oom_fb))
            # Deduplicate while preserving order
            seen: set[str] = set()
            ordered: list[str] = []
            for mid in candidates:
                if mid not in seen:
                    seen.add(mid)
                    ordered.append(mid)
            last_exc: Exception | None = None
            for mid in ordered:
                try:
                    result = _transformers_whisper(
                        audio,
                        model_id=mid,
                        language="no",
                        prefer_cuda=prefer_cuda,
                    )
                    result.notes.append(f"nb-whisper {mid} (NbAiLab, Apache-2.0)")
                    result.notes.extend(notes)
                    return result
                except Exception as exc:  # noqa: BLE001 — try next / fall back
                    last_exc = exc
                    notes.append(f"nb-whisper {mid} unavailable ({exc})")
                    try:
                        import torch

                        if torch.cuda.is_available():
                            torch.cuda.empty_cache()
                    except Exception:
                        pass
                    # Drop cached broken pipeline entry
                    for k in list(_model_cache):
                        if mid in k:
                            _model_cache.pop(k, None)
            notes.append(
                f"nb-whisper exhausted after {last_exc}; falling back to faster-whisper"
            )
            fb = lang_asr.get("fallback_backend") or "faster-whisper"
            fm = lang_asr.get("fallback_model") or "medium"
            backend, model = str(fb), str(fm)

        if backend in ("faster-whisper", "whisper"):
            try:
                result = _faster_whisper(
                    audio,
                    model_name=model,
                    language=whisper_lang if lang_asr.get("force_language", True) else None,
                    prefer_cuda=prefer_cuda,
                    compute_cuda=str(
                        lang_asr.get("compute_type_cuda")
                        or asr_cfg.get("default", {}).get("compute_type_cuda")
                        or "int8_float16"
                    ),
                    compute_cpu=str(lang_asr.get("compute_type_cpu") or "int8"),
                )
            except Exception as cuda_exc:  # noqa: BLE001
                notes.append(f"CUDA/ASR retry on CPU after: {cuda_exc}")
                _model_cache.clear()
                try:
                    import torch

                    if torch.cuda.is_available():
                        torch.cuda.empty_cache()
                except Exception:
                    pass
                result = _faster_whisper(
                    audio,
                    model_name=model,
                    language=whisper_lang if lang_asr.get("force_language", True) else None,
                    prefer_cuda=False,
                    compute_cuda="int8",
                    compute_cpu=str(lang_asr.get("compute_type_cpu") or "int8"),
                )
            result.notes.extend(notes)
            return result

        raise RuntimeError(f"Unknown ASR backend {backend!r}")
    except Exception as exc:  # noqa: BLE001
        return AsrResult(
            text="",
            language=None,
            backend=backend,
            model=model,
            notes=notes + [f"ASR failed: {exc}"],
        )
