#!/usr/bin/env python3
"""Generate the offline SBAR handovers bundled in app/src/main/assets/sbar/.

Input: the de-identified prompts written by the app's own Kotlin de-identification code
(`./gradlew :domain:exportPrompts` -> domain/build/prompts/<id>.{system,user}.txt).

Backend, in order:
  1. ANTHROPIC_API_KEY set  -> Anthropic Messages API (model from WARDROUND_MODEL).
  2. otherwise              -> Claude Code CLI headless: `claude -p --model <id> --output-format json`.
The model id actually reported by the backend is recorded in each asset, with a timestamp.
If both fail, the script stops: it never writes text attributed to a model that did not produce it.

Usage: python3 scripts/gen_sbar.py [patientId ...]
"""
import json
import os
import re
import subprocess
import sys
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PROMPTS = ROOT / "domain" / "build" / "prompts"
OUT = ROOT / "app" / "src" / "main" / "assets" / "sbar"
MODEL = os.environ.get("WARDROUND_MODEL", "claude-opus-5-5")
REQUIRED = ("situation", "background", "assessment", "recommendation")


def via_api(system, user):
    body = json.dumps({"model": MODEL, "max_tokens": 900, "system": system,
                       "messages": [{"role": "user", "content": user}]}).encode()
    req = urllib.request.Request("https://api.anthropic.com/v1/messages", data=body, headers={
        "x-api-key": os.environ["ANTHROPIC_API_KEY"], "anthropic-version": "2023-06-01",
        "content-type": "application/json"})
    with urllib.request.urlopen(req, timeout=120) as r:
        resp = json.load(r)
    text = "".join(b.get("text", "") for b in resp.get("content", []) if b.get("type") == "text")
    return text, resp.get("model", MODEL), "anthropic-messages-api"


def via_cli(system, user):
    # Run from an empty temp dir with no tools so the CLI only answers the prompt.
    cmd = ["claude", "-p", "--model", MODEL, "--output-format", "json", "--tools", "",
           "--system-prompt", system, "--setting-sources", "", "--no-session-persistence", user]
    cwd = Path("/tmp/wardround-sbar-cwd")
    cwd.mkdir(exist_ok=True)
    p = subprocess.run(cmd, capture_output=True, text=True, timeout=600, cwd=cwd)
    if p.returncode != 0:
        raise RuntimeError("claude CLI failed: " + (p.stderr or p.stdout)[-500:])
    resp = json.loads(p.stdout)
    if resp.get("is_error"):
        raise RuntimeError("claude CLI error: " + str(resp.get("result"))[:500])
    usage = resp.get("modelUsage") or {}
    # modelUsage lists every model the CLI touched; the answering model is the one with output tokens
    models = sorted(usage.items(), key=lambda kv: -(kv[1].get("outputTokens") or 0))
    model = models[0][0] if models else MODEL
    return resp.get("result", ""), model, "claude-code-cli"


def parse(text):
    m = re.search(r"\{.*\}", text, re.S)
    if not m:
        raise ValueError("no JSON in model output: " + text[:300])
    o = json.loads(m.group(0))
    for k in REQUIRED:
        if not str(o.get(k, "")).strip():
            raise ValueError("missing " + k)
    qs = []
    for q in o.get("questions", []):
        if isinstance(q, dict) and str(q.get("question", "")).strip() and str(q.get("answer", "")).strip():
            qs.append({"question": q["question"].strip(), "answer": q["answer"].strip()})
    qs = qs[:3]
    if len(qs) != 3:
        raise ValueError("need 3 answered questions, got %d" % len(qs))
    return {k: o[k].strip() for k in REQUIRED}, qs


def main():
    ids = sys.argv[1:] or sorted(p.name.split(".")[0] for p in PROMPTS.glob("*.user.txt"))
    if not ids:
        sys.exit("No prompts found. Run ./gradlew :domain:exportPrompts first.")
    OUT.mkdir(parents=True, exist_ok=True)
    backend = via_api if os.environ.get("ANTHROPIC_API_KEY") else via_cli
    for pid in ids:
        system = (PROMPTS / (pid + ".system.txt")).read_text()
        user = (PROMPTS / (pid + ".user.txt")).read_text()
        last = None
        for attempt in range(3):
            try:
                text, model, source = backend(system, user)
                sbar, qs = parse(text)
                break
            except Exception as e:  # retry malformed output, then give up loudly
                last = e
                print("  %s attempt %d failed: %s" % (pid, attempt + 1, e), file=sys.stderr)
        else:
            sys.exit("Giving up on %s: %s" % (pid, last))
        asset = {
            "patientId": pid,
            "model": model,
            "generatedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "source": source,
            "label": "AI-generated (model id: %s) at build time from the de-identified synthetic record" % model,
            "sbar": dict(sbar, questions=qs),
        }
        (OUT / (pid + ".json")).write_text(json.dumps(asset, indent=1, ensure_ascii=False) + "\n")
        print("wrote", pid, model)


if __name__ == "__main__":
    main()
