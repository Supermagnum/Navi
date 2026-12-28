# CAT (Computer Aided Transceiver)

CAT control for amateur radio gear: Hamlib (`rigctld`) and a native **Benshi
Bluetooth** backend (VR-N76). This document defines safe VFO programming while
driving. Guest logic lives in `plugins/CATS-plugin/` (wasmtime); radio I/O and
never-transmit enforcement live in the host (`navi-cat`).

Vehicle / energy telemetry is separate: see [`ECU.md`](ECU.md). Plugin overview:
[`plugins.md`](plugins.md). The planned LoRa mesh party plugin uses the same
client/display split (Navi does not implement the RF layer) over Meshtastic:
[`plugins/lora-mesh-party-spec.md`](plugins/lora-mesh-party-spec.md).

---

## Goals

1. Talk to a mobile transceiver via **Hamlib** (`rigctld`) or the native
   **Benshi** Bluetooth backend — not hand-written Kenwood/Yaesu/Icom dialects
   in the guest.
2. Only drive radios that pass backend gating (Hamlib **Stable** + required
   caps, or native Benshi `productId` allowlist).
3. Look up nearby **NFM** (narrow FM or other modes that the radio can do ) amateur **repeaters**.
4. If one is within **150 km**, program **VFO 1** with output frequency, duplex
   offset/shift, and CTCSS/DCS (subtone).
5. For repeaters in a **network** (e.g. LA5MR / Innlandsnettet), automatically
   follow the closest member site while driving.
6. Never key the transmitter automatically.

---

## Radio control via Hamlib

Navi does not implement Kenwood `FA`/`FB`, Yaesu, Icom CI-V or other dialects
itself for the Hamlib path. The host runs `rigctld` for the configured radio
and the `cat` host service talks to it over TCP (default port 4532) using the
rigctld protocol.

```text
Navi cat service  ──TCP──▶  rigctld -m <model> -r <serial port> -s <baud>  ──CAT──▶  radio
```

Benefits:

- One adapter in Navi covers every radio Hamlib supports.
- Hamlib separates shift **direction** (`R +` / `R -`) from **offset magnitude**
  (`O <Hz>`) and converts to each radio's own convention, so Navi never
  handles vendor sign conventions.
- Every command returns `RPRT 0` on success or a negative error code, giving
  one uniform error path.

Model number, serial port and baud rate are part of the radio profile in the
host config. Verify baud rate against the radio manual.

Product UI (`CatStatusSheet`) persists Hamlib **model** (`cat_rig_model`) and
USB/BT **baud** (`cat_baud_rate`) in `MapHudPrefs`; baud is applied via
`CatSerialOpenParams` when opening the serial side of `CatSerialLoopbackBridge`.

### Rust packages

Existing crates (checked September 2026):

