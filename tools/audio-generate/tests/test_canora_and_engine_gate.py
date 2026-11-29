"""Canora engine gating + nb ASR config (no heavy model download in CI)."""

from __future__ import annotations

import pytest

from navi_voicegen.generate import resolve_tts_engine
from navi_voicegen.qc.config import load_qc_config


def test_nb_asr_defaults_to_nb_whisper_medium():
    cfg = load_qc_config()
    nb = cfg["asr"]["nb"]
    assert nb["backend"] == "nb-whisper"
    assert nb["model"] == "NbAiLab/nb-whisper-medium"
    assert "nb-whisper-small" in str(nb.get("oom_fallback_model") or "")


def test_generate_languages_still_en_nb_only():
    cfg = load_qc_config()
    assert cfg["generate_languages"] == ["en", "nb"]


def test_canora_engine_nb_only():
    assert resolve_tts_engine("nb", "canora") == "canora"
    with pytest.raises(SystemExit, match="nb"):
        resolve_tts_engine("en", "canora")


def test_canora_refused_for_non_allowlisted_lang():
    with pytest.raises(SystemExit, match="refused"):
        resolve_tts_engine("ar", "canora")


def test_chatterbox_default_for_en():
    assert resolve_tts_engine("en", None) == "chatterbox"
    assert resolve_tts_engine("en", "chatterbox") == "chatterbox"


def test_nb_fail_retry_engine_is_canora():
    cfg = load_qc_config()
    assert (cfg.get("tts") or {}).get("nb", {}).get("fail_retry_engine") == "canora"


def test_canora_voice_map():
    from navi_voicegen.engines.canora_engine import voice_for_gender

    assert voice_for_gender("female") == "ingrid"
    assert voice_for_gender("male") == "lars"
