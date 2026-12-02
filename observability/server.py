"""Brain 2.0 observability service, separate from the phone app, the pendant and the Home Hub.

The hub sends one event per real request it handles (type, time, outcome, latency, device; never user
content). This service stores them in SQLite and computes every number on the dashboard from those
stored events: nothing is hardcoded, entered by hand or simulated.

Run:  ./run-observability.sh        Dashboard: http://<this laptop's IP>:9100
"""
import asyncio
import json
import math
import os
import secrets
import socket
import sqlite3
import time
from collections import defaultdict
from pathlib import Path

import uvicorn
from fastapi import FastAPI, HTTPException, Request
from fastapi.responses import FileResponse, HTMLResponse, PlainTextResponse, StreamingResponse

DIR = Path(os.environ.get("OBSERVE_DIR", Path.home() / ".pendant-observe"))
DIR.mkdir(parents=True, exist_ok=True)
TOKEN_FILE = DIR / "ingest.token"
if not TOKEN_FILE.exists():
    TOKEN_FILE.write_text(secrets.token_urlsafe(24))
    TOKEN_FILE.chmod(0o600)
TOKEN = TOKEN_FILE.read_text().strip()
PORT = int(os.environ.get("OBSERVE_PORT", 9100))
ACTIVE_WINDOW = 5 * 60          # a device counts as active if it made a request in the last 5 minutes
HUB_TIMEOUT = 20                # no heartbeat for this long = hub down
NOT_REQUESTS = {"disconnect"}   # lifecycle events shown in the log but not counted as requests

db = sqlite3.connect(DIR / "events.db", check_same_thread=False)
db.executescript("""
create table if not exists events(ts real, kind text, ok integer, latency_ms real, client text, detail text);
create index if not exists events_ts on events(ts);
""")
db.execute("delete from events where ts < ?", (time.time() - 7 * 86400,))
db.commit()
hub = {"last": 0.0, "data": {}}

app = FastAPI(title="Brain 2.0 observability")
DASHBOARD = (Path(__file__).parent / "dashboard.html").read_text()
LOGO = Path(__file__).resolve().parent.parent / "docs" / "brand" / "brain-2.0-logo.jpg"


@app.post("/ingest")
async def ingest(request: Request):
    """Events and heartbeats from the Home Hub (token from ~/.pendant-observe/ingest.token)."""
    if request.headers.get("authorization") != f"Bearer {TOKEN}":
        raise HTTPException(401, "bad ingest token")
    body = await request.json()
    rows = [(float(e["ts"]), str(e["kind"])[:40], 1 if e.get("ok", True) else 0, e.get("latency_ms"),
             str(e.get("client", ""))[:80], str(e.get("detail", ""))[:200]) for e in body.get("events") or []]
    if rows:
        db.executemany("insert into events values (?,?,?,?,?,?)", rows)
        db.commit()
    if body.get("heartbeat"):
        hub.update(last=time.time(), data=body["heartbeat"])
    return {"stored": len(rows)}


def pct(values: list, p: float):
    if not values:
        return None
    s = sorted(values)
    return round(s[max(0, math.ceil(p / 100 * len(s)) - 1)], 1)


def avg(values: list):
    return round(sum(values) / len(values), 1) if values else None


