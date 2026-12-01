"""Personalized README generator.

1. Read the project: problem statement, git-tracked files, manifests (requirements, package.json,
   gradle, go.mod, Cargo, platformio, Wokwi...), and code (routes, MCP tools, CLI commands, screens,
   model names, crypto, protocols).
2. Decide what kind of project it is (AI/ML, fintech, web, developer tool, mobile, IoT), allowing a mix.
3. Plan sections for THAT mix: an AI project gets Models / Data / Evaluation, fintech gets Use case /
   Transaction flow / Security, a dev tool gets Commands / Integrations, and so on.
4. Merge into the existing README: sections a human wrote are never touched; generated sections live
   between <!-- whack:auto:KEY --> markers and are only rewritten when the facts behind them change.
"""
import hashlib
import json
import re
from collections import Counter, defaultdict
from pathlib import Path

from whack import llm
from whack.classify import git

# ------------------------------------------------------------------ knowledge

LANG = {".py": "Python", ".kt": "Kotlin", ".kts": "Kotlin", ".java": "Java", ".js": "JavaScript", ".jsx": "JavaScript",
        ".ts": "TypeScript", ".tsx": "TypeScript", ".go": "Go", ".rs": "Rust", ".ino": "Arduino C++", ".cpp": "C++",
        ".c": "C", ".rb": "Ruby", ".php": "PHP", ".swift": "Swift", ".dart": "Dart", ".cs": "C#", ".sol": "Solidity",
        ".html": "HTML", ".css": "CSS", ".vue": "Vue", ".svelte": "Svelte", ".sh": "Shell"}

# dependency name (lowercase) -> (display name, role, categories it signals)
TECH = {
    "fastapi": ("FastAPI", "API server", ["web"]), "flask": ("Flask", "web server", ["web"]),
    "django": ("Django", "web framework", ["web"]), "express": ("Express", "web server", ["web"]),
    "next": ("Next.js", "web framework", ["web"]), "react": ("React", "UI library", ["web"]),
    "vue": ("Vue", "UI framework", ["web"]), "svelte": ("Svelte", "UI framework", ["web"]),
    "uvicorn": ("Uvicorn", "ASGI server", ["web"]), "websockets": ("WebSockets", "real-time link", ["web"]),
    "sqlalchemy": ("SQLAlchemy", "database ORM", ["web"]), "prisma": ("Prisma", "database ORM", ["web"]),
    "mongoose": ("MongoDB (Mongoose)", "database", ["web"]), "pg": ("PostgreSQL", "database", ["web"]),
    "redis": ("Redis", "cache", ["web"]), "tailwindcss": ("Tailwind CSS", "styling", ["web"]),
    "torch": ("PyTorch", "deep learning", ["ai-ml"]), "tensorflow": ("TensorFlow", "deep learning", ["ai-ml"]),
    "scikit-learn": ("scikit-learn", "machine learning", ["ai-ml"]), "transformers": ("Hugging Face Transformers", "models", ["ai-ml"]),
    "ollama": ("Ollama", "local LLM runtime", ["ai-ml"]), "openai": ("OpenAI API", "LLM", ["ai-ml"]),
    "anthropic": ("Anthropic API", "LLM", ["ai-ml"]), "langchain": ("LangChain", "LLM orchestration", ["ai-ml"]),
    "faster-whisper": ("faster-whisper", "speech to text", ["ai-ml"]), "openai-whisper": ("Whisper", "speech to text", ["ai-ml"]),
    "rapidocr-onnxruntime": ("RapidOCR", "text recognition", ["ai-ml"]), "onnxruntime": ("ONNX Runtime", "model inference", ["ai-ml"]),
    "pandas": ("pandas", "data analysis", ["ai-ml"]), "numpy": ("NumPy", "numerics", []),
    "opencv-python": ("OpenCV", "camera and images", []), "pillow": ("Pillow", "images", []),
    "mcp": ("Model Context Protocol", "agent tools", ["ai-ml", "devtool"]),
    "stripe": ("Stripe", "payments", ["fintech"]), "razorpay": ("Razorpay", "payments", ["fintech"]),
    "plaid": ("Plaid", "bank data", ["fintech"]), "web3": ("web3.py", "blockchain", ["fintech"]),
    "ethers": ("ethers.js", "blockchain", ["fintech"]), "yfinance": ("yfinance", "market data", ["fintech"]),
    "cryptography": ("cryptography", "encryption", []), "bcrypt": ("bcrypt", "password hashing", []),
    "pyjwt": ("PyJWT", "auth tokens", []), "jsonwebtoken": ("jsonwebtoken", "auth tokens", []),
    "paho-mqtt": ("MQTT (paho)", "device messaging", ["iot"]), "pubsubclient": ("PubSubClient", "MQTT on the device", ["iot"]),
    "bleak": ("Bleak", "Bluetooth LE", ["iot"]), "bless": ("bless", "Bluetooth LE peripheral", ["iot"]),
    "click": ("Click", "command line", ["devtool"]), "typer": ("Typer", "command line", ["devtool"]),
    "commander": ("Commander", "command line", ["devtool"]), "yargs": ("yargs", "command line", ["devtool"]),
    "qrcode": ("qrcode", "pairing codes", []),
    "compose": ("Jetpack Compose", "Android UI", ["mobile"]), "okhttp": ("OkHttp", "networking", ["mobile"]),
    "org.eclipse.paho.client.mqttv3": ("Eclipse Paho", "MQTT on Android", ["mobile", "iot"]),
    "zxing-android-embedded": ("ZXing", "QR scanning", ["mobile"]), "react-native": ("React Native", "mobile UI", ["mobile"]),
    "flutter": ("Flutter", "mobile UI", ["mobile"]),
}

