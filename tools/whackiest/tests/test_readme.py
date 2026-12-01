"""README generator tests: the same tool must produce different documentation for different kinds of
projects, keep human-written sections, and be stable when nothing changed.
Run: WHACK_LLM=off python3 -m unittest discover -s tools/whackiest/tests"""
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
os.environ.setdefault("WHACK_LLM", "off")

from whack.readme import analyze_repo, build, plan  # noqa: E402

PROJECTS = {
    "ai-ml": {
        "PROBLEM_STATEMENT.md": "# Crop disease detection\n\nFarmers lose yield to leaf diseases. Build a machine learning model that classifies leaf photos and predicts the disease.\n",
        "requirements.txt": "torch==2.3\nscikit-learn\npandas\n",
        "train.py": "import torch\nMODEL = 'resnet50'\n\ndef evaluate(y, p):\n    accuracy = (y == p).mean()\n    return {'accuracy': accuracy, 'f1': 0.0}\n",
        "data/leaves.csv": "id,label\n1,healthy\n",
    },
    "fintech": {
        "PROBLEM_STATEMENT.md": "# Split bills\n\nFriends lose track of shared expenses. Build a wallet that records every transaction, settles payments over UPI and keeps a ledger.\n",
        "requirements.txt": "flask\nrazorpay\nbcrypt\n",
        "app.py": "from flask import Flask\napp = Flask(__name__)\n\n@app.post('/payments')\ndef create_payment():\n    return {}\n\n@app.post('/refund')\ndef refund():\n    return {}\n",
    },
    "web": {
        "PROBLEM_STATEMENT.md": "# Campus events\n\nStudents miss events. Build a web app dashboard where clubs post events and students RSVP in the browser.\n",
        "package.json": '{"name": "events", "scripts": {"dev": "next dev"}, "dependencies": {"next": "14", "react": "18", "express": "4"}}',
        "server.js": "const app = require('express')();\napp.get('/events', (req, res) => res.json([]));\napp.post('/rsvp', (req, res) => res.json({}));\n",
    },
    "devtool": {
        "PROBLEM_STATEMENT.md": "# Lint commits\n\nDevelopers write messy git commits. Build a CLI tool and GitHub Actions workflow that lints commit messages in the repository.\n",
        "cli.py": "import argparse\nap = argparse.ArgumentParser()\nsub = ap.add_subparsers()\nsub.add_parser('lint', help='check the last commit')\nsub.add_parser('fix', help='rewrite the message')\n",
        ".github/workflows/lint.yml": "on: push\n",
    },
}
EXPECTED = {"ai-ml": ["Models", "Data", "Evaluation"], "fintech": ["Financial use case", "Transaction workflow", "Security considerations"],
            "web": ["Architecture", "API"], "devtool": ["Commands", "Integrations"]}


def make_repo(files: dict) -> tempfile.TemporaryDirectory:
    tmp = tempfile.TemporaryDirectory()
    d = Path(tmp.name)
    for p, t in files.items():
        (d / p).parent.mkdir(parents=True, exist_ok=True)
        (d / p).write_text(t)
    subprocess.run(["git", "init", "-q"], cwd=d, check=True)
    subprocess.run(["git", "add", "-A"], cwd=d, check=True)
    return tmp


class ReadmeTests(unittest.TestCase):
    def test_each_project_type_gets_its_own_sections(self):
        for kind, files in PROJECTS.items():
            with self.subTest(kind=kind), make_repo(files) as tmp:
                f = analyze_repo(Path(tmp))
                self.assertEqual(f["categories"][0], kind, f["scores"])
                md = build(f, "")
                for title in EXPECTED[kind]:
                    self.assertIn(f"## {title}", md, f"{kind} README is missing {title}")
                # sections of categories this project does NOT belong to must not appear
                others = {t for k, ts in EXPECTED.items() if k not in f["categories"] for t in ts} - set(EXPECTED[kind])
                for title in others - {"Data"}:
                    self.assertNotIn(f"## {title}\n", md, f"{kind} README should not have {title}")

    def test_facts_from_code(self):
        with make_repo(PROJECTS["fintech"]) as tmp:
            md = build(analyze_repo(Path(tmp)), "")
            self.assertIn("/payments", md)
            self.assertIn("Razorpay", md)
            self.assertIn("Password hashing", md)
        with make_repo(PROJECTS["ai-ml"]) as tmp:
            md = build(analyze_repo(Path(tmp)), "")
            self.assertIn("resnet50", md)
            self.assertIn("accuracy", md)
            self.assertIn("data/leaves.csv", md)

    def test_keeps_human_sections_and_is_stable(self):
        human = "# My Wallet\n\nHand-written intro.\n\n## Installation\n\nRun `make setup`. Ask Priya for keys.\n\n## Credits\n\nTeam Mouse.\n"
        with make_repo(PROJECTS["fintech"]) as tmp:
            f = analyze_repo(Path(tmp))
            once = build(f, human)
            self.assertIn("Hand-written intro.", once)
            self.assertIn("Ask Priya for keys.", once)  # human 'Installation' kept...
            self.assertNotIn("## Getting started", once)  # ...so no generated duplicate
            self.assertIn("## Credits\n\nTeam Mouse.", once)
            self.assertLess(once.index("## Overview"), once.index("## Installation"))  # overview near the top
            self.assertEqual(build(f, once), once)  # nothing changed -> identical output

    def test_auto_sections_refresh_when_code_changes(self):
        with make_repo(PROJECTS["web"]) as tmp:
            d = Path(tmp)
            first = build(analyze_repo(d), "")
            (d / "server.js").write_text((d / "server.js").read_text() + "app.delete('/events/:id', (req, res) => res.json({}));\n")
            second = build(analyze_repo(d), first)
            self.assertIn("/events/:id", second)
            self.assertEqual(second.count("## API"), 1)


if __name__ == "__main__":
    unittest.main()
