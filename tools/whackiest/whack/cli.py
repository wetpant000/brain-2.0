"""wHACKiest command line.

  whack.py install [--strict]          install the git hooks into the current repository
  whack.py suggest                     show the analysis and suggested message for staged changes
  whack.py commit                      interactive: review, edit, change prefix, then commit
  whack.py prepare-commit-msg FILE [SOURCE]   (git hook) pre-fill the editor with a suggestion
  whack.py commit-msg FILE             (git hook) enforce / add the wHACKiest prefix
  whack.py readme [--problem P] [--out README.md] [--check]   generate or update the README
"""
import argparse
import os
import re
import subprocess
import sys
from pathlib import Path

from whack.classify import CONVENTIONAL, HEADER_RE, PREFIXES, analyze, git, staged_changes, suggest

HOOK_MARK = "# wHACKiest hook"


def _analysis():
    files = staged_changes()
    if not files:
        return None
    return analyze(files, git("rev-parse", "--abbrev-ref", "HEAD").strip())


def _explain(a, comment: str = "#") -> str:
    c = comment
    top = ", ".join(f"{k} {v:.0%}" for k, v in a.ranked[:3])
    lines = [f"{c} wHACKiest: review and edit the message above, then save to commit.",
             f"{c} An empty message aborts the commit.",
             f"{c}", f"{c} Classified as: {top}"]
    for path, (best, why) in list(a.per_file.items())[:12]:
        lines.append(f"{c}   {best:<10} {path}  ({', '.join(why) or 'general change'})")
    if a.ambiguous:
        lines.append(f"{c}")
        lines.append(f"{c} These changes are mixed; pick the prefix that matches your intent.")
        if a.splittable:
            lines.append(f"{c} Or split them into separate commits, for example:")
            for k, paths in list(a.groups.items())[:3]:
                lines.append(f"{c}   {k}: git add {' '.join(paths[:4])}{' ...' if len(paths) > 4 else ''}")
    lines.append(f"{c}")
    lines.append(f"{c} Prefixes: " + ", ".join(PREFIXES))
    return "\n".join(lines) + "\n"


def _comment_char() -> str:
    c = git("config", "core.commentChar").strip()
    return c if c and c != "auto" else "#"


# ------------------------------------------------------------------ hooks

def prepare_commit_msg(path: str, source: str = "") -> int:
    source = source or os.environ.get("PRE_COMMIT_COMMIT_MSG_SOURCE", "")
    if source in ("merge", "squash", "commit", "message") or os.environ.get("WHACK_SKIP"):
        return 0  # amend/merge/-m: leave the user's message alone (commit-msg still checks it)
    a = _analysis()
    if a is None:
        return 0
    header, body = suggest(a)
    msg_file = Path(path)
    existing = msg_file.read_text() if msg_file.exists() else ""
    if existing.strip() and not existing.lstrip().startswith(_comment_char()):
        return 0  # a template or message is already there
    msg_file.write_text(header + "\n" + (f"\n{body}\n" if body else "") + "\n" + _explain(a, _comment_char()) + existing)
    return 0


def commit_msg(path: str) -> int:
    msg_file = Path(path)
    c = _comment_char()
    text = msg_file.read_text()
    lines = [l for l in text.splitlines() if not l.startswith(c)]
    if not "".join(lines).strip():
        return 0  # git aborts empty messages itself
    first = next(l for l in lines if l.strip()).strip()
    if HEADER_RE.match(first) or first.startswith(("Merge ", "Revert ", "fixup!", "squash!")):
        return 0
    conv = re.match(r"^(%s)(\([^)]*\))?(!)?:\s*(.+)$" % "|".join(CONVENTIONAL), first)
    if conv:  # feat: x  ->  whack: x
        new_first = f"{CONVENTIONAL[conv.group(1)]}{conv.group(2) or ''}{conv.group(3) or ''}: {conv.group(4)}"
        reason = f"mapped '{conv.group(1)}' to '{CONVENTIONAL[conv.group(1)]}'"
    else:
        if os.environ.get("WHACK_STRICT") or git("config", "--bool", "whack.strict").strip() == "true":
            sys.stderr.write(f"wHACKiest: the first line must be '<prefix>: <description>'.\n"
                             f"Prefixes: {', '.join(PREFIXES)}\nRun 'tools/whackiest/whack.py suggest' for a suggestion.\n")
            return 1
        a = _analysis()
        prefix = a.prefix if a else "blueprint"
        desc = first[0].lower() + first[1:] if first else first
        new_first = f"{prefix}: {desc}"
        reason = f"classified staged changes as '{prefix}'"
    msg_file.write_text(text.replace(first, new_first, 1))
    sys.stderr.write(f"wHACKiest: {reason} -> {new_first}\n")
    return 0


