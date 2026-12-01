"""Laptop = the pendant's camera + microphone during simulation.

The Wokwi ESP32-S3 (pendant controls) sends:
  tap   -> record your voice until you stop talking (no photo; only the text is kept)
  photo -> take one JPEG snapshot
Both go to the phone over the encrypted MQTT link. No video: only still snapshots.

Window keys (fallback if Wokwi is not running): SPACE = voice (text only), P = photo only, Q = quit.
"""
import json
import subprocess
import threading
import time
import uuid

import cv2
import numpy as np

from pendant.link import Link

MAX_REC, SILENCE_STOP = 10.0, 1.2


def mulaw_encode(pcm: np.ndarray) -> bytes:
    """16-bit PCM -> 8-bit G.711 mu-law (half the bytes)."""
    x = pcm.astype(np.int32)
    sign = np.where(x < 0, 0x80, 0)
    x = np.minimum(np.abs(x), 32635) + 0x84
    exponent = np.floor(np.log2(x)).astype(np.int32) - 7
    mantissa = (x >> (exponent + 3)) & 0x0F
    return (~(sign | (exponent << 4) | mantissa) & 0xFF).astype(np.uint8).tobytes()


def mic_chunks():
    """100 ms blocks of 16 kHz mono 16-bit audio. Uses sounddevice (Windows, macOS, Linux with PortAudio),
    else Linux `arecord`. The generator's cleanup stops the recording when the caller breaks out."""
    try:
        import sounddevice as sd
        with sd.InputStream(samplerate=16000, channels=1, dtype="int16", blocksize=1600) as stream:
            while True:
                block, _ = stream.read(1600)
                yield block[:, 0].copy()
    except (ImportError, OSError):
        proc = subprocess.Popen(["arecord", "-q", "-f", "S16_LE", "-r", "16000", "-c", "1", "-t", "raw"], stdout=subprocess.PIPE)
        try:
            while chunk := proc.stdout.read(3200):
                yield np.frombuffer(chunk, np.int16)
        finally:
            proc.terminate()


class Sensor:
    def __init__(self):
        self.kill = False
        self.busy = False
        self.status = "waiting for Wokwi pendant..."
        self.haptic_until, self.haptic_label = 0.0, ""
        self.frame = np.zeros((480, 640, 3), np.uint8)
        self.link = Link(self.on_message)

    def on_message(self, sub: str, data: bytes):
        msg = json.loads(data)
        if sub == "ev":
            ev = msg.get("ev")
            if ev == "state":
                self.kill = msg.get("kill", False)
                if not self.busy:
                    self.status = "pendant online"
            elif ev == "tap":
                self.trigger(with_voice=True)
            elif ev == "photo":  # camera module button: snapshot only
                self.trigger(with_voice=False)
            elif ev == "blocked":
                self.status = "tap ignored: pendant moving (blur filter)"
        elif sub == "cmd" and msg.get("cmd") == "snap":  # voice command "take a snapshot", relayed by the phone
            self.status = "snapshot requested by voice"
            self.trigger(with_voice=False)
        elif sub == "cmd" and msg.get("cmd") == "haptic":
            self.haptic_until, self.haptic_label = time.time() + 0.8, msg.get("pattern", "")

    def trigger(self, with_voice: bool):
        if self.kill or self.busy:
            return
        self.busy = True
        threading.Thread(target=self.capture, args=(with_voice,), daemon=True).start()

    def record_voice(self) -> bytes:
        buf, start, last_voice, heard = bytearray(), time.time(), time.time(), False
        for pcm in mic_chunks():
            if time.time() - start >= MAX_REC or self.kill:
                break
            buf += mulaw_encode(pcm)
            if np.abs(pcm.astype(np.int32)).mean() > 600:
                heard, last_voice = True, time.time()
            self.status = f"listening {time.time() - start:.1f}s" + (" (speech)" if heard else "")
            if heard and time.time() - last_voice > SILENCE_STOP:
                break
        return bytes(buf)

    def capture(self, with_voice: bool):
        self.link.publish("cmd", {"cmd": "rec", "on": True})  # REC privacy LED on the pendant
        try:
            audio = self.record_voice() if with_voice else b""
            if self.kill:  # kill-switch flipped mid-capture: discard everything
                self.status = "capture discarded (kill-switch)"
                return
            image = b""
            if not with_voice:  # voice = text only; snapshots come only from the SNAPSHOT button
                ok, jpg = cv2.imencode(".jpg", cv2.resize(self.frame, (640, 480)), [cv2.IMWRITE_JPEG_QUALITY, 70])
                image = jpg.tobytes() if ok else b""
            self.link.send_capture(uuid.uuid4().hex, {"audio": audio, "image": image},
                                   lambda s, t: setattr(self, "status", f"sending encrypted {100 * s // t}%"))
            self.status = f"sent {(len(audio) + len(image)) // 1024} KB to phone"
        finally:
            self.link.publish("cmd", {"cmd": "rec", "on": False})
            self.busy = False

    def run(self):
        cam = cv2.VideoCapture(0)
        cam.set(cv2.CAP_PROP_FRAME_WIDTH, 640)
        cam.set(cv2.CAP_PROP_FRAME_HEIGHT, 480)
        while True:
            if not self.kill:
                ok, f = cam.read()
                if ok:
                    self.frame = f
            view = np.zeros_like(self.frame) if self.kill else self.frame.copy()
            if time.time() < self.haptic_until:  # mirror the pendant's haptic buzz
                view = np.roll(view, int(8 * np.sin(time.time() * 60)), axis=1)
                cv2.rectangle(view, (0, 0), (view.shape[1] - 1, view.shape[0] - 1), (0, 0, 255), 14)
                cv2.putText(view, f"BZZZ  {self.haptic_label}", (20, view.shape[0] // 2), cv2.FONT_HERSHEY_SIMPLEX, 1.4, (0, 0, 255), 3)
            cv2.putText(view, "KILL-SWITCH: mic + camera OFF" if self.kill else self.status, (12, 30),
                        cv2.FONT_HERSHEY_SIMPLEX, 0.7, (0, 0, 255) if self.kill else (0, 255, 0), 2)
            cv2.putText(view, "Wokwi: DOUBLE-TAP = voice, SNAPSHOT = photo | keys: SPACE, P, Q", (12, view.shape[0] - 14),
                        cv2.FONT_HERSHEY_SIMPLEX, 0.55, (255, 255, 255), 1)
            cv2.imshow("Pendant camera + mic (laptop)", view)
            key = cv2.waitKey(80) & 0xFF  # ~12 fps preview is plenty and keeps CPU low
            if key == ord("q"):
                break
            if key in (ord(" "), ord("p")):
                self.trigger(with_voice=key == ord(" "))
        cam.release()
        cv2.destroyAllWindows()


if __name__ == "__main__":
    Sensor().run()
