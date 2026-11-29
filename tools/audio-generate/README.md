# navi-voicegen (authoring only)

Offline toolchain to generate **turn-by-turn** static clip packs for Navi
(`sounds/<language>/<voice_actor_gender>/<concept_key>.<ext>`). This does **not**
ship on-device TTS, rodio/cpal playback, or runtime synthesis — see
[`docs/voice-guidance.md`](../../docs/voice-guidance.md).

## Quick start

```bash
cd tools/audio-generate
python3 -m navi_voicegen --setup-only   # venv under .venv/, sparse OSRM/Valhalla cache
source .venv/bin/activate
navi-voicegen --list-languages
navi-voicegen --dry-run --lang en --gender male
```

Default output: repo-root `build/sounds/` (gitignored).

## Language codes vs pack folders (`voice-guidance.md` §3)

Use **ISO-style codes** in CLI flags and `voices.yaml` (`nb`, `en`, …). Published packs use **folder names** below.

| Code | `build/sounds/` folder | Tier | Chatterbox `language_id` |
|------|------------------------|------|---------------------------|
| en | english | 1 | en |
| fr | french | 1 | fr |
| de | german | 1 | de |
| ru | russian | 1 | ru |
| ar | arabic | 1 | ar |
| zh | chinese | 1 | zh |
| ja | japanese | 1 | ja |
| uk | ukrainian | 1 | uk |
| hi | hindi | 1 | hi |
| nb | norwegian | 2 | no |
| sv | swedish | 2 | sv |
| da | danish | 2 | da |
| fi | finnish | 2 | fi |
| pl | polish | 2 | pl |
| nl | dutch | 2 | nl |
| tr | turkish | 2 | tr |

Aliases: `--lang norwegian` → `nb`, `--lang english` → `en`. Audition output lives under `build/audition/<folder>/…` (not the ISO code).

`navi-voicegen --list-languages` prints the authoritative matrix including Tier 3 codes.

## System dependencies (no sudo from the tool)

Required on the host:

| Tool | Use |
|---|---|
| `ffmpeg` | loudnorm, mono, Opus/MP3 encode |
| `git`, `git-lfs` | sparse template clones |
| `python3` + `venv` | local `.venv` |

If anything is missing, the CLI prints exact install commands for your distro and exits.

## Voice references (curated public sources)

Chatterbox Multilingual needs a short reference wav per voice-actor folder. The
tool downloads **only** clips catalogued in [`voices.yaml`](voices.yaml) — no ad-hoc
scraping.

### Licence rules (hard)

- **Allowed:** public domain, CC0, CC-BY, CC-BY-SA with attribution recorded.
- **Not allowed:** NC/research-only/unclear licences, YouTube/podcasts/commercial TTS
  output, identifiable celebrity/character scraping.