CATEGORY = {
    "ai-ml": ("AI / ML", r"\b(ai|a\.i\.|ml|machine learning|deep learning|model|models|llm|neural|predict\w*|classif\w*|"
                         r"nlp|computer vision|vision|speech|whisper|inference|agent|agents|embedding)\b"),
    "fintech": ("Fintech", r"\b(payment\w*|bank\w*|transaction\w*|wallet\w*|upi|financ\w*|fintech|loan\w*|credit|"
                           r"invoice\w*|ledger|trading|stock\w*|portfolio|kyc|budget\w*)\b"),
    "web": ("Web application", r"\b(website|web app|web application|dashboard|frontend|backend|rest|api|browser|"
                                r"server|http)\b"),
    "devtool": ("Developer tool", r"\b(developer\w*|cli|command line|git|hooks?|github actions?|sdk|library|plugin|"
                                  r"lint\w*|ci/cd|workflow|repository|commits?)\b"),
    "mobile": ("Mobile app", r"\b(android|ios|mobile app|mobile|flutter|react native|apk|phone)\b"),
    "iot": ("IoT / hardware", r"\b(iot|sensor\w*|esp32|esp8266|arduino|raspberry|mqtt|firmware|wearable|hardware|"
                              r"ble|bluetooth|pendant|microcontroller|wokwi)\b"),
}

SECTIONS = {  # key: (title, aliases a human heading may use for the same thing)
    "overview": ("Overview", ["overview", "about", "introduction", "what is", "what it is"]),
    "features": ("Key features", ["features", "key features", "what it does", "highlights"]),
    "stack": ("Tech stack", ["tech stack", "technologies", "built with", "stack", "tools used"]),
    "models": ("Models", ["models", "ai models", "model", "agent brain"]),
    "data": ("Data", ["data", "datasets", "dataset", "where data lives", "data storage", "storage"]),
    "evaluation": ("Evaluation", ["evaluation", "metrics", "results", "benchmarks", "accuracy"]),
    "usecase": ("Financial use case", ["use case", "financial use case", "problem"]),
    "txflow": ("Transaction workflow", ["transaction workflow", "transactions", "payment flow", "workflow"]),
    "security": ("Security considerations", ["security", "security considerations", "privacy", "encryption"]),
    "architecture": ("Architecture", ["architecture", "how it works", "design", "system design"]),
    "api": ("API", ["api", "endpoints", "api reference", "routes"]),
    "commands": ("Commands", ["commands", "cli", "command reference"]),
    "integrations": ("Integrations", ["integrations", "ci", "hooks"]),
    "screens": ("App screens", ["screens", "app", "ui", "app screens", "companion app"]),
    "permissions": ("Permissions", ["permissions"]),
    "hardware": ("Hardware", ["hardware", "components", "circuit", "electronics"]),
    "protocols": ("Communication", ["protocols", "communication", "networking", "connectivity"]),
    "start": ("Getting started", ["getting started", "installation", "install", "setup", "quick start", "quickstart",
                                  "run it", "running", "usage", "how to run", "run the demo"]),
    "structure": ("Project structure", ["project structure", "structure", "layout", "repository layout", "folders"]),
}
PLAN = {"ai-ml": ["models", "data", "evaluation"], "fintech": ["usecase", "txflow", "security"],
        "web": ["architecture", "api"], "devtool": ["commands", "integrations"],
        "mobile": ["screens", "permissions"], "iot": ["hardware", "protocols"]}
