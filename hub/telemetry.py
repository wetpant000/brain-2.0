"""Telemetry for the separate observability service (observability/).

The hub records one event per real request it handles: its type, when, whether it succeeded, how long
it took and which device sent it. No user content (transcripts, amounts, photos) ever leaves in an event.
Events are queued and sent in the background, so the hub works normally when the dashboard is down.

OBSERVE_URL (default http://127.0.0.1:9100) and OBSERVE_TOKEN (default: the token file the observability
service writes on this machine) say where to send them. OBSERVE_URL=off disables telemetry.
"""
import asyncio
import os
import time
from collections import deque
from pathlib import Path

import httpx

URL = os.environ.get("OBSERVE_URL", "http://127.0.0.1:9100").rstrip("/")
TOKEN_FILE = Path(os.environ.get("OBSERVE_DIR", Path.home() / ".pendant-observe")) / "ingest.token"
STARTED = time.time()

_pending: deque = deque(maxlen=5000)  # kept while the service is unreachable, oldest dropped first


def _token() -> str:
    if os.environ.get("OBSERVE_TOKEN"):
        return os.environ["OBSERVE_TOKEN"]
    return TOKEN_FILE.read_text().strip() if TOKEN_FILE.exists() else ""


def record(kind: str, ok: bool = True, latency_ms: float | None = None, client: str = "", detail: str = ""):
    """Queue one event. Never raises and never blocks."""
    if URL == "off":
        return
    _pending.append({"ts": time.time(), "kind": kind, "ok": bool(ok),
                     "latency_ms": None if latency_ms is None else round(latency_ms, 1),
                     "client": client, "detail": detail[:200]})


def _rss_mb() -> float | None:
    try:
        for line in Path("/proc/self/status").read_text().splitlines():
            if line.startswith("VmRSS:"):
                return round(int(line.split()[1]) / 1024, 1)
    except OSError:
        pass
    return None


async def run(snapshot):
    """Background loop: send queued events every second and a heartbeat (hub health) every 5 seconds."""
    if URL == "off":
        return
    ollama_host = os.environ.get("OLLAMA_HOST", "http://localhost:11434").rstrip("/")
    ollama_up, last_beat, last_ollama, warned = None, 0.0, 0.0, False
    async with httpx.AsyncClient(timeout=3) as http:
        while True:
            await asyncio.sleep(1)
            now = time.time()
            if now - last_ollama > 15:
                try:
                    ollama_up = (await http.get(ollama_host + "/api/tags", timeout=1.5)).status_code == 200
                except Exception:
                    ollama_up = False
                last_ollama = now
            beat = None
            if now - last_beat > 5:
                beat = {**snapshot(), "uptime_s": int(now - STARTED), "rss_mb": _rss_mb(),
                        "load": round(os.getloadavg()[0], 2) if hasattr(os, "getloadavg") else None,
                        "ollama_up": ollama_up, "observe_backlog": len(_pending)}
            if not _pending and beat is None:
                continue
            batch = [_pending.popleft() for _ in range(min(len(_pending), 500))]
            try:
                r = await http.post(URL + "/ingest", json={"events": batch, "heartbeat": beat},
                                    headers={"Authorization": f"Bearer {_token()}"})
                r.raise_for_status()
                if beat is not None:
                    last_beat = now
                warned = False
            except Exception as e:
                _pending.extendleft(reversed(batch))  # keep them for the next try
                if not warned:
                    print(f"[telemetry] observability service not reachable at {URL} ({type(e).__name__}); will keep retrying")
                    warned = True