def metrics(window_min: int = 30) -> dict:
    """Everything the dashboard shows, computed from the stored events."""
    now = time.time()
    first_minute = (int(now // 60) - window_min + 1) * 60
    rows = db.execute("select ts, kind, ok, latency_ms, client, detail from events where ts >= ? order by ts",
                      (min(first_minute, now - ACTIVE_WINDOW),)).fetchall()
    in_window = [r for r in rows if r[0] >= first_minute]
    reqs = [r for r in in_window if r[1] not in NOT_REQUESTS]

    series = [{"t": first_minute + i * 60, "requests": 0, "errors": 0, "lat": []} for i in range(window_min)]
    for ts, kind, ok, lat, _, _ in reqs:
        b = series[min(window_min - 1, int((ts - first_minute) // 60))]
        b["requests"] += 1
        b["errors"] += 0 if ok else 1
        if lat is not None:
            b["lat"].append(lat)
    for b in series:
        b["avg_ms"], b["p95_ms"] = avg(b["lat"]), pct(b["lat"], 95)
        del b["lat"]

    lat_all = [r[3] for r in reqs if r[3] is not None]
    errors = sum(1 for r in reqs if not r[2])
    last_min = [r for r in reqs if r[0] >= now - 60]

    by_kind = defaultdict(lambda: {"count": 0, "errors": 0, "lat": []})
    for _, kind, ok, lat, _, _ in reqs:
        k = by_kind[kind]
        k["count"] += 1
        k["errors"] += 0 if ok else 1
        if lat is not None:
            k["lat"].append(lat)
    kinds = sorted(({"kind": k, "count": v["count"], "errors": v["errors"], "avg_ms": avg(v["lat"]),
                     "p95_ms": pct(v["lat"], 95)} for k, v in by_kind.items()), key=lambda x: -x["count"])

    # devices: phones currently connected to the hub (from its heartbeat) + anything that made requests recently
    hub_up = now - hub["last"] < HUB_TIMEOUT
    devices = {}
    for c in (hub["data"].get("connected") or []) if hub_up else []:
        devices[c["device"]] = {"device": c["device"], "connected": True, "since": c.get("since"), "last_seen": now, "requests": 0}
    for ts, kind, ok, _, client, detail in rows:
        if ts < now - ACTIVE_WINDOW or kind in NOT_REQUESTS or not client:
            continue
        d = devices.setdefault(client, {"device": client, "connected": False, "since": None, "last_seen": ts, "requests": 0})
        d["last_seen"] = max(d["last_seen"], ts)
        d["requests"] += 1
        if kind == "capture" and ok and ("voice" in detail or "photo" in detail):  # the pendant took part in this capture
            p = devices.setdefault("Pendant (via phone)", {"device": "Pendant (via phone)", "connected": False,
                                                           "since": None, "last_seen": ts, "requests": 0})
            p["last_seen"] = max(p["last_seen"], ts)
            p["requests"] += 1

    recent = db.execute("select ts, kind, ok, latency_ms, client, detail from events order by ts desc limit 40").fetchall()
    total = db.execute("select count(*), sum(1 - ok) from events where kind not in ('disconnect')").fetchone()
    return {
        "now": now, "window_min": window_min,
        "requests_per_min": len(last_min),
        "requests_window": len(reqs),
        "errors_window": errors,
        "error_rate": round(100 * errors / len(reqs), 1) if reqs else 0.0,
        "avg_latency_ms": avg(lat_all), "p95_latency_ms": pct(lat_all, 95),
        "active_devices": len(devices), "devices": sorted(devices.values(), key=lambda d: -d["last_seen"]),
        "series": series, "kinds": kinds,
        "hub": {"up": hub_up, "last_heartbeat_s": round(now - hub["last"], 1) if hub["last"] else None, **hub["data"]},
        "recent": [{"ts": r[0], "kind": r[1], "ok": bool(r[2]), "latency_ms": r[3], "client": r[4], "detail": r[5]} for r in recent],
        "totals": {"requests": total[0] or 0, "errors": total[1] or 0},
    }


@app.get("/", response_class=HTMLResponse)
def dashboard():
    return DASHBOARD


@app.get("/logo.jpg")
def logo():
    return FileResponse(LOGO, media_type="image/jpeg")


@app.get("/api/metrics")
def api_metrics(window: int = 30):
    return metrics(max(5, min(window, 240)))


@app.get("/api/stream")
async def stream(request: Request, window: int = 30):
    """Server-sent events: fresh metrics every 2 seconds."""
    async def gen():
        while not await request.is_disconnected():
            yield f"data: {json.dumps(metrics(max(5, min(window, 240))))}\n\n"
            await asyncio.sleep(2)
    return StreamingResponse(gen(), media_type="text/event-stream", headers={"Cache-Control": "no-cache"})


@app.get("/metrics", response_class=PlainTextResponse)
def prometheus():
    """The same data in Prometheus format, so Grafana or Prometheus can scrape it too."""
    m = metrics(30)
    lines = ["# HELP brain2_requests_total Requests handled by the Home Hub (all time).",
             "# TYPE brain2_requests_total counter"]
    for kind, ok, n in db.execute("select kind, ok, count(*) from events where kind != 'disconnect' group by kind, ok"):
        lines.append(f'brain2_requests_total{{kind="{kind}",outcome="{"ok" if ok else "error"}"}} {n}')
    lines += [
        "# TYPE brain2_requests_per_minute gauge", f"brain2_requests_per_minute {m['requests_per_min']}",
        "# TYPE brain2_error_rate_percent gauge", f"brain2_error_rate_percent {m['error_rate']}",
        "# TYPE brain2_latency_avg_ms gauge", f"brain2_latency_avg_ms {m['avg_latency_ms'] or 0}",
        "# TYPE brain2_latency_p95_ms gauge", f"brain2_latency_p95_ms {m['p95_latency_ms'] or 0}",
        "# TYPE brain2_active_devices gauge", f"brain2_active_devices {m['active_devices']}",
        "# TYPE brain2_hub_up gauge", f"brain2_hub_up {1 if m['hub']['up'] else 0}",
    ]
    return "\n".join(lines) + "\n"


def lan_ip() -> str:
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))
        return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        s.close()


if __name__ == "__main__":
    ip = lan_ip()
    print(f"\nBrain 2.0 observability dashboard: http://{ip}:{PORT}  (also http://localhost:{PORT})")
    print(f"Prometheus metrics: http://{ip}:{PORT}/metrics")
    print(f"Hub on another laptop? Start it with OBSERVE_URL=http://{ip}:{PORT} OBSERVE_TOKEN={TOKEN}\n")
    uvicorn.run(app, host="0.0.0.0", port=PORT, log_level="warning")
