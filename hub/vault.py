"""Encrypted local vault: SQLite timeline + AES-256-GCM encrypted media and text."""
import base64
import io
import json
import os
import shutil
import sqlite3
import time
import uuid
from pathlib import Path

from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from PIL import Image

VAULT_DIR = Path(os.environ.get("PENDANT_VAULT", Path.home() / "pendant-vault"))
MEDIA_DIR = VAULT_DIR / "media"
TOOLS_DIR = VAULT_DIR / "tools"
KEY_FILE = VAULT_DIR / "master.key"
MEDIA_TTL = 24 * 3600

for d in (VAULT_DIR, MEDIA_DIR, TOOLS_DIR):
    d.mkdir(parents=True, exist_ok=True)


class Vault:
    def __init__(self):
        if not KEY_FILE.exists():
            KEY_FILE.write_bytes(AESGCM.generate_key(bit_length=256))
            KEY_FILE.chmod(0o600)
        self.aes = AESGCM(KEY_FILE.read_bytes())
        self._thumbs: dict[str, str | None] = {}
        self.db = sqlite3.connect(VAULT_DIR / "vault.db", check_same_thread=False)
        self.db.executescript(
            "create table if not exists entries(id text primary key, ts real, body blob);"
            "create table if not exists actions(id text primary key, ts real, body blob);"
        )

    # --- encryption: every blob is nonce(12) + ciphertext ---
    def _enc(self, data: bytes) -> bytes:
        nonce = os.urandom(12)
        return nonce + self.aes.encrypt(nonce, data, None)

    def _dec(self, blob: bytes) -> bytes:
        return self.aes.decrypt(blob[:12], blob[12:], None)

    def _put(self, table: str, obj: dict):
        body = self._enc(json.dumps(obj).encode())
        self.db.execute(f"insert or replace into {table} values(?,?,?)", (obj["id"], obj["ts"], body))
        self.db.commit()

    def _all(self, table: str) -> list[dict]:
        rows = self.db.execute(f"select body from {table} order by ts").fetchall()
        return [json.loads(self._dec(r[0])) for r in rows]

    # --- media (raw audio / images), auto-pruned after 24h ---
    def save_media(self, entry_id: str, ext: str, data: bytes):
        (MEDIA_DIR / f"{entry_id}.{ext}.enc").write_bytes(self._enc(data))

    def thumbnail(self, entry_id: str) -> str | None:
        """Small JPEG preview (base64) of a snapshot, only while the raw image still exists (24 h)."""
        path = MEDIA_DIR / f"{entry_id}.jpg.enc"
        if not path.exists():
            self._thumbs.pop(entry_id, None)
            return None
        if entry_id not in self._thumbs:
            im = Image.open(io.BytesIO(self._dec(path.read_bytes()))).convert("RGB")
            im.thumbnail((480, 480))
            buf = io.BytesIO()
            im.save(buf, "JPEG", quality=72)
            self._thumbs[entry_id] = base64.b64encode(buf.getvalue()).decode()
        return self._thumbs[entry_id]

    def with_thumb(self, entry: dict) -> dict:
        return {**entry, "thumb": self.thumbnail(entry["id"])} if entry.get("has_image") else entry

    def prune_media(self) -> int:
        cutoff = time.time() - MEDIA_TTL
        old = [p for p in MEDIA_DIR.glob("*.enc") if p.stat().st_mtime < cutoff]
        for p in old:
            p.unlink()
            self._thumbs.pop(p.name.split(".")[0], None)
        return len(old)

    # --- timeline entries and agent actions ---
    def add_entry(self, entry: dict) -> dict:
        self._put("entries", entry)
        return entry

    def entries(self) -> list[dict]:
        return self._all("entries")

    def add_action(self, entry_id: str, tool: str, args: dict, policy: str) -> dict:
        action = {"id": uuid.uuid4().hex, "ts": time.time(), "entry_id": entry_id, "tool": tool,
                  "args": args, "policy": policy, "status": "pending", "result": None}
        self._put("actions", action)
        return action

    def save_action(self, action: dict):
        self._put("actions", action)

    def action(self, action_id: str) -> dict | None:
        return next((a for a in self._all("actions") if a["id"] == action_id), None)

    def actions(self) -> list[dict]:
        return self._all("actions")

    def search(self, q: str) -> list[dict]:
        q = q.lower()
        return [e for e in self.entries() if q in (e.get("transcript", "") + " " + e.get("caption", "")).lower()]

    def panic_wipe(self):
        """Crypto-shred: destroy the key first, then the data."""
        self.db.close()
        KEY_FILE.unlink(missing_ok=True)
        shutil.rmtree(MEDIA_DIR, ignore_errors=True)
        (VAULT_DIR / "vault.db").unlink(missing_ok=True)
        MEDIA_DIR.mkdir(exist_ok=True)
        self.__init__()