HEAD, TAIL = ["overview", "features", "stack"], ["start", "structure"]

MODEL_RX = re.compile(r"""["'`]((?:qwen|llama|mistral|gemma|phi|moondream|deepseek|gpt-|claude-|o\d-|text-embedding|"""
                      r"""all-minilm|bert|whisper|yolo|resnet)[\w.:/-]*)["'`]""", re.I)
_METRICS = r"(accuracy|f1(?:_score)?|precision|recall|bleu|rouge\w*|auc|mse|rmse|mae|perplexity|wer|latency_ms|latency)"
# a metric counts only where code computes or reports it (a variable, key or call), not in a word list
METRIC_RX = re.compile(r"\b%s\s*(?:=[^=]|\()|[\"']%s[\"']\s*:" % (_METRICS, _METRICS), re.I)
TEST_RX = re.compile(r"(^|/)(tests?|spec|specs|__tests__|src/test|androidTest)/|(^|/)test_[^/]+$|_test\.\w+$")
SELF_DIR = Path(__file__).resolve().parents[1]  # this tool's own folder: never document its internals as the project's


# ------------------------------------------------------------------ analysis

def _read(p: Path, limit: int = 200_000) -> str:
    try:
        return p.read_text(errors="replace")[:limit]
    except Exception:
        return ""


def _deps(root: Path, files: list) -> dict:
    """dependency name -> source manifest"""
    deps = {}
    for f in files:
        name, p = f.split("/")[-1].lower(), root / f
        if re.match(r"requirements.*\.txt$", name):
            for line in _read(p).splitlines():
                m = re.match(r"\s*([A-Za-z0-9_.\-]+)", line)
                if m and not line.strip().startswith(("#", "-")):
                    deps[m.group(1).lower()] = f
        elif name == "pyproject.toml":
            for m in re.finditer(r'^\s*"([A-Za-z0-9_.\-]+)', _read(p), re.M):
                deps[m.group(1).lower()] = f
        elif name == "package.json":
            try:
                j = json.loads(_read(p))
                for k in list(j.get("dependencies", {})) + list(j.get("devDependencies", {})):
                    deps[k.lower()] = f
            except Exception:
                pass
        elif name.startswith("build.gradle"):
            t = _read(p)
            for m in re.finditer(r'["\']([\w.\-]+):([\w.\-]+)(?::[\w.\-]+)?["\']', t):
                deps[m.group(2).lower()] = f
                deps[m.group(1).lower()] = f
            if "compose = true" in t or "compose" in t.lower():
                deps["compose"] = f
        elif name in ("go.mod", "cargo.toml"):
            for m in re.finditer(r"^\s*([\w./\-]+)\s+(v?[\d.]+|=)", _read(p), re.M):
                deps[m.group(1).split("/")[-1].lower()] = f
        elif name in ("libraries.txt",):
            for line in _read(p).splitlines():
                if line.strip() and not line.startswith("#"):
                    deps[line.strip().lower()] = f
    return deps


def _problem(root: Path, files: list, given: str) -> tuple[str, str]:
    if given and (root / given).exists():
        return given, _read(root / given)
    for f in files:
        if re.search(r"(^|/)(problem[_ -]?statement|problem|challenge|brief)\.(md|txt)$", f, re.I):
            return f, _read(root / f)
    return "", ""


def _first_doc_line(body: str) -> str:
    m = re.search(r'(?:"""|\'\'\'|/\*\*?|//|#)\s*(.+)', body)
    return m.group(1).strip().rstrip("*/").strip() if m else ""


