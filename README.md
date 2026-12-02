# Brain 2.0

<p align="center"><img src="docs/brand/brain-2.0-logo.jpg" alt="brain-2.0 logo" width="240"></p>

**Your second brain. Physically yours.**

Brain 2.0 is a private AI wearable that turns what you say and see into real actions: calendar events, to-dos, notes, expenses and meals. You tap the pendant, speak or snap a photo, and an AI agent running on **your own computer** proposes what to do. Nothing happens until you approve it on your phone, and no AI cloud ever hears your voice or sees your photos.

## What is Brain 2.0

Today's AI wearables stream your conversations to a server, mostly hand you a transcript, and charge a monthly fee. Brain 2.0 does the opposite:

- **It only listens when you tap it.** No always-on recording.
- **It acts, not just transcribes.** The agent uses [Model Context Protocol](https://modelcontextprotocol.io) tools to create events, tasks, notes, expenses and meal logs.
- **You stay in charge.** Anything that changes your calendar, tasks or notes waits for your approval.
- **Your data stays yours.** Speech, vision and reasoning run on a Home Hub you own (a laptop today), and everything stored is encrypted.

## How it works

```
  PENDANT                         PHONE APP                        HOME HUB (your laptop)
  tap, speak or snap   ──────►    shows proposals,      ──────►    Whisper  (speech to text)
  buzzes when there               you approve or                   OCR + Moondream  (photos)
  is something to review          dismiss                          Qwen2.5-3B  (picks the action)
                       encrypted                       TLS, pinned                 MCP tools + encrypted vault
```

1. **Tap** the pendant: double-tap to speak, or press Snapshot for a photo.
2. **Capture:** your voice until you stop talking, or one photo. No video.
3. **Understand:** the hub turns speech into text and reads text in photos (receipts, whiteboards, prescriptions).
4. **Propose:** the AI picks the right tool and fills in the details, like *"Meet Rahul, tomorrow 4:00 PM, library"*.
5. **Approve:** the pendant buzzes and a card appears on your phone.
6. **Done:** it lands in Google Calendar, Tasks or Keep, or in your expense and meal logs, and in a searchable timeline.

Each capture takes about 10–20 seconds on a laptop CPU.

## Features

### Capture
- **Double-tap to speak.** Only the transcribed text is kept; the audio is never saved.
- **Snapshot button** for receipts, whiteboards and food.
- **Motion gate:** taps are ignored while the pendant is moving, so photos aren't blurry.
- **Hardware kill-switch:** the mic and camera are hard-off, and taps are refused.
- **Haptic buzz** when something needs your review, and when it's done.

### Act (MCP tools)
| Say or show | What happens | Approval |
|---|---|---|
| *"Meet Rahul tomorrow at 4 pm at the library"* | Event in your **Google Calendar** with a 15-minute reminder | Ask first |
| *"I need to buy milk and bread"* | To-do in **Google Tasks** (or Keep) | Ask first |
| *"Note that the lab wifi password is bluefox42"* | Note in **Google Keep** and `pendant_notes.md` | Ask first |
| *"I paid 120 rupees for an auto"* or a receipt photo | Expense logged with category; receipts use the printed **TOTAL** | Automatic |
| *"Lunch, masala dosa and coffee, 150 rupees"* or a food photo | Meal with **calories, protein, carbs and fat** estimates, plus the expense | Automatic |

### Remember
- **Memory:** a searchable timeline of everything you said or saw, with the real photo while it exists.
- **Expenses:** today's and this week's spending, plus a daily nutrition summary.
- **Insights:** moments, actions, events and spending at a glance.

### Privacy
- **No AI cloud:** all AI runs on your Home Hub.
- **Encrypted everywhere:** AES-256-GCM vault on the hub, end-to-end encrypted pendant link, TLS pinned to your own hub, Android Keystore on the phone.
- **Photos auto-delete after 24 hours.**
- **Offline queue:** if the hub is unreachable, captures wait on the phone, encrypted.
- **Panic wipe** destroys the encryption keys first, then the data.

## A look at the app

| Actions | Memory | Expenses | Vault |
|---|---|---|---|
| <img src="demo/screenshots/1_actions_dark.png" width="180" alt="Actions, dark mode"> | <img src="demo/screenshots/2_memory_light.png" width="180" alt="Memory"> | <img src="demo/screenshots/6_expenses_scrolled_light.png" width="180" alt="Meal card with nutrition"> | <img src="demo/screenshots/4_vault_dark.png" width="180" alt="Vault and privacy"> |

Light and dark mode follow your phone's setting.

## Get access

| What | Where |
|---|---|
| **Source code** | This repository. It's private: ask the owner to add you as a collaborator. |
| **Android app** | `Brain-2.0.apk` on the [Releases page](https://github.com/wetpant000/brain-2.0/releases/latest). Android 8.0 or newer. |
| **Pendant** | Simulated on [Wokwi](https://wokwi.com) (ESP32-S3), with your laptop's webcam and mic as its camera module. The same firmware runs on a real XIAO ESP32-S3 Sense. |
| **Pitch deck** | Slide sources in `deck/project/`. |

**You'll need:**
- A laptop (Linux, 8 GB+ RAM) with a webcam, a mic, Python 3.11+ and [Ollama](https://ollama.com). This is the Home Hub.
- An Android phone on the **same Wi-Fi** as the laptop.
- Internet for the demo: the Wokwi simulator and the pendant's encrypted relay run online. Real Bluetooth hardware wouldn't need it.

## Getting started

> **Live observability dashboard:** run `./run-observability.sh` and open `http://<laptop-ip>:9100` to watch requests, errors, latency and active devices in real time. See [OBSERVABILITY.md](OBSERVABILITY.md).

> **Pendant on one laptop, AI models on another?** Follow [DEMO.md](DEMO.md): separate installs (`requirements-pendant.txt` / `requirements-hub.txt`), one hotspot for everything, and a troubleshooting table.

**1. Set up the Home Hub (laptop)**
```bash
git clone https://github.com/wetpant000/brain-2.0.git && cd brain-2.0
python3 -m venv .venv && .venv/bin/pip install -r requirements.txt
ollama pull qwen2.5:3b && ollama pull moondream     # about 3.6 GB; Whisper downloads itself on first use
```

**2. Pair everything (once)**
1. `./pair-pendant.sh` creates the pendant's key and a private topic, shows a QR code, and writes `pendant/wokwi/build/sketch.ino`.
2. Open <https://wokwi.com/projects/new/esp32-s3> and replace the default files:
   - `sketch.ino` ← contents of `pendant/wokwi/build/sketch.ino`. It contains your key, so **don't share the project link**.
   - `diagram.json` ← contents of `pendant/wokwi/diagram.json`
   - add a file `libraries.txt` ← contents of `pendant/wokwi/libraries.txt` (or add **PubSubClient** in Wokwi's Library Manager)
3. Install the APK on your phone. Open **Brain 2.0**, allow Calendar access, then:
   - **Step 1:** scan the Home Hub QR code (shown by `./run-hub.sh`)
   - **Step 2:** scan the pendant QR code (from `./pair-pendant.sh`)

**3. Run it**
1. `./run-hub.sh` in terminal 1.
2. `./run-pendant.sh` in terminal 2. A camera window opens.
3. Press ▶ in Wokwi and wait for the green **ONLINE** LED. The app shows **Pendant online**. Keep the Wokwi tab visible, because it pauses when hidden.
4. Click **DOUBLE-TAP** in Wokwi and speak to the laptop.

**Pendant controls in Wokwi:**
- **DOUBLE-TAP** (blue, keyboard Space) = voice
- **SNAPSHOT** (green, keyboard P) = photo
- White **REC** LED = capturing
- **Slide switch** = kill-switch
- Moving the **MPU6050** sliders, then tapping within about 1 s, triggers the blur filter

Without Wokwi, press Space or P in the laptop camera window.

## Try it: demo script

1. Tap: *"Remind me to meet Rahul tomorrow at 4 pm at the library."* A calendar card appears and the pendant buzzes. Approve it and the event is in your phone's calendar.
2. Tap: *"I need to buy milk and bread."* Approve the task and it opens in Google Tasks or Keep; tap Save.
3. Tap: *"Note that the lab wifi password is bluefox42."* Approve it and it's saved as a note.
4. Tap: *"Lunch, masala dosa and coffee, 150 rupees."* The meal (about 480 kcal) and ₹150 appear in **Expenses** automatically.
5. Show `demo/receipt-cafe.jpg` on a phone screen to the laptop camera and click **SNAPSHOT**. ₹346.50 is logged automatically.
6. Stop the hub and tap: the app shows **1 queued**. Start the hub again and it catches up.
7. Flip the kill-switch: the camera goes black and taps are refused. Then try **Vault → Panic wipe**.

## Privacy: where data lives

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

`python -m hub.tools` runs the same tools as a standalone MCP server (stdio), so any MCP client can use them.

## Known limitations

- **Speed:** each capture takes about 10–20 s on a laptop CPU.
- **Food photos:** the vision model recognises generic dishes (pizza, rice) but not most Indian dishes, so say the dish name for accurate meal logs. Nutrition values are estimates for typical servings, not medical advice.
- **Tasks and Keep** need one tap on Save, because those apps don't accept silent saves from other apps.
- **The demo needs internet** for Wokwi and the encrypted relay. The real pendant would use Bluetooth.

## For developers

- **Android app:** Kotlin + Jetpack Compose in `android/`. Build it with:
  ```bash
  cd android && JAVA_HOME=$(echo ~/.local/jdks/jdk-21*) ~/.local/gradle/gradle-8.14.3/bin/gradle assembleRelease
  ```
  The Gradle wrapper was changed to 9.7.1, which this Android Gradle plugin (AGP 8.11) can't run on, so use Gradle 8.14.x.
- **UI screenshots without a phone:** `./gradlew testDebugUnitTest` renders every screen to `android/app/build/screenshots/`.
- **Commits** follow the wHACKiest convention (`whack:`, `unbreak:`, `polish:`, `brainwave:`, `scribble:`…), suggested by git hooks in [`tools/whackiest`](tools/whackiest). Install them with `python3 tools/whackiest/whack.py install`.

## Technical reference

<!-- whack:auto:stack fp=deebdafcca -->
## Tech stack

**Languages:** Python (22 files), Kotlin (17 files), HTML (14 files), Shell (5 files), CSS (1 files), Arduino C++ (1 files)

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
| RapidOCR | text recognition |
| MQTT (paho) | device messaging |
| cryptography | encryption |
| FastAPI | API server |
| NumPy | numerics |
| Pillow | images |
| qrcode | pairing codes |
| Uvicorn | ASGI server |
| WebSockets | real-time link |
| OpenCV | camera and images |
<!-- whack:end -->

<!-- whack:auto:models fp=95112b2ed3 -->
## Models

Models referenced in the code:

- `moondream`
- `qwen2.5:3b`
- `whisper-base`
<!-- whack:end -->

<!-- whack:auto:evaluation fp=44df80787b -->
## Evaluation

Metrics tracked in the code: latency_ms.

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

<!-- whack:auto:screens fp=128fc4cd70 -->
## App screens

- **Chat** (`android/app/src/main/java/com/pendant/mcp/Chat.kt`)
- **Expenses** (`android/app/src/main/java/com/pendant/mcp/Expenses.kt`)
- **Quests** (`android/app/src/main/java/com/pendant/mcp/Quests.kt`)
- **Pairing** (`android/app/src/main/java/com/pendant/mcp/Screens.kt`)
- **Home** (`android/app/src/main/java/com/pendant/mcp/Screens.kt`)
- **Actions** (`android/app/src/main/java/com/pendant/mcp/Screens.kt`)
- **Memory** (`android/app/src/main/java/com/pendant/mcp/Screens.kt`)
- **Insights** (`android/app/src/main/java/com/pendant/mcp/Screens.kt`)
- **Vault** (`android/app/src/main/java/com/pendant/mcp/Screens.kt`)
<!-- whack:end -->

<!-- whack:auto:permissions fp=94ab1e7f87 -->
## Permissions

- `ACCESS_NETWORK_STATE`
- `INTERNET`
- `READ_CALENDAR`
- `RECORD_AUDIO`
- `WAKE_LOCK`
- `WRITE_CALENDAR`
<!-- whack:end -->

<!-- whack:auto:structure fp=36fc16418b -->
## Project structure

- `android/`: 38 files, Kotlin
- `deck/`: 15 files, HTML
- `demo/`: 30 files
- `docs/`: 2 files
- `hub/`: 8 files, Python. On-hub AI: Whisper (speech), OCR + Moondream (vision), Qwen2.5-3B (reasoning + MCP tool calls).
- `observability/`: 3 files, Python. Brain 2.0 observability service, separate from the phone app, the pendant and the Home Hub.
- `pendant/`: 7 files, Python. Encrypted MQTT link shared by the laptop sensor (and tests).
- `tools/`: 10 files, Python
<!-- whack:end -->

<sub>Sections between `whack:auto` markers are maintained by the wHACKiest README action; edit anything outside them freely.</sub>
