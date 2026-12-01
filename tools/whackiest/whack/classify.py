"""Classify staged changes into a wHACKiest commit type and write a commit message.

Classification is deterministic and explainable: every staged file is scored against each
category from its path, its change type (new / modified / renamed / deleted) and the lines it
adds or removes. An LLM, when available, only breaks close ties and writes nicer wording.
"""
import json
import math
import os
import re
import subprocess
from collections import defaultdict
from dataclasses import dataclass, field

from whack import llm

PREFIXES = {
    "whack": "New features",
    "unbreak": "Bug fixes",
    "polish": "UI/UX improvements",
    "brainwave": "AI/ML implementations",
    "experiment": "Experiments and prototypes",
    "blueprint": "Architecture and refactoring",
    "scribble": "Documentation",
    "tune": "Performance improvements",
    "checkpoint": "Testing and validation",
}
# Conventional Commits types people already type, mapped onto the wHACKiest convention.
CONVENTIONAL = {"feat": "whack", "fix": "unbreak", "style": "polish", "refactor": "blueprint", "docs": "scribble",
                "perf": "tune", "test": "checkpoint", "build": "blueprint", "ci": "blueprint", "chore": "blueprint"}
HEADER_RE = re.compile(r"^(%s)(\([\w./-]+\))?!?: \S" % "|".join(PREFIXES))

VERBS = {"whack": "add", "unbreak": "fix", "polish": "improve", "brainwave": "implement", "experiment": "prototype",
         "blueprint": "restructure", "scribble": "update", "tune": "speed up", "checkpoint": "add tests for"}

CODE_EXT = {".py", ".js", ".ts", ".jsx", ".tsx", ".kt", ".kts", ".java", ".go", ".rs", ".c", ".cc", ".cpp", ".h",
            ".hpp", ".ino", ".rb", ".php", ".swift", ".dart", ".cs", ".scala", ".sh", ".vue", ".svelte", ".m"}
DOC_EXT = {".md", ".rst", ".txt", ".adoc"}
UI_EXT = {".css", ".scss", ".sass", ".less", ".html", ".vue", ".svelte", ".xml"}
BUILD_FILES = re.compile(r"(^|/)(dockerfile|docker-compose[^/]*|makefile|cmakelists\.txt|package\.json|pyproject\.toml|"
                         r"setup\.(py|cfg)|requirements[^/]*\.txt|build\.gradle(\.kts)?|settings\.gradle(\.kts)?|"
                         r"gradle\.properties|cargo\.toml|go\.mod|pom\.xml|platformio\.ini|tsconfig[^/]*\.json|"
                         r"\.github/workflows/[^/]+|action\.ya?ml|\.pre-commit[^/]*)$")

RX = {
    "test_path": re.compile(r"(^|/)(tests?|__tests__|spec|specs|androidTest|src/test)(/|$)|(^|/)test_[^/]+$|"
                            r"_test\.\w+$|\.test\.\w+$|\.spec\.\w+$|Tests?\.\w+$"),
    "experiment_path": re.compile(r"(^|/)(experiments?|prototypes?|sandbox|playground|scratch|poc|spike|notebooks?)(/|$)"
                                  r"|\.ipynb$", re.I),
    "doc_path": re.compile(r"(^|/)(docs?|documentation)(/|$)|(^|/)(readme|changelog|contributing|license|authors|notice)(\.(md|rst|txt|adoc))?$", re.I),
    "ui_path": re.compile(r"(^|/)(ui|views?|components?|screens?|pages?|styles?|theme|layouts?|res/(layout|values|drawable))"
                          r"(/|$)|(screen|theme|view|page|component|style)s?\.\w+$", re.I),
    "ai_path": re.compile(r"(^|/)(ml|ai|models?|brain|nlp|vision|inference|training|llm|agents?)(/|$|\.)", re.I),
    "ai": re.compile(r"\b(torch|tensorflow|keras|sklearn|scikit|transformers|ollama|openai|anthropic|langchain|llama|"
                     r"whisper|onnx|embedding|prompt|inference|llm|neural|tokenizer|predict|classifier|fine-?tun|"
                     r"model\s*=|\.generate\(|\.chat\()", re.I),
    "ui": re.compile(r"(@Composable|Modifier\.|\b(padding|margin|color|colour|font|align|layout|theme|style|className|"
                     r"dp\b|sp\b|rounded|shadow|hover|animation|icon|button|spacing)\b)", re.I),
    "perf": re.compile(r"\b(cache[sd]?|lru_cache|memo\w*|batch\w*|parallel|thread(s|pool)?|pool|lazy|debounce|"
                       r"throttle|optimi[sz]\w*|perf\w*|latency|num_thread|keep_alive|index(es|ed)?|prefetch|"
                       r"vectori[sz]\w*|profil\w*|faster|speed)\b", re.I),
    "fix": re.compile(r"(\b(fix\w*|bug|crash|issue|workaround|hotfix|regression|typo|wrong|incorrect|broken)\b|"
                      r"\bis None\b|\bis not None\b|== ?null|!= ?null|\?: ?return|\btry\s*[:{]|\bexcept\b|\bcatch\s*\(|"
                      r"\.get\(|getOrNull|orEmpty|\bguard\b)", re.I),
    "defs": re.compile(r"^\s*(async\s+)?(def|class|fun|function|func|fn|interface|struct|enum)\s+\w+|"
                       r"^\s*(export\s+)?(const|let)\s+\w+\s*=\s*(async\s*)?\(.*\)\s*=>", re.M),
    "comment": re.compile(r"^\s*(#|//|/\*|\*|<!--|\"\"\"|''')"),
}


