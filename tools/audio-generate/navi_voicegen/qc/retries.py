"""QC auto-retry regeneration for FAIL clips (en/nb allowlist only)."""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any

from navi_voicegen.qc.config import assert_generate_allowed, load_qc_config
from navi_voicegen.qc.runner import evaluate_clip, run_qc_pack
from navi_voicegen.languages import SPECS
from navi_voicegen.phrases import load_phrase_file


def _fail_retry_engine(lang_code: str, requested: str | None) -> str:
    """Engine used when regenerating FAIL clips.

    Chatterbox stays the default synthesis path. For nb, qc.yaml may set
    ``tts.nb.fail_retry_engine: canora`` so FAIL retries use Canora unless the
    caller passes ``--engine chatterbox`` explicitly.
    """
    from navi_voicegen.generate import resolve_tts_engine

    if requested and requested.strip().lower() not in ("", "default", "auto"):
        return resolve_tts_engine(lang_code, requested)
    cfg = load_qc_config()
    tts = cfg.get("tts") or {}
    lang_tts = (tts.get(lang_code) or {}) if isinstance(tts, dict) else {}
    fail_engine = None
    if isinstance(lang_tts, dict):
        fail_engine = lang_tts.get("fail_retry_engine")
    if fail_engine:
        return resolve_tts_engine(lang_code, str(fail_engine))
    return resolve_tts_engine(lang_code, requested)


def _synthesize_retry(
    *,
    lang_code: str,
    engine: str,
    text: str,
    gender: str,
    device: str,
    seed: int | None,
    voice_ref_male: Path | None,
    voice_ref_female: Path | None,
) -> Path:
    if engine == "canora":
        from navi_voicegen.engines.canora_engine import synthesize_wav as canora_synth

        return canora_synth(text=text, gender=gender)

    from navi_voicegen.engines.chatterbox_engine import synthesize_wav
    from navi_voicegen.voices.resolve import resolve_voice_ref_path

    chatterbox_lang = SPECS[lang_code].chatterbox_id or lang_code
    ref, _ = resolve_voice_ref_path(
        lang_code,
        gender,
        override=voice_ref_male if gender == "male" else voice_ref_female,
    )
    return synthesize_wav(
        text=text,
        language_id=chatterbox_lang,
        device=device,
        voice_ref=ref,
        seed=seed,
    )


def qc_with_retries(
    lang_code: str,
    *,
    genders: list[str],
    out_root: Path,
    retries: int,
    seed: int | None,
    device: str,
    fmt: str,
    voice_ref_male: Path | None,
    voice_ref_female: Path | None,
    engine: str | None = None,
) -> Path:
    assert_generate_allowed(lang_code, action="qc-retries")
    report = run_qc_pack(lang_code, genders=genders, out_root=out_root)
    if retries <= 0:
        return report

    cfg = load_qc_config()
    spec = SPECS[lang_code]
    phrases = {e.concept_key: e.text for e in load_phrase_file(lang_code).entries}
    retry_engine = _fail_retry_engine(lang_code, engine)

    from navi_voicegen.paths import repo_root
    from navi_voicegen.qc.report import qc_root
    from navi_voicegen.postprocess import encode_clip

    root = qc_root(repo_root(), spec.folder)
    fails: list[dict[str, Any]] = []
    for gender in genders:
        path = root / gender / "report.json"
        if not path.is_file():
            continue
        data = json.loads(path.read_text(encoding="utf-8"))
        for clip in data.get("clips") or []:
            if clip.get("status") == "FAIL":
                fails.append(clip)

    if not fails:
        return report

    for clip in fails:
        key = clip["concept_key"]
        gender = clip["gender"]
        expected = phrases.get(key) or clip.get("expected_text") or key
        dest = Path(repo_root()) / clip["path"]
        attempts = list(clip.get("attempts") or [])
        best = clip
        for attempt in range(1, retries + 1):
            attempt_seed = (seed or 0) + 1000 * attempt + (17 if gender == "female" else 0)
            # EN short-word FAILs: bump seed harder on later attempts.
            if lang_code == "en" and key == "roundabout":
                attempt_seed += 333 * attempt
            wav = _synthesize_retry(
                lang_code=lang_code,
                engine=retry_engine,
                text=expected,
                gender=gender,
                device=device,
                seed=attempt_seed,
                voice_ref_male=voice_ref_male,
                voice_ref_female=voice_ref_female,
            )
            encode_clip(wav, dest, fmt)
            wav.unlink(missing_ok=True)
            row = evaluate_clip(
                lang_code=lang_code,
                concept_key=key,
                expected=expected,
                audio=dest,
                gender=gender,
                cfg=cfg,
            )
            row["attempt"] = attempt
            row["engine"] = retry_engine
            attempts.append(
                {
                    "attempt": attempt,
                    "status": row["status"],
                    "wer": row["wer"],
                    "reasons": row["reasons"],
                    "engine": retry_engine,
                }
            )
            if row["status"] == "PASS":
                best = row
                break
            if row["status"] == "WARN" and best.get("status") == "FAIL":
                best = row
            elif best.get("status") == "FAIL" and (row.get("wer") or 1) < (best.get("wer") or 1):
                best = row
        best["attempts"] = attempts
        best["engine"] = retry_engine
        # rewrite single clip entry in gender report before final refresh
        path = root / gender / "report.json"
        data = json.loads(path.read_text(encoding="utf-8"))
        for i, c in enumerate(data.get("clips") or []):
            if c.get("concept_key") == key and c.get("gender") == gender:
                data["clips"][i] = best
                break
        path.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")

    # Refresh scores, then restore attempt history wiped by re-eval.
    attempt_map = {
        (c["gender"], c["concept_key"]): c.get("attempts") or []
        for c in fails
        if c.get("attempts")
    }
    # Also keep attempts from rewritten reports
    for gender in genders:
        path = root / gender / "report.json"
        if not path.is_file():
            continue
        data = json.loads(path.read_text(encoding="utf-8"))
        for c in data.get("clips") or []:
            att = c.get("attempts") or []
            if att:
                attempt_map[(c["gender"], c["concept_key"])] = att

    report = run_qc_pack(lang_code, genders=genders, out_root=out_root)
    for gender in genders:
        path = root / gender / "report.json"
        if not path.is_file():
            continue
        data = json.loads(path.read_text(encoding="utf-8"))
        changed = False
        for c in data.get("clips") or []:
            att = attempt_map.get((c.get("gender"), c.get("concept_key")))
            if att:
                c["attempts"] = att
                changed = True
        if changed:
            path.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    return report
