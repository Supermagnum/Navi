"""Canora Norwegian TTS (ONNX Runtime path; Apache-2.0).

Uses empiriolabsai/canora-norwegian (Kokoro-82M finetune). Full ``kokoro`` /
spacy installs are optional — the int8 ONNX + bundled ``g2p_no.py`` path is
enough for authoring. Allowed for ``nb`` only.
"""

from __future__ import annotations

import importlib
import json
import sys
import tempfile
import wave
from pathlib import Path
from typing import Any


class CanoraUnavailable(RuntimeError):
    pass


REPO_ID = "empiriolabsai/canora-norwegian"
SAMPLE_RATE = 24000
VOICE_BY_GENDER = {"female": "ingrid", "male": "lars"}

_session_cache: dict[str, Any] = {}
_g2p_cache: Any | None = None
_vocab_cache: dict[str, int] | None = None
_voice_cache: dict[str, Any] = {}


def _cache_dir() -> Path:
    from navi_voicegen.paths import tool_root

    root = tool_root() / "cache" / "canora-norwegian"
    root.mkdir(parents=True, exist_ok=True)
    return root


def _hf_download(filename: str) -> Path:
    try:
        from huggingface_hub import hf_hub_download
    except ImportError as exc:
        raise CanoraUnavailable(
            "huggingface_hub not installed; pip install huggingface_hub onnxruntime soundfile"
        ) from exc
    path = hf_hub_download(
        REPO_ID,
        filename,
        local_dir=str(_cache_dir()),
    )
    return Path(path)


def _ensure_g2p():
    global _g2p_cache
    if _g2p_cache is not None:
        return _g2p_cache
    g2p_path = _hf_download("g2p_no.py")
    parent = str(g2p_path.parent)
    if parent not in sys.path:
        sys.path.insert(0, parent)
    mod = importlib.import_module("g2p_no")
    _g2p_cache = mod.NorwegianG2P()
    return _g2p_cache


def _ensure_vocab() -> dict[str, int]:
    global _vocab_cache
    if _vocab_cache is not None:
        return _vocab_cache
    cfg = json.loads(_hf_download("config.json").read_text(encoding="utf-8"))
    vocab = cfg.get("vocab")
    if not isinstance(vocab, dict):
        raise CanoraUnavailable("canora config.json missing vocab")
    _vocab_cache = {str(k): int(v) for k, v in vocab.items()}
    return _vocab_cache


def _ensure_session(precision: str = "int8"):
    key = f"ort:{precision}"
    if key in _session_cache:
        return _session_cache[key]
    try:
        import onnxruntime as ort
    except ImportError as exc:
        raise CanoraUnavailable(
            "onnxruntime not installed; pip install onnxruntime soundfile huggingface_hub"
        ) from exc
    name = {
        "int8": "onnx/model_quantized.onnx",
        "fp16": "onnx/model_fp16.onnx",
        "fp32": "onnx/model.onnx",
    }.get(precision, "onnx/model_quantized.onnx")
    model_path = _hf_download(name)
    sess = ort.InferenceSession(str(model_path), providers=["CPUExecutionProvider"])
    _session_cache[key] = sess
    return sess


def _load_voice_style(voice: str):
    if voice in _voice_cache:
        return _voice_cache[voice]
    import numpy as np

    pt_path = _hf_download(f"voices/{voice}.pt")
    try:
        import torch

        tensor = torch.load(pt_path, map_location="cpu", weights_only=True)
        arr = tensor.detach().cpu().numpy() if hasattr(tensor, "detach") else np.asarray(tensor)
    except Exception:
        # Fallback: raw float32 [510, 256] .bin used by transformers.js
        bin_path = _hf_download(f"voices/{voice}.bin")
        arr = np.fromfile(bin_path, dtype=np.float32).reshape(510, 256)
    _voice_cache[voice] = arr
    return arr


def voice_for_gender(gender: str) -> str:
    try:
        return VOICE_BY_GENDER[gender]
    except KeyError as exc:
        raise CanoraUnavailable(f"Canora has no voice for gender={gender!r}") from exc


def _config_defaults() -> tuple[float, str]:
    """Return (speed, precision) from qc.yaml when present."""
    speed = 1.0
    precision = "int8"
    try:
        from navi_voicegen.qc.config import load_qc_config

        canora = (((load_qc_config().get("tts") or {}).get("nb") or {}).get("canora") or {})
        if "speed" in canora:
            speed = float(canora["speed"])
        if "precision" in canora:
            precision = str(canora["precision"])
    except Exception:
        pass
    return speed, precision


def synthesize_wav(
    *,
    text: str,
    gender: str,
    speed: float | None = None,
    precision: str | None = None,
) -> Path:
    """Synthesize mono 24 kHz WAV for Norwegian text. Returns a temp path."""
    import numpy as np

    cfg_speed, cfg_precision = _config_defaults()
    if speed is None:
        speed = cfg_speed
    if precision is None:
        precision = cfg_precision

    voice = voice_for_gender(gender)
    g2p = _ensure_g2p()
    vocab = _ensure_vocab()
    session = _ensure_session(precision)
    styles = _load_voice_style(voice)

    phonemes, _ = g2p(text)
    if not phonemes:
        raise CanoraUnavailable(f"Canora G2P produced empty phonemes for {text!r}")
    ids = [0] + [vocab[p] for p in phonemes if p in vocab] + [0]
    if len(ids) < 3:
        raise CanoraUnavailable(f"Canora vocab mapped no phonemes for {text!r}")
    style_idx = min(max(len(phonemes) - 1, 0), styles.shape[0] - 1)
    style = np.asarray(styles[style_idx], dtype=np.float32)
    audio = session.run(
        None,
        {
            "input_ids": np.array([ids], dtype=np.int64),
            "style": style,
            "speed": np.ones(1, dtype=np.float32) * float(speed),
        },
    )[0].reshape(-1)

    # Peak-normalize lightly so postprocess loudnorm has headroom.
    peak = float(np.max(np.abs(audio))) if audio.size else 0.0
    if peak > 1e-6:
        audio = (audio / peak) * 0.9
    pcm = np.clip(audio * 32767.0, -32768, 32767).astype(np.int16)

    out = Path(tempfile.mkstemp(suffix=".wav")[1])
    with wave.open(str(out), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SAMPLE_RATE)
        w.writeframes(pcm.tobytes())
    return out


def clear_model_cache() -> None:
    global _g2p_cache, _vocab_cache
    _session_cache.clear()
    _voice_cache.clear()
    _g2p_cache = None
    _vocab_cache = None