@dataclass
class FileChange:
    path: str
    status: str = "M"  # A added, M modified, D deleted, R renamed
    old_path: str = ""
    added: list = field(default_factory=list)
    removed: list = field(default_factory=list)
    binary: bool = False

    @property
    def ext(self) -> str:
        m = re.search(r"(\.[^./]+)$", self.path.lower())
        return m.group(1) if m else ""

    @property
    def size(self) -> int:
        return len(self.added) + len(self.removed)


def git(*args: str, cwd: str = ".") -> str:
    return subprocess.run(["git", *args], cwd=cwd, capture_output=True, text=True, errors="replace").stdout


def staged_changes(cwd: str = ".") -> list[FileChange]:
    """Parse `git diff --cached` into per-file added/removed lines."""
    diff = git("diff", "--cached", "-M", "--unified=0", "--no-color", "--no-ext-diff", cwd=cwd)
    files, cur = [], None
    for line in diff.splitlines():
        if line.startswith("diff --git "):
            m = re.match(r"diff --git a/(.+?) b/(.+)$", line)
            cur = FileChange(path=m.group(2) if m else line[11:], old_path=m.group(1) if m else "")
            files.append(cur)
        elif cur is None:
            continue
        elif line.startswith("new file mode"):
            cur.status = "A"
        elif line.startswith("deleted file mode"):
            cur.status = "D"
        elif line.startswith("rename from"):
            cur.status = "R"
        elif line.startswith("Binary files"):
            cur.binary = True
        elif line.startswith("+") and not line.startswith("+++"):
            cur.added.append(line[1:])
        elif line.startswith("-") and not line.startswith("---"):
            cur.removed.append(line[1:])
    return files


def _hits(rx: re.Pattern, lines: list) -> int:
    return sum(1 for l in lines if rx.search(l))