# ------------------------------------------------------------------ user commands

def cmd_suggest() -> int:
    a = _analysis()
    if a is None:
        print("Nothing staged. Stage changes with 'git add' first.")
        return 1
    header, body = suggest(a)
    print(header + (f"\n\n{body}" if body else "") + "\n")
    print(_explain(a, "  "))
    return 0


def cmd_commit() -> int:
    a = _analysis()
    if a is None:
        print("Nothing staged. Stage changes with 'git add' first.")
        return 1
    header, body = suggest(a)
    while True:
        print("\n" + header + (f"\n\n{body}" if body else ""))
        print("\n" + _explain(a, "  "))
        choice = input("[y] commit  [e] edit in editor  [p] change prefix  [r] rewrite without AI  [n] cancel: ").strip().lower() or "y"
        if choice == "n":
            return 1
        if choice == "r":
            header, body = suggest(a, use_llm=False)
            continue
        if choice == "p":
            print("  " + "  ".join(f"{i}) {k}" for i, k in enumerate(PREFIXES, 1)))
            pick = input("prefix number or name: ").strip()
            names = list(PREFIXES)
            new = names[int(pick) - 1] if pick.isdigit() and 0 < int(pick) <= len(names) else pick
            if new in PREFIXES:
                header = new + header[header.index(":"):]
            continue
        msg = header + (f"\n\n{body}" if body else "")
        args = ["git", "commit", "-m", msg] + (["-e"] if choice == "e" else [])
        return subprocess.call(args, env={**os.environ, "WHACK_SKIP": "1"})


def cmd_install(strict: bool) -> int:
    hooks = Path(git("rev-parse", "--git-path", "hooks").strip() or ".git/hooks")
    if not hooks.parent.exists():
        print("Not inside a git repository.")
        return 1
    hooks.mkdir(parents=True, exist_ok=True)
    entry = Path(__file__).resolve().parent.parent / "whack.py"
    for name in ("prepare-commit-msg", "commit-msg"):
        hook = hooks / name
        if hook.exists() and HOOK_MARK not in hook.read_text(errors="replace"):
            print(f"skipped {hook}: an existing hook is there (add '{entry} {name} \"$@\"' to it yourself)")
            continue
        hook.write_text(f'#!/bin/sh\n{HOOK_MARK}\nexec python3 "{entry}" {name} "$@"\n')
        hook.chmod(0o755)
        print(f"installed {hook}")
    if strict:
        subprocess.call(["git", "config", "whack.strict", "true"])
        print("strict mode: commits without a wHACKiest prefix are rejected")
    return 0


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(prog="whack", description="wHACKiest commit classification and README generation")
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("install", help="install the git hooks in this repository")
    p.add_argument("--strict", action="store_true", help="reject messages without a prefix instead of adding one")
    sub.add_parser("suggest", help="show the suggested message for staged changes")
    sub.add_parser("commit", help="review, edit and commit interactively")
    p = sub.add_parser("prepare-commit-msg", help="git hook")
    p.add_argument("file"); p.add_argument("source", nargs="?", default=""); p.add_argument("sha", nargs="?")
    p = sub.add_parser("commit-msg", help="git hook")
    p.add_argument("file")
    p = sub.add_parser("readme", help="generate or update the README")
    p.add_argument("--problem", default="", help="problem statement file (default: auto-detect)")
    p.add_argument("--out", default="README.md")
    p.add_argument("--check", action="store_true", help="exit 1 if the README would change")
    a = ap.parse_args(argv)
    if a.cmd == "install":
        return cmd_install(a.strict)
    if a.cmd == "suggest":
        return cmd_suggest()
    if a.cmd == "commit":
        return cmd_commit()
    if a.cmd == "prepare-commit-msg":
        return prepare_commit_msg(a.file, a.source)
    if a.cmd == "commit-msg":
        return commit_msg(a.file)
    if a.cmd == "readme":
        from whack.readme import run
        return run(a.problem, a.out, a.check)
    return 1
