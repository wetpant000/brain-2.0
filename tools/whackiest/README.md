# wHACKiest: commit classification and personalized READMEs

Solution to **wHACKiest Brownie Challenge 1**. Python 3.10+ standard library only, so it runs in any repository and on any GitHub runner.

## 1. Commit classification (git hooks)

```bash
python3 tools/whackiest/whack.py install          # add the hooks to this repository
git add -A && git commit                          # editor opens with a suggested message
```

| Hook | What it does |
|---|---|
| `prepare-commit-msg` | Reads the staged diff, classifies it and pre-fills the editor with `<prefix>: <description>`, a short body, and commented reasons per file. Review, edit, save to commit; an empty message aborts. |
| `commit-msg` | `git commit -m "..."` without a prefix gets one added from the staged changes; Conventional Commits types are mapped (`feat`→`whack`, `fix`→`unbreak`, `docs`→`scribble`, ...). `install --strict` rejects instead. |

Other commands: `whack.py suggest` (dry run with reasons) and `whack.py commit` (interactive: accept, edit, change prefix, regenerate).

**How it classifies.** Every staged file is scored per category from its path (tests, docs, `experiments/`, UI folders, build files), its change type (new, renamed, deleted) and the lines it adds or removes (fix guards, cache/batching, style properties, model and prompt code, new functions). Scores are weighted by change size and summed. The result is explainable: the editor shows each file's category and why.

**Ambiguous or mixed changes.** When the top two categories are close, the message keeps the dominant prefix, lists the other category in the body (`- also polish: ...`), and the comments suggest the exact `git add` commands to split it into separate commits. With an LLM available (Ollama locally, or `WHACK_LLM_URL`), it breaks the tie and writes the wording; the result is validated and falls back to deterministic text if the model returns junk.

| Prefix | Purpose |
|---|---|
| whack | New features |
| unbreak | Bug fixes |
| polish | UI/UX improvements |
| brainwave | AI/ML implementations |
| experiment | Experiments and prototypes |
| blueprint | Architecture and refactoring |
| scribble | Documentation |
| tune | Performance improvements |
| checkpoint | Testing and validation |

## 2. Personalized README (GitHub Action)

```yaml
permissions: { contents: write }
steps:
  - uses: actions/checkout@v4
  - uses: wetpant000/pendant-mcp/tools/whackiest@main   # or ./tools/whackiest in this repo
    with:
      problem-statement: PROBLEM_STATEMENT.md
      llm-url: ${{ vars.WHACK_LLM_URL }}        # optional, any OpenAI-compatible endpoint
      llm-model: ${{ vars.WHACK_LLM_MODEL }}
      llm-key: ${{ secrets.WHACK_LLM_KEY }}
```

It reads the problem statement and the repository (manifests, routes, MCP tools, CLI commands, app screens, model names, crypto, protocols, hardware diagrams), decides the project type (AI/ML, fintech, web, developer tool, mobile, IoT, or a mix), and writes sections for that type:

| Type | Extra sections |
|---|---|
| AI / ML | Models, Data, Evaluation |
| Fintech | Financial use case, Transaction workflow, Security considerations |
| Web | Architecture, API |
| Developer tool | Commands, Integrations |
| Mobile | App screens, Permissions |
| IoT | Hardware, Communication |

Every README also gets Overview, Key features, Tech stack, Getting started and Project structure, unless a human already wrote that section (matched by heading, e.g. "Run it" counts as Getting started). Human text is never edited. Generated sections sit between `<!-- whack:auto -->` markers with a fingerprint of their facts, so they are only rewritten when the code they describe changes. Prose for the Overview comes from an optional OpenAI-compatible endpoint in CI (or Ollama locally); without one it uses deterministic text built from the problem statement. (GitHub Models, the obvious free choice, was retired on 2026-07-30.)

Run locally: `python3 tools/whackiest/whack.py readme --problem PROBLEM_STATEMENT.md`.

## Tests

```bash
WHACK_LLM=off python3 -m unittest discover -s tools/whackiest/tests -v
```

Covers all nine prefixes, mixed changes, Conventional Commits mapping, four project types getting their own README sections, facts pulled from code, preserving human sections, idempotence, and refreshing when code changes.