def score_file(fc: FileChange) -> tuple[dict, list]:
    """Category scores for one file plus human-readable reasons."""
    p, s, why = fc.path, defaultdict(float), []
    w = math.sqrt(max(1, fc.size))  # big files count more, but not linearly
    code_lines = [l for l in fc.added if l.strip() and not RX["comment"].match(l)]
    if RX["doc_path"].search(p) or fc.ext in DOC_EXT:
        s["scribble"] += 3 * w; why.append("documentation file")
        return s, why
    if RX["test_path"].search(p):
        s["checkpoint"] += 3 * w; why.append("test file")
        return s, why
    if RX["experiment_path"].search(p):
        s["experiment"] += 3 * w; why.append("experiment/prototype path")
        return s, why  # anything under experiments/ is an experiment, new or not
    if BUILD_FILES.search(p.lower()):
        s["blueprint"] += 1.5 * w; why.append("build/config file")
    if fc.status == "R":
        s["blueprint"] += 2 * w + 2; why.append("renamed/moved")
    if fc.status == "D":
        s["blueprint"] += 1.5 * w; why.append("deleted")
    if fc.ext in CODE_EXT and fc.added and not code_lines:
        s["scribble"] += 2 * w; why.append("comment-only change")
        return s, why

    ui = _hits(RX["ui"], fc.added) + (3 if RX["ui_path"].search(p) else 0) + (3 if fc.ext in UI_EXT else 0)
    ai = _hits(RX["ai"], fc.added) + (3 if RX["ai_path"].search(p) else 0)
    perf = _hits(RX["perf"], fc.added)
    fix = _hits(RX["fix"], fc.added)
    new_defs = len(RX["defs"].findall("\n".join(fc.added))) - len(RX["defs"].findall("\n".join(fc.removed)))
    churn = min(len(fc.added), len(fc.removed)) / max(1, max(len(fc.added), len(fc.removed)))  # 1 = pure edit

    if ui:
        s["polish"] += min(3, ui / max(3, len(code_lines) / 4)) * w; why.append(f"{ui} UI/style signals")
    if ai >= 2 or (ai and RX["ai_path"].search(p)):
        s["brainwave"] += min(3, 0.6 * ai) * w; why.append(f"{ai} AI/ML signals")
    if perf:
        s["tune"] += min(3, 0.8 * perf) * w * (1.3 if churn > 0.3 else 0.8); why.append(f"{perf} performance signals")
    if fix and fc.status == "M":
        s["unbreak"] += min(3, 0.7 * fix) * w * (0.6 + churn); why.append(f"{fix} fix/guard signals")
    # "whack" is the generic new-feature type: a new file that clearly is AI/UI/perf work goes there instead
    specific = s["brainwave"] + s["polish"] + s["tune"]
    if fc.status == "A" and fc.ext in CODE_EXT:
        s["whack"] += (1.5 if specific else 2.5) * w; why.append("new source file")
    if new_defs > 0:
        s["whack"] += min(3, new_defs) * w * (0.3 if specific else 0.6); why.append(f"{new_defs} new functions/classes")
    if fc.status == "M" and churn > 0.6 and new_defs <= 0 and not (fix or perf or ui or ai):
        s["blueprint"] += 1.2 * w; why.append("restructured existing code")
    if not s:
        s["whack" if len(fc.added) >= len(fc.removed) else "blueprint"] += w
    return s, why


@dataclass
class Analysis:
    files: list
    ranked: list           # [(prefix, confidence 0..1)]
    per_file: dict         # path -> (best prefix, reasons)
    groups: dict           # prefix -> [paths]

    @property
    def prefix(self) -> str:
        return self.ranked[0][0]

    @property
    def ambiguous(self) -> bool:
        return len(self.ranked) > 1 and self.ranked[1][1] >= 0.6 * self.ranked[0][1]

    @property
    def splittable(self) -> bool:
        """Several categories, each owning whole files: a clean split into commits is possible."""
        big = [k for k, v in self.groups.items() if v]
        return len(big) >= 2 and self.ambiguous


def analyze(files: list[FileChange], branch: str = "") -> Analysis:
    total, per_file, groups = defaultdict(float), {}, defaultdict(list)
    for fc in files:
        s, why = score_file(fc)
        for k, v in s.items():
            total[k] += v
        best = max(s, key=s.get)
        per_file[fc.path] = (best, why)
        groups[best].append(fc.path)
    if re.search(r"(^|[/_-])(fix|bug|hotfix)", branch, re.I):
        total["unbreak"] += 2
    if not total:
        total["blueprint"] = 1
    norm = sum(total.values())
    ranked = sorted(((k, v / norm) for k, v in total.items()), key=lambda kv: -kv[1])
    return Analysis(files, ranked, per_file, dict(groups))


# ------------------------------------------------------------------ message writing

def _words(name: str) -> str:
    stem = re.sub(r"\.[^.]+$", "", name.split("/")[-1])
    stem = re.sub(r"([a-z0-9])([A-Z])", r"\1 \2", stem)
    return re.sub(r"[_\-.]+", " ", stem).strip().lower() or name