def analyze_repo(root: Path, problem_path: str = "") -> dict:
    # tracked files plus new, not-ignored ones (a freshly added problem statement counts)
    files = [f for f in git("ls-files", "--cached", "--others", "--exclude-standard", cwd=str(root)).splitlines()
             if f and (root / f).is_file()]
    if not files:
        files = [str(p.relative_to(root)) for p in root.rglob("*") if p.is_file() and ".git" not in p.parts]
    deps = _deps(root, files)
    ppath, problem = _problem(root, files, problem_path)
    langs = Counter(LANG[e] for f in files for e in [Path(f).suffix.lower()] if e in LANG)

    feats, routes, commands, screens, models, metrics, perms, protocols, security, parts = ([] for _ in range(10))
    datasets = [f for f in files if re.search(r"\.(csv|parquet|jsonl|tsv)$|(^|/)(data|datasets?)/", f, re.I)
                and not re.search(r"(^|/)(tests?|demo)/", f)]
    tests = [f for f in files if re.search(r"(^|/)(tests?|spec|src/test)/|test_[^/]+$|_test\.\w+$", f)]
    for f in files:
        ext = Path(f).suffix.lower()
        if ext not in LANG and not f.endswith(("AndroidManifest.xml", "diagram.json", "platformio.ini")):
            continue
        if TEST_RX.search(f) or SELF_DIR in (root / f).resolve().parents:
            continue  # test fixtures and the README tool itself are not the project's features
        t = _read(root / f)
        if ext == ".py":
            for m in re.finditer(r'@(\w+)\.tool\(\)\s*\n(?:async\s+)?def (\w+)\(.*?\)[^:]*:\s*\n\s*(?:"""|\'\'\')(.*?)(?:"""|\'\'\')', t, re.S):
                doc = re.sub(r"\s+", " ", m.group(3)).strip()
                feats.append((m.group(2), re.split(r"(?<=\.)\s", doc)[0].rstrip("."), f, "tool"))
            models += [f"whisper-{m.group(1)}" for m in re.finditer(r'WhisperModel\(\s*["\'](\w+)', t)]
            for m in re.finditer(r'@(?:app|router|\w+_router)\.(get|post|put|patch|delete|websocket)\(\s*["\']([^"\']+)', t):
                routes.append((m.group(1).upper(), m.group(2), f))
            for m in re.finditer(r'add_parser\(\s*["\']([\w-]+)["\'](?:[^)]*help=["\']([^"\']+))?', t):
                commands.append((m.group(1), m.group(2) or "", f))
            for m in re.finditer(r'@(?:click|app)\.command\([^)]*\)\s*\ndef (\w+)', t):
                commands.append((m.group(1).replace("_", "-"), "", f))
        if ext in (".js", ".ts"):
            for m in re.finditer(r'\b(?:app|router)\.(get|post|put|patch|delete)\(\s*["\'`]([^"\'`]+)', t):
                routes.append((m.group(1).upper(), m.group(2), f))
        if ext == ".kt":
            for m in re.finditer(r'@Composable\s+(?:internal\s+|private\s+)?fun (\w+(?:Tab|Screen))\(', t):
                screens.append((m.group(1), f))
        if f.endswith("AndroidManifest.xml"):
            perms += re.findall(r'android\.permission\.(\w+)', t)
        if f.endswith("diagram.json"):
            try:
                parts += [(p.get("type", ""), (p.get("attrs") or {}).get("label", "")) for p in json.loads(t).get("parts", [])]
            except Exception:
                pass
        models += [m.group(1) for m in MODEL_RX.finditer(t) if not re.fullmatch(r"whisper", m.group(1), re.I)]
        if ext in (".py", ".ipynb", ".js", ".ts"):
            metrics += [(m.group(1) or m.group(2)).lower() for m in METRIC_RX.finditer(t)]
        low = t.lower()
        for name, rx in (("MQTT", r"\bmqtt\b"), ("Bluetooth LE", r"\b(bluetoothgatt|bleak|\bble\b|bless)"),
                         ("WebSocket", r"websocket"), ("HTTP/REST", r"@app\.(get|post)|fetch\(|requests\.(get|post)|okhttp"),
                         ("Wi-Fi", r"wifi\.begin|wifi\b"), ("I2C", r"wire\.begin|\bi2c\b")):
            if re.search(rx, low):
                protocols.append(name)
        for name, rx in (("AES-256-GCM encryption", r"aesgcm|aes/gcm|mbedtls_gcm|psa_alg_gcm"),
                         ("TLS with certificate pinning", r"checkservertrusted|pinned|ssl_certfile"),
                         ("Android Keystore", r"androidkeystore"), ("Password hashing", r"bcrypt|argon2|pbkdf2"),
                         ("JWT auth", r"\bjwt\b|jsonwebtoken"), ("Token-based pairing", r"pairing.*token|token_urlsafe")):
            if re.search(rx, low):
                security.append((name, f))

    sec_deps = {"cryptography": "Encryption library", "bcrypt": "Password hashing", "passlib": "Password hashing",
                "argon2-cffi": "Password hashing", "pyjwt": "JWT auth", "jsonwebtoken": "JWT auth",
                "helmet": "HTTP security headers", "python-jose": "JWT auth"}
    for d, label in sec_deps.items():
        if d in deps and label not in [x[0] for x in security]:
            security.append((label, deps[d]))

    # ------- categories: problem statement words + dependencies + file layout
    score = defaultdict(float)
    text = problem.lower()
    for key, (_, rx) in CATEGORY.items():
        score[key] += 2 * min(10, len(re.findall(rx, text)))
    for d in deps:
        for cat in TECH.get(d, ("", "", []))[2]:
            score[cat] += 3
    if any(f.endswith("AndroidManifest.xml") for f in files):
        score["mobile"] += 6
    if parts or any(f.endswith((".ino", "platformio.ini")) for f in files):
        score["iot"] += 6
    if any(f.startswith(".github/workflows/") or f.endswith(("action.yml", "action.yaml", ".pre-commit-hooks.yaml")) for f in files):
        score["devtool"] += 3
    if routes:
        score["web"] += 4
    if models:
        score["ai-ml"] += 4
    ranked = sorted(score.items(), key=lambda kv: -kv[1])
    top = ranked[0][1] if ranked else 0
    cats = [k for k, v in ranked if v > 0 and v >= 0.45 * top][:3] or ["web"]

    tech = []
    for d, src in sorted(deps.items(), key=lambda kv: -len(set(TECH.get(kv[0], ("", "", []))[2]) & set(cats))):
        if d in TECH and TECH[d][0] not in [t[0] for t in tech]:
            tech.append((TECH[d][0], TECH[d][1], src))
    scripts = []
    for f in files:
        if "/" not in f and f.endswith(".sh"):
            m = re.search(r"^#\s*(?!!)(.+)$", _read(root / f), re.M)
            scripts.append((f, m.group(1).strip() if m else ""))

    top_dirs = defaultdict(list)
    for f in files:
        if "/" in f:
            top_dirs[f.split("/")[0]].append(f)
    structure = []
    for d, fs in sorted(top_dirs.items()):
        if d.startswith("."):
            continue
        lang = Counter(LANG[Path(x).suffix.lower()] for x in fs if Path(x).suffix.lower() in LANG).most_common(1)
        doc = ""
        for x in fs:
            if x.count("/") == 1 and x.endswith(".py"):
                doc = doc or _first_doc_line(_read(root / x, 400))
        structure.append((d + "/", len(fs), lang[0][0] if lang else "", doc))

    if not structure:  # flat repository: describe the top-level files instead
        structure = [(f, 1, LANG.get(Path(f).suffix.lower(), ""), "") for f in files if "/" not in f and not f.startswith(".")][:10]
    return {
        "name": root.resolve().name, "files": len(files), "problem_path": ppath, "problem": problem.strip(),
        "categories": cats, "scores": dict(ranked), "languages": langs.most_common(6), "deps": sorted(deps),
        "tech": tech, "features": feats, "routes": routes, "commands": commands, "screens": screens,
        "models": sorted(set(models), key=str.lower), "metrics": sorted(set(metrics)), "datasets": datasets[:15],
        "tests": tests, "permissions": sorted(set(perms)), "protocols": sorted(set(protocols)),
        "security": sorted(set(security)), "parts": parts, "scripts": scripts, "structure": structure,
        "has_requirements": any(f.split("/")[-1].startswith("requirements") for f in files),
        "has_package_json": "package.json" in files, "has_gradle": any(f.endswith("gradlew") for f in files),
        "workflows": [f for f in files if f.startswith(".github/workflows/")],
        "hook_config": [f for f in files if f.endswith((".pre-commit-hooks.yaml", "action.yml", "action.yaml"))],
    }


