"""Encrypted MQTT link shared by the laptop sensor (and tests).
Payload format everywhere: nonce(12) | AES-256-GCM ciphertext | tag(16)."""
import json
import os

import paho.mqtt.client as mqtt
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

from pendant.pair import load

CHUNK = 32 * 1024  # capture parts are split so any broker accepts them


class Link:
    def __init__(self, on_message):
        cfg = load()
        self.topic = cfg["topic"]
        self.aes = AESGCM(bytes.fromhex(cfg["key"]))
        self.on_message = on_message  # (subtopic, plaintext bytes)
        self.client = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2, client_id=f"laptop-{os.urandom(4).hex()}")
        self.client.on_connect = lambda c, u, f, rc, p: c.subscribe([(f"{self.topic}/ev", 1), (f"{self.topic}/cmd", 1)])
        self.client.on_message = self._recv
        self.client.connect_async(cfg["broker"], cfg["port"], 30)
        self.client.loop_start()

    def seal(self, data: bytes) -> bytes:
        nonce = os.urandom(12)
        return nonce + self.aes.encrypt(nonce, data, None)

    def open(self, blob: bytes) -> bytes | None:
        try:
            return self.aes.decrypt(blob[:12], blob[12:], None)
        except Exception:
            return None  # not ours / tampered

    def _recv(self, c, u, m):
        data = self.open(m.payload)
        if data is not None:
            self.on_message(m.topic.rsplit("/", 1)[1], data)

    def publish(self, sub: str, obj: dict):
        self.client.publish(f"{self.topic}/{sub}", self.seal(json.dumps(obj).encode()), qos=1)

    def send_capture(self, cid: str, parts: dict[str, bytes], progress=None):
        """parts: {"audio": mu-law bytes, "image": jpeg bytes}. Each chunk = header json + \\n + bytes."""
        names = [k for k, v in parts.items() if v]
        total, sent = sum(len(parts[k]) for k in names), 0
        for name in names:
            blob = parts[name]
            n = (len(blob) + CHUNK - 1) // CHUNK
            for i in range(n):
                head = json.dumps({"id": cid, "part": name, "seq": i, "total": n, "parts": names}).encode()
                piece = blob[i * CHUNK:(i + 1) * CHUNK]
                self.client.publish(f"{self.topic}/cap", self.seal(head + b"\n" + piece), qos=1).wait_for_publish(15)
                sent += len(piece)
                if progress:
                    progress(sent, total)