def _topic(a: Analysis) -> str:
    files = sorted(a.files, key=lambda f: -f.size)
    main = [f for f in files if a.per_file[f.path][0] == a.prefix] or files
    names = list(dict.fromkeys(_words(f.path) for f in main))
    if len(names) == 1:
        return names[0]
    dirs = [f.path.rsplit("/", 1)[0] if "/" in f.path else "" for f in main]
    common = os.path.commonpath(dirs) if all(dirs) else ""
    if common:  # files that live together are named by their folder
        return f"{_words(common)} {' and '.join(names[:2])}" if len(names) == 2 else _words(common)
    return " and ".join(names[:2]) + (" and more" if len(names) > 2 else "")


def fallback_description(a: Analysis) -> str:
    if a.prefix == "scribble" and any("readme" in f.path.lower() for f in a.files):
        return "update readme"
    desc = f"{VERBS[a.prefix]} {_topic(a)}"
    return desc[:68].rsplit(" ", 1)[0] if len(desc) > 68 else desc


def _diff_excerpt(a: Analysis, limit: int = 6000) -> str:
    out = []
    for f in sorted(a.files, key=lambda f: -f.size):
        out.append(f"--- {f.path} ({'new' if f.status == 'A' else 'deleted' if f.status == 'D' else 'renamed' if f.status == 'R' else 'modified'}, +{len(f.added)} -{len(f.removed)})")
        out += ["+" + l for l in f.added[:40]] + ["-" + l for l in f.removed[:15]]
    text = "\n".join(out)
    return text[:limit]


def llm_message(a: Analysis) -> tuple[str, str, list] | None:
    """One LLM call: pick the type among the top candidates (tie-break) and word the message. Validated strictly."""
    # the model may only pick the type when the rules found a close call; otherwise the rules decide
    options = ([k for k, c in a.ranked[:3] if c >= 0.15] if a.ambiguous else []) or [a.prefix]
    reply = llm.chat(
        "You write git commit messages. Reply with JSON only: "
        '{"type": "<one of the allowed types>", "description": "<what changed>", "details": ["<detail>", ...]}. '
        "description: imperative mood, lowercase, at most 60 characters, no type prefix, no trailing period, "
        "describe the actual change (e.g. 'add receipt total parsing'). details: up to 3 short concrete points.",
        "Allowed types (most likely first): " + ", ".join(f"{k} = {PREFIXES[k]}" for k in options)
        + f"\n\nStaged changes:\n{_diff_excerpt(a)}", max_tokens=200, json_mode=True)
    try:
        j = json.loads(reply or "")
    except ValueError:
        return None
    kind = str(j.get("type", "")).strip().lower()
    desc = re.sub(r"^(%s|%s)(\([^)]*\))?:\s*" % ("|".join(PREFIXES), "|".join(CONVENTIONAL)), "",
                  str(j.get("description", "")).strip(), flags=re.I).rstrip(".").strip("\"'` ")
    labels = [v.lower().rstrip("s") for v in PREFIXES.values()]
    if kind not in options or not desc or len(desc) > 72 or "commit type" in desc.lower() \
            or any(l in desc.lower() for l in labels):
        return None  # the model echoed the category label instead of describing the change
    details = [str(d).strip().rstrip(".") for d in (j.get("details") or []) if str(d).strip()][:3]
    return kind, desc[0].lower() + desc[1:], [f"- {d[0].lower() + d[1:]}" for d in details if len(d) <= 100]


def suggest(a: Analysis, use_llm: bool = True) -> tuple[str, str]:
    """Returns (header, body)."""
    got = llm_message(a) if use_llm else None
    if got:
        prefix, desc, body = got
    else:
        prefix, body = a.prefix, []
        desc = fallback_description(a)
    others = [k for k, c in a.ranked if k != prefix and c >= 0.2]
    for k in others[:2]:  # changes that also belong to another category are called out, not hidden
        files = ", ".join(p.split("/")[-1] for p in a.groups.get(k, [])[:3])
        body.append(f"- also {k}: {PREFIXES[k].lower()}" + (f" ({files})" if files else ""))
    return f"{prefix}: {desc}", "\n".join(body)