# ------------------------------------------------------------------ section writers

def _title(name: str) -> str:
    words = re.split(r"[-_ ]+", name)
    return " ".join(w.upper() if len(w) <= 3 and w.isalpha() and w.lower() in ("mcp", "api", "ai", "ml", "iot", "ui") else w.capitalize() for w in words)


def _problem_summary(problem: str) -> str:
    paras = [p.strip() for p in re.split(r"\n\s*\n", problem) if p.strip() and not p.strip().startswith("#")]
    return re.sub(r"\s+", " ", paras[0]) if paras else ""


def sec_overview(f: dict) -> str:
    cats = ", ".join(CATEGORY[c][0] for c in f["categories"])
    facts = (f"Project: {_title(f['name'])}\nCategories: {cats}\nProblem statement:\n{f['problem'][:3000]}\n"
             f"Technologies: {', '.join(t[0] for t in f['tech'][:15])}\n"
             f"Features found in code: {'; '.join(x[0] + ': ' + x[1] for x in f['features'][:10])}")
    global LLM_USED
    text = llm.chat("You write the Overview section of a README. Use only the facts given. Two short paragraphs: "
                    "the problem, then what this project does and how. Plain, specific, no hype, no headings.", facts, 350)
    LLM_USED = bool(text)
    if not text:
        paras = [re.sub(r"\s+", " ", p.strip()) for p in re.split(r"\n\s*\n", f["problem"])
                 if p.strip() and not p.strip().startswith(("#", "-", "*"))]
        summary = paras[0] if paras else f"{_title(f['name'])} is a {cats.lower()} project."
        goal = f"\n\n**Goal:** {paras[1]}" if len(paras) > 1 else ""
        stack = ", ".join(t[0] for t in f["tech"][:6])
        text = f"**Problem:** {summary}{goal}" + (f"\n\n**Built with:** {stack}." if stack else "")
    return f"**Project type:** {cats}\n\n{text.strip()}"


