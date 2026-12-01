"""Pendant Home Hub: secure WebSocket server the phone app connects to.

Run:  .venv/bin/python -m hub.server
Then scan the printed QR code from the phone app to pair.
"""
import asyncio
import base64
import datetime as dt
import hashlib
import inspect
import ipaddress
import json
import logging
import os
import secrets
import socket
import time
import uuid

import qrcode
import uvicorn
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.x509.oid import NameOID
from fastapi import FastAPI, WebSocket, WebSocketDisconnect

from hub import brain, chat
from hub.tools import FUNCTIONS, POLICY, mcp
from hub.vault import VAULT_DIR, Vault

logging.getLogger("httpx").setLevel(logging.WARNING)
PORT = int(os.environ.get("HUB_PORT", 8443))
CERT, KEY, TOKEN = VAULT_DIR / "hub.crt", VAULT_DIR / "hub.key", VAULT_DIR / "pairing.token"

app = FastAPI()
vault = Vault()
clients: set[WebSocket] = set()
FEATURES = ["ask", "voice_ask"]  # lets the app tell when the hub is too old for a feature
brain_lock = asyncio.Lock()  # one capture at a time, so two never load models at once
tool_schema: list[dict] = []


# ---------- pairing: self-signed TLS cert + token, shown as a QR code ----------
def lan_ip() -> str:
    if os.environ.get("HUB_HOST"):
        return os.environ["HUB_HOST"]
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))  # no packet is sent; just picks the LAN interface
        return s.getsockname()[0]
    finally:
        s.close()


def ensure_cert(ip: str):
    if CERT.exists() and KEY.exists():
        return
    key = ec.generate_private_key(ec.SECP256R1())
    name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "pendant-hub")])
    now = dt.datetime.now(dt.timezone.utc)
    cert = (
        x509.CertificateBuilder().subject_name(name).issuer_name(name).public_key(key.public_key())
        .serial_number(x509.random_serial_number()).not_valid_before(now).not_valid_after(now + dt.timedelta(days=3650))
        .add_extension(x509.SubjectAlternativeName([x509.DNSName("pendant-hub"), x509.IPAddress(ipaddress.ip_address(ip))]), False)
        .sign(key, hashes.SHA256())
    )
    KEY.write_bytes(key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()))
    KEY.chmod(0o600)
    CERT.write_bytes(cert.public_bytes(serialization.Encoding.PEM))


def pairing_payload(ip: str) -> str:
    if not TOKEN.exists():
        TOKEN.write_text(secrets.token_urlsafe(24))
        TOKEN.chmod(0o600)
    cert = x509.load_pem_x509_certificate(CERT.read_bytes())
    fp = hashlib.sha256(cert.public_bytes(serialization.Encoding.DER)).hexdigest()
    return json.dumps({"url": f"wss://{ip}:{PORT}/ws", "token": TOKEN.read_text().strip(), "fp": fp})


# ---------- messaging ----------
async def broadcast(msg: dict):
    data = json.dumps(msg)
    for ws in list(clients):
        try:
            await ws.send_text(data)
        except Exception:
            clients.discard(ws)


async def run_action(action: dict):
    try:
        action["result"] = await asyncio.to_thread(FUNCTIONS[action["tool"]], **action["args"])
        action["status"] = "done"
    except Exception as e:
        action["result"] = {"error": str(e)}
        action["status"] = "failed"
    vault.save_action(action)
    await broadcast({"type": "action", "action": action})
    await broadcast({"type": "haptic", "pattern": "done" if action["status"] == "done" else "error"})


async def handle_capture(msg: dict):
    eid = msg.get("id") or uuid.uuid4().hex
    audio = base64.b64decode(msg["audio"]) if msg.get("audio") else b""
    image = base64.b64decode(msg["image"]) if msg.get("image") else b""
    # voice is transcribed in memory and only the text is kept; raw audio is never written to disk
    if image:
        vault.save_media(eid, "jpg", image)

    async with brain_lock:
        await broadcast({"type": "status", "id": eid, "stage": "understanding"})
        transcript = msg.get("text", "")
        if audio and not transcript:
            transcript = await asyncio.to_thread(brain.transcribe, audio)
        if not image and brain.is_snapshot_command(transcript):
            # voice command: ask the pendant (through the phone) to take a photo; the photo arrives as a new capture
            await broadcast({"type": "command", "cmd": "snapshot", "heard": transcript})
            await broadcast({"type": "status", "id": eid, "stage": "idle"})
            return
        caption = await asyncio.to_thread(brain.describe, image) if image else ""

        await broadcast({"type": "status", "id": eid, "stage": "thinking"})
        calls, reply = await asyncio.to_thread(brain.propose, transcript, caption, tool_schema)
    entry = vault.add_entry({"id": eid, "ts": msg.get("ts") or time.time(), "transcript": transcript,
                             "caption": caption, "has_image": bool(image), "reply": reply})
    await broadcast({"type": "entry", "entry": vault.with_thumb(entry)})

    for name, args in calls:
        if name not in FUNCTIONS:
            continue
        action = vault.add_action(eid, name, args, POLICY[name])
        if action["policy"] == "auto":
            await run_action(action)
        else:
            await broadcast({"type": "action", "action": action})
            await broadcast({"type": "haptic", "pattern": "nudge"})
    await broadcast({"type": "status", "id": eid, "stage": "idle"})


