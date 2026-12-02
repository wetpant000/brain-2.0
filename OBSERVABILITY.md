# Observability dashboard (wHACKiest Brownie Challenge 3)

A separate service that shows, live, what the Pendant MCP system is doing: request traffic, errors, latency and
active devices. It is its own component (folder `observability/`, port 9100, its own install list and run script),
separate from the phone app, the pendant and the Home Hub.

```
Phone app ──► Home Hub ──(1 event per real request: type, time, ok/error, latency, device)──► Observability service
                         (sent in the background; the hub keeps working if the dashboard is down)   SQLite + live dashboard
                                                                                                    http://<ip>:9100
```

## What it shows

| Requirement | On the dashboard | Where it comes from |
|---|---|---|
| Request traffic | **Requests / minute** tile + per-minute bar chart | every message the hub handles: capture, approve, dismiss, ask, search, connect, panic wipe, `/health` |
| Error monitoring | **Errors** tile with **error rate %**, red bars, error tags in the log | real failures: a tool that failed, approving a missing action, a malformed message, a device with the wrong pairing token, a phone that left before its answer, any exception |
| Latency | **Average** and **P95** tiles + per-minute latency chart, per request type | measured around each request inside the hub (e.g. a voice capture includes transcription and the AI) |
| Active users/devices | **Active devices** tile + list | phones connected to the hub right now, anything that made a request in the last 5 minutes, and the pendant when one of its captures arrived |
| Overall health | **Home Hub health** card | heartbeat every 5 s: up/down, uptime, Ollama reachable, AI busy/idle, memory, CPU load |
| Live activity | **Live request log** | the last 40 events, newest first; new rows flash |

The page updates itself every 2 seconds (server-sent events). Nothing is hardcoded, typed in or simulated: every
number is computed from the stored events. Events contain **no user content** (no transcripts, amounts or photos).
The same data is available in Prometheus format at `/metrics`, so Grafana or Prometheus can scrape it too.

## Run it

Same laptop as the hub (simplest):
```bash
pip install -r requirements-observability.txt   # already included if you installed requirements-hub.txt
./run-observability.sh                           # terminal 1 → prints http://<ip>:9100
./run-hub.sh                                     # terminal 2 (restart it if it was already running)
```
The hub finds the dashboard and its token automatically when both run on the same laptop.

Dashboard on a different machine: start `./run-observability.sh` there; it prints the exact line to use on the
hub laptop, e.g. `OBSERVE_URL=http://192.168.43.30:9100 OBSERVE_TOKEN=... ./run-hub.sh`.

Judges open `http://<laptop-ip>:9100` in any browser on the same network (or the laptop's own browser).

## Judge demo: 5 actions, each visible on the dashboard

| # | Judge does | Dashboard shows |
|---|---|---|
| 1 | Double-tap the pendant and say *"Remind me to call mom tomorrow at 7 pm"* | a `capture` request (a few seconds of latency), the pendant appears in Active devices |
| 2 | Tap **Approve** on the card in the app | an `approve` request, `create_calendar_event done` |
| 3 | Ask in the chat: *"What did I spend today?"* | an `ask` request with its latency |
| 4 | Search Memory for *"mom"* | a fast `search` request |
| 5 | Say or tap **Take snapshot** | an `ask`/`capture` request for the command and then a photo `capture` |

To show error monitoring with a real error: open `https://<hub-ip>:8443/ws` from another device without pairing,
or stop Ollama (`systemctl stop ollama`) and make a capture: the error count, error rate and red log rows update
within seconds. Start Ollama again afterwards.

## Files

- `observability/server.py`: ingest endpoint, SQLite store (7 days), metric calculations, SSE stream, `/metrics`
- `observability/dashboard.html`: the dashboard (no external scripts; works offline; light and dark mode)
- `hub/telemetry.py`: the hub's event queue and background sender (+ 5 s heartbeat)
- data: `~/.pendant-observe/events.db`, token: `~/.pendant-observe/ingest.token`
