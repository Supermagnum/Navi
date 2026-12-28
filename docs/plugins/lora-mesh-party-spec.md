# LoRa mesh party plugin (Meshtastic)

**Status:** planned — not implemented.
**Path:** `docs/plugins/lora-mesh-party-spec.md`
**Former filename:** `docs/plugins/lora-convoy-spec.md` (same planned plugin;
this is the only spec).
**Architecture:** planned WASM guest via `plugin-host` / `plugin-sdk` and
capability-gated `HostApi` ([`plugins.md`](../plugins.md)). The Meshtastic
device API, the BLE or USB link to the Navi node, and protobuf decode live in
the **trusted native host** (same split as CAT serial adapters and ECU
Bluetooth). Until the
[wasmtime upgrade gate](../plugins.md#gate-upgrade-wasmtime-before-shipping-any-product-plugin)
lands, a host-native service may push snapshots into core without a WASM
guest.
**System requirements** (all plugins): user **enable/disable** toggle; any
device link uses host-mediated **USB** / **Bluetooth**
([`plugins.md` — enable/disable](../plugins.md#enable--disable-required),
[USB/Bluetooth](../plugins.md#external-device-io--usb-and-bluetooth-required)).

Working title / id suggestion: `mesh_party` / `party`.

This plugin works together with the Navi app and the **regular Meshtastic
app** on an Android phone. It does **not** use a custom Android companion
app.

Navi connects to a Meshtastic node and shows the other members on the map:
**name**, **position**, and **last heard**.

The passenger's phone runs the Meshtastic app with **its own node** on the
same channel. A Meshtastic node accepts **only one Bluetooth connection at a
time**, so Navi and the phone do **not** share a node over Bluetooth.

The driver never types or interacts with the plugin. All setup, pairing,
channel settings, and messages are the passenger's task, done on the phone
or before driving. While driving, Navi only displays information and needs
no confirmation from the driver.

Share a live roster — who is on the mesh, what to call them, and where they
are — between members of a group over Meshtastic, so anyone in range knows
who else is present without requiring direct radio line-of-sight. Optional
convoy telemetry (speed, fuel, vehicle battery) may be added later from
onboard sources only; it must not require driver input.

---

## Disclaimer (must appear in the plugin UI)

Party status is **informational**. Mesh delivery is best-effort: packets can
be delayed, duplicated, dropped, or arrive out of order. This plugin is
**not** a collision-avoidance system, **not** a substitute for voice /
visual contact, and **not** a guarantee that another member is where the
last packet said they were. Each person/vehicle remains responsible for
themself. While driving, the overlay is display-only; nobody is asked to
confirm a roster change on the Navi screen.

---

## Product rules

1. The plugin is **planned, not implemented**.
2. It works with the Navi app and the **regular Meshtastic app** on an
   Android phone. There is no Navi-specific Android companion app.
3. Navi connects to **its** Meshtastic node and draws other members on the
   map with name, position, and last heard.
4. The passenger phone runs the Meshtastic app against a **separate** node
   on the **same channel**. One Bluetooth connection per node; Navi and the
   phone do not share a node.
5. The driver never types or otherwise interacts with the plugin. Setup,
   pairing, channel settings, and messages belong to the passenger, on the
   phone or before driving.
6. While driving, Navi only displays information. No confirmation prompt is
   shown to the driver.

---

## Goals

1. Show other party members on the Navi map: name (from Meshtastic
   `NodeInfo`), position (from Meshtastic `Position`), and last heard.
2. Keep Navi as a client / display layer. Meshtastic firmware is the radio
   and mesh layer — the same relationship Navi already has with the CAT
   plugin ([`CAT.md`](../CAT.md)).
3. Use one host-mediated link from Navi to **Navi's own** Meshtastic node
   (BLE by default; USB serial on hosts that expose it). Never share that
   node with the passenger phone over Bluetooth.
4. Leave pairing, channel settings, node names, and text messages to the
   passenger on the regular Meshtastic app (or setup before driving).
5. Keep the overlay useful without driver interaction while the vehicle is
   moving.

## Non-goals

- Implementing the plugin in this documentation pass.
- Writing flood routing, deduplication, hop-limiting, or rebroadcast-collision
  handling. Meshtastic firmware already does that.
- Talking to raw LoRa modules (SX127x / SX126x SPI, etc.). This plugin talks
  only to a Meshtastic node's device API.
- A custom Android companion app, a Navi GATT service on the phone, or any
  second BLE session from Navi to the passenger phone.
- Sharing one Meshtastic node between Navi and the Meshtastic app over
  Bluetooth.
- Driver-facing pairing, PIN entry, channel admin, identity-claim rituals,
  fuel entry, or message compose on the Navi device.
- Any confirmation, dismiss, or "new member — confirm?" step on Navi while
  driving.
- Duplicating GNSS position in custom payloads when the node already
  publishes Meshtastic `Position`.
- Duplicating member names in custom payloads. Names ride on Meshtastic's
  existing `NodeInfo` (`long_name` / `short_name`); the roster reads them
  from the node-id-keyed `NodeInfo` cache.
- Text messaging compose/display in Navi. Messages stay in the Meshtastic
  app on the passenger phone.
- Linking `plugin-host` into a shipped binary before the wasmtime gate.

---

## Why Meshtastic, not raw LoRa

LoRa's chirp-spread-spectrum modulation gives range but not mesh behaviour —
that has to be built separately. Rather than writing flood routing,
deduplication, hop-limiting, and rebroadcast-collision handling from scratch,
this plugin reuses Meshtastic firmware and hardware for the LoRa radio and
mesh layer. Navi never touches raw radio packets.

This is the same client/display split as CAT: the transceiver (or here, the
Meshtastic node) owns RF; Navi owns the host link to its node and the map
display. Channel and pairing work stay in the regular Meshtastic app.

---

## Phone, Navi, and the one-Bluetooth-connection rule

A typical vehicle setup uses **two** Meshtastic nodes on the **same
channel**:

```text
[Navi app] -- BLE or USB --> [Navi's Meshtastic node] -- LoRa --> mesh
[Passenger phone: regular Meshtastic app] -- BLE --> [passenger's own node] -- LoRa --> same channel
```

- Navi's node is the one Navi connects to. That node may be a BLE board or a
  USB stick such as Meshstick.
- The passenger's phone runs the **regular Meshtastic app** and pairs to
  **its own** node. That phone node is how the passenger sets the channel,
  node names, and messages.
- Meshtastic Bluetooth accepts **one connection at a time**. Navi must not
  take over the phone's node, and the phone must not share Navi's node over
  Bluetooth. The two apps meet on the mesh, not on a shared GATT session.

If Navi uses USB serial to a stick such as Meshstick, the passenger phone
still uses a separate node. USB does not make the phone's Bluetooth node
available to Navi, and it does not replace the one-connection Bluetooth
rule on BLE nodes.

---

## Relationship to existing Navi surfaces

| Surface | Role today | This plugin |
|---|---|---|
| CAT ([`CAT.md`](../CAT.md), `cat` in [`plugins.md`](../plugins.md)) | Host-mediated serial/USB to a mobile transceiver; Navi does not implement the radio | **Same shape.** Host-mediated BLE or USB to **Navi's** Meshtastic node; Navi does not implement LoRa or mesh routing. |
| ECU ([`ECU.md`](../ECU.md)) | Future `LiveEnergySnapshot` (fuel rate / SoC) from OBD/J1939 | Optional onboard source for later convoy telemetry. Never a driver data-entry path. |
| DIY e-bike telemetry ([`ebike-telemetry-diy.md`](../ebike-telemetry-diy.md)) | Wired `$NAVIPWR` SoC | Optional onboard source for later convoy `battery_pct` on Electric Cycle. |
| APRS `TrackStore` ([`APRS.md`](../APRS.md), `core/src/tracks/`) | Station overlay, 50–150 km display clamp, timeout | **Reuse the overlay pattern** (upsert by id, last-heard, range clamp). Do **not** overload APRS symbol keys. Roster rows live in a dedicated store. |
| Safety / resupply ([`safety-resupply.md`](safety-resupply.md)) | Pre-departure fuel-gap lookahead on the planned corridor | Unrelated. Party status is live peer position, not POI gap analysis. |
| Plugin enable/disable | Required for every plugin | Disabled = no node session, no mesh use, no overlay. Enable/disable is a before-driving task. |

Display range follows the same ~150 km class of filters as tracks and CAT
repeater search ([`plugins.md` design rule 8](../plugins.md#design-rules-for-all-plugins))
unless the user raises a documented clamp. A typical party is much smaller;
the clamp is an upper bound, not a promise of mesh diameter. Changing the
clamp is a setup task, not a while-driving task.

---

## Dependencies

| Piece | Role |
|---|---|
| Rust crate [`meshtastic`](https://crates.io/crates/meshtastic) (`meshtastic/rust`) | Device API client. Enable **`bluetooth-le`** and **`tokio`**. Default deployment: BLE to **Navi's** Meshtastic node (tablets/phones). **USB serial** (e.g. Meshstick on a USB-host head unit) uses the same crate path; TCP remains for bench only. |
| Meshtastic firmware | Flashed on the LoRa radio (any currently supported Meshtastic board). Navi talks to **Navi's** node device API. Channel, region, and names are set with the regular Meshtastic app before driving. |
| Regular Meshtastic Android app | Passenger tool for pairing the passenger phone to **its** node, channel settings, names, and messages. Not a Navi companion, and not a Bluetooth client of Navi's node. |
| Host link | Opens **one** session to Navi's node (BLE or USB). WASM never opens BLE or USB. Navi does not open a session to the passenger phone. |

The `meshtastic` crate is **not** in the workspace today. When implementation
starts, add it as an unaltered crates.io dependency (host-native service, not
inside WASM) and list it under Planned in [`crates.md`](../crates.md).

---

## Recommended radio hardware

The Navi path is a **Meshtastic-flashed node** connected to Navi over the
device API. BLE is the default deployment on tablets and phones; **USB serial**
is the natural fit on Android head units that expose a USB host port (OTG).
The passenger phone needs a **second** Meshtastic node on the same channel,
paired to the regular Meshtastic app.

### Meshstick (USB, recommended for Navi on head units)

**[Meshstick USB-To-SPI SX1262 TCXO LoRa USB Stick](https://www.elecrow.com/meshstick-usb-to-spi-sx1262-tcxo-lora-usb-stick-usb-plug-and-play-meshtastic-lora-mesh-node.html)**
(Elecrow) — USB plug-and-play Meshtastic / LoRa mesh node (SX1262 + TCXO).

| Property | Why it matters |
|---|---|
| USB plug-and-play | Suits car head units and other Android hosts with USB host; Navi's radio link can be wired. The passenger phone still uses its own node. |
| SX1262 + TCXO | Current-generation LoRa modem with stable frequency reference for mesh timing. |
| Unique device identity | Each stick has a distinct identity suitable for Meshtastic node id / roster keys. |
| Secure traceability | Factory or supply-chain traceability supports fleet inventory and accountability (which physical node belongs to which member). |
| Flat mounting face | One flat side is well suited to a windscreen or other flat surface with a sticky pad — practical in-cab placement without a bulky bracket. |

Confirm Meshtastic firmware support and the exact USB serial device path on
the target head unit at implementation time. Bench/debug may use the same
stick on a desktop host via USB serial (`meshtastic` crate). Channel setup
on the stick is still done with the Meshtastic app (or other ordinary
Meshtastic tooling) **before driving**, not by the driver in Navi.

### BLE Meshtastic boards (tablets / phones / handheld)

Any Meshtastic-supported board with a working **BLE device API** remains
valid (e.g. common ESP32-based nodes). Prefer boards with stable GATT MTU
and documented Meshtastic BLE behaviour. Mounting is board-specific; the
Meshstick's flat face is called out above as a deliberate vehicle-mounting
advantage. The passenger phone board is a separate BLE node: that board
accepts the phone's Meshtastic connection only, not Navi's.

---

## Architecture

```text
[Before driving — passenger]
  Pair passenger phone to passenger's node in the regular Meshtastic app
  Set the shared channel (and LoRa region / modem preset) in the Meshtastic app
  Set node names in the Meshtastic app
  Pair or attach Navi to Navi's own node (BLE or USB), before driving

[While driving — display only]
[Navi's Meshtastic node] -- BLE or USB --> [Navi host: decode NodeInfo + Position]
        |
        v
[Map overlay: other members — name, position, last heard]

[Passenger phone: Meshtastic app] -- BLE --> [passenger's own node]
        |
        v
[Same channel / LoRa mesh — messages and channel work stay on the phone]

[Other members' Meshtastic nodes] -- LoRa --> [Navi's node] --> [Navi display]
```

Navi's job while the plugin is enabled:

1. Keep the host link to **Navi's** node (opened as part of setup before
   driving).
2. Listen for other members' `NodeInfo` and `Position` arriving via the
   mesh.
3. Maintain a roster / last-heard table keyed by Meshtastic node id.
4. Draw other members on the map with name, position, and last heard.
5. Update the overlay as packets arrive. Do not ask the driver to confirm
   anything.

Everything below that — LoRa modulation, flood routing, duplicate suppression,
hop-count limits, SNR-based rebroadcast delay — is Meshtastic firmware.
Channel configuration is ordinary Meshtastic app work on the passenger
phone, not a Navi admin flow.

```text
Host process (trusted)
  party_mesh_session  -- BLE or USB --> Navi's Meshtastic node only
  party_dispatch      -- PortNum switch: NodeInfo | Position | (ignore Text for Navi UI)
  party_roster        -- keyed by node_id: name (from NodeInfo), position, last_heard
  overlay / HUD       -- map marker and last-heard label per other member; display only

WASM guest (after wasmtime gate)
  tick: read roster snapshot, decide marker/label layout
  must not open BLE, USB, raw sockets, or send Meshtastic admin messages
```

---

## Channel and pairing (passenger, before driving)

The passenger puts every participating node on the **same** Meshtastic
channel using the regular Meshtastic app (QR share, channel URL, or other
ordinary Meshtastic tooling). LoRa region and modem preset must already
match or the nodes cannot hear each other.

- Navi does **not** present a party PIN, admin `SetChannel` screen, or
  channel wizard.
- Navi does **not** pair to the passenger phone's node.
- Pairing Navi to Navi's node, and pairing the phone to the phone's node,
  happens on the phone or before driving. The driver does not do this while
  driving.

Changing channel config on a Meshtastic node typically restarts the radio.
That is expected Meshtastic behaviour and belongs in the before-driving
setup, not in a driving prompt.

---

## Names, position, and last heard

### Names (do not duplicate)

Do **not** carry a Navi-specific name payload. Names come from Meshtastic
`NodeInfo` (`long_name` / `short_name`, `PortNum::NodeinfoApp`).

- The passenger sets each node's long name (e.g. "John motorcycle", "Sara
  truck", "Claus car") in the regular Meshtastic app before driving.
- Navi caches `NodeInfo` per node id and reads the display name from that
  cache: `node_id -> NodeInfo.long_name -> "John motorcycle"`.

### Position (do not duplicate)

Use Meshtastic's built-in `Position` (`PortNum::PositionApp = 3`) when the
node has GNSS. Latitude / longitude in that message are i32 at 1e-7 degrees
(Meshtastic convention). Prefer **Meshtastic Position** for *other* members
(that is what travelled over LoRa). For *this* member's outgoing Position,
let Navi's node send its own Position as configured in firmware. Navi should
not emit a second Position payload unless the node has no GNSS and a host
fix was opted-in for mesh TX **before driving**.

### Last heard

Each roster row stores `last_heard` (host monotonic and/or Unix time of the
latest packet from that node id). The map and list show that age. A missing
update marks the row stale; it does not ask the driver to acknowledge it.

### Roster (core store)

Keyed by Meshtastic **node id**:

```text
RosterEntry {
    node_id: u32,          // wire identity / store key
    name: &str,            // from cached NodeInfo.long_name; not stored in any Navi packet
    position: Position?,   // most recent Meshtastic Position
    last_heard: Time,
}
```

Node id is stable hardware identity. The roster repopulates as each node
reappears on the mesh. No claim ritual and no driver confirmation are part
of this store.

---

## Optional convoy telemetry (later, display only)

Fuel percentage and **vehicle** battery-charge percentage have no Meshtastic
equivalent (`DeviceMetrics.battery_level` is the radio's battery). If a
later convoy extension shares speed / fuel / charge, it may use a **private
portnum** in the 256–511 range and **onboard** sources only (ECU, e-bike
`$NAVIPWR`, host GNSS speed). It must not add a companion app, a driver
entry screen, or a while-driving confirmation.

Until that extension exists, the shipped map behaviour is name, position,
and last heard.

---

## Transmit path

1. Plugin enabled and Navi's Meshtastic session up; otherwise no TX.
2. Position TX, if any, is the node's own firmware Position unless a
   before-driving opt-in says otherwise.
3. Hop limit is the node's/channel default. Do not hard-code a hop count
   that fights firmware.
4. Honour plugin disable: close Navi's node session and stop any plugin TX.
5. Navi does not send channel-admin messages. The passenger configures the
   channel in the Meshtastic app.

Privacy ([`plugins.md` rule 7](../plugins.md#design-rules-for-all-plugins)):
location on the mesh is opted-in by enabling this plugin before driving.
There is no phone-home of identity, callsign, or location to the internet.
Channel PSK is Meshtastic's; Navi does not invent a second crypto layer.

### Airtime budget

LoRa airtime on typical Meshtastic "LongFast" settings is on the order of
one second per small packet, multiplied by hops. Defaults must stay
conservative. This plugin should not add chatty extra packets on top of
ordinary Meshtastic `Position` / `NodeInfo` unless a later convoy extension
is explicitly enabled, and even then interval plus a floor must stay
conservative.

---

## Receiving side logic

Roster keyed by Meshtastic **node id**, storing the most recent `Position`,
the cached name, and `last_heard`.

- **NodeInfo:** upsert name for that node id.
- **Position:** replace independently (Meshtastic Position has its own time
  fields). A later `NodeInfo` with no new Position keeps the last Position.
- Mark an entry **stale** in the UI if no update arrives within a
  documented timeout. Keep the row; do not delete immediately. Drop from
  the overlay after a longer expiry (align with `TrackStore` timeout,
  clamped to `STATION_TIMEOUT_MAX_S`). Stale chrome is display-only.
- Range: same 50–150 km clamp class as `TrackStore` unless a documented
  clamp was raised before driving.
- Inbound text (`PortNum::TextMessageApp`) is not a Navi driving UI.
  Messages are handled in the Meshtastic app on the passenger phone.

A new member appearing on the mesh is added to the overlay automatically.
Navi does not show "new — confirm?" and does not wait for the driver.

---

## UI (Navi)

While driving, Navi **only displays**:

- Map overlay: one marker per non-expired other member, with **name**,
  **position**, and **last heard**. Distinct from APRS icons.
- Optional list / HUD chip with the same fields and a stale flag. Opening
  or dismissing chrome must not be required to see the map.

Setup that is allowed **before driving** (passenger task, not a driving
task): enable the plugin, attach Navi to Navi's node, and leave channel /
names / messages to the Meshtastic app on the phone.

Not on the driving UI:

- Pairing pickers that the driver must complete
- Channel or PIN entry
- Identity claim / confirm
- Message compose or reply
- Fuel or battery typing
- Any dialog that asks the driver to confirm a roster change

Debug files: `Documents/debug/lora-party/`
([`plugins.md` debug files](../plugins.md#debug-files-usbmtp)).

---

## Messages

Meshtastic already has `PortNum::TextMessageApp = 1`. The passenger sends
and reads messages in the **regular Meshtastic app** on the phone, using
the phone's own node. Navi does not compose, reply, or require the driver
to open a message. While driving, Navi's plugin surface stays the map
roster.

Inbound host decode still switches on `PortNum` **before** touching any
specific payload, so a later extension cannot be mixed into Position or
NodeInfo handling:

```text
match portnum {
    NodeinfoApp     -> party_roster.upsert_name(...)
    PositionApp     -> party_roster.upsert_position(...)
    TextMessageApp  -> ignore for Navi driving UI (phone Meshtastic app owns messages)
    other           -> ignore
}
```

---

## Host vs guest

| Duty | Owner |
|---|---|
| BLE or USB open/close to **Navi's** node, Meshtastic `StreamApi`, protobuf on the wire | Host |
| Decode `NodeInfo` and `Position`; `party_roster`; last-heard / stale / range | Host (so WASM timeout cannot drop packets) |
| Overlay / list chrome (name, position, last heard) | Host UI; guest may format labels after wasmtime gate |
| Enable/disable and attaching Navi's node | Host UI, **before driving**, passenger task |
| Pairing the passenger phone, channel settings, names, messages | Regular Meshtastic app on the passenger phone |
| Admin channel writes | Not this plugin |

Proposed capabilities (not in ABI yet):

| Capability | Purpose |
|---|---|
| `accessory_*` | One session to Navi's Meshtastic node (BLE or USB) |
| `party_roster_read` | Snapshot of the roster for the guest |
| `plugin_kv` | Enable state and display-range clamp set before driving |
| `position_read` | This member's fix only if a before-driving opt-in uses host GNSS for TX |
| `log` | Host log; durable files under `Documents/debug/lora-party/` |

Any mesh TX is **host-gated** (plugin enabled). This is intentional TX of
node telemetry/position, not CAT PTT; still no TX when disabled.

---

## Safety and RF

- Display-only while driving. The driver does not type or interact with
  the plugin.
- No automatic text from Navi, no remote control of other members' units.
- Do not key an amateur voice transmitter (CAT remains separate).
- Meshtastic legal/ISM band and duty-cycle limits are the operator's
  responsibility.
- Confirm the actual board at implementation time — BLE pairing and MTU vary
  slightly by Meshtastic-supported hardware.
- Navi and the passenger phone each keep their own node. Do not attempt to
  share one node's Bluetooth link between the two apps.
- Informational overlay only; last-heard age is part of the display so a
  stale position is visible without a confirmation step.

---

## Implementation checklist (future)

1. Host-native Meshtastic session to **Navi's** node (`bluetooth-le` +
   `tokio`, or USB serial); honour enable/disable (close on off).
2. `NodeInfo` cache for display names; join by node id.
3. Decode Meshtastic `Position`; upsert roster by node id; store last heard.
4. Stale timeout and range clamp; display-only overlay.
5. Map overlay: name, position, last heard for other members. No driving
   confirmation UI.
6. Document the two-node vehicle setup: Navi's node for Navi; passenger
   phone node for the regular Meshtastic app; same channel; one Bluetooth
   connection per node.
7. Ignore text on the Navi driving UI; messages stay on the passenger phone.
8. USB-visible debug under `Documents/debug/lora-party/`.
9. After wasmtime gate: optional WASM guest for marker/label formatting
   only.

---

## Open questions / decisions needed before implementation

1. BLE vs USB session wiring and MTU on the actual Navi node at
   implementation time (Meshstick USB for head units; BLE boards for
   tablets). The passenger phone still needs its own node either way.
2. Whether outgoing Position is always Navi's node GNSS or may use the host
   GNSS when that node has no GPS module. Any such choice is a
   before-driving setting, never a driving prompt.
3. Stale timeout and overlay expiry defaults for a roster that is fed by
   ordinary Meshtastic Position / NodeInfo rather than a Navi private
   interval.
4. Icon treatment for other members, kept distinct from APRS symbols.
5. Whether a later convoy extension (onboard speed / fuel / charge only)
   is in the first implementation or a follow-up. It must stay display-only
   while driving and must not restore a custom companion app.