def sec_features(f: dict) -> str:
    out = []
    for name, doc, src, kind in f["features"]:
        out.append(f"- **{name.replace('_', ' ')}**: {doc}. (`{src}`)")
    for method, path, src in f["routes"][:8]:
        out.append(f"- `{method} {path}` endpoint (`{src}`)")
    for name, doc, src in f["commands"][:8]:
        out.append(f"- `{name}` command" + (f": {doc}" if doc else "") + f" (`{src}`)")
    if f["screens"]:
        out.append("- App screens: " + ", ".join(s[0].replace("Tab", "").replace("Screen", "") for s in f["screens"]))
    if not out:
        bullets = re.findall(r"^\s*[-*]\s+(.+)$", f["problem"], re.M)[:8]
        out = [f"- {b.strip()}" for b in bullets]
    return "\n".join(out) or "_No features detected yet._"


def sec_stack(f: dict) -> str:
    rows = ["| Technology | Used for |", "|---|---|"]
    rows += [f"| {n} | {role} |" for n, role, _ in f["tech"]]
    langs = ", ".join(f"{l} ({c} files)" for l, c in f["languages"])
    return (f"**Languages:** {langs}\n\n" if langs else "") + ("\n".join(rows) if len(rows) > 2 else "")


def sec_models(f: dict) -> str:
    if not f["models"]:
        return "_No model identifiers found in the code._"
    return "Models referenced in the code:\n\n" + "\n".join(f"- `{m}`" for m in f["models"][:12])


def sec_data(f: dict) -> str:
    if f["datasets"]:
        return "Data files in the repository:\n\n" + "\n".join(f"- `{d}`" for d in f["datasets"])
    return "_No dataset files are committed; data is produced at runtime._"


def sec_evaluation(f: dict) -> str:
    lines = []
    if f["metrics"]:
        lines.append("Metrics tracked in the code: " + ", ".join(f["metrics"]) + ".")
    if f["tests"]:
        lines.append(f"{len(f['tests'])} test file(s): " + ", ".join(f"`{t}`" for t in f["tests"][:6]))
    return "\n\n".join(lines) or "_No evaluation metrics or tests found yet._"


def sec_usecase(f: dict) -> str:
    return _problem_summary(f["problem"]) or "_Add a PROBLEM_STATEMENT.md describing the financial use case._"