| Crate | What it is | Covers auto-tune needs? |
|---|---|---|
| [`hamlib-client`](https://crates.io/crates/hamlib-client) 1.1.0 | Async (tokio) rigctld client | **No.** Getters only (freq, mode, VFO, split, info); no set, shift, offset, CTCSS or `dump_caps`. Licence **GPL-3.0-only** |
| [`rigctld`](https://crates.io/crates/rigctld) 0.1.0 | rigctld client (extended response protocol) + helper to start/stop the daemon | **No.** Only get/set frequency and mode. Tests already use the dummy rig. Last release 2023 |
| [`hamlib-sys`](https://github.com/MatthewIsHere/hamlib-sys) | Unsafe FFI bindings to libhamlib 4.0 | Full C API incl. `rig_caps.status`, but raw `unsafe`, links libhamlib into Navi |

**Decision:** Navi ships its own small rigctld client in the `cat` host
crate (e.g. `navi-cat`), speaking the rigctld TCP protocol directly with
`tokio::net::TcpStream`. The protocol is line-based and only a handful of
commands are needed:

| Purpose | Command(s) |
|---|---|
| Gating | `\dump_caps` |
| Program VFO 1 | `V`, `F`, `M`, `R`, `O`, `C` (`D` for DCS) |
| Read-back | `f`, `m`, `r`, `o`, `c` (`d`) |
| Interlocks | `t` (PTT), `\get_dcd` (if supported) |

Use the extended response protocol (prefix `+`) so every reply ends in an
explicit `RPRT n` line, which simplifies error handling.

Rationale:

- The existing clients lack the set/shift/tone/caps commands, so either one
  would need forking anyway.
- `hamlib-client` is GPL-3.0-only; depending on it would constrain Navi's
  licence. Talking to rigctld over TCP keeps Hamlib (LGPL/GPL) in a separate
  process with no linking.
- `hamlib-sys` would give direct access to `rig_caps.status`, but brings
  `unsafe` FFI, build-time dependency on libhamlib-dev, and loses process
  isolation (a backend crash would take Navi down). Keep it as a fallback
  option only.
- `rigctld`'s daemon start/stop helper is a useful reference for launching
  `rigctld` from the host; the same pattern can be reused in `navi-cat`.

Re-check crates.io before implementation in case a more complete client has
appeared; if one does, it must cover every command above and have a licence
compatible with Navi.

### Backend gating (Stable only)

At connect, the service sends `\dump_caps` and parses the capability report.
Auto-tune is enabled only if **all** of these hold:

| `dump_caps` line | Required value |
|---|---|
| `Backend status` | `Stable` |
| `Can set Repeater Shift` | `Y` |
| `Can set Repeater Offset` | `Y` |
| `Can set CTCSS Tone` | `Y` |

- **Fail closed:** a missing or unparseable line counts as a failure.
- The exact `dump_caps` wording has changed slightly between Hamlib versions;
  pin and verify against the Hamlib version shipped with the host.
- If gating fails, show the reason in the UI (e.g. "backend is Beta",
  "radio cannot set CTCSS via CAT") and keep auto-tune disabled.
- Optional user override: allow **Beta** backends with an explicit warning.
  Alpha / Untested are never allowed.
- Test builds may allow the dummy rig (model 1) regardless of its reported
  status (CI only; see [`cat-test.md`](cat-test.md#out-of-scope)).

Equivalent check if Hamlib is linked via FFI instead: `rig_caps.status ==
RIG_STATUS_STABLE` and non-null `set_rptr_shift`, `set_rptr_offs`,
`set_ctcss_tone`.

### Command sequence (VFO 1)

Example for LA5TRR (145.725 MHz, −0.6 MHz, 88.5 Hz):

```text
V VFOA            # VFO 1
F 145725000       # frequency_out, Hz
M FM 12500        # narrow FM (or FMN where the backend supports it)
R -               # shift direction
O 600000          # offset magnitude, Hz
C 885             # CTCSS, tenths of Hz
```

After programming, read back (`f`, `m`, `r`, `o`, `c`) and compare. Some
radios reset offset or tone when frequency changes, so always send frequency
first and verify the full state afterwards. A mismatch counts as a failure.

---

## Radio control via Benshi (native Bluetooth)

Separate from Hamlib. Used for VGC/Vero **VR-N76** (and later UV-Pro / GA-5WB
when product IDs are known). Protocol facts derived from HTCommander / benlink
(Apache-2.0); application logic is Navi's. Investigation:
[`CAT-benshi-investigation.md`](CAT-benshi-investigation.md).

```text
Navi cat service  ──GAIA/RFCOMM──▶  Benshi radio (control UUID only)
```

### Never-transmit (Benshi path)

Enforced in `navi-cat` **before I/O**, independent of the WASM guest:

| Rule | Detail |
|---|---|
| Allowlist | Basic group (2) only: GET_DEV_INFO, REGISTER_NOTIFICATION, READ/WRITE_SETTINGS, READ/WRITE_RF_CH, GET_HT_STATUS, FREQ_MODE_SET_PAR, FREQ_MODE_GET_STATUS |
| Forbidden | e.g. HT_SEND_DATA (31), DO_PROG_FUNC (66), STORE_SETTINGS (12), group 10 (firmware VM) |
| Audio RFCOMM | **Never opened** (voice UUID is out of scope) |
| PTT | No transmit-key command exists on the allowlist; program refused while `isInTx` |

### Native gating

At connect: `GET_DEV_INFO` with request payload **`[3]`** (empty payload yields a
short/wrong reply on live firmware). Fail closed unless `productId` is on the
VR-N76 allowlist: classic **`0x0002`** or live unit **`0x0103`** (259, observed
2026-10-12). Unknown, malformed, or truncated identity → auto-tune disabled.
Distinct from Hamlib `dump_caps` Stable checks.

### VFO policy

- Plugin / host program **VFO 1 only**; VFO 2 memory and selected-VFO are never
  written by product auto-tune.
- **Frequency mode** (`FREQ_MODE_SET_PAR`) only when VFO 1 is selected or dual
  channel is off; otherwise **scratch channel A**. On the 2026-10-12 VR-N76,
  `support_vfo` was clear → scratch is the primary path.
- When **VFO B is selected**, programming still targets channel A in the
  background; the display follows the selected VFO, so RX steps are not visible
  until the operator selects **VFO A** (product code does not switch VFOs).
- Hold **one** control RFCOMM connection for a session; do not churn
  connect/disconnect between commands.
- After each `FREQ_MODE_SET_PAR`, wait for a **fresh** notification 14 (must
  arrive after the write) matching RX/TX/sub-audio; stale notifications do not
  count. Timeout / mismatch → unverified (normal retry); if notification 14 is
  unreliable for a device, fall back to scratch.
- Read-back + VFO 2 fingerprint before/after every program.

CI uses an in-process **FakeBenshiPeer** (plumbing, not a physical radio).
Android opens control RFCOMM only (`BenshiRfcommTransport`, SPP UUID); the
audio RFCOMM UUID is never opened. Transport is injectable for tests.

**Status:** simulator-verified, hardware pending.

### Apache-2.0 attribution (protocol facts)

Protocol framing and field layouts are derived from HTCommander / benlink
(Apache-2.0). Source headers in `navi-cat/src/benshi/` record:

```text
Copyright 2026 Ylian Saint-Hilaire / HTCommander contributors
Licensed under the Apache License, Version 2.0.
```

Navi application logic (selection, follow, never-transmit allowlist, UI) is
not copied from those projects.

### Developer demo mode

Optional **demo mode** (5 s per repeater along a planned corridor) is
**off by default**, labelled “Developer / test only” in `CatStatusSheet`, and
must not be used while driving. Sequencing lives in `plugins/CATS-plugin`;
host applies VFO programs with full read-back.

### Tune path (same VFO 1 fields as Hamlib)

Both tuning methods program RX / TX / sub-audio for the same logical state as
the Hamlib `F`/`R`/`O`/`C` sequence. Frequency mode uses `FREQ_MODE_SET_PAR`
plus notification 14 verify; scratch uses `WRITE_RF_CH` on the configured slot
and `WRITE_SETTINGS` only to point channel A at that slot (channel B and
selected-VFO untouched).

---

## Auto-tune algorithm (VFO 1)

```text
1. Read current position (GPS / last fix).
2. Query repeater sources (onboard DB first; optional RepeaterBook sync).
3. Filter: amateur repeater, modulation = NFM / narrow FM (e.g. 11K2F3E),
   distance ≤ 150 km (Haversine).
4. Pick best candidate (nearest usable, or user-selected from a short list).
5. Resolve:
     - frequency_out (repeater downlink / mobile receive)
     - shift direction + offset magnitude
     - CTCSS encode (inherit network default if the site has none)
6. Interlocks: backend gating passed, PTT off (`t` returns 0).
7. CAT: program VFO 1 (see command sequence), then read back and verify.
8. UI: show callsign, network, distance, freq, shift, tone; require user
   confirm if "auto-apply" is off.
```

**150 km** matches the upper display-range clamp used for APRS tracks
(`DISPLAY_RANGE_MAX_KM`). Do not auto-tune beyond that without an explicit
user override.

### Frequency / offset conventions

| Field | Meaning for the mobile | Hamlib |
|---|---|---|
| Output / `frequency_out` | Frequency the repeater transmits (mobile **listens** here) | `F`, Hz |
| Shift / offset | Duplex split so the mobile **transmits** on input (e.g. −0.6 MHz on 2 m) | `R` sign + `O` Hz |
| CTCSS | Access tone required by the repeater | `C`, tenths of Hz |
| DCS | Digital access code (if used instead of CTCSS) | `D` |

European OSM tags sometimes use a comma as decimal separator (`-0,6 Mhz`);
normalize to MHz with `.` before converting to Hz.

---

## Network follow mode

When the selected repeater belongs to a `type=network` relation (e.g. LA5MR),
Navi can automatically retune to the **closest member site** as the vehicle
moves. Because network members are linked, switching sites keeps the same
conversation audible.

### Behaviour

```text
Every position update (throttled, e.g. every 10 s):
1. Candidates = NFM member sites of the active network within 150 km.
2. Best = nearest candidate.
3. If Best ≠ current site AND hysteresis rules pass AND interlocks pass:
     retune VFO 1 to Best (full command sequence + read-back).
4. If no member is within 150 km (network left behind):
     hold the last networked site, notify the user, and exit network follow.
```

### Leaving the network (decision C)

When the last in-range member drops out — e.g. **LA9AR (Tronfjell)** on the
Espa → Litjfossen / Østerdalen corridor — network follow does **not** silently
retune to unrelated sites:

1. **Hold** the last networked site on VFO 1 (no further network switches).
2. **Notify** the user that network follow has ended (status sheet / log).
3. **Exit** network follow mode.
4. Non-networked NFM sites are reached only through the **normal auto-tune**
   flow afterwards (and with confirmation if auto-apply is off).

Corridor replay **test I** (Østerdalen) must assert this leave-network sequence.

### Hysteresis (avoid flapping between sites)

A switch happens only when **all** of these hold:

| Rule | Default (tunable) |
|---|---|
| New site is closer by at least a margin | 5 km **or** 20 %, whichever is larger |
| Condition has held continuously | 30 s |
| Minimum time since last switch | 60 s |

Distance is a proxy for coverage; terrain can make a farther site better. The
user can **pin** a site, which suspends follow mode until unpinned.

The 30 s and 60 s timers run on the follow clock (`now_unix_s` in the host
status). That is real time by default. While the app plays a simulated route at
N times real speed it calls `cat_plugin_set_time_scale(N)` so the follow clock
runs N times faster too, and `cat_plugin_set_time_scale(1.0)` otherwise. The
scale is idempotent and re-anchors continuously, so stored follow state never
ends up in the future. The follow tick should run every 5 s of simulated time
to reproduce real driving exactly; a 5 s real-time tick at 12x or 20x covers
60 to 100 s of driving per tick and can step over a short intermediate site.

### Candidates the host never offers

`repeater_query_json` (the follow candidate list) drops rows the connected rig
must not be tuned to. Each drop is logged once per session with target `NaviCat`.
The CAT sheet list and the database keep these rows.

| Rule | Log line |
|---|---|
| Rig is analog FM only (`RigBackend::analog_fm_only`, default true) and the row has no analog FM output (DMR, D-STAR, C4FM, P25, ...). `FM;DMR` stays a candidate. | `cat_skip digital_only callsign=.. id=.. modulation=.. source=..` |
| Shift is not a plausible standard offset: more than 10 MHz; 2 m other than 0 or 0.6 MHz; 70 cm other than 0, 1.6, 2.0 or 7.6 MHz; TX outside the band of the RX frequency. Never clamped or guessed. | `cat_skip invalid_shift callsign=.. id=.. freq_mhz=.. shift_mhz=.. reason=".."` |

`program_vfo1_verified` applies the same shift check before any rig write
(`cat_skip invalid_shift stage=program ...`), so a manual selection of a bad row
is refused too.

### Interlocks for follow mode

- Never switch while PTT is active.
- Never switch while receiving, if the backend supports carrier detect
  (`get_dcd`). If it does not, rely on the dwell rules above.
- Only switch within the **same network**. Leaving the network uses
  [Leaving the network (decision C)](#leaving-the-network-decision-c); it does
  not auto-apply a non-networked site from inside follow mode.
- Follow mode is opt-in per session and shown clearly in the UI.
- Every switch is logged and announced briefly (callsign + frequency).

---

## Safety interlocks (summary)

- Default: **RX + memory/VFO program only**; PTT remains manual.
- No programming while the radio is transmitting.
- No auto-tune unless backend gating has passed.
- Abort if rigctld is unreachable, a command returns a non-zero `RPRT`, or
  read-back does not match.
- Log frequency changes for the user; do not phone-home callsigns.

---

## Hamlib integration

### Do not use crates.io Hamlib crates

Do **not** add Rust Hamlib crates from crates.io (e.g. historical `hamlib` /
`hamlib-sys` bindings). They are years out of date, bind old Hamlib APIs, and
are unmaintained. Navi must not depend on them.

### Upstream Hamlib (C library)

Use **upstream Hamlib** (current 4.x line), **pinned to release tag 4.6.5**.
Path/unit docs and the network-path check below were verified against that tag;
the future Android build script must fetch that same tag. Cross-compile for
Android with the NDK and ship as a shared library:

| ABI | Role |
|---|---|
| `arm64-v8a` | Primary device |
| `armeabi-v7a` | 32-bit ARM devices |
| `x86_64` | Emulator |

Install as `libhamlib.so` under `jniLibs` for each ABI.

### Navi-owned FFI crate

Navi owns a minimal FFI crate (bindgen against the pinned headers, or
hand-written `extern` blocks) covering only:

```text
rig_init
rig_open
rig_close
rig_cleanup
rig_set_vfo
rig_set_freq
rig_set_mode
rig_set_rptr_shift
rig_set_rptr_offs
rig_set_ctcss_tone
rig_set_dcs_code
rig_get_ptt          (TX interlock; never rig_set_ptt)
rig_get_info         (or equivalent for model detection / logging)
```

No broad wrap of the entire Hamlib API.

### Build (described; not checked in yet)

A future `scripts/build-hamlib-android.sh` should:

1. Fetch the pinned Hamlib release tag source (**4.6.5**).
2. Cross-compile with autotools + the Android NDK toolchain for the three ABIs
   above.
3. Disable Android-unneeded bits: C++ / Perl / Python / Tcl bindings, readline,
   and libusb-dependent backends (unless Navi later builds libusb for those
   backends).
4. Produce `libhamlib.so` artifacts suitable for packaging under `jniLibs`.
5. Be cacheable in CI (keyed on pinned tag + NDK version + script hash).

Do not invent ad-hoc vendor CAT parsers in Rust or Kotlin when Hamlib already
covers the radio.

### Licensing

Hamlib is **LGPL-2.1+**. Ship it **dynamically linked** (`libhamlib.so`). Keep
the pinned source/tag and the build script public so users can rebuild or
replace the `.so` (LGPL replacement requirement).

Navi itself is **GPL-3.0-or-later** (`LICENSE`, root `Cargo.toml`). Dynamically
linking an LGPL-2.1+ shared library into a GPL-3.0-or-later application is
compatible; there is **no license conflict** for this plan. Static linking or
shipping without a replaceable `.so` / corresponding source would be a
problem — do not do that.

---

## Android transport

Non-rooted Android apps cannot open `/dev/ttyUSB*` or `/dev/ttyACM*`. Hamlib
expects a device path (`rig_pathname` / `-r`). Options:

| Option | Role | Notes |
|---|---|---|
| **(a) USB serial → loopback TCP** | **Primary** | Kotlin uses Android `UsbManager` (e.g. usb-serial-for-android) and bridges bytes to a loopback TCP socket. Hamlib gets `127.0.0.1:<port>` as the rig path. |
| **(b) Bluetooth SPP → loopback TCP** | Secondary | Same loopback bridge for radios with Bluetooth CAT. |
| **(c) Remote `rigctld`** | Secondary | Hamlib **NET rigctl** model to a `rigctld` on another box (e.g. Pi in the vehicle) over Wi-Fi/LAN. |

Rust / Hamlib usage is the same in all three cases; only the Kotlin bridge (or
none, for remote `rigctld`) differs.

**Hamlib 4 network-path verification (tag 4.6.5):** Confirmed. The `rigctl`
man page documents `-r` / `--rig-file` as accepting a network `address:port`
(example `127.0.0.1:12345`). Hamlib detects such pathnames and opens
`RIG_PORT_NETWORK` (TCP). That is the intended path for (a) and (b): a
transparent serial-byte bridge on loopback, with a normal Kenwood/Yaesu/Icom
(etc.) model number. Option (c) uses the separate **NET rigctl** model against
`rigctld` (default port 4532), not raw serial framing.

---

## Repeater data sources

### Onboard database (preferred offline)

Populate by importing and cross-referencing the sources in
[Repeater data import and cross-referencing](#repeater-data-import-and-cross-referencing):

1. **OSM** — nodes/ways tagged
   `communication:amateur_radio:repeater=yes` (and related frequency / CTCSS /
   shift / modulation tags), grouped by `type=network` relations.
   **Norway:** as of 2026-10, all amateur repeaters in Norway are mapped in
   OpenStreetMap, so OSM is the **primary** source for Norway (LA5MR and other
   networks). RadioID still comes from navi-server. RepeaterBook does not.
2. **User AnyTone CPS CSV** — channel / zone / gps-roaming / offset exports.
3. **OpenRepeater** / **RadioID** — community / DMR directories (downloadable; DMR is
   information-only for the Benshi backend).
4. **Bundled extract** — regional SQLite table (callsign, lat, lon, freq_out_mhz,
   shift_mhz, ctcss_hz, modulation, network_id) shipped or built from the above.
5. **OpenRepeater / RepeaterBook files** — only from KML, KMZ, or CSV the user
   exports and copies into `repeater-data`. The app never contacts those sites.
   There is no API client for them. Step-by-step: [`repeater-data.md`](repeater-data.md).

### `repeater-data` files (OpenRepeater / RepeaterBook)

Android (applicationId `no.navi.app`): prefer SD when present —
`Android/data/no.navi.app/files/repeater-data` on that volume; otherwise the same
path under internal app files. Desktop default: `repeater-data/` under the app
data directory. The folder and a `README.txt` are created on first run (user
writable for MTP). File names are arbitrary; do not overwrite prior exports.
Android deletes the folder when the app is uninstalled. Legacy `repeaters/` and
`Documents/repeater-csv` are not the primary location (legacy `repeaters/` is
still scanned if present).

KML/KMZ is the primary source. Real exports put the callsign in `<name>`, the
place, output frequency, optional tone, and on-air flag in the description,
the country in the details link `state_id`, and the position in
`<coordinates>` as longitude, latitude. They do not include offset, mode, or
a network name. A second number above 260 Hz (1750) is a tone burst, not CTCSS.

CSV latitude/longitude columns (`latitude`/`lat`, `longitude`/`lon`/`lng`/`long`,
and the same names prefixed `best_`, `local_`, `repeaterbook_`, `radioid_`,
`osm_`, `locator_`) are read per row. `tx` is the output frequency and `rx`
is the input. A missing coordinate does not attach the row to another source:
a match needs the callsign, an output frequency within 12.5 kHz, and a
position within 1 km. Mode is reported when one side is analog and the other
is digital. It does not split the row. Unmatched rows without a position are
kept and listed, and are not placed on the map or used for switching.

Norway: OSM is the source of truth, including position. RadioID and a
RepeaterBook file may override output frequency, CTCSS, DCS, a 1750 Hz burst,
or shift when that value is known and different. The import report names the
field. They may add a repeater OSM does not have, and that row keeps the
file or RadioID position. The same callsign and frequency more than 1 km from
every OSM site of that callsign stays a separate row, flagged "position
differs from OSM" with the distance. It is not moved onto the OSM site.

Outside Norway: when RadioID and a RepeaterBook file match, RadioID's
position, frequency, tone, and shift are kept. A field RadioID does not have
is filled from the file, and the report names any field that differs. A row
present in only one source keeps that source's position. OSM data outside
Norway is stored as its own source. No precedence is applied to it.

The CAT sheet lists programmable FM networks within 150 km of the current
position, sorted by distance to the nearest member. 150 km is also the follow
radius. Installed packs have no polygon, so one circle is the region for both
the dropdown and the scorer. "Nearest network (auto)" is the default: the
nearest network that has a programmable member, or standalone repeaters when
no network member is in range. "Standalone repeaters (nearest)" follows
standalones only. "Off / manual" stops follow. A saved network is not
replaced by a closer standalone. It falls back, with the existing notice,
only when that network has no members in range. Switching uses the live
position, including dead reckoning when GNSS is lost, and does not require a
planned route. With a route, the same position scorer runs along the
travelled track. Removing the route does not stop it.

A 1750 Hz burst repeater is tuned with CTCSS and DCS encode off. The app
never enables a tone-burst function. The operator sends the burst. You may
listen, but do not transmit without an amateur radio licence.

Consensus relocation is off by default ("Move non-OSM repeaters to the most
likely site"). It moves a repeater only when that repeater has no OSM row and
at least two independent sources agree within 1 km. The target is a tall
structure (`man_made=mast`, `man_made=tower`, `man_made=communications_tower`,
`tower:type=communication`) when its top is at least 15 m above the highest
Mapterhorn sample in the circle, otherwise that sample. Elevation is
`elevation_at` (`ElevationService` over `ElevationCache`). A missing DEM tile
means no move. Turning the setting off restores each original position.

RadioID still comes from navi-server. VFO A only, with read-back, is unchanged.

Full investigation notes: [`CAT-benshi-investigation.md`](CAT-benshi-investigation.md).

---

## Repeater data import and cross-referencing

**Status:** host importers in `navi-cat` (OSM JSON, AnyTone channel CSV,
OpenRepeater JSON, RadioID from navi-server, RepeaterBook from user files only).
On-device CSV drop directory and full format notes:
[`cat-test.md`](cat-test.md#csv-import-path) /
[`cat-test.md`](cat-test.md#anytone-cps-csv-format). Fixture outcomes:
[`testdata/cat/SOURCES.md`](../testdata/cat/SOURCES.md).

### CSV import directory

| Role | Path |
|---|---|
| Android app | `{Context.filesDir}/cat/import/` (created at CAT bootstrap) |
| Repo fixtures | [`testdata/cat/anytone/`](../testdata/cat/anytone/) |
| Onboard SQLite | `{Context.filesDir}/cat_repeaters.sqlite` |

Put AnyTone CPS exports (`channel.csv`, optional `zone.csv`,
`gps-roaming.csv`, `offset.csv`) in the app import directory. Encoding:
**UTF-8** or **Windows-1252**; **CRLF** or **LF**.

### Sources the plugin must accept

#### 1. AnyTone CPS CSV exports

Accept sample-shaped exports such as `channel.csv`, `zone.csv`,
`gps-roaming.csv`, and `offset.csv`. Full column / filter rules:
[`cat-test.md` — AnyTone CPS CSV format](cat-test.md#anytone-cps-csv-format).

**`channel.csv`** — one row per channel. Observed key columns:

| Column | Role |
|---|---|
| Channel Name | Display / match key (max 16 chars in CPS) |
| Receive Frequency / Transmit Frequency | MHz |
| Channel Type | `A-Analog` or `D-Digital` (DMR) |
| Band Width | `12.5K` / `25K` |
| CTCSS/DCS Encode / Decode | Analog access tones |
| Color Code / Slot, Contact TG | DMR |
| APRS RX and other APRS columns | Used to **exclude** APRS rows (see Filtering) |

There are **no coordinates** in `channel.csv`.

Name patterns observed:

- Max **16 characters**.
- Analog-style: `Town CALLSIGN` (e.g. `Innland LA5MR`).
- DMR-style: `Town 242` / `Town lokal` (often **no callsign**).
- Norwegian letters are transliterated and truncated (`Toensberg`, `Bodoe`,
  `Mjoesa`, `Aalesund`, `Kr.sund N`).

One physical DMR repeater often appears as **several channels** (different
TG/slot). Deduplicate to one repeater by **RX + TX frequency + color code**.

**`zone.csv`** — zones with pipe-separated member names and RX/TX frequencies.
Zone names such as `ANALOG INNLANDET` are a **region hint only**, not a
precise location.

**`gps-roaming.csv`** — zone roaming points as degrees + minutes with N/S and
E/W flags and a radius. All-zero rows mean unused.

**`offset.csv`** — may be empty (header only); still accept the file.

#### 2. OpenRepeater (openrepeater.org)

Community directory, **CC0** data, downloadable. Covers FM, DMR, D-STAR,
Fusion/YSF, M17, AX.25, and related modes. Use as a position- and
parameter-rich merge source after filtering (see below).

#### 3. RadioID (radioid.net)

DMR repeater data. Useful for DMR identity / TG context and coordinates when
matching AnyTone digital channels and OSM/OpenRepeater rows.

#### 4. RepeaterBook (repeaterbook.com)

Optional online source as already described under
[RepeaterBook (optional online)](#repeaterbook-optional-online). Remains
**disabled** until written API permission is obtained; nothing else may depend
on it.

#### 5. OpenStreetMap

`communication:amateur_radio:repeater` nodes and `type=network` relations, as
already described in this document (see
[Example: Innlandsnettet OSM relation](#example-innlandsnettet-osm-relation)).

### Cross-referencing

Match records across sources in this order:

1. **Callsign** (when present).
2. **RX + TX frequency pair**, plus **color code** for DMR or **CTCSS/DCS** for
   analog.
3. **Town / channel name**, after normalizing CPS transliteration and 16-char
   truncation (so `Toensberg` can meet `Tønsberg`, `Kr.sund N` can meet
   `Kristiansund`, etc.).

**Position priority** (store accuracy with the record):

1. OSM node coordinates.
2. Exact lat/lon from OpenRepeater, RadioID, or RepeaterBook (when enabled).
3. Maidenhead locator centre as **fallback only**. A 6-character locator such
   as `JP65OU` is a subsquare several km across (roughly 4–5 km at Norwegian
   latitudes); never treat it as precise GPS.

When sources **disagree** on frequency, shift, or tone: keep **all** values,
prefer **OSM** or the **user’s own CSV**, and **flag the conflict in the UI**.

**CSV-only** repeaters with no match elsewhere get **no position** and are
**not** offered for distance-based auto-tune; they remain available for
**manual** selection.

### Filtering

- **Exclude APRS** stations and channels (digipeaters, iGates, AX.25 packet):
  by source mode/type, by channel name containing `APRS`, by APRS columns in
  the CSV, and by known APRS frequencies (e.g. **144.800 MHz** in Europe).
- **Simplex** entries (`RX = TX`, e.g. `Channel VFO A`) are **not** repeaters.
- Apply the existing mode rule: only repeaters whose mode the **radio profile**
  supports.

---

## Example: Innlandsnettet OSM relation

OSM relation
[**18780801**](https://www.openstreetmap.org/relation/18780801)
(`LA5MR` / Sambandstjenesten Innlandet) is a **`type=network`** of amateur radio
repeaters:

| Tag | Example value |
|---|---|
| `type` | `network` |
| `name` | `LA5MR` |
| `communication:amateur_radio:repeater` | `yes` |
| `communication:amateur_radio:repeater:ctcss` | `88.5hz` (network-wide default) |
| `operator` | `Sambandstjenesten Innlandet` |
| `website` | <https://innlandsnettet.no/> |

Members are individual repeater **nodes** (and some linking **ways**). A member
node such as
[5576656416](https://www.openstreetmap.org/node/5576656416) (`LA5TRR`) carries
site-level RF parameters:

| Tag | Example | Use for CAT |
|---|---|---|
| `communication:amateur_radio:callsign` | `LA5TRR` | UI label |
| `communication:amateur_radio:repeater:frequency_out` | `145.7250` | VFO RX (MHz → Hz) |
| `communication:amateur_radio:repeater:shift` | `-0,6 Mhz` | `R -`, `O 600000` |
| `communication:amateur_radio:repeater:ctcss` | `88.5` | `C 885`; may inherit network `88.5hz` |
| `communication:amateur_radio:repeater:modulation` | `11K2F3E` | Treat as **NFM** for auto-tune filter |
| `ele` / mast tags | optional | Planning only |

### How the network relation helps CAT

```text
                    type=network  LA5MR
                   CTCSS default 88.5 Hz
                            │
     ┌──────────┬───────────┼───────────┬──────────┐
     ▼          ▼           ▼           ▼          ▼
  LA5TRR     …sites…     (nodes)     (nodes)    (ways)
  145.725
  shift −0.6
  11K2F3E
```

1. **Discover** candidates: all member nodes with repeater=yes inside 150 km.
2. **Fill gaps:** if a node omits CTCSS, inherit the relation's
   `repeater:ctcss`.
3. **Prefer linked coverage:** when several members are in range, pick the
   nearest NFM site and show "same network" so the operator knows linked
   audio is likely.
4. **Program VFO 1** from the chosen node's `frequency_out` + `shift` + tone.
5. **Follow:** in network follow mode, keep retuning to the nearest member as
   the vehicle moves (see [Network follow mode](#network-follow-mode)).

This is the model for an onboard "repeater network" table: one network row,
many site rows, shared defaults overridden per site.

---

## HostApi sketch

| Capability | Behaviour |
|---|---|
| `cat_status` | Output: connected, model, backend status, gating result + reason, PTT state |
| `repeater_query` | Input: lat, lon, radius_km (≤ 150), optional network_id. Output: JSON list of NFM sites (with network_id) |
| `cat_vfo_set` | Input: freq_out_mhz, shift_mhz, ctcss_hz, mode=`NFM`, vfo=`1`. Host executes via rigctld, verifies read-back |
| `cat_network_follow` | Input: network_id, enabled, optional pinned site. Host runs follow loop and emits switch events |

Radio control lives in the host (rigctld client), not WASM.

---

## Testing

### Test setup (emulator AVD)

AVD name: **`Navi_8c_4G_128G`**. Location (config-only fresh AVD; images are
sparse on the data drive):

`/mnt/2e9a1e9f-2097-408c-ab9a-a01b32f11d28/android-avd/Navi_8c_4G_128G.avd`

Pointer file: `~/.android/avd/Navi_8c_4G_128G.ini` → that path.

Launch command:

```bash
/home/haaken/Android/Sdk/emulator/emulator \
  -avd Navi_8c_4G_128G \
  -no-snapshot-load \
  -no-boot-anim \
  -gpu swiftshader_indirect
```

| Setting | Config / guest |
|---|---|
| CPU | `hw.cpu.ncore=8` in `config.ini`; guest **`nproc=6`** (emulator maximum: "Emulator does not support more than 6 cores") |
| RAM | `hw.ramSize=4096`; guest MemTotal about 3.8 GiB |
| Internal storage | `disk.dataPartition.size=128G`; guest `/data` about 126–128 GB |
| SD card | `sdcard.size=512G` (sparse FAT32, label `NAVISD`); guest `/storage/BF1B-9F0E` about 512 GB |

Cold `-wipe-data` needs about 157 GiB free on the AVD filesystem (emulator
checks 1.2 × 128G as if dense). With less free space, create a sparse
`userdata-qemu.img` (128G ext4) and a sparse `sdcard.img` (512G FAT32) first,
then launch without `-wipe-data`. `mksdcard 512G` writes a dense image and
must not be used on a drive with less than 512 GiB free.

Debug APK for this emulator: `./gradlew :app:assembleDebug -PnaviAbis=x86_64`
after `NAVI_ALLOW_DUMMY_RIG=1 ./scripts/build-android-native.sh` (stages
`libc++_shared.so` and allows Hamlib dummy model 1).

**Results, fixture-fetch checklist, Espa→Dombås switch logs (Run A / Run B),
CSV path/format, and importer coverage** live in
[`cat-test.md`](cat-test.md). Do not duplicate full tables here.

Test cases:

- Full auto-tune sequence for a known site (e.g. LA5TRR) → verify all values.
- CTCSS inheritance from network default.
- PTT interlock: set `T 1` on the dummy, confirm Navi refuses to program.
- Network follow: simulated GPS track across several LA5MR sites; check that
  switches happen at the right points and hysteresis prevents flapping.
- Error paths: rigctld not running, rigctld killed mid-sequence, out-of-range
  values. The dummy accepts almost everything, so rejection handling must be
  tested this way.
- Gating parser: feed saved `dump_caps` outputs (Stable, Beta, missing lines)
  and check the result.

Scenario pass/fail detail, JVM bridge notes, and corridor expected-switch
timelines: [`cat-test.md`](cat-test.md).

### Emulator vs real device

| Layer | What it proves |
|---|---|
| JVM/Robolectric bridge unit tests | Fake USB/BT sockets through loopback bridge (reconnect, partial writes, disconnect) |
| Emulator instrumentation | Real `libhamlib.so` + CATS-plugin in wasmtime; remote `rigctld` via `10.0.2.2:4532`; USB/BT via injected boundaries (SPP data path to a real radio is **not** reproducible on emulator) |
| Real device (manual) | USB OTG + Bluetooth SPP with a physical radio; confirm read-back for every field after checking Hamlib backend status for that model. Also: copy OpenRepeater KML into `Android/data/no.navi.app/files/repeater-data` over MTP ([`repeater-data.md`](repeater-data.md)), press Update, and check the import report. Select a network, drive without a route, and confirm VFO A follows that network. |

### Fixture sources

See [`testdata/cat/SOURCES.md`](../testdata/cat/SOURCES.md) and
[`scripts/fetch-cat-fixtures.sh`](../scripts/fetch-cat-fixtures.sh).
Server-file / pack checks and importer automation results:
[`cat-test.md`](cat-test.md#fixture--database-fetch-checklist).

Hamlib dummy (`rigctld -m 1`) is CI gating only — not product route evidence
(see cat-test.md [Out of scope](cat-test.md#out-of-scope)).

Plugin logic lives only under `plugins/CATS-plugin/`. Host radio safety is in `navi-cat`.

---

## Future: rentable ham radio shacks (not implemented)

Reference OSM way: <https://www.openstreetmap.org/way/395284738>.

Fetch current tags for that way when documenting; search taginfo for
rentable/guest amateur radio station tag combinations and usage counts.
Possible Navi surfaces (doc only): map layer/POI, search, “near route” on long
trips; fields such as operator, website, booking, bands/equipment if tagged.
Other data sources beyond OSM may exist — list when researching. **No code**
for this on the `CAT` branch.

---

## Licence note

**You may listen, but do not transmit without an amateur radio licence.**

That sentence is the CAT enable-toggle description (string resource
`cat_licence_listen_only`) and must stay visible whenever the toggle is shown.
Navi never keys PTT and never opens the Benshi audio RFCOMM link.

## What is tested

Honest split — simulator results are never described as hardware results.
Evidence log: [`CAT-test-report.md`](CAT-test-report.md).

### Hamlib backend

Automated tests with the **Hamlib dummy rig (model 1)** on desktop and the
Android emulator (`Navi_8c_4G_128G`, guest **6 cores** — emulator maximum;
`hw.cpu.ncore=8` kept in config).

| Build | Hamlib version |
|---|---|
| Desktop (host `rigctl` / `navi-cat` dummy_rigctld tests) | **4.7.0** |
| Android emulator APK (`libhamlib.so`, FFI connect model 1) | **4.7.2** (stable release the Android build tracks) |

Verified with the dummy:

- Switch order along Espa→Dombås (E6) and Espa→Litjfossen (Rv 3) GPS corridors
  for **LA5MR / Standalone / Nearest-network (auto)**, both **unplanned** and
  **with a real in-app planned route** (packs + place index ready; CAT sheet
  closed during GPS replay so Standalone does not flip to LA5MR)
- Hamlib model FilterChips use curated **names** (not bare model numbers); the
  successfully **connected** model pill turns **green** (selection alone stays
  the normal selected style; green clears on Disconnect)
- Read-back after program: dummy supports `get_freq`, mode, repeater shift /
  offset, CTCSS tone, and DCS code via Hamlib FFI (`read_vfo_state`)
- Hysteresis: minimum **60 s** between switches (no flapping)
- VFO 2 left untouched (plugin programs VFO 1 / VFOA only; sheet copy:
  "Plugin controls VFO 1 only; VFO 2 is left to the user.")
- 1750 Hz burst repeaters: tuned with CTCSS/DCS off; **no** tone-burst /
  PTT function is called (operator sends the burst on the radio)
- Failed read-back / disconnect mid-replay: Disconnect leaves the app running;
  UI shows `OK: disconnected`; no crash
- Local repeater drop-folder cleanup: fixtures removed, Update reports
  `imported: 0` / empty `local_files.files`, Dummy disconnected

### Real Hamlib radios

**Not tested.**

### VGC VR-N76 and similar Benshi-protocol radios (Bluetooth backend)

- There is **no** automated test (and no fake/simulated VR-N76/Benshi radio
  for CI).
- The **VR-N76** has been tested manually over Bluetooth by the maintainer:
  the 5 s VFO A repeater-stepping test on Espa→Dombås (E6) and
  Espa→Litjfossen (Rv 3). Details: [`CAT-test-report.md`](CAT-test-report.md).
- Other Benshi-protocol radios have **not** been tested.

### 1750 Hz burst repeaters

The app tunes them but **never** sends the burst; the user does that manually.

### Consensus relocation

The published OSM bundle has no structure tags (`man_made`, `tower:type`,
`ele`, `height`), so in production consensus relocation moves to the highest
DEM point only.

### Licence

You may listen, but do not transmit without an amateur radio licence.

## Status

| Piece | Status |
|---|---|
| Architecture decisions (`RigBackend`, latest Hamlib, rejected crates) | Locked in this doc |
| Plugin path `plugins/CATS-plugin/` + wasmtime sandbox | Implemented on `CAT` |
| Read-back verification (app-side) | Implemented in `navi-cat` |
| `navi-cat` + TCP/FFI backends | Implemented on `CAT` |
| Backend gating (`dump_caps`) | Implemented on `CAT` |
| Onboard repeater DB / OSM / CSV / OpenRepeater / RadioID | Implemented on `CAT` (RadioID/repeatermap: policy only) |
| navi-server repeater mirror (Update button) | Implemented on `CAT` (checksums, atomic swap, no client keys) |
| Host Update-path corridor harness (`repeater_corridor_check`) | `cargo run -p navi-cat --features diag-bins --bin repeater_corridor_check` (see [`regression-gate.md`](regression-gate.md)) |
| Cross-source merge / conflict UI | Conflict flags in DB/query; UI polish deferred |
| RepeaterBook sync | Via navi-server only when published; direct client sync disabled |
| Auto-tune → VFO 1 / network follow | Implemented (guest + host) |
| Hamlib Android build script + lock | Implemented (`scripts/build-hamlib-android.sh`, tag 4.7.2) |
| Android USB/BT/remote transports | Loopback bridge + remote endpoint; JVM tests green |
| Host BlueZ RFCOMM (`benshi-hw-probe` / `benshi-hw-demo`) | Implemented; VR-N76 Steps 5–6 PASS 2026-10-12 |
| Scenario + importer fixture suite | Scenarios 1–12 + `import_fixtures`; results in [`cat-test.md`](cat-test.md) |
| HostApi `cat_*` / `repeater_query` | Implemented (caps + host handlers; defaults fail closed) |
| Product CAT UI | Tools/Map toggle + licence text + `CatStatusSheet` (Update / connect / follow / nearby); UniFFI `cat_plugin_*` |
| Future ham-shacks | Doc only; not implemented |
