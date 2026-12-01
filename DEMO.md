# Demo setup: phone + two laptops

```
 Laptop A: PENDANT                      PHONE: APP                          Laptop B: HOME HUB
 Wokwi (browser) + run-pendant.sh  ──►  Pendant MCP app  ──local Wi-Fi──►   run-hub.sh: Whisper, Qwen,
 webcam + mic                      ◄──  (approve, view)  ◄──── TLS ─────    Moondream, OCR, MCP tools
            └──── encrypted MQTT relay (internet) ────┘                     (or OLLAMA_HOST = your own server)
```

| Device | Runs | Needs |
|---|---|---|
| **Laptop A (pendant)** | Wokwi in a browser + `./run-pendant.sh` | webcam, mic, internet. No AI models. Windows, macOS or Linux. |
| **Laptop B (Home Hub)** | `./run-hub.sh` | 8 GB+ RAM, Ollama with `qwen2.5:3b` and `moondream` (or a model server you run), same Wi-Fi as the phone |
| **Phone** | Pendant MCP app (Android 8+) | same Wi-Fi as Laptop B, and internet for the pendant relay |

The pendant never talks to the hub directly: the phone relays captures between them. So Laptop A only needs the **pendant** pairing and Laptop B only the **hub** pairing.

## Network: use one hotspot

Venue Wi-Fi often blocks devices from reaching each other. The reliable option is to **turn on the phone's hotspot and connect both laptops to it**: the phone can reach Laptop B, and everything has internet for Wokwi and the relay.

## Install (once, before the event)

**Laptop B (hub):**
```bash
git clone https://github.com/wetpant000/pendant-mcp.git && cd pendant-mcp
python3 -m venv .venv && .venv/bin/pip install -r requirements-hub.txt
ollama pull qwen2.5:3b && ollama pull moondream
```

Using your own model server instead of local Ollama: on Laptop B, `export OLLAMA_HOST=http://<server>:11434` before `./run-hub.sh`. Whisper and OCR still run on Laptop B.

**Laptop A (pendant):**
```bash
git clone https://github.com/wetpant000/pendant-mcp.git && cd pendant-mcp
python3 -m venv .venv && .venv/bin/pip install -r requirements-pendant.txt
```
On Windows use `.venv\Scripts\pip` and run the Python commands directly: `python -m pendant.pair`, `python -m pendant.sensor`.

**Phone:** install `PendantMCP.apk` from the [Releases page](https://github.com/wetpant000/pendant-mcp/releases/latest).

## Pair (once; again only if the hub's network changes)

1. **Laptop A:** `./pair-pendant.sh` shows a QR code and writes `pendant/wokwi/build/sketch.ino`. Paste the sketch, `pendant/wokwi/diagram.json` and `libraries.txt` into a Wokwi ESP32-S3 project (keep it private: the sketch holds the key).
2. **Laptop B:** `./run-hub.sh` shows the hub QR code.
3. **Phone:** open the app, scan the **hub** QR (Laptop B), then the **pendant** QR (Laptop A).

At a new venue, Laptop B usually gets a new IP. In the app go to **Vault › Connections › Home Hub › Re-pair** and scan the new hub QR. Your pendant pairing stays.

## Run (demo day)

1. Phone hotspot on; both laptops connected.
2. **Laptop B:** `./run-hub.sh` (wait for the QR / "Pendant Home Hub on wss://...").
3. **Laptop A:** `./run-pendant.sh` (camera window opens), then press ▶ in Wokwi and wait for the green ONLINE LED. Keep the Wokwi tab visible.
4. **Phone:** the top shows **Pendant · Online** and **Home Hub · Connected**.
5. Click **DOUBLE-TAP** in Wokwi and speak to Laptop A. The proposal appears on the phone in 10–20 s.

## If something doesn't connect

| Symptom | Check |
|---|---|
| Phone says **Home Hub · Offline** | Same network? Open `https://<hub-ip>:8443/health` in the phone browser (accept the warning): `{"ok":true}` means the network is fine. Firewall: `sudo ufw allow 8443` on Laptop B. New IP: Vault › Connections › Re-pair hub. Wrong network adapter picked: `HUB_HOST=<ip> ./run-hub.sh`, then re-pair. |
| Phone says **Pendant · Offline** | Wokwi running and its tab visible? `./run-pendant.sh` running on Laptop A? Both need internet. |
| Tap works in Wokwi but nothing arrives | Laptop A's camera window should say "listening..." then "sent ... to phone". If not, re-run `./pair-pendant.sh` and re-paste the sketch (keys must match). |
| No audio recorded | Laptop A mic permission; on Windows/macOS `sounddevice` must be installed (it's in `requirements-pendant.txt`). |
| Slow answers | Laptop B is CPU-only: 10–20 s per capture is normal. A model server with a GPU (`OLLAMA_HOST`) is faster. |

**Backup:** if Wokwi or the internet fails, press **Space** (voice) or **P** (photo) in Laptop A's camera window. The phone still needs internet for the pendant relay; if there's none at all, demo from the hub alone is not possible in this setup.
