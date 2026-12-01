# Pendant MCP: demo build

```
 Wokwi (pendant controls, ESP32-S3)        Laptop (pendant camera + mic)
 DOUBLE-TAP button, IMU motion gate,       pendant/sensor.py: on tap, records voice
 kill-switch, haptic LED + buzzer          + takes a JPEG snapshot (no video)
            │                                       │
            └── AES-256-GCM over public MQTT ───────┴──► Phone app ──WSS (pinned TLS)──► Home Hub (laptop)
                (broker.hivemq.com sees only noise)       Actions, calendar,              Whisper, Moondream + OCR,
                                                         encrypted offline queue          Qwen2.5-3B, MCP tools, vault
```

<!-- whack:auto:overview fp=40aba43d67 -->
## Overview

**Project type:** AI / ML, IoT / hardware, Mobile app

**Problem:** Cloud AI wearables stream private audio to remote servers, mostly produce passive transcripts instead of taking action, and need monthly subscriptions plus heavy on-body compute that drains batteries.

**Goal:** Build a local-first AI wearable: a thin pendant (ESP32-S3 with camera, microphone, motion sensor, haptic motor and a physical kill-switch) that captures a moment only when tapped, a companion Android app that relays captures and lets the user approve actions, and a Home Hub that runs all AI models on hardware the user owns. The agent should turn speech and snapshots into real actions through MCP tools (calendar events, tasks, notes, expenses and meals) while keeping voice, photos and keys encrypted and never sending them to an AI cloud.

**Built with:** Eclipse Paho, OkHttp, ZXing, Jetpack Compose, PubSubClient, faster-whisper.
<!-- whack:end -->

<!-- whack:auto:features fp=f18ebc1d3b -->
## Key features

- **create calendar event**: Create a calendar event for a meeting, appointment or commitment the user mentioned. (`hub/tools.py`)
- **add task**: Add a to-do for something the user needs to do but that has no specific meeting time, for example 'buy milk' or 'submit the assignment by Friday'. (`hub/tools.py`)
- **append note**: Save a note to the user's markdown notes file. (`hub/tools.py`)
- **log expense**: Log a purchase to the expenses spreadsheet. (`hub/tools.py`)
- **log meal**: Log food or drink the user is having, with a nutrition estimate. (`hub/tools.py`)
- `WEBSOCKET /ws` endpoint (`hub/server.py`)
- `GET /health` endpoint (`hub/server.py`)
- App screens: Expenses, Pairing, Home, Actions, Memory, Insights, Vault
<!-- whack:end -->

<!-- whack:auto:stack fp=7858473a34 -->
## Tech stack

**Languages:** Python (18 files), HTML (13 files), Kotlin (12 files), Shell (4 files), CSS (1 files), Arduino C++ (1 files)

| Technology | Used for |
|---|---|
| Eclipse Paho | MQTT on Android |
| OkHttp | networking |
| ZXing | QR scanning |
| Jetpack Compose | Android UI |
| PubSubClient | MQTT on the device |
| faster-whisper | speech to text |
| Model Context Protocol | agent tools |
| Ollama | local LLM runtime |
| MQTT (paho) | device messaging |
| RapidOCR | text recognition |
| cryptography | encryption |
| FastAPI | API server |
| NumPy | numerics |
| OpenCV | camera and images |
| Pillow | images |
| qrcode | pairing codes |
| Uvicorn | ASGI server |
| WebSockets | real-time link |
<!-- whack:end -->

## One-time setup

