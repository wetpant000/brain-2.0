"""Classifier tests: each case builds a throwaway repo, stages a change and checks the prefix.
Run: WHACK_LLM=off python3 -m unittest discover -s tools/whackiest/tests"""
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
os.environ.setdefault("WHACK_LLM", "off")

from whack.classify import analyze, staged_changes, suggest  # noqa: E402

BASE = {
    "app/server.py": "from fastapi import FastAPI\napp = FastAPI()\n\n@app.get('/items')\ndef items(user_id):\n    data = load(user_id)\n    return data['items']\n",
    "app/search.py": "def search(rows, q):\n    out = []\n    for r in rows:\n        if q in r:\n            out.append(r)\n    return out\n",
    "web/styles.css": ".card { padding: 8px; color: #333; }\n",
    "README.md": "# Demo\n\nA demo project.\n",
    "app/util.py": "def helper(x):\n    return x * 2\n\ndef other(y):\n    return y + 1\n",
}


def run(cwd, *args):
    subprocess.run(args, cwd=cwd, check=True, capture_output=True)


class Repo:
    def __enter__(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.d = Path(self.tmp.name)
        run(self.d, "git", "init", "-q", "-b", "main")
        run(self.d, "git", "config", "user.email", "t@example.com")
        run(self.d, "git", "config", "user.name", "t")
        for p, t in BASE.items():
            self.write(p, t)
        run(self.d, "git", "add", "-A")
        run(self.d, "git", "commit", "-qm", "whack: base")
        return self

    def write(self, path, text):
        f = self.d / path
        f.parent.mkdir(parents=True, exist_ok=True)
        f.write_text(text)

    def stage(self):
        run(self.d, "git", "add", "-A")
        return analyze(staged_changes(str(self.d)))

    def __exit__(self, *exc):
        self.tmp.cleanup()


class ClassifyTests(unittest.TestCase):
    def check(self, mutate, expected):
        with Repo() as r:
            mutate(r)
            a = r.stage()
            self.assertEqual(a.prefix, expected, f"ranked={a.ranked} per_file={a.per_file}")
            header, _ = suggest(a, use_llm=False)
            self.assertTrue(header.startswith(expected + ": "), header)
            return a

    def test_whack_new_feature(self):
        self.check(lambda r: r.write("app/payments.py",
                   "class Payments:\n    def charge(self, amount):\n        return {'ok': True, 'amount': amount}\n\n"
                   "    def refund(self, pid):\n        return {'ok': True, 'id': pid}\n"), "whack")

    def test_unbreak_bug_fix(self):
        self.check(lambda r: r.write("app/server.py", BASE["app/server.py"].replace(
            "    data = load(user_id)\n    return data['items']",
            "    data = load(user_id)\n    if data is None:\n        return []  # fix crash for unknown users\n    return data.get('items', [])")), "unbreak")

    def test_polish_ui(self):
        self.check(lambda r: r.write("web/styles.css",
                   ".card { padding: 16px; color: #222; border-radius: 12px; box-shadow: 0 2px 8px #0002; }\n"
                   ".button { font-weight: 600; padding: 10px 18px; }\n"), "polish")

    def test_brainwave_ml(self):
        self.check(lambda r: r.write("app/brain.py",
                   "import ollama\n\nMODEL = 'qwen2.5:3b'\n\ndef classify(text):\n"
                   "    prompt = f'Classify: {text}'\n    r = ollama.chat(model=MODEL, messages=[{'role': 'user', 'content': prompt}])\n"
                   "    return r.message.content\n"), "brainwave")

    def test_experiment(self):
        self.check(lambda r: r.write("experiments/try_vector_db.py", "def main():\n    print('trying a vector db')\n"), "experiment")

    def test_blueprint_rename(self):
        def m(r):
            run(r.d, "git", "mv", "app/util.py", "app/helpers.py")
        self.check(m, "blueprint")

    def test_scribble_docs(self):
        self.check(lambda r: r.write("README.md", "# Demo\n\nA demo project.\n\n## Install\n\npip install -r requirements.txt\n"), "scribble")

    def test_tune_performance(self):
        self.check(lambda r: r.write("app/search.py",
                   "from functools import lru_cache\n\n@lru_cache(maxsize=1024)\ndef search(rows, q):\n"
                   "    # cached: avoid re-scanning on repeated queries (perf)\n    return [r for r in rows if q in r]\n"), "tune")

    def test_checkpoint_tests(self):
        self.check(lambda r: r.write("tests/test_search.py",
                   "from app.search import search\n\ndef test_search():\n    assert search(['ab', 'c'], 'a') == ['ab']\n"), "checkpoint")

    def test_mixed_is_flagged(self):
        def m(r):
            r.write("README.md", BASE["README.md"] + "\n## Usage\n\nRun the server and open /items in a browser.\n" * 3)
            r.write("tests/test_util.py", "from app.util import helper\n\ndef test_helper():\n    assert helper(2) == 4\n" * 3)
        a = self.check(m, "checkpoint") if False else None
        with Repo() as r:
            m(r)
            a = r.stage()
            self.assertTrue(a.ambiguous, a.ranked)
            self.assertTrue(a.splittable)
            _, body = suggest(a, use_llm=False)
            self.assertIn("- also", body)

    def test_conventional_prefix_mapping(self):
        from whack.cli import commit_msg
        with Repo() as r:
            r.write("app/new.py", "def f():\n    return 1\n")
            run(r.d, "git", "add", "-A")
            msg = r.d / "MSG"
            msg.write_text("feat: add f helper\n")
            cwd = os.getcwd()
            os.chdir(r.d)
            try:
                commit_msg(str(msg))
            finally:
                os.chdir(cwd)
            self.assertTrue(msg.read_text().startswith("whack: add f helper"))


if __name__ == "__main__":
    unittest.main()