def sec_txflow(f: dict) -> str:
    steps = [x for x in f["features"] + [(r[1], r[0], r[2], "route") for r in f["routes"]]
             if re.search(r"pay|charge|refund|transfer|transaction|invoice|expense|wallet|order", x[0] + " " + str(x[1]), re.I)]
    if not steps:
        return "_No transaction endpoints or functions detected._"
    return "\n".join(f"{i}. `{s[0]}`: {s[1]} (`{s[2]}`)" for i, s in enumerate(steps, 1))


def sec_security(f: dict) -> str:
    if not f["security"]:
        return "_No encryption or authentication code detected. Document how secrets and user data are protected._"
    return "\n".join(f"- {name} (`{src}`)" for name, src in f["security"])


def sec_architecture(f: dict) -> str:
    lines = [f"- **{d}**: {lang + ', ' if lang else ''}{n} files" + (f". {doc}" if doc else "") for d, n, lang, doc in f["structure"]]
    if f["protocols"]:
        lines.append(f"- Links between parts: {', '.join(f['protocols'])}")
    return "\n".join(lines)


def sec_api(f: dict) -> str:
    if not f["routes"]:
        return "_No HTTP routes detected._"
    return "| Method | Path | Defined in |\n|---|---|---|\n" + "\n".join(f"| {m} | `{p}` | `{s}` |" for m, p, s in f["routes"])


def sec_commands(f: dict) -> str:
    rows = [f"| `{n}` | {d} | `{s}` |" for n, d, s in f["commands"]]
    rows += [f"| `./{n}` | {d} | script |" for n, d in f["scripts"]]
    return ("| Command | What it does | Source |\n|---|---|---|\n" + "\n".join(rows)) if rows else "_No commands detected._"


def sec_integrations(f: dict) -> str:
    out = [f"- GitHub Actions workflow: `{w}`" for w in f["workflows"]]
    out += [f"- Integration config: `{h}`" for h in f["hook_config"]]
    return "\n".join(out) or "_No CI or hook integrations found._"


def sec_screens(f: dict) -> str:
    if not f["screens"]:
        return "_No app screens detected._"
    return "\n".join(f"- **{s.replace('Tab', '').replace('Screen', '')}** (`{src}`)" for s, src in f["screens"])


def sec_permissions(f: dict) -> str:
    return "\n".join(f"- `{p}`" for p in f["permissions"]) or "_No Android permissions declared._"


def sec_hardware(f: dict) -> str:
    if not f["parts"]:
        return "_No hardware design files found (Wokwi diagram.json or platformio.ini)._"
    names = Counter(f"{t.replace('wokwi-', '').replace('board-', '')}" + (f" ({lbl})" if lbl else "") for t, lbl in f["parts"])
    return "Components in the circuit:\n\n" + "\n".join(f"- {n}" + (f" ×{c}" if c > 1 else "") for n, c in names.items())


def sec_protocols(f: dict) -> str:
    return "\n".join(f"- {p}" for p in f["protocols"]) or "_No communication protocols detected._"


def sec_start(f: dict) -> str:
    steps = []
    if f["has_requirements"]:
        steps.append("python3 -m venv .venv && .venv/bin/pip install -r requirements.txt")
    if f["has_package_json"]:
        steps.append("npm install && npm run dev")
    if f["has_gradle"]:
        steps.append("cd android && ./gradlew assembleDebug   # Android app")
    for n, d in f["scripts"]:
        steps.append(f"./{n}" + (f"   # {d}" if d else ""))
    return ("```bash\n" + "\n".join(steps) + "\n```") if steps else "_Add install and run steps here._"


def sec_structure(f: dict) -> str:
    return "\n".join(f"- `{d}`: {n} files{', ' + lang if lang else ''}" + (f". {doc}" if doc else "")
                     for d, n, lang, doc in f["structure"])


WRITERS = {k: globals()["sec_" + k] for k in SECTIONS}
LLM_USED = False  # set by writers that use the LLM


def plan(f: dict) -> list:
    keys = list(HEAD)
    for c in f["categories"]:
        keys += [k for k in PLAN[c] if k not in keys]
    return keys + [k for k in TAIL if k not in keys]


