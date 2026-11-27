# DisasterNet — Complete Connection & Facilities Guidebook

> **Safety & Scope Notice**  
> DisasterNet is an offline-first emergency communication prototype designed for preparedness drills, community coordination, and outage scenarios. It is **not** a certified emergency service and does **not** replace `112`/`911`, official emergency broadcasts, rescue dispatch, or satellite messaging. Delivery always depends on nearby participating phones, battery power, and Bluetooth/Wi-Fi radio conditions.

---

## Table of Contents

1. [What DisasterNet Does](#1-what-disasternet-does)
2. [Requirements & Installation](#2-requirements--installation)
3. [First-Time Setup & Permissions](#3-first-time-setup--permissions)
4. [How to Connect Two Phones Offline (Direct P2P)](#4-how-to-connect-two-phones-offline-direct-p2p)
5. [How to Connect Three or More Phones (Multi-Hop Relay A → B → C)](#5-how-to-connect-three-or-more-phones-multi-hop-relay-a--b--c)
6. [Understanding Honest Delivery Statuses](#6-understanding-honest-delivery-statuses)
7. [Complete Guide to All Facilities (Features)](#7-complete-guide-to-all-facilities-features)
   - [7.1 Home Dashboard](#71-home-dashboard)
   - [7.2 Offline Messaging (Private E2EE & Public Mesh Channel)](#72-offline-messaging-private-e2ee--public-mesh-channel)
   - [7.3 Nearby Devices, Pairing & QR Identity Verification](#73-nearby-devices-pairing--qr-identity-verification)
   - [7.4 SOS Broadcast, Cancellation & Survivor Finder](#74-sos-broadcast-cancellation--survivor-finder)
   - [7.5 Private "I AM SAFE" Check-In](#75-private-i-am-safe-check-in)
   - [7.6 Emergency Resource Board](#76-emergency-resource-board)
   - [7.7 Emergency Map & Offline Map Packs](#77-emergency-map--offline-map-packs)
   - [7.8 Mesh Network Graph & Lab Measurement Metrics](#78-mesh-network-graph--lab-measurement-metrics)
   - [7.9 High-Contrast Emergency Mode & Accessibility](#79-high-contrast-emergency-mode--accessibility)
   - [7.10 Multilingual Support (English, Bengali, Hindi)](#710-multilingual-support-english-bengali-hindi)
   - [7.11 Battery-Aware Foreground Relaying](#711-battery-aware-foreground-relaying)
   - [7.12 Security, Privacy & Data Deletion Controls](#712-security-privacy--data-deletion-controls)
   - [7.13 Optional Internet Gateway Sync](#713-optional-internet-gateway-sync)
8. [Troubleshooting & Field Tips](#8-troubleshooting--field-tips)
9. [Pre-Outage Preparedness Checklist](#9-pre-outage-preparedness-checklist)

---

## 1. What DisasterNet Does

When cellular towers and internet routers fail during floods, cyclones, earthquakes, or power outages, DisasterNet lets Android phones form a local **store-and-forward peer-to-peer mesh** using **Bluetooth and Wi-Fi Direct** (via Google Nearby Connections `P2P_CLUSTER`).

```mermaid
flowchart LR
    A["Phone A (Sender)"] <-->|"Nearby Bluetooth/Wi-Fi"| B["Phone B (Consenting Relay)"]
    B <-->|"Encrypted Ciphertext Hop"| C["Phone C (Recipient)"]
    B <-->|"Local Cluster Link"| D["Phone D (Peer)"]
```

- **No Internet or SIM required**: Core chat, SOS, check-ins, resource reports, storage, and relaying work with Airplane Mode + Bluetooth & Wi-Fi radios enabled.
- **Delay-tolerant (Store-and-Forward)**: If Phone C is out of range, Phone B durably saves the packet in SQLite (Room) and forwards it whenever B later encounters C — even after B disconnects or restarts.
- **Private by Design**: Private 1-to-1 chats and `"I AM SAFE"` check-ins are end-to-end encrypted (**Tink HPKE X25519 + AES-256-GCM**) and signed (**Ed25519**). Relay phones verify signatures to prevent spam/tampering without being able to read private messages.

---

## 2. Requirements & Installation

### Device Requirements
- **Android 8.0 (API 26) or newer**
- **Google Play Services** installed (required for Nearby Connections)
- **Bluetooth and Wi-Fi hardware** enabled (no Wi-Fi router or internet connection needed)
- At least **2 physical phones** for direct chat testing, or **3 physical phones** to test multi-hop relaying (`A → B → C`)

### Option A — Install the Built Debug APK via USB (`adb`)
1. Enable **Developer Options** and **USB Debugging** on each Android phone.
2. Connect the phone over USB and install the APK built in this workspace:
   ```bash
   ~/Android/Sdk/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

### Option B — Build & Install from Source
```bash
export JAVA_HOME=/opt/android-studio/jbr
export ANDROID_HOME=~/Android/Sdk
./gradlew assembleDebug
~/Android/Sdk/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Option C — Transfer APK Offline
Copy `app/build/outputs/apk/debug/app-debug.apk` to the phone (USB / SD card / local share) and install it after allowing installation from that source in Android Settings.

---

## 3. First-Time Setup & Permissions

On first launch, DisasterNet automatically generates a persistent **Ed25519 signing key** and **X25519 HPKE encryption key**, encrypted at rest using **Android Keystore** (`android-keystore://disasternet_master_key_v1`).

### Step 1: Set Your Device Alias
1. Open **Settings** from the Home screen.
2. Under **Device Display Alias**, enter a clear, recognizable name (for example: `Abhirup-PhoneA`, `Volunteer-Gate2`, or `Mom-Pixel`).
3. Tap **Save Alias**.

### Step 2: Grant Radio Permissions (Privacy-Respecting)
1. Open **Nearby devices**.
2. Tap **Grant Radio Permissions**.
3. Approve the OS permission prompts:
   - **Android 13+ (API 33+)**: Nearby Bluetooth (`BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`, `BLUETOOTH_ADVERTISE`), `NEARBY_WIFI_DEVICES`, and `POST_NOTIFICATIONS` (for the visible relay notification). *Note: Android 13+ does **not** require Location permission for Nearby discovery because `neverForLocation` is declared.*
   - **Android 12 (API 31–32)**: Bluetooth permissions + Fine Location (required by Android 12 for Wi-Fi peer discovery).
   - **Android 8–11 (API 26–30)**: Location permission (required by legacy Android for BLE/Wi-Fi discovery).
4. **GPS Location permission is NOT forced upfront**: DisasterNet requests GNSS location only when you explicitly choose to attach coordinates to an SOS, Check-in, or Resource post.

### Step 3: Check Phone Radios
- Turn **Bluetooth ON** and **Wi-Fi ON** (you do **not** need to connect to any Wi-Fi access point).
- You may turn **Mobile Data OFF** (or enable Airplane Mode, then toggle Bluetooth + Wi-Fi back ON) to verify true offline operation.

---

## 4. How to Connect Two Phones Offline (Direct P2P)

Follow these steps to pair **Phone A** and **Phone B** with zero internet access:

```mermaid
sequenceDiagram
    participant A as Phone A
    participant B as Phone B
    A->>A: Enable Relay / Discovery
    B->>B: Enable Relay / Discovery
    B-->>A: Discovered in "Nearby devices"
    A->>B: Tap "Connect"
    Note over A,B: Both phones show 5-digit Nearby Pairing Code
    A->>B: Both users compare codes & tap "Codes Match — Accept"
    A<-->B: Signed Identity Handshake + Bounded Inventory Sync
    Note over A,B: Verify 12-char Short Code or QR face-to-face
```

1. **Start Discovery & Relay on BOTH phones**:
   - On the **Home** screen, toggle **Relay ON** (or go to **Nearby devices → Start Discovery & Relay**).
   - A persistent notification **DisasterNet Relay Active** appears in the status bar with a **Stop Relay** button.
2. **Wait for Discovery (typically 3–15 seconds)**:
   - On Phone A, open **Nearby devices**.
   - Phone B's alias appears under **Discovered Nearby Peers**.
3. **Request Connection (one side only)**:
   - On Phone A, tap **Connect** next to Phone B.
4. **Confirm Pairing Digits on BOTH phones**:
   - A **Confirm Peer Pairing** dialog pops up on **both** Phone A and Phone B displaying a **5-digit authentication code** (for example `48291`).
   - Compare the digits visually or verbally on both screens.
   - Tap **Codes Match — Accept** on **both** phones. *(DisasterNet never silently accepts unknown peers.)*
5. **Automatic Cryptographic Handshake**:
   - Immediately upon connection, both phones exchange signed persistent identities (`HANDSHAKE`) and recent message ID inventories (`INVENTORY`).
   - Phone B now appears under **Known & Connected Peers** on Phone A with status **Connected now** and badge **Unverified**.
6. **Verify Contact Identity (Recommended for Private Chat & Safe Check-In)**:
   - On Phone A, tap **Verify** on Phone B's card — you will see Phone B's **12-character short code** (e.g., `4F8A-91C2-E7B0`).
   - On Phone B, tap **Show Verification QR** — check that Phone B's `Code:` matches Phone A's screen.
   - Tap **Mark Contact Verified** on Phone A (and repeat on Phone B).
   - Optionally check the **Trusted Contact** box so this person receives your private **"I AM SAFE"** check-ins.
7. **Send Your First Offline Message**:
   - Tap **Chat** on Phone B's card (or open **Messages → Phone B**).
   - Type `"Hello offline"` and tap **Send**.
   - Watch the status chip progress: `Queued → Sending → Relayed → Delivered`.

---

## 5. How to Connect Three or More Phones (Multi-Hop Relay A → B → C)

Multi-hop relaying lets **Phone A** reach **Phone C** even when A and C are out of radio range of each other (or meet at different times), using **Phone B** as an intermediate carrier.

### Step 1: Pre-Verify Contacts (For Private E2EE Across Hops)
Because Phone A encrypts private messages directly to Phone C's **HPKE public key**, Phone A needs Phone C's public identity once beforehand:
- **Method 1 (Pair once before separating)**: Connect A and C directly earlier and mark each other **Verified**.
- **Method 2 (Offline URI / QR Exchange without connecting)**:
  1. On Phone C, open **Nearby devices → Show Verification QR**.
  2. Copy or share Phone C's `disasternet://peer/v1?...` URI.
  3. On Phone A, tap **Nearby devices → Import URI**, paste Phone C's URI, and tap **Confirm**. Phone C is immediately stored and cryptographically verified!

*(Note: Public broadcasts — **Public Mesh Channel**, **SOS**, and **Resource Board** — work multi-hop without any pre-verification between A and C.)*

### Step 2: Set Up the Relay Chain (`A — B — C`)
1. Ensure **Relay ON** is enabled on **Phone B** (and A and C).
2. Connect **Phone A ↔ Phone B** (keep C out of range or unconnected to A).
3. Connect **Phone B ↔ Phone C** (or keep C disconnected to test delayed store-and-forward!).
4. On Phone A, open **Messages → Phone C** and send a private encrypted message (or send an **SOS**).

### What Happens Under the Hood
- **If A–B–C are all connected live**:
  1. Phone A stores the message with `hopBudget = 5` (`Queued`), transmits to B with `hopsRemaining = 4` (`Sending`).
  2. Phone B verifies A's Ed25519 signature, durably saves the encrypted copy in Room (with `decryptedBody = null` — B cannot read it), and replies with a signed `CUSTODY_ACK` → Phone A updates to **Relayed**.
  3. Phone B forwards to Phone C with `hopsRemaining = 3`.
  4. Phone C verifies A's signature, decrypts the HPKE ciphertext, displays the message, and creates a signed end-to-end `ACK` addressed back to A.
  5. Phone B relays C's `ACK` back to Phone A → Phone A verifies C's signature and updates the message status to **Delivered**!
- **If Phone C is disconnected (Store-and-Forward / Delay-Tolerant)**:
  1. Phone B saves A's message durably and acknowledges custody (`Relayed` on A).
  2. Even if Phone B disconnects from A, loses radio, or restarts completely, the queued message survives in Room SQLite until its expiry time.
  3. Minutes or hours later, when Phone B walks near Phone C and connects, B automatically delivers the message to C!

### Loop & Flood Protection
- Every packet carries a unique UUID and a bounded hop budget (starts at `5`, hard cap `7`).
- Every node tracks `SeenMessage` deduplication tombstones in Room until expiry, so even in a triangle (`A — B — C — A`) each message is displayed **strictly once** and loops terminate automatically.
- Per-origin rate limits cap spam (`30 packets/min` general; `5 SOS / 10 min`).

---

## 6. Understanding Honest Delivery Statuses

DisasterNet never fakes delivery or rescue confirmation. Every message shows an **icon + text** status badge:

| Badge | Meaning |
| :--- | :--- |
| **Queued** | Saved locally on your phone; no other device has confirmed storage yet. |
| **Sending** | Active radio transmission attempt is in progress. |
| **Relayed** | At least one neighbor phone durably saved the packet and returned a signed custody receipt (`CUSTODY_ACK`). Final delivery to the recipient is **not** confirmed yet. |
| **Delivered** | The intended 1-to-1 recipient decrypted/received the message and returned a cryptographically verified end-to-end `ACK`. *(Public SOS broadcasts never show "Delivered" as a rescue claim.)* |
| **Expired** | The alert/message lifetime elapsed before confirmation. Expired messages are **never** silently retried. |
| **Failed** | A permanent validation or local error prevented sending. |

---

## 7. Complete Guide to All Facilities (Features)

### 7.1 Home Dashboard
The **Home** screen gives single-tap emergency access and clear network state:
- **Status Header**: Displays `OFFLINE • N peers` (or `GATEWAY ON • N peers`), `N messages queued`, active `RadioState` (`STOPPED`, `STARTING`, `ACTIVE`, `PAUSED_DUTY_CYCLE`, `ERROR`), and the **Relay ON/OFF** toggle.
- **SEND SOS**: Large high-visibility crimson button opening the SOS composer and active Survivor Finder feed.
- **I AM SAFE**: Large green button opening the private encrypted check-in modal for your verified trusted contacts.
- **6-Tile Quick Navigation**: `Messages`, `Nearby devices`, `Resources`, `Emergency map`, `Mesh network`, and `Settings`.
- **Honest Footer Banner**: Always reminds users that alerts reach participating devices only.

---

### 7.2 Offline Messaging (Private E2EE & Public Mesh Channel)
Open **Messages** to access:
- **Public Mesh Channel**: Broadcast text channel (`recipientId = BROADCAST`, 12-hour TTL) visible to all nearby and relaying phones. Displays an explicit warning banner that intermediate relays can read public broadcasts.
- **1-to-1 Private Peer Threads**: End-to-end encrypted using **Tink HPKE** bound to `(senderId, recipientId, messageId)` (24-hour TTL):
  - Displays a green **Verified contact** banner once you verify QR/short code.
  - Displays an amber **UNVERIFIED** warning banner if you haven't verified their fingerprint yet.
  - Refuses to send plaintext private messages if a peer's encryption key is missing.
- Each message bubble displays sender alias, encryption type (`HPKE E2EE` vs `Public`), timestamp, remaining hop budget, custody peer count, and delivery status chip.

---

### 7.3 Nearby Devices, Pairing & QR Identity Verification
Open **Nearby devices** to manage physical connections and trust:
- **My Device Identity**: View your alias, 12-character verification code, and open **Show Verification QR** (generated 100% offline with ZXing) along with a copyable `disasternet://peer/v1?...` URI.
- **Import URI**: Paste another user's verification URI to pre-register and verify their public keys offline.
- **Radio Controls & Permissions**: Grant API-appropriate permissions and start/stop advertising and discovery.
- **Discovered Nearby Peers**: Tap **Connect** and compare the 5-digit Nearby pairing code on both phones.
- **Known & Connected Peers**:
  - **Chat**: Jump directly to your encrypted thread with this peer.
  - **Verify**: Compare their 12-char fingerprint code face-to-face and mark **Verified**.
  - **Trusted Contact**: Opt this verified peer into receiving your private **"I AM SAFE"** check-ins.
  - **Disconnect**: Drop the live radio link while preserving queued messages.
  - **Block / Unblock**: Immediately disconnect and drop/mute all future frames from an abusive peer.

---

### 7.4 SOS Broadcast, Cancellation & Survivor Finder
Open **SOS** (or tap **SEND SOS** from Home):
- **Creating an SOS**:
  1. Select **Assistance Needed**: `Medical`, `Evacuation`, `Food / Water`, or `Other`.
  2. Enter optional situation details (remember: SOS broadcasts are **public** to participating phones — avoid sensitive private data).
  3. Choose **Alert Expiry**: `2h`, `6h`, `12h`, or `24h`.
  4. Choose **Opt-in Location**:
     - `Location Off` (default privacy-safe option)
     - `Rounded (~1 km)` (rounds latitude/longitude to 2 decimal places)
     - `Exact GNSS`
     - Tap **Get GNSS Fix** to request a single offline satellite fix via Android `LocationManager`. Coordinates display accuracy (`±Xm`) and a **STALE** warning if older than 15 minutes.
  5. Tap **SEND SOS** and confirm in the explicit confirmation dialog (*"reaches reachable participating phones only — NOT official emergency services"*).
- **Survivor Finder (Active SOS Feed)**:
  - Lists all received and local SOS alerts with an **UNVERIFIED COMMUNITY ALERT** badge, category, notes, location metadata (if shared), age, expiry countdown, and **Stored by N peer(s) — NOT a rescue acknowledgement**.
- **Signed Cancellation**:
  - For any active SOS you created, tap **Cancel My SOS**. This broadcasts a signed cancellation event linked to your original alert ID (`targetAlertId`). Recipients verify the cancellation signature matches the original sender before displaying **CANCELLED BY SENDER**.
- **Cached Official Helplines**:
  - Displays verified cached emergency numbers (`112` National Emergency, `108` Ambulance, `1078` NDMA Disaster Helpline) with one-tap **Dial** buttons that launch Android's native dialer whenever cellular coverage returns.

---

### 7.5 Private "I AM SAFE" Check-In
Tap **I AM SAFE** on the Home screen:
- Sends a timestamped, **HPKE end-to-end encrypted** `CHECKIN` message **only** to peers you marked as both **Verified** and **Trusted Contact**.
- Never broadcasts your safety status or location publicly.
- Optionally attaches your current GNSS location (respecting your default location precision setting).
- Appears inside each trusted contact's private chat thread as `[I AM SAFE] ...` and tracks end-to-end `Delivered` confirmation when their ACK returns through the mesh.

---

### 7.6 Emergency Resource Board
Open **Resources** to share and browse local survival supplies:
- **Category Filters**: `All`, `Food`, `Water`, `Shelter`, `Medical`, `Power`, `Other`.
- **Post Resource Report**: Enter category, title (e.g., *Drinking Water Point*), capacity/quantity, notes/hours, and optionally attach a **Coarse (~1 km)** location. Includes an explicit reminder not to crowdsource sensitive private shelter addresses without permission.
- **Attribution & Trust**: Every community entry is clearly labeled **Community reported** (never **Authority verified** unless cryptographically authenticated as such).
- **Linked Updates**: Tap **Post Update** on any report to broadcast a newer signed record linked via `updateId`. Expired reports automatically drop off the board.

---

### 7.7 Emergency Map & Offline Map Packs
Open **Emergency map** to view geolocated pins from saved SOS alerts and Resource reports:
- **Route Safety Warning**: Always displays *"Do not assume any route or shelter is safe based on old or unverified reports."*
- **With an Offline Map Pack Downloaded (MapLibre)**:
  - Before an outage (while online), tap **Download Offline Region (Requires Internet)**, specify a region name and center coordinates, and MapLibre caches vector tiles locally with attribution and update timestamp.
  - Displays saved SOS and Resource markers directly on the offline `MapView`.
- **Without an Offline Map Pack (100% Offline Fallback)**:
  - Displays a clear **Base vector map unavailable offline** notice together with a **Relative Coordinate Grid (Offline)** canvas and a full **Saved Pins** list showing coordinates, accuracy (`±Xm`), report age, and community/authority labels so location data remains immediately usable.

---

### 7.8 Mesh Network Graph & Lab Measurement Metrics
Open **Mesh network** to inspect local relay activity and run preparedness drill measurements:
- **Incomplete Topology Notice**: Clearly states that the view shows **only** direct connections and observed indirect relay origins seen by *this* phone — never an invented global map.
- **Local Observed Graph**: Plots `ME` at the center, direct Nearby peers with **solid lines**, and observed multi-hop senders with **dashed lines** and observed hop count.
- **Lab Measurement Metrics**: Tracks real-time drill metrics:
  - `Sent`, `Delivered`, `Relayed`
  - `Delivery ratio (%)`, `Median latency (ms)`, `p95 latency (ms)`
  - `Duplicates suppressed`, `Dropped invalid`, `Rate-limited`
- **Observed Mesh Nodes**: Lists every known peer with observed hops, relay count, last seen time, and trust badge.

---

### 7.9 High-Contrast Emergency Mode & Accessibility
Open **Settings → High-Contrast Emergency Mode**:
- Switches the entire app to pure `#000000` black surfaces, `#FFFFFF` high-contrast borders/text, vivid `#FFB300` amber accents, `#FF3B30` SOS, and `#00E676` safe indicators.
- Increases typography sizes (`+2sp` across styles) for low-visibility, smoke, glare, or stress conditions.
- All buttons and interactive controls meet **`>= 48dp` minimum touch targets** (with `56dp`–`64dp` primary emergency buttons), include TalkBack accessibility labels, and always pair **icon + text** (no color-only indicators).

---

### 7.10 Multilingual Support (English, Bengali, Hindi)
Open **Settings → Language / ভাষা / भाषा**:
- Tap **English**, **বাংলা** (Bengali), or **हिन्दी** (Hindi).
- Updates the app locale immediately across Android 8–16+ via `AppCompatDelegate.setApplicationLocales` without losing queued messages or active connections.

---

### 7.11 Battery-Aware Foreground Relaying
In **Settings → Radio Scanning Duty Cycle**, choose the power profile matching your battery reserve:
- **Low Power (battery saver)**: Scans/advertises for 15s, pauses 45s (keeps already-connected links alive). Best for long outages.
- **Balanced** *(default)*: Advertises/discovers for 30s, pauses discovery for 25s (keeps advertising & connected links alive).
- **Active Drill (continuous)**: Continuous advertising & discovery for rapid campus testing and measurements.
- You can stop background relaying anytime from **Home**, **Settings**, or the **Stop Relay** button directly inside the Android notification shade.

---

### 7.12 Security, Privacy & Data Deletion Controls
Open **Settings** to review the **Privacy & Traffic Analysis Notice** (explaining that while private chat contents are E2EE, intermediate relays can still observe timing, peer links, and packet sizes) and manage local data:
- **Prune Expired Data**: Deletes expired messages and expired deduplication tombstones.
- **Delete All Messages & Queue**: Permanently clears all local messages, forwarding queues, receipts, and metrics.
- **Reset Cryptographic Identity**: Stops relaying, wipes local data and peer records, deletes the Android Keystore master key + Tink keysets, and generates a brand-new Ed25519 + HPKE identity (contacts must re-verify you).

---

### 7.13 Optional Internet Gateway Sync
DisasterNet works 100% offline with the gateway **disabled by default**. When internet returns (or at a command post with uplink), you can optionally enable delayed synchronization:

1. **Start the optional FastAPI gateway server** (from `backend/`):
   ```bash
   cd backend
   export DISASTERNET_GATEWAY_TOKEN="choose-a-strong-secret"
   uv run --with fastapi --with uvicorn --with pydantic uvicorn main:app --host 0.0.0.0 --port 8080
   ```
   *(Put behind HTTPS/TLS in any real deployment; supports SQLite by default or PostgreSQL via `DATABASE_URL`.)*
2. **Configure in Android App**:
   - Open **Settings → Optional Internet Gateway**.
   - Toggle **Enable Opt-in Gateway Sync** ON.
   - Enter your **Gateway Base URL** (e.g., `https://gateway.example.org`) and **Gateway Bearer Token** (stored locally only — never bundled in the APK).
   - Tap **Save Gateway**, then tap **Sync Now**.
3. **What Syncs**:
   - Uploads **only** public `SOS`/`RESOURCE` events, `ACK`s, or already end-to-end encrypted (`CHAT`/`CHECKIN`) opaque envelopes — **never** unencrypted private messages.
   - Pulls new inbox envelopes (`GET /v1/inbox?cursor=...`) and resource records (`GET /v1/resources`) and verifies every signature and expiry through `MeshEngine` before saving.

---

## 8. Troubleshooting & Field Tips

| Issue | Likely Cause | Fix |
| :--- | :--- | :--- |
| **No peers appear in Discovered list** | Bluetooth or Wi-Fi is off, permissions denied, or `LOW_POWER` duty cycle is mid-pause | Turn both Bluetooth & Wi-Fi ON; tap **Grant Radio Permissions**; switch temporarily to **Active Drill** in Settings; keep phones within ~10–30m indoors during initial pairing. |
| **Pairing dialog disappears or fails** | Only one phone tapped Accept, or connection timed out | Tap **Connect** from **one** phone only, then have both users tap **Codes Match — Accept** promptly. |
| **Private chat says key missing / cannot message** | Peer hasn't completed handshake or is blocked | Connect once over Nearby (or **Import URI**), and verify the peer isn't marked **Blocked**. |
| **"I AM SAFE" button disabled in dialog** | No contacts are marked both **Verified** and **Trusted Contact** | Open **Nearby devices**, tap **Verify** on a contact, then tick **Trusted Contact**. |
| **GNSS fix says Unavailable / Slow** | Indoors with weak satellite signal (A-GPS unavailable offline) | Move near a window or outdoors for 30–90 seconds, tap **Get GNSS Fix**, or send SOS with **Location Off** and describe your landmark in text. |
| **Message stays `Relayed` and not `Delivered`** | Recipient C hasn't received it yet, OR C's signed `ACK` hasn't traveled back to A yet | Normal in delay-tolerant networks; `Delivered` updates only when C's authentic signed `ACK` reaches A. |
| **Background relay stops when screen locks** | Manufacturer battery optimization killed the service | Exclude DisasterNet from OEM battery restrictions when running extended drills (and keep the persistent notification enabled). |

---

## 9. Pre-Outage Preparedness Checklist

Before a storm, drill, or outage occurs:
- [ ] Install DisasterNet on family/team phones and set clear **Device Display Aliases**.
- [ ] Grant **Nearby radio permissions** on every phone.
- [ ] Pair and **Verify** family/team contacts face-to-face and mark them as **Trusted Contacts** for private `"I AM SAFE"` check-ins.
- [ ] Download your local **Offline Map Region** in **Emergency map** while internet is still available.
- [ ] Test one **2-phone chat** and one **3-phone relay (`A → B → C`)** with mobile data and Wi-Fi internet turned off.
- [ ] Choose your preferred language (**English / বাংলা / हिन्दी**) and test **High-Contrast Emergency Mode** and **Low Power** duty cycling.