- **Preference order:** Språkbanken / NST studio CC-0 (nb/sv/da when verified on
  [Nasjonalbiblioteket catalogue pages](https://www.nb.no/sprakbanken/en/resource-catalogue/)) →
  LibriVox (PD, **verify archive `language` metadata** — e.g. `norwegischevolksmahrchenii`
  is `deu`, not Norwegian) → Mozilla Common Voice (CC0; **requires account
  terms** — place clips under `cache/commonvoice/<lang>/` manually) →
  LJ Speech (PD, English female; auto-download via `--fetch-voices` when listed in
  `voices.yaml`) → other explicit CC0/CC-BY datasets.
- **Norwegian male default:** Språkbanken **sbr-14** (NST Norwegian Dictation, 22.05 kHz PCM, CC-0).
  Run `navi-voicegen --fetch-corpus sprakbanken-sbr14` (resumable download + safe extract under
  `cache/sprakbanken/sbr-14/`), then `--fetch-voices --lang nb`. **sbr-15** is no longer available
  (catalogue 404) — do not use.
- If no acceptable clip exists for a language/gender, pack generation stops for that
  gender (see `voices.yaml` `status: blocked` when added).

### Fetch and audition

```bash
navi-voicegen --setup-only          # venv, templates, fetch voices.yaml langs
navi-voicegen --fetch-voices --lang en
navi-voicegen --audition --lang en  # build/audition/<folder>/… + SUMMARY.md
navi-voicegen --lang en --gender both --seed 42
```

Downloads land in gitignored `tools/audio-generate/cache/voice-refs/`. Processed
`ref.wav` files are verified against pinned `download_sha256` in `voices.yaml`.

Optional local overrides still work:

```bash
navi-voicegen --voice-ref-male /path/to/male-ref.wav --voice-ref-female /path.wav
```

### Shipping packs

Published packs must ship **`build/sounds/<language>/ATTRIBUTION.txt`** when any
CC-BY voice reference was used. `manifest.json` includes a `voice_provenance` block
per gender (source URL, dataset, speaker, licence).

## Engines

| Engine | Role |
|---|---|
| **Chatterbox Multilingual** (`chatterbox-tts==0.1.7`, `t3_model=v3`) | Default turn-by-turn synthesis |
| **Style-Bert-VITS2** | Optional **persona** packs only (`--persona` + checkpoint flags) |

Locked versions: [`lock/manifest.json`](lock/manifest.json).

Unsupported Chatterbox languages **fail loudly** — no Piper/RHVoice/eSpeak fallback.

### Persona (Style-Bert-VITS2)

Requires **all** of:

- `--persona`
- `--persona-checkpoint PATH` (local; never auto-downloaded)
- `--checkpoint-license-confirmed` after reading §10a in `voice-guidance.md`

## Phrases

Per-language YAML: [`phrases/<lang>.yaml`](phrases/).

| File | Policy |
|---|---|
| `en.yaml` | Hand-written, `reviewed: true`, full §5 fragment set |
| Other langs | `--draft-phrases` → `reviewed: false` from OSRM/Valhalla cache |

Generation refuses unreviewed YAML unless `--allow-unreviewed` (writes under
`build/sounds/unreviewed/<language>/`). Per-clip partial review may still use
`<gender>/unreviewed/` under a reviewed pack. Languages with **no** OSRM/Valhalla
template refuse drafting.

**Review gate:** `reviewed: true` in phrase YAML is only valid after
`--apply-review`, which writes `phrases/review_records/<lang>.json` (sheet
SHA-256 + timestamp). Agents must not set `reviewed: true` manually. English
uses a committed `hand_authored` bootstrap record.

Native review workflow:

```bash
navi-voicegen --draft-phrases --lang nb
navi-voicegen --review-sheet --lang nb
# → build/review/norwegian/review-sheet.tsv (+ review.md / review.csv)
# edit TSV/CSV (set reviewed=yes, fix text)
navi-voicegen --apply-review build/review/norwegian/review-sheet.tsv
```

`--export-review-sheet` is an alias of `--review-sheet` (same
`review-sheet.tsv` / `review.md` / `review.csv` outputs).

### Pack modes (nb and others)

`--mode auto|fragment|whole_phrase|hybrid` selects the **generation plan** bias
(voice-guidance.md §6). Manifest `pack_style` reflects the **current clip
inventory** (fragment keys in YAML until native sign-off). Compare modes without
generating hybrid/whole packs yet:

```bash
navi-voicegen --pack-mode-report --lang nb
navi-voicegen --dry-run --lang nb --mode hybrid
```

### Assembled sentence audition (fragment concat A/B)

After an unreviewed fragment pack exists under `build/sounds/unreviewed/`:

```bash
navi-voicegen --assembled-audition --lang nb --gender both
# → build/audition/norwegian/assembled/<gender>/ and whole/<gender>/ plus INDEX.md
```

Inter-clip gap defaults to **120 ms** (silent insert; no crossfade) — see
`assembled-meta.json`.

**Gendered languages:** phrase text uses masculine / gender-neutral imperatives
regardless of `male`/`female` folder (plugins.md / voice-guidance §6).

## Post-processing

ffmpeg two-pass style chain on each clip:

- Trim (source wav length)
- **loudnorm** target **−16 LUFS** integrated (see `lock/manifest.json`)
- Mono
- Default **Opus ~32 kbps** (`--format mp3` → 64 kbps MP3)

## CLI flags

```
--setup-only
--fetch-corpus ID   (e.g. sprakbanken-sbr14)
--fetch-voices
--audition
--lang CODE|tier1|tier2|tier3|all   (default en)
--list-languages
--gender male|female|both
--mode auto|fragment|whole_phrase|hybrid
--format opus|mp3
--out PATH
--device auto|cpu|cuda
--seed INT
--dry-run
--force
--draft-phrases
--review-sheet
--export-review-sheet          # alias of --review-sheet
--apply-review FILE
--assembled-audition
--pack-mode-report
--allow-unreviewed
--voice-ref-male PATH
--voice-ref-female PATH
--suffix TEXT
--persona --persona-checkpoint PATH --checkpoint-license-confirmed
--qc                           # QC existing pack clips
--qc-audition                  # QC build/audition/<folder>/assembled|whole
--qc-references                # QC cached voice reference clips
--qc-retries N                 # regen attempts on FAIL (default 3; en/nb only)
--no-qc                        # skip automatic QC after generation
--machine-check                # text (+ audio if present); never equals reviewed
```

Generation runs QC automatically afterward unless `--no-qc`. Use `--qc` /
`--qc-audition` / `--qc-references` to re-check without regenerating.

## Manifest

Each language writes `build/sounds/<language>/manifest.json` with per-clip
`bytes`, `sha256`, `reviewed`, authoring engine metadata, and template commit.
After QC, clip entries also gain a `qc` block (`status`, `wer`, `cer`, `reasons`).

## Tests

```bash
cd tools/audio-generate
python3 -m pip install -e '.[engines]' pytest
pytest
```

## Out of scope / gitignore

- Bitchin' Betty / alert / overspeed phrase families
- On-device playback crates
- **Nothing from this tool ships in the app** — authoring-time only
- Never commit downloads or generated artefacts. Repo `.gitignore` covers:
  - `tools/audio-generate/.venv/`, `cache/`, `*.egg-info/`, `__pycache__/`
  - generated audio (`*.wav` / `*.opus` / `*.mp3` under the tool)
  - `build/sounds/`, `build/audition/`, `build/qc/`, `build/review/`
  - models and ASR/MT weights downloaded into the venv/cache

## Automated audio QC

Authoring-time only. Flags: `--qc`, `--qc-references`, `--qc-audition`,
`--qc-retries`, `--no-qc`, `--machine-check`. Nothing here ships in the app.

### Operator examples

```bash
# After (or instead of) generation — pack QC + optional FAIL retries
navi-voicegen --lang en --gender both --seed 42          # QC runs unless --no-qc
navi-voicegen --qc --lang nb --gender both --qc-retries 3

# Voice refs and assembled/whole audition A/B
navi-voicegen --qc-references --lang en
navi-voicegen --qc-audition --lang nb

# Text (+ audio if pack exists) machine-check — not a native review
navi-voicegen --machine-check --lang nb
navi-voicegen --machine-check --lang tier1   # drafts missing Tier-1 YAMLs text-only
```

### What each check catches

| Check | Catches |
|---|---|
| ASR round-trip (WER/CER) | Extra / missing / wrong words (e.g. trailing English "now") |
| Word timing / VAD | Leading/trailing bleed (needs word times), multi-region single-word clips, assembled merge (`gap < 40 ms`) / long gaps (`> 600 ms`) |
| Duration ratio | Clip much shorter/longer than expected from syllable estimate (±40% → WARN) |
| ffmpeg ebur128 / silencedetect / astats | Wrong loudness vs −16 LUFS (±3.5), true-peak / clipping FAIL, silence pads, noise floor (RMS on silent slices only) |
| TorchAudio Squim (when available) | Objective STOI/PESQ/SI-SDR estimates |
| DNSMOS / NISQA / Brouhaha | Optional BAK/NOI/SNR; skipped cleanly if packages not installed (ffmpeg noise floor substitutes) |

**Short-word ASR caveat:** clips with ≤2 syllables (see `short_clip_max_syllables`
in [`qc.yaml`](qc.yaml)) get ASR mismatch as **WARN** (listen), not **FAIL**,
unless timing/VAD also fails. Most number/unit fragments land here.

### Thresholds (defaults)

Authoritative values: [`qc.yaml`](qc.yaml). Per-language overrides under
`language_overrides` (e.g. nb CER warn 0.18; zh/ja use CER as primary).

| Signal | WARN | FAIL |
|---|---|---|
| WER (en/nb default) | ≥ 0.15 | ≥ 0.35 |
| CER (primary for zh/ja) | ≥ 0.15 | ≥ 0.35 (zh/ja fail 0.25) |
| Leading / trailing bleed | — | > 120 ms (when word times exist) |
| Assembled gap | > 600 ms | < 40 ms (merge) |
| Integrated LUFS | outside −16 ± 3.5 | — |
| True peak | — | > −1.0 dBTP or clipped samples |
| Noise floor (silent RMS) | > −45 dBFS | > −35 dBFS |

### How to read reports

All under gitignored `build/` (folder names, not ISO codes: `english`, `norwegian`, …):

| Path | Contents |
|---|---|
| `build/qc/<folder>/report.md` | PASS/WARN/FAIL counts; FAIL then WARN tables, worst first |
| `build/qc/<folder>/<gender>/report.json` | Per-clip metrics (WER/CER, ffmpeg, align, reasons) |
| `build/qc/<folder>/references/report.md` | Voice-ref noise/VAD/clipping only (no ASR expected text) |
| `build/qc/<folder>/audition/report.md` | Assembled + whole-phrase audition QC |
| `build/review/<folder>/machine_check.md` | Machine-check table (back-translation, script, maneuvers) |
| `build/review/<folder>/review-sheet.tsv` | Native listen sheet (`--review-sheet` / `--export-review-sheet`) |

Read `report.md` top-down: fix **FAIL** first, then listen **WARN** (especially
short-clip ASR). JSON is for tooling / retries; markdown is for operators.

### Generation allowlist (`generate_languages`)

Only **en** and **nb** may be synthesised this round (`qc.yaml` /
`lock/manifest.json` `qc.generate_languages`). Other `--lang` values for
generation, `--audition`, or `--qc-retries` refuse. Drafting, review sheets,
and text-only `--machine-check` still work for Tier-1 languages.

### Machine-check vs native review

| | `--machine-check` | Native `--apply-review` |
|---|---|---|
| What it does | Writes `build/review/<folder>/machine_check.md` — OPUS-MT back-translation, script checks, maneuver-token heuristics; folds in audio QC status when clips exist. Does **not** edit phrase YAML or set `reviewed` | Writes `reviewed: true` + `phrases/review_records/<lang>.json` from your marked sheet |
| Can catch | Placeholders/`[DRAFT …]`, wrong script, obvious left/right swaps, unit gloss misses | Naturalness, register, prosody, local idiom — only a human can |
| Cannot catch | Naturalness, register, prosody, subtle mistranslation | — |

**`machine_checked` never equals `reviewed`.** If a phrase YAML has
`review_status: machine_checked`, generation (with `--allow-unreviewed`) writes
under `build/sounds/machine_checked/<folder>/`, not a publishable pack. Only
`--apply-review` after you mark the sheet sets `reviewed: true`.

### Aligners

- **WhisperX** (BSD-4-Clause): optional. When installed, preferred for `en`/`nb`
  word timestamps (bleed checks). Not installed by default → **Silero VAD +
  duration** fallback (no word-level leading/trailing bleed times).
- **Other languages:** always VAD+duration until an aligner with a clear open
  licence is wired.
- **MFA (Norwegian):** not installed (licence/size gate).

Optional install inside the tool venv only:

```bash
# pip install whisperx   # optional word alignment; BSD-4-Clause
```

### QC tools / models / licences

Recorded in [`lock/manifest.json`](lock/manifest.json) under `qc`. Summary:

| Tool / model | Version / id | Licence | Notes |
|---|---|---|---|
| faster-whisper | 1.2.1 | MIT | Default English ASR |
| Whisper medium (CT2) | Systran/faster-whisper-medium | MIT | Fits 8GB; large-v3 often OOMs |
| NbAiLab/nb-whisper-medium | transformers | Apache-2.0 | **Default nb ASR**; falls back to `nb-whisper-small` then fw-medium on OOM |
| empiriolabsai/canora-norwegian | ONNX int8 | Apache-2.0 | Optional **nb-only** TTS (`--engine canora`); FAIL-retry default in `qc.yaml` |
| PyAV | 19.0.2 | BSD-3-Clause | Required by faster-whisper; decode bypassed via ffmpeg→ndarray |
| silero-vad | 6.3 | MIT | Speech regions |
| jiwer | 4.0.0 | Apache-2.0 | Optional WER helper |
| TorchAudio Squim | via torchaudio | BSD-style | Wired when available |
| Helsinki-NLP/opus-mt-mul-en | + sentencepiece 0.2.3 | Apache-2.0 | Machine-check back-translation |
| NLLB | — | CC-BY-NC-4.0 | **Not used** |
| WhisperX | 3.8.6 | BSD-2-Clause (PyPI) | **Skipped** — install broke transformers ASR deps; VAD+duration fallback |
| MFA (Norwegian) | — | — | **Not installed** (licence/size gate) |
| DNSMOS / NISQA / Brouhaha | — | — | Skipped unless packages installed; ffmpeg noise floor substitutes |

Chatterbox remains the default TTS for en/nb. Canora is allowlisted to `nb` only
(`generate_languages: [en, nb]`). Example FAIL-key regen:

```bash
# Norwegian FAIL clips via Canora (keeps other keys):
.venv/bin/python -m navi_voicegen --lang nb --engine canora --force --no-qc \
  --keys destination,eighty,exit,keep_right,right,straight,then,u_turn,roundabout

# Re-QC packs (nb ASR = nb-whisper-medium):
.venv/bin/python -m navi_voicegen --lang nb --qc --qc-retries 0
```

