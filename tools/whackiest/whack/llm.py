"""Optional LLM backend (stdlib only). Everything in wHACKiest works without it.

Order: GitHub Models when running in GitHub Actions with a token, else a local Ollama server.
WHACK_LLM=off|auto|ollama|github selects; WHACK_MODEL / WHACK_GITHUB_MODEL pick the model.
"""
import json
import os
import urllib.request

_ollama_ok = None


def _post(url: str, payload: dict, headers: dict, timeout: float) -> dict:
    req = urllib.request.Request(url, json.dumps(payload).encode(), {"Content-Type": "application/json", **headers})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.load(r)


def _ollama_host() -> str:
    return os.environ.get("OLLAMA_HOST", "http://localhost:11434").rstrip("/")


def _ollama_up() -> bool:
    global _ollama_ok
    if _ollama_ok is None:
        try:
            urllib.request.urlopen(_ollama_host() + "/api/tags", timeout=0.7).read()
            _ollama_ok = True
        except Exception:
            _ollama_ok = False
    return _ollama_ok


def backend() -> str | None:
    mode = os.environ.get("WHACK_LLM", "auto").lower()
    if mode == "off":
        return None
    if mode in ("auto", "github") and os.environ.get("GITHUB_TOKEN") and (mode == "github" or os.environ.get("GITHUB_ACTIONS")):
        return "github"
    if mode in ("auto", "ollama") and _ollama_up():
        return "ollama"
    return None


def chat(system: str, user: str, max_tokens: int = 300, json_mode: bool = False) -> str | None:
    """Returns the model's reply, or None when no backend is available or the call fails."""
    which = backend()
    messages = [{"role": "system", "content": system}, {"role": "user", "content": user}]
    try:
        if which == "github":
            r = _post("https://models.github.ai/inference/chat/completions",
                      {"model": os.environ.get("WHACK_GITHUB_MODEL", "openai/gpt-4.1-mini"), "messages": messages,
                       "temperature": 0, "max_tokens": max_tokens,
                       **({"response_format": {"type": "json_object"}} if json_mode else {})},
                      {"Authorization": "Bearer " + os.environ["GITHUB_TOKEN"], "Accept": "application/json"}, 90)
            return r["choices"][0]["message"]["content"].strip()
        if which == "ollama":
            r = _post(_ollama_host() + "/api/chat",
                      {"model": os.environ.get("WHACK_MODEL", "qwen2.5:3b"), "messages": messages, "stream": False,
                       "options": {"temperature": 0, "num_ctx": 4096, "num_predict": max_tokens}, "keep_alive": "2m",
                       **({"format": "json"} if json_mode else {})},
                      {}, 120)
            return r["message"]["content"].strip()
    except Exception:
        return None
    return None
