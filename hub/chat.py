"""Ask Pendant: answer questions about the user's own activity, from the encrypted vault only.

Code does the parts a small model gets wrong: the time window ("today", "this week"), picking the
relevant records, and every total (money, calories, counts). Qwen only phrases the answer from those
facts and is told to say when something isn't in the records.
"""
import re
from collections import defaultdict
from datetime import datetime, timedelta

import ollama

from hub import brain

STOP = set("a an the i me my mine we our you your is are was were be been do did does done what which who whom when where "
           "why how much many any some of on in at to for from with and or about have has had this that these those it its "
           "there today yesterday week month tell show give list all please can could would should will".split())


def window(q: str, now: datetime) -> tuple[datetime, datetime, str]:
    """Time range the question is about; defaults to everything."""
    day = now.replace(hour=0, minute=0, second=0, microsecond=0)
    ql = q.lower()
    if "yesterday" in ql:
        return day - timedelta(days=1), day, "yesterday"
    if "today" in ql or "tonight" in ql or "this morning" in ql:
        return day, day + timedelta(days=1), "today"
    if "last week" in ql or "past week" in ql or "last 7 days" in ql or "this week" in ql:
        return day - timedelta(days=6), day + timedelta(days=1), "the last 7 days"
    if "this month" in ql or "month" in ql:
        return day.replace(day=1), day + timedelta(days=1), "this month"
    return datetime.min, datetime.max, "everything recorded so far"


def _t(ts: float) -> datetime:
    return datetime.fromtimestamp(ts)


def _when(iso: str) -> str:
    """'2026-12-02T16:00' -> 'Wed 2 Dec, 4:00 PM'"""
    try:
        d = datetime.fromisoformat(str(iso)[:16])
        return f"{d:%a} {d.day} {d:%b}, {d:%I:%M %p}".replace(", 0", ", ")
    except ValueError:
        return str(iso)


def _line(a: dict) -> str:
    """One activity as a short factual line."""
    g, t = a["args"], a["tool"]
    when = f"{_t(a['ts']):%a %d %b %H:%M}"
    state = {"done": "", "pending": " (waiting for approval)", "dismissed": " (dismissed)", "failed": " (failed)"}.get(a["status"], "")
    if t == "create_calendar_event":
        return f"[{when}] calendar event '{g.get('title')}' on {_when(g.get('start', ''))}" \
               f"{' at ' + g['location'] if g.get('location') else ''}{state}"
    if t == "add_task":
        return f"[{when}] task '{g.get('title')}'{' due ' + g['due'] if g.get('due') else ''}{state}"
    if t == "append_note":
        return f"[{when}] note: {g.get('text', '')[:160]}{state}"
    if t == "log_expense":
        return f"[{when}] expense: Rs {g.get('amount')} at {g.get('merchant')} ({g.get('category', 'other')}){state}"
    if t == "log_meal":
        tot = (a.get("result") or {}).get("total", {})
        meal = (a.get("result") or {}).get("meal", "")
        return f"[{when}] {meal or 'meal'}: {', '.join(g.get('items', []))}, about {tot.get('kcal', '?')} kcal" \
               f"{', Rs ' + str(g['amount']) if g.get('amount') else ''}{state}"
    return f"[{when}] {t}{state}"


