"""Optional LLM backend (stdlib only). Everything in wHACKiest works without it.

Backends, in order:
  1. Any OpenAI-compatible chat endpoint: WHACK_LLM_URL (full .../chat/completions URL),
     WHACK_LLM_KEY (API key, optional) and WHACK_LLM_MODEL. Works with Azure AI Foundry,
     OpenRouter, Groq, vLLM, or Ollama's /v1 endpoint. This is what CI uses.
  2. A local Ollama server (OLLAMA_HOST, default http://localhost:11434), model WHACK_MODEL.
WHACK_LLM=off disables the LLM; WHACK_LLM=openai|ollama forces one backend.
"""
import json
import os
import sys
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
    if mode in ("auto", "openai") and os.environ.get("WHACK_LLM_URL"):
        return "openai"
    if mode in ("auto", "ollama") and _ollama_up():
        return "ollama"
    return None


def chat(system: str, user: str, max_tokens: int = 300, json_mode: bool = False) -> str | None:
    """Returns the model's reply, or None when no backend is available or the call fails (reported on stderr)."""
    which = backend()
    messages = [{"role": "system", "content": system}, {"role": "user", "content": user}]
    try:
        if which == "openai":
            key = os.environ.get("WHACK_LLM_KEY", "")
            r = _post(os.environ["WHACK_LLM_URL"],
                      {"model": os.environ.get("WHACK_LLM_MODEL", "gpt-4.1-mini"), "messages": messages,
                       "temperature": 0, "max_tokens": max_tokens,
                       **({"response_format": {"type": "json_object"}} if json_mode else {})},
                      {"Authorization": f"Bearer {key}", "api-key": key} if key else {}, 90)
            return r["choices"][0]["message"]["content"].strip()
        if which == "ollama":
            r = _post(_ollama_host() + "/api/chat",
                      {"model": os.environ.get("WHACK_MODEL", "qwen2.5:3b"), "messages": messages, "stream": False,
                       "options": {"temperature": 0, "num_ctx": 4096, "num_predict": max_tokens}, "keep_alive": "2m",
                       **({"format": "json"} if json_mode else {})},
                      {}, 120)
            return r["message"]["content"].strip()
    except Exception as e:
        sys.stderr.write(f"wHACKiest: LLM call to {which} failed ({type(e).__name__}: {str(e)[:120]}); using plain text\n")
        return None
    return None
