"""On-hub AI: Whisper (speech), OCR + Moondream (vision), Qwen2.5-3B (reasoning + MCP tool calls).
Only one Ollama model is resident at a time; context, output and threads are capped."""
import difflib
import os
import re
from datetime import datetime, timedelta

import numpy as np
import ollama
from faster_whisper import WhisperModel
from rapidocr_onnxruntime import RapidOCR

from hub.nutrition import FOOD_HINT, match

LLM = os.environ.get("PENDANT_LLM", "qwen2.5:3b")  # 3B, Q4_K_M
VLM = "moondream"  # 1.8B, Q4_0
SAMPLE_RATE = 16000  # pendant audio: 16 kHz mono, 8-bit mu-law

# --- resource limits (laptop must stay responsive during the demo) ---
THREADS = int(os.environ.get("PENDANT_THREADS", max(2, (os.cpu_count() or 4) // 2)))  # leave half the CPU free
LLM_OPTS = {"temperature": 0, "num_ctx": 2048, "num_predict": 256, "num_thread": THREADS}  # tool calls are short
VLM_OPTS = {"num_ctx": 2048, "num_predict": 80, "num_thread": THREADS}  # image ~730 tokens + short caption
LLM_KEEP = "2m"  # stays warm between captures, unloaded after 2 idle minutes
OCR_LINES_SKIP_VLM = 3  # this much text = receipt/whiteboard, so OCR alone is enough

_whisper = None
_ocr = None


def mulaw_decode(data: bytes) -> np.ndarray:
    u = ~np.frombuffer(data, np.uint8)
    sign = u & 0x80
    exponent = (u >> 4) & 0x07
    mantissa = u & 0x0F
    sample = (((mantissa.astype(np.int32) << 3) + 0x84) << exponent) - 0x84
    sample = np.where(sign != 0, -sample, sample)
    return sample.astype(np.float32) / 32768.0


SNAPSHOT_RX = re.compile(r"\b(take|click|capture|grab|snap|shoot)\b[\w\s]{0,20}?\b(snap ?shot|photo|picture|pic|image)\b"
                         r"|^\W*(snap ?shot|take (a )?(photo|picture))\W*$", re.I)


SNAPSHOT_PHRASES = ["take a snapshot", "take snapshot", "snapshot", "take a photo", "take a picture",
                    "click a photo", "click a picture", "capture a photo"]


def is_snapshot_command(text: str) -> bool:
    """'Take a snapshot', 'click a photo', 'snapshot'... said to the pendant or typed in Ask.
    Short phrases are matched loosely too, because speech-to-text mishears them ('take us up shot')."""
    if not text or len(text.split()) > 8:
        return False
    if SNAPSHOT_RX.search(text):
        return True
    words = re.sub(r"[^a-z ]", "", text.lower()).split()
    words = [w for w in words if w not in ("please", "pendant", "hey", "ok", "okay", "can", "you", "now")]
    if not 1 <= len(words) <= 5:
        return False
    said = "".join(words)
    return max(difflib.SequenceMatcher(None, said, p.replace(" ", "")).ratio() for p in SNAPSHOT_PHRASES) >= 0.8


def _whisper_text(audio: np.ndarray) -> str:
    global _whisper
    if _whisper is None:
        _whisper = WhisperModel("base", device="cpu", compute_type="int8", cpu_threads=THREADS)
    # beam_size=1 (greedy) is several times cheaper than the default 5 and fine for short commands
    segments, _ = _whisper.transcribe(audio, language="en", vad_filter=True, beam_size=1)
    return " ".join(s.text.strip() for s in segments).strip()


def transcribe(mulaw: bytes) -> str:
    """Pendant audio: 16 kHz mono 8-bit mu-law."""
    return _whisper_text(mulaw_decode(mulaw))


def transcribe_pcm16(pcm: bytes) -> str:
    """Phone voice questions: 16 kHz mono 16-bit little-endian PCM."""
    return _whisper_text(np.frombuffer(pcm, "<i2").astype(np.float32) / 32768.0)


def unload(model: str):
    """Single-active-model rule: free a model's RAM before loading another one."""
    try:
        ollama.generate(model=model, keep_alive=0)
    except Exception:
        pass


def describe(jpeg: bytes) -> str:
    """OCR reads exact text first (cheap). Moondream only runs when the image is not mostly text."""
    global _ocr
    if _ocr is None:
        _ocr = RapidOCR(intra_op_num_threads=THREADS, inter_op_num_threads=1)
    lines, _ = _ocr(jpeg)
    text = " | ".join(l[1] for l in lines or [])
    if len(lines or []) >= OCR_LINES_SKIP_VLM:
        return f"A document, receipt or whiteboard.\nText in image: {text}"
    unload(LLM)
    scene = ollama.generate(model=VLM, prompt="Describe this image.", images=[jpeg],
                            options=VLM_OPTS, keep_alive=0).response.strip()  # unloads right after
    if not text:
        return scene
    # Moondream misreads numbers; when OCR found text, keep only its number-free sentences
    scene = " ".join(x for x in re.split(r"(?<=[.!?])\s+", scene) if not re.search(r"\d", x))
    return f"{scene}\nText in image: {text}"


WEEKDAYS = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"]


def resolve_dates(text: str, now: datetime) -> str:
    """Annotate relative day words with exact dates, e.g. 'Friday' -> 'Friday (2026-12-04)'.
    Small LLMs get calendar arithmetic wrong, so we do it in code."""
    def day(m):
        w = m.group(0).lower()
        if w == "today":
            d = now
        elif w == "tomorrow":
            d = now + timedelta(days=1)
        elif w == "day after tomorrow":
            d = now + timedelta(days=2)
        else:
            d = now + timedelta(days=(WEEKDAYS.index(w) - now.weekday()) % 7 or 7)
        return f"{m.group(0)} ({d:%Y-%m-%d})"
    return re.sub(r"\b(day after tomorrow|today|tomorrow|" + "|".join(WEEKDAYS) + r")\b", day, text, flags=re.I)


def propose(transcript: str, caption: str, tools: list[dict]) -> tuple[list[tuple[str, dict]], str]:
    if not transcript and "Text in image:" not in caption and not FOOD_HINT.search(caption):
        # photo with no speech, no readable text and no food: nothing to act on, so skip the LLM entirely
        return [], ""
    now = datetime.now()
    system = (
        f"You are Brain 2.0, a private assistant worn by the user. Current local time: {now:%A %Y-%m-%d %H:%M}.\n"
        "You get what the user said and/or what their pendant camera saw. Call a tool only when clearly useful:\n"
        "- create_calendar_event: the user mentions a meeting, appointment or call at a specific clock time. "
        "Use the exact date written in brackets after words like 'tomorrow' or 'Friday'.\n"
        "- add_task: something the user must do with no clock time (buy, submit, pay, finish, pick up). "
        "If a day is mentioned, put its bracketed date in due.\n"
        "- append_note: the user asks to remember, note or save something.\n"
        "- log_expense: ONLY when an amount of money is stated (said, or in the image text). "
        "'Pay the bill tomorrow' with no amount is an add_task, not an expense. "
        "Take the TOTAL amount and store name only from 'Text in image'; Rs or ₹ means INR.\n"
        "- log_meal: the camera shows food or a drink, or the user says what they are eating or drinking. "
        "items = each food in simple words with its count, e.g. ['2 idli', 'sambar']; prefer the names the user said. "
        "amount = price only if said or printed, else 0. A restaurant bill with a TOTAL is log_expense instead.\n"
        "If nothing needs doing, reply with one short sentence and call no tool."
    )
    user = f"User said: {resolve_dates(transcript, now) or '(nothing)'}\nCamera saw: {caption or '(no image)'}"
    r = ollama.chat(
        model=LLM,
        messages=[{"role": "system", "content": system}, {"role": "user", "content": user}],
        tools=tools,
        options=LLM_OPTS,
        keep_alive=LLM_KEEP,
    )
    calls = [(c.function.name, dict(c.function.arguments)) for c in (r.message.tool_calls or [])]
    return validate(calls, tools, transcript, caption), (r.message.content or "").strip()


NOTE_WORDS = re.compile(r"\b(note|remember|save|write down|jot|idea|keep in mind)\b", re.I)


def validate(calls: list[tuple[str, dict]], tools: list[dict], transcript: str, caption: str) -> list[tuple[str, dict]]:
    """Small models over-use tools and invent values. Deterministic checks:
    drop unknown/empty arguments and calls missing required values; notes need an explicit
    'note/remember/save' request; expenses need an amount that was actually said or seen
    (an amount-less 'pay the bill' becomes a task)."""
    schemas = {t["function"]["name"]: t["function"]["parameters"] for t in tools}
    digits = set(re.findall(r"\d+(?:\.\d+)?", f"{transcript} {caption}".replace(",", "")))
    ok = []
    for name, args in calls:
        if name not in schemas:
            continue
        props, required = schemas[name].get("properties", {}), schemas[name].get("required", [])
        args = {k: v for k, v in args.items() if k in props and v not in (None, "")}
        if name == "log_expense":
            try:
                amount = float(args.get("amount"))
            except (TypeError, ValueError):
                amount = None
            if amount is None or not any(abs(float(d) - amount) < 0.01 for d in digits):
                if transcript and "add_task" in schemas:  # e.g. "pay the electricity bill tomorrow"
                    ok.append(("add_task", {"title": re.sub(r"\s*\(\d{4}-\d{2}-\d{2}\)", "", transcript).rstrip(".")}))
                continue
            total = re.search(r"TOTAL\D{0,6}(\d+(?:\.\d+)?)", caption.replace(",", ""), re.I)
            if total and not transcript:  # receipts: the printed TOTAL wins over tax/item lines
                args["amount"] = float(total.group(1))
            if str(args.get("currency", "INR")).strip().lower() in ("rs", "rs.", "₹", "inr", "rupees", "rupee"):
                args["currency"] = "INR"
        if name == "log_meal":
            items = [str(i) for i in args.get("items") or [] if str(i).strip()]
            # must be grounded: a known food, or food words in what was said/seen
            if not items or not (any(match(i) for i in items) or FOOD_HINT.search(f"{transcript} {caption}")):
                continue
            if not transcript:  # photo only: counts are guesses, so 1 serving of each known dish
                items = list(dict.fromkeys(re.sub(r"^\s*(\d+(\.\d+)?|one|two|three|four|five|six|an?)\s+", "", i, flags=re.I)
                                           for i in items if match(i)))
                if not items:
                    continue
            said = re.search(r"\b(breakfast|lunch|dinner|snack)\b", transcript, re.I)
            if said:
                args["meal"] = said.group(1).lower()
            args["items"] = items
            try:
                amt = float(args.get("amount") or 0)
            except (TypeError, ValueError):
                amt = 0
            args["amount"] = amt if amt and any(abs(float(d) - amt) < 0.01 for d in digits) else 0
            ocr = caption.split("Text in image:", 1)[1] if "Text in image:" in caption else ""
            total = re.search(r"TOTAL\D{0,6}(\d+(?:\.\d+)?)", ocr.replace(",", ""), re.I)
            if total:  # food bill: price = printed TOTAL, place = shop name (first printed line)
                args["amount"] = float(total.group(1))
                args["place"] = args.get("place") or ocr.split("|")[0].strip()
        if any(k not in args for k in required):
            continue
        if name == "append_note" and not NOTE_WORDS.search(transcript):
            continue
        ok.append((name, args))
    return ok