def _section_facts(key: str, f: dict) -> str:
    """Fingerprint of the facts a section is built from, so unchanged sections are not rewritten."""
    used = {"overview": ["problem", "categories", "tech"], "features": ["features", "routes", "commands", "screens", "problem"],
            "stack": ["tech", "languages"], "models": ["models"], "data": ["datasets"], "evaluation": ["metrics", "tests"],
            "usecase": ["problem"], "txflow": ["features", "routes"], "security": ["security"],
            "architecture": ["structure", "protocols"], "api": ["routes"], "commands": ["commands", "scripts"],
            "integrations": ["workflows", "hook_config"], "screens": ["screens"], "permissions": ["permissions"],
            "hardware": ["parts"], "protocols": ["protocols"], "start": ["scripts", "has_requirements", "has_package_json", "has_gradle"],
            "structure": ["structure"]}[key]
    return hashlib.sha1(json.dumps({k: f[k] for k in used}, sort_keys=True, default=str).encode()).hexdigest()[:10]


# ------------------------------------------------------------------ merging into an existing README

AUTO_RX = re.compile(r"<!-- whack:auto:(\w+) fp=(\w+)(?: src=(\w+))? -->\n(.*?)\n<!-- whack:end -->\n?", re.S)


def _norm(h: str) -> str:
    return re.sub(r"[^a-z ]", "", h.lower()).strip()


def _human_keys(md: str) -> set:
    keys = set()
    for h in re.findall(r"^##\s+(.+)$", AUTO_RX.sub("", md), re.M):
        n = _norm(h)
        for key, (_, aliases) in SECTIONS.items():
            if any(n == a or n.startswith(a + " ") or (len(a) > 4 and a in n) for a in aliases):
                keys.add(key)
                break
    return keys


def build(f: dict, existing: str) -> str:
    global LLM_USED
    old = {m.group(1): (m.group(2), m.group(0), m.group(3) or "plain") for m in AUTO_RX.finditer(existing)}
    can_llm = llm.backend() is not None
    human = _human_keys(existing)
    wanted = [k for k in plan(f) if k not in human]
    blocks = {}
    for k in wanted:
        fp = _section_facts(k, f)
        # facts unchanged: keep the text (no churn), unless it was plain text and an LLM is now available
        if k in old and old[k][0] == fp and (old[k][2] == "llm" or not can_llm or k != "overview"):
            blocks[k] = old[k][1].rstrip("\n") + "\n"
        else:
            LLM_USED = False
            text = WRITERS[k](f).strip()
            src = " src=llm" if LLM_USED else ""
            blocks[k] = f"<!-- whack:auto:{k} fp={fp}{src} -->\n## {SECTIONS[k][0]}\n\n{text}\n<!-- whack:end -->\n"

    if not existing.strip():
        body = "\n".join(blocks[k] for k in wanted)
        return f"# {_title(f['name'])}\n\n{body}\n{FOOTER}"

    doc = existing
    for k, (_, text, _src) in old.items():  # refresh in place, drop sections no longer planned
        doc = doc.replace(text, (blocks.pop(k) + "\n") if k in blocks else "", 1)
    doc = doc.replace(FOOTER, "").rstrip() + "\n"
    head = [blocks.pop(k) for k in HEAD if k in blocks]
    if head:  # overview/features/stack go right after the title and intro
        m = re.search(r"^## ", doc, re.M)
        cut = m.start() if m else len(doc)
        doc = doc[:cut].rstrip() + "\n\n" + "\n".join(head) + "\n" + doc[cut:]
    rest = [blocks[k] for k in wanted if k in blocks]
    if rest:
        doc = doc.rstrip() + "\n\n" + "\n".join(rest)
    return re.sub(r"\n{3,}", "\n\n", doc.rstrip() + "\n\n" + FOOTER)


FOOTER = ("<sub>Sections between `whack:auto` markers are maintained by the wHACKiest README action; "
          "edit anything outside them freely.</sub>\n")


def run(problem: str, out: str, check: bool) -> int:
    root = Path(git("rev-parse", "--show-toplevel").strip() or ".")
    f = analyze_repo(root, problem)
    path = root / out
    existing = path.read_text() if path.exists() else ""
    new = build(f, existing)
    cats = ", ".join(CATEGORY[c][0] for c in f["categories"])
    print(f"wHACKiest README: {f['name']} looks like {cats}; problem statement: {f['problem_path'] or 'none found'}; "
          f"LLM: {llm.backend() or 'off'}")
    if new == existing:
        print("README is up to date.")
        return 0
    if check:
        print("README would change.")
        return 1
    path.write_text(new)
    print(f"Updated {out}")
    return 0
