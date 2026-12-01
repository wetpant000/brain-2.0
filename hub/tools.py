"""Pendant MCP tools: calendar, tasks, notes, expenses, meals (with nutrition estimates).

The hub loads these in-process. Run `python -m hub.tools` to expose the same
tools as a standalone MCP server over stdio (any MCP client can use them).
"""
import csv
import uuid
from datetime import datetime, timedelta
from typing import Literal

from mcp.server.mcpserver import MCPServer

from hub.nutrition import estimate
from hub.vault import TOOLS_DIR

mcp = MCPServer("pendant-tools")

# ask = waits in the Actions tab for approval; auto = runs immediately
POLICY = {"create_calendar_event": "ask", "add_task": "ask", "append_note": "ask", "log_expense": "auto", "log_meal": "auto"}

NOTES = TOOLS_DIR / "pendant_notes.md"
EXPENSES = TOOLS_DIR / "pendant_expenses.csv"
TASKS = TOOLS_DIR / "pendant_tasks.md"
MEALS = TOOLS_DIR / "pendant_meals.csv"
CALENDAR = TOOLS_DIR / "calendar.ics"


@mcp.tool()
def create_calendar_event(title: str, start: str, duration_minutes: int = 60, location: str = "") -> dict:
    """Create a calendar event for a meeting, appointment or commitment the user mentioned.
    start: local date and time in ISO 8601 format, for example 2026-12-02T16:00."""
    begin = datetime.fromisoformat(start).replace(tzinfo=None)  # always local time
    end = begin + timedelta(minutes=int(duration_minutes))
    fmt = "%Y%m%dT%H%M%S"
    event = (
        f"BEGIN:VEVENT\nUID:{uuid.uuid4()}@pendant\nDTSTAMP:{datetime.now():{fmt}}\n"
        f"DTSTART:{begin:{fmt}}\nDTEND:{end:{fmt}}\nSUMMARY:{title}\nLOCATION:{location}\nEND:VEVENT\n"
    )
    body = CALENDAR.read_text() if CALENDAR.exists() else "BEGIN:VCALENDAR\nVERSION:2.0\nPRODID:-//Pendant MCP//EN\nEND:VCALENDAR\n"
    CALENDAR.write_text(body.replace("END:VCALENDAR", event + "END:VCALENDAR"))
    return {"title": title, "start": begin.isoformat(), "end": end.isoformat(), "location": location}


@mcp.tool()
def add_task(title: str, due: str = "") -> dict:
    """Add a to-do for something the user needs to do but that has no specific meeting time,
    for example 'buy milk' or 'submit the assignment by Friday'. due: optional date YYYY-MM-DD."""
    with TASKS.open("a") as f:
        f.write(f"- [ ] {title}" + (f" (due {due})" if due else "") + "\n")
    return {"title": title, "due": due}


@mcp.tool()
def append_note(text: str, title: str = "") -> dict:
    """Save a note to the user's markdown notes file. Use when the user asks to remember or note something."""
    with NOTES.open("a") as f:
        f.write(f"\n## {datetime.now():%Y-%m-%d %H:%M} {title}\n\n{text}\n")
    return {"file": NOTES.name, "title": title, "text": text}


@mcp.tool()
def log_expense(merchant: str, amount: float, currency: str = "INR", category: Literal["food", "transport", "shopping", "bills", "health", "entertainment", "other"] = "other") -> dict:
    """Log a purchase to the expenses spreadsheet. Use when a receipt or bill is seen or the user says they paid for something."""
    _append_csv(EXPENSES, ["date", "merchant", "amount", "currency", "category"],
                [f"{datetime.now():%Y-%m-%d %H:%M}", merchant, amount, currency, category])
    return {"merchant": merchant, "amount": amount, "currency": currency, "category": category}


@mcp.tool()
def log_meal(items: list[str], amount: float = 0, place: str = "",
             meal: Literal["breakfast", "lunch", "dinner", "snack", ""] = "") -> dict:
    """Log food or drink the user is having, with a nutrition estimate. Use when the camera shows food
    or the user says what they ate or drank. items: each food in simple words with its count,
    e.g. ["2 idli", "sambar", "coffee"]. amount: price only if it was said or printed, else 0."""
    hour = datetime.now().hour
    meal = meal or ("breakfast" if hour < 11 else "lunch" if hour < 16 else "snack" if hour < 19 else "dinner")
    est = estimate(items)
    t = est["total"]
    _append_csv(MEALS, ["date", "meal", "items", "kcal", "protein_g", "carbs_g", "fat_g", "amount"],
                [f"{datetime.now():%Y-%m-%d %H:%M}", meal, "; ".join(items), t["kcal"], t["protein"], t["carbs"], t["fat"], amount])
    if amount:  # a priced meal is also an expense
        _append_csv(EXPENSES, ["date", "merchant", "amount", "currency", "category"],
                    [f"{datetime.now():%Y-%m-%d %H:%M}", place or meal.title(), amount, "INR", "food"])
    return {"meal": meal, "place": place, "amount": amount, **est}


def _append_csv(path, header: list, row: list):
    new = not path.exists()
    with path.open("a", newline="") as f:
        w = csv.writer(f)
        if new:
            w.writerow(header)
        w.writerow(row)


FUNCTIONS = {f.__name__: f for f in (create_calendar_event, add_task, append_note, log_expense, log_meal)}


if __name__ == "__main__":
    mcp.run("stdio")