1. **Pair the pendant:** `./pair-pendant.sh` creates the key and private topic, shows a QR code, and writes `pendant/wokwi/build/sketch.ino`.
2. **Wokwi:** open <https://wokwi.com/projects/new/esp32-s3> and replace the default files:
   - `sketch.ino` ← contents of `pendant/wokwi/build/sketch.ino` (it contains the key, so **don't share the project link**)
   - `diagram.json` ← contents of `pendant/wokwi/diagram.json`
   - add a file `libraries.txt` ← contents of `pendant/wokwi/libraries.txt`
3. **Phone:** install `PendantMCP.apk`. Step 1: scan the hub QR (`./run-hub.sh`). Step 2: scan the pendant QR (`./pair-pendant.sh`).

## Run the demo

1. `./run-hub.sh` (terminal 1; the phone and laptop on the same Wi-Fi)
2. `./run-pendant.sh` (terminal 2; opens the laptop camera window)
3. Press ▶ in Wokwi and wait for the green ONLINE LED. The app shows "Pendant online".
4. Click **DOUBLE-TAP** in Wokwi, then speak to the laptop. The capture goes to the phone, then the hub, and the proposal appears in **Actions**. The red HAPTIC LED + buzzer and the laptop window buzz.

Wokwi controls: **DOUBLE-TAP** (blue, keyboard SPACE) = voice only (only the transcribed text is kept); **SNAPSHOT (camera)** (green, keyboard P) = photo only; the white **REC** LED is on while the laptop camera/mic capture (Wokwi has no camera part, so the laptop webcam is the camera module). The **slide switch** = kill-switch (camera goes black, app shows "Kill-switch ON"). Moving the **MPU6050** sliders and tapping within ~1 s triggers the blur filter, so the tap is ignored.
Without Wokwi: SPACE in the laptop window = tap, P = photo only.

## Demo script

Approved actions go into your apps **through the phone** (no API keys, no extra cloud):
- **Calendar:** written to your **Google account's** calendar on the phone, with a 15-min reminder; Android syncs it to Google Calendar.
- **Tasks:** `add_task` opens in **Google Tasks** (or **Keep** if Tasks isn't installed); tap Save. Keep/Tasks have no API for silent writes.
- **Notes:** open in **Google Keep**; tap Save. They're also kept in `pendant_notes.md`.

1. Tap: *"Remind me to meet Rahul tomorrow at 4 pm at the library"*. The proposal appears in Actions and the pendant buzzes. Approve it and it goes into the phone's Calendar.
2. Tap: *"I need to buy milk and bread"*. A Task appears. Approve it and it opens in Google Tasks/Keep.
2b. Tap: *"Note that the lab wifi password is bluefox42"*. Approve it and it's added to `~/pendant-vault/tools/pendant_notes.md`.
2c. **Food:** say what you ate: tap DOUBLE-TAP, *"Lunch, masala dosa and coffee, 150 rupees"*. A meal is logged with calories/protein/carbs/fat (estimates from `hub/nutrition.py`) and ₹150 goes to **Expenses**. To log from a photo instead, point the laptop camera at the food (or `demo/food/*.jpg` on a phone screen) and click SNAPSHOT. Moondream only knows generic dishes (pizza, rice...), so saying the name is more accurate.
3. Show `demo/receipt-*.jpg` (on a phone screen) to the laptop camera and click SNAPSHOT. The expense is **auto-logged** to `pendant_expenses.csv`.
4. Stop the hub and tap: "1 queued (encrypted)" appears. Start the hub again and the queue flushes.
5. Flip the kill-switch, then Vault → panic wipe.

## Where data lives

| What | Where | Protection |
|---|---|---|
| Pendant ↔ phone messages | public MQTT broker (relay only) | AES-256-GCM end-to-end, random private topic |
| JPEG snapshots | `~/pendant-vault/media/*.enc` (hub) | AES-256-GCM, auto-deleted after 24 h |
| Voice | transcribed in memory, **only the text is kept** | raw audio is never saved |
| Timeline + actions | `~/pendant-vault/vault.db` (hub) | every row AES-256-GCM |
| Keys | `~/pendant-vault/master.key`, `pendant.json` (chmod 600) | panic wipe destroys the vault key |
| Offline queue, pairing info | phone app-private storage | AES-256-GCM, key in Android Keystore |
| Tool outputs | `~/pendant-vault/tools/` (notes `.md`, tasks `.md`, expenses + meals `.csv`, `.ics`) | plain files you own |
| Photo previews in the app | sent by the hub only while the raw photo exists | gone after the 24 h auto-delete |
| Models | the hub only (Ollama, Whisper, OCR) | nothing stored on the phone |

`python -m hub.tools` runs the three tools as a standalone MCP server (stdio).

## Building the APK

```
cd android && JAVA_HOME=$(echo ~/.local/jdks/jdk-21*) ~/.local/gradle/gradle-8.14.3/bin/gradle assembleRelease
```
(The wrapper in `gradle/wrapper/` was changed to Gradle 9.7.1, which this Android Gradle plugin, AGP 8.11, can't run on.)

<!-- whack:auto:models fp=95112b2ed3 -->
## Models

Models referenced in the code:

- `moondream`
- `qwen2.5:3b`
- `whisper-base`
<!-- whack:end -->

<!-- whack:auto:evaluation fp=2f7dfce620 -->
## Evaluation

3 test file(s): `android/app/src/test/java/com/pendant/mcp/ScreenshotTest.kt`, `tools/whackiest/tests/test_classify.py`, `tools/whackiest/tests/test_readme.py`
<!-- whack:end -->

<!-- whack:auto:hardware fp=dab26e8f63 -->
## Hardware

Components in the circuit:

- esp32-s3-devkitc-1
- mpu6050
- pushbutton (DOUBLE-TAP)
- slide-switch
- led (HAPTIC)
- led (ONLINE)
- buzzer
- pushbutton (SNAPSHOT (camera))
- led (REC)
<!-- whack:end -->

<!-- whack:auto:protocols fp=61aec9a2b6 -->
## Communication

- Bluetooth LE
- HTTP/REST
- I2C
- MQTT
- WebSocket
- Wi-Fi
<!-- whack:end -->

<!-- whack:auto:screens fp=db4abac0b3 -->
## App screens

- **Expenses** (`android/app/src/main/java/com/pendant/mcp/Expenses.kt`)
- **Pairing** (`android/app/src/main/java/com/pendant/mcp/Screens.kt`)
- **Home** (`android/app/src/main/java/com/pendant/mcp/Screens.kt`)
- **Actions** (`android/app/src/main/java/com/pendant/mcp/Screens.kt`)
- **Memory** (`android/app/src/main/java/com/pendant/mcp/Screens.kt`)
- **Insights** (`android/app/src/main/java/com/pendant/mcp/Screens.kt`)
- **Vault** (`android/app/src/main/java/com/pendant/mcp/Screens.kt`)
<!-- whack:end -->

<!-- whack:auto:permissions fp=baf13652c9 -->
## Permissions

- `ACCESS_NETWORK_STATE`
- `INTERNET`
- `READ_CALENDAR`
- `WAKE_LOCK`
- `WRITE_CALENDAR`
<!-- whack:end -->

<!-- whack:auto:structure fp=1015747c33 -->
## Project structure

- `android/`: 20 files, Kotlin
- `deck/`: 15 files, HTML
- `demo/`: 17 files
- `hub/`: 6 files, Python. On-hub AI: Whisper (speech), OCR + Moondream (vision), Qwen2.5-3B (reasoning + MCP tool calls).
- `pendant/`: 7 files, Python. Encrypted MQTT link shared by the laptop sensor (and tests).
- `tools/`: 10 files, Python
<!-- whack:end -->

<sub>Sections between `whack:auto` markers are maintained by the wHACKiest README action; edit anything outside them freely.</sub>