async def handle_ask(ws: WebSocket, msg: dict):
    """Ask Pendant: answer one question about the user's own activity, replying only to the asking phone."""
    question = str(msg.get("q", ""))[:500]
    async with brain_lock:  # shares the models with capture processing, one at a time
        if msg.get("audio"):  # spoken question: transcribed here, audio is never stored
            pcm = base64.b64decode(msg["audio"])[: 16000 * 2 * 30]  # at most 30 s
            question = (await asyncio.to_thread(brain.transcribe_pcm16, pcm))[:500]
            try:
                await ws.send_text(json.dumps({"type": "heard", "id": msg.get("id"), "text": question}))
            except Exception:
                return
        if not question:
            text = "Sorry, I didn't catch that. Try again a little closer to the phone."
        elif brain.is_snapshot_command(question):
            await broadcast({"type": "command", "cmd": "snapshot", "heard": question})
            text = "📸 Taking a snapshot with your pendant. It will appear in Memory in a few seconds."
        else:
            text = await asyncio.to_thread(chat.answer, question, msg.get("history") or [], vault.actions(), vault.entries())
    try:
        await ws.send_text(json.dumps({"type": "answer", "id": msg.get("id"), "text": text}))
    except Exception:
        pass


async def decide(action_id: str, approve: bool):
    action = vault.action(action_id)
    if not action or action["status"] != "pending":
        return
    if approve:
        await run_action(action)
    else:
        action["status"] = "dismissed"
        vault.save_action(action)
        await broadcast({"type": "action", "action": action})


@app.websocket("/ws")
async def ws_endpoint(ws: WebSocket):
    if ws.query_params.get("token") != TOKEN.read_text().strip():
        await ws.close(code=4401)
        return
    await ws.accept()
    clients.add(ws)
    await ws.send_text(json.dumps({"type": "state", "features": FEATURES,
                                   "entries": [vault.with_thumb(e) for e in vault.entries()], "actions": vault.actions()}))
    try:
        while True:
            msg = json.loads(await ws.receive_text())
            kind = msg.get("type")
            if kind == "capture":
                asyncio.create_task(handle_capture(msg))
            elif kind in ("approve", "dismiss"):
                await decide(msg["action_id"], kind == "approve")
            elif kind == "ask":
                asyncio.create_task(handle_ask(ws, msg))
            elif kind == "search":
                await ws.send_text(json.dumps({"type": "search", "q": msg["q"], "entries": [vault.with_thumb(e) for e in vault.search(msg["q"])]}))
            elif kind == "panic_wipe":
                vault.panic_wipe()
                await broadcast({"type": "state", "entries": [], "actions": []})
    except WebSocketDisconnect:
        pass
    finally:
        clients.discard(ws)


@app.get("/health")
def health():
    return {"ok": True, "entries": len(vault.entries())}


async def prune_loop():
    while True:
        vault.prune_media()
        await asyncio.sleep(600)


@app.on_event("startup")
async def startup():
    global tool_schema
    tools = mcp.list_tools()
    tools = await tools if inspect.isawaitable(tools) else tools
    tool_schema = [{"type": "function", "function": {"name": t.name, "description": t.description,
                                                     "parameters": t.input_schema if hasattr(t, "input_schema") else t.inputSchema}}
                   for t in tools]
    asyncio.create_task(prune_loop())


def main():
    ip = lan_ip()
    ensure_cert(ip)
    payload = pairing_payload(ip)
    qr = qrcode.QRCode(border=1)
    qr.add_data(payload)
    qr.print_ascii(invert=True)
    qrcode.make(payload).save(VAULT_DIR / "pairing.png")
    print(f"\nPendant Home Hub on wss://{ip}:{PORT}/ws  (vault: {VAULT_DIR})")
    print(f"Pairing QR also saved to {VAULT_DIR / 'pairing.png'}")
    print(f"Models: Ollama at {os.environ.get('OLLAMA_HOST', 'http://localhost:11434')} (set OLLAMA_HOST to use your own model server)")
    print("If the phone can't connect:\n"
          f"  - phone and this laptop on the same Wi-Fi/hotspot, and the phone can open https://{ip}:{PORT}/health\n"
          f"  - firewall allows port {PORT} (Linux: sudo ufw allow {PORT})\n"
          "  - wrong network picked? restart with HUB_HOST=<this laptop's IP> and re-pair the hub in the app\n")
    uvicorn.run(app, host="0.0.0.0", port=PORT, ssl_certfile=str(CERT), ssl_keyfile=str(KEY), log_level="warning")


if __name__ == "__main__":
    main()