def facts(actions: list, entries: list, start: datetime, end: datetime, now: datetime) -> list[str]:
    """Totals computed in code so the model never has to add numbers."""
    done = [a for a in actions if a["status"] == "done" and start <= _t(a["ts"]) < end]
    spend, kcal, macros = defaultdict(float), 0.0, defaultdict(float)
    for a in done:
        if a["tool"] == "log_expense":
            spend[a["args"].get("category", "other") or "other"] += float(a["args"].get("amount") or 0)
        if a["tool"] == "log_meal":
            if a["args"].get("amount"):
                spend["food"] += float(a["args"]["amount"])
            tot = (a.get("result") or {}).get("total", {})
            kcal += float(tot.get("kcal") or 0)
            for k in ("protein", "carbs", "fat"):
                macros[k] += float(tot.get(k) or 0)
    out = [f"Total spent: Rs {sum(spend.values()):.2f}" + (" (" + ", ".join(f"{k} Rs {v:.2f}" for k, v in sorted(spend.items(), key=lambda kv: -kv[1])) + ")" if spend else "")]
    if kcal:
        out.append(f"Calories eaten: about {kcal:.0f} kcal (protein {macros['protein']:.0f} g, carbs {macros['carbs']:.0f} g, fat {macros['fat']:.0f} g); estimates")
    counts = defaultdict(int)
    for a in done:
        counts[a["tool"]] += 1
    names = {"create_calendar_event": "calendar events added", "add_task": "tasks created", "append_note": "notes saved",
             "log_expense": "expenses logged", "log_meal": "meals logged"}
    out.append("Counts: " + (", ".join(f"{counts[k]} {v}" for k, v in names.items() if counts[k]) or "no completed activities"))
    out.append(f"Moments captured: {sum(1 for e in entries if start <= _t(e['ts']) < end)}")
    pending = [a for a in actions if a["status"] == "pending"]
    if pending:
        out.append(f"Waiting for approval right now: {len(pending)}")
    upcoming = sorted((a for a in actions if a["tool"] == "create_calendar_event" and a["status"] in ("done", "pending")
                       and str(a["args"].get("start", "")) >= now.strftime("%Y-%m-%dT%H:%M")),
                      key=lambda a: a["args"].get("start", ""))
    if upcoming:
        out.append("Upcoming events: " + "; ".join(f"'{a['args'].get('title')}' on {_when(a['args'].get('start', ''))}"
                                                     + (" (not approved yet)" if a["status"] == "pending" else "") for a in upcoming[:5]))
    return out


def relevant(q: str, actions: list, entries: list, start: datetime, end: datetime, limit: int = 40) -> list[str]:
    """Records in the window, those sharing words with the question first."""
    words = {w for w in re.findall(r"[a-z0-9]+", q.lower()) if w not in STOP and len(w) > 2}
    rows = [(a["ts"], _line(a)) for a in actions if start <= _t(a["ts"]) < end]
    rows += [(e["ts"], f"[{_t(e['ts']):%a %d %b %H:%M}] said: \"{e['transcript']}\"") for e in entries
             if e.get("transcript") and start <= _t(e["ts"]) < end]
    rows += [(e["ts"], f"[{_t(e['ts']):%a %d %b %H:%M}] photo: {e['caption'].split('Text in image:')[-1].strip()[:160]}")
             for e in entries if e.get("has_image") and e.get("caption") and start <= _t(e["ts"]) < end]
    score = lambda line: sum(1 for w in words if w in line.lower())
    rows.sort(key=lambda r: (-score(r[1]), -r[0]))
    picked = rows[:limit]
    picked.sort(key=lambda r: r[0])
    return [line for _, line in picked]


def answer(question: str, history: list, actions: list, entries: list, now: datetime | None = None) -> str:
    now = now or datetime.now()
    start, end, label = window(question, now)
    if label.startswith("everything"):  # a follow-up like "and on what?" keeps the previous question's time range
        for turn in reversed(history or []):
            if turn.get("role") == "user":
                start, end, label = window(str(turn.get("text", "")), now)
                break
    fact_lines = facts(actions, entries, start, end, now)
    records = relevant(question, actions, entries, start, end)
    context = (f"Now: {now:%A %d %B %Y %H:%M}. The question is about: {label}.\n\n"
               "Totals (already calculated, use these numbers exactly):\n- " + "\n- ".join(fact_lines) +
               "\n\nRecords:\n" + ("\n".join(records) if records else "(no records in this period)"))
    system = ("You are Pendant, a private assistant answering questions about the user's own captured activity. "
              "Use ONLY the totals and records given. Never invent events, amounts or foods. If the answer is not "
              "there, say you don't have that in their records. Use the totals as written; do not add numbers yourself. "
              "Answer in 1-4 short sentences or a short list. Write money as ₹. Speak to the user as 'you'.")
    messages = [{"role": "system", "content": system}]
    for turn in history[-4:]:  # short memory for follow-up questions
        if turn.get("role") in ("user", "assistant") and turn.get("text"):
            messages.append({"role": turn["role"], "content": str(turn["text"])[:500]})
    messages.append({"role": "user", "content": f"{context}\n\nQuestion: {question}"})
    try:
        r = ollama.chat(model=brain.LLM, messages=messages, options={**brain.LLM_OPTS, "num_predict": 220}, keep_alive=brain.LLM_KEEP)
        text = (r.message.content or "").strip()
        if text:
            return re.sub(r"\bRs\.? ?(?=\d)", "₹", text)
    except Exception:
        pass
    # no model available: the computed totals are still a useful answer
    return re.sub(r"\bRs\.? ?(?=\d)", "₹", f"Here's what I have for {label}:\n- " + "\n- ".join(fact_lines))
