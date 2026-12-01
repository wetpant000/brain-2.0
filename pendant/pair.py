"""Pendant pairing: one AES-256 key + a random private MQTT topic, shared by
the Wokwi firmware, the laptop sensor and the phone app.

Run:  .venv/bin/python -m pendant.pair
 - prints the QR code the phone scans ("Pair pendant")
 - writes pendant/wokwi/build/sketch.ino with the key filled in (paste it into Wokwi)
"""
import json
import os
import secrets
from pathlib import Path

import qrcode

VAULT_DIR = Path(os.environ.get("PENDANT_VAULT", Path.home() / "pendant-vault"))
CONFIG = VAULT_DIR / "pendant.json"
WOKWI = Path(__file__).parent / "wokwi"
BROKER, PORT = "broker.hivemq.com", 1883


def load() -> dict:
    if not CONFIG.exists():
        VAULT_DIR.mkdir(parents=True, exist_ok=True)
        CONFIG.write_text(json.dumps({
            "broker": BROKER, "port": PORT,
            "topic": f"pendant/{secrets.token_hex(8)}",
            "key": secrets.token_hex(32),
        }))
        CONFIG.chmod(0o600)
    return json.loads(CONFIG.read_text())


def main():
    cfg = load()
    key_c = ", ".join(f"0x{cfg['key'][i:i + 2]}" for i in range(0, 64, 2))
    sketch = (WOKWI / "sketch.template.ino").read_text()
    sketch = sketch.replace("@BROKER@", cfg["broker"]).replace("@TOPIC@", cfg["topic"]).replace("@KEY@", key_c)
    (WOKWI / "build").mkdir(exist_ok=True)
    (WOKWI / "build" / "sketch.ino").write_text(sketch)

    payload = json.dumps({"pendant": f"tcp://{cfg['broker']}:{cfg['port']}", "topic": cfg["topic"], "key": cfg["key"]})
    qr = qrcode.QRCode(border=1)
    qr.add_data(payload)
    qr.print_ascii(invert=True)
    qrcode.make(payload).save(VAULT_DIR / "pendant-pairing.png")
    print(f"\nPendant topic: {cfg['topic']}  (broker {cfg['broker']})")
    print(f"Phone: scan this QR in 'Pair pendant'  (also saved to {VAULT_DIR / 'pendant-pairing.png'})")
    print(f"Wokwi: paste {WOKWI / 'build' / 'sketch.ino'}, {WOKWI / 'diagram.json'} and {WOKWI / 'libraries.txt'}")


if __name__ == "__main__":
    main()
