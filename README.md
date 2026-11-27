# DisasterNet

**Stay connected when the world disconnects.**

DisasterNet is an offline-first, decentralized, delay-tolerant Android emergency mesh communication prototype built in Kotlin and Jetpack Compose. Devices discover and connect locally over **Google Nearby Connections (`P2P_CLUSTER`)** without cellular coverage or internet access, store-and-forward signed and encrypted envelopes across intermediate relay phones (`A → B → C`), and track separate transport custody and end-to-end delivery receipts.

> **Important Scope & Safety Notice**  
> DisasterNet is a student engineering and preparedness drill prototype — **not** a certified emergency service. Do not rely on it as a guaranteed replacement for emergency calls (`112`/`911`), official government alerts, rescue dispatch, or satellite messaging. Delivery always depends on nearby participating devices, battery power, and local radio conditions.

> **User & Field Operator Guidebook**: See [GUIDEBOOK.md](GUIDEBOOK.md) for complete step-by-step instructions on installing, connecting 2 phones or 3+ multi-hop relay chains, verifying QR/short-code identities, and using every feature/facility.

---

## Architecture

```mermaid
flowchart TB
    UI["Compose UI (8 Accessible Screens + High-Contrast Emergency Mode)"]
    VM["DisasterNetViewModel"]
    App["App Layer: Chat, SOS, Safe Check-In, Resource Board, Offline Map"]
    Mesh["MeshEngine (Single Serialized Coroutine Actor: Routing, Dedup, Backoff, Expiry)"]
    Sec["Security: Tink Ed25519 Signatures + HPKE X25519 E2EE + Android Keystore"]
    Trans["Transport: NearbyTransport (P2P_CLUSTER) + Duty-Cycled MeshRelayService"]
    Data["Persistence: Room SQLite (messages, peers, forward_states, receipts, seen_messages)"]
    Loc["ConsentLocationProvider (On-demand GNSS)"]
    Gw["Optional Opt-in GatewaySyncClient (FastAPI + SQLite/Postgres)"]

    UI --> VM --> App --> Mesh
    Mesh --> Sec
    Mesh --> Trans
    Mesh --> Data
    App --> Loc
    Gw -.-> Mesh
```

### Repository Structure
- `app/src/main/java/org/disasternet/app/ui/` — Theme (standard + high-contrast emergency mode), navigation, ViewModel, and 8 screens (`Home`, `Messages` + threads, `Nearby devices`, `Mesh network`, `SOS`, `Emergency map`, `Resource board`, `Settings`)
- `app/src/main/java/org/disasternet/app/mesh/` — `MeshEngine` serialized actor implementing bounded controlled flooding, better-hop selective requeuing, custody receipts, end-to-end delivery ACKs, anti-starvation priority scheduling, and exponential backoff with jitter
- `app/src/main/java/org/disasternet/app/domain/` — Versioned `MessageEnvelope` & `WireFrame` UTF-8 JSON protocol (`<= 8 KiB`), canonical immutable byte framing, `RoutingPolicy`, `OriginRateLimiter`, and `MeshMetrics`
- `app/src/main/java/org/disasternet/app/security/` — Google Tink (`ED25519` + `DHKEM_X25519_HKDF_SHA256_HKDF_SHA256_AES_256_GCM`) backed by Android Keystore (`AndroidKeysetManager`), peer fingerprint derivation, and ZXing QR verification code generation
- `app/src/main/java/org/disasternet/app/transport/` — Google Nearby Connections `P2P_CLUSTER` adapter with explicit pairing-digit confirmation and API-versioned runtime permission helpers
- `app/src/main/java/org/disasternet/app/data/` — Room entities/DAOs/transactional persistence store and reactive `UserSettingsStore`
- `app/src/main/java/org/disasternet/app/service/` — Connected-device `MeshRelayService` foreground service with persistent notification and Stop action
- `app/src/main/java/org/disasternet/app/location/` — Consent-based offline GNSS `LocationManager` provider with `~1 km` coarse coordinate rounding and staleness flags
- `app/src/main/java/org/disasternet/app/gateway/` — Optional opt-in sync client (disabled by default)
- `app/src/main/res/values*/strings.xml` — Full localization in **English (`en`)**, **Bengali (`bn`)**, and **Hindi (`hi`)**
- `backend/` — Optional FastAPI gateway service (`POST /v1/messages`, `GET /v1/inbox`, `POST /v1/receipts`, `GET /v1/resources`)

---

## Building & Running Tests

### Prerequisites
- JDK 17+ (uses `/opt/android-studio/jbr` locally)
- Android SDK (compileSdk/targetSdk 37, minSdk 26)
- `local.properties` pointing to your Android SDK (`sdk.dir=...`)

### Build Debug APK
```bash
export JAVA_HOME=/opt/android-studio/jbr
export ANDROID_HOME=~/Android/Sdk
./gradlew assembleDebug
```

### Run Unit & Simulated Multi-Node Mesh Tests (T01–T08)
```bash
export JAVA_HOME=/opt/android-studio/jbr
export ANDROID_HOME=~/Android/Sdk
./gradlew testDebugUnitTest
```

### Compile Android Instrumentation Tests
```bash
./gradlew compileDebugAndroidTestKotlin
```

---

## Physical Three-Phone Acceptance & Measurement Plan (T01–T10)

1. **T01 (Two phones)**: Disable mobile data and Wi-Fi internet on phones A and B (keep Bluetooth & Wi-Fi radios ON). Start Relaying in **Nearby devices**, pair, compare 5-digit Nearby codes, verify QR/12-char short code, and confirm encrypted messages deliver both ways (`DELIVERED`).
2. **T02 (Three phones A → B → C)**: Pre-verify A and C, then separate them so A connects only to B and B connects only to C. Send a private message from A to C. Verify B relays the packet without decrypting it, C displays the plaintext, and A transitions `Queued → Sending → Relayed → Delivered` when C's signed ACK returns.
3. **T03 (Store-and-forward restart)**: Send from A to B while C is disconnected, close B completely, reopen B, then walk B into range of C and verify delivery.
4. **T04–T10**: Verify triangle loop deduplication (`A–B–C–A`), expired/tampered packet rejection, forged-ACK defense, SOS cancellation/expiry, endurance under battery saver, and TalkBack / Bengali / Hindi / high-contrast emergency UI.
5. **Measurement**: Open **Mesh network** to inspect `sentCount`, `deliveredCount`, `deliveryRatio`, `medianLatencyMs`, `p95LatencyMs`, `duplicateSuppressedCount`, and `rateLimitedCount`.

---

## Security & Privacy Notice

- Private `CHAT` and `CHECKIN` messages use **Tink HPKE (`X25519 + HKDF-SHA256 + AES-256-GCM`)** bound to sender, recipient, and message ID context, signed with **Ed25519** and stored via **Android Keystore**.
- Intermediate relay phones store opaque ciphertext (`decryptedBody == null`) and cannot read private chat contents, though relays can still observe timing, peer links, and packet sizes (traffic analysis).
- Public `SOS` and `RESOURCE` broadcasts are readable by all participating peers and are explicitly labeled **UNVERIFIED COMMUNITY ALERT** / **Community reported**.
- Private shelter locations should never be crowdsourced without explicit permission.

---

## Optional Backend Gateway

See [backend/README.md](backend/README.md) to run the optional FastAPI gateway service (`uvicorn main:app`). The mobile app operates completely offline with the gateway disabled by default.
