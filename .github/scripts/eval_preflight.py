"""Probe the configured model and write machine-readable evaluation outcomes."""
import datetime
import json
import os
from pathlib import Path
import sys
import urllib.error
import urllib.request


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def probe(base, model, key):
    if not key:
        return "skipped", "Missing API key"
    body = {"model": model, "max_tokens": 64,
            "messages": [{"role": "user", "content": "Reply with OK."}]}
    try:
        request = urllib.request.Request(
            base.rstrip("/") + "/v1/messages", json.dumps(body).encode(),
            {"content-type": "application/json", "anthropic-version": "2023-06-01",
             "x-api-key": key})
        with urllib.request.build_opener(NoRedirect).open(request, timeout=20) as response:
            payload = json.load(response)
    except urllib.error.HTTPError as exc:
        status = "skipped" if exc.code in (401, 403) else "failed"
        return status, f"HTTP {exc.code}"
    except (OSError, ValueError):
        return "failed", "Gateway unavailable or invalid JSON"
    if (isinstance(payload, dict) and payload.get("type") == "message"
            and payload.get("role") == "assistant" and not payload.get("error")
            and isinstance(payload.get("content"), list)
            and any(isinstance(block, dict) and block.get("type") == "text"
                    and isinstance(block.get("text"), str) and block["text"].strip()
                    for block in payload["content"])):
        return "ready", "Valid model reply"
    return "failed", "Invalid model reply"


def choose(env):
    base = env["AGENT_MODEL_BASE_URL"]
    status, reason = probe(base, env["AGENT_MODEL_NAME"], env.get("AGENT_MODEL_API_KEY"))
    reason = "Primary gateway — " + reason
    if status != "ready" and env.get("AGENT_FALLBACK_MODEL_NAME") and env.get("AGENT_FALLBACK_API_KEY"):
        other, detail = probe(env.get("AGENT_FALLBACK_BASE_URL") or base,
                              env["AGENT_FALLBACK_MODEL_NAME"], env["AGENT_FALLBACK_API_KEY"])
        reason += ". Fallback gateway — " + detail
        if other == "ready":
            return other, reason, True
        if other == "failed":
            status = "failed"
    return status, reason, False


def outcome(path, status, reason):
    if path.exists():
        report = json.loads(path.read_text(encoding="utf-8"))
        summary = report["summary"]
        count = summary["total"]
        if (status == "passed" and (count <= 0 or count != len(report["results"])
                                    or summary["passed"] != count or summary["failed"])):
            status, reason = "failed", "Incomplete or failing golden set"
    else:
        if status == "passed":
            status, reason = "failed", "Missing evaluation report"
        report = {"generated_at": datetime.datetime.now(datetime.timezone.utc).isoformat(),
                  "url": "http://localhost:8080", "dataset": "eval/golden.yaml",
                  "summary": {"total": 0, "passed": 0, "failed": 0, "pass_rate": None},
                  "results": []}
    report.update(status=status, reason=reason)
    path.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    return report


def main():
    if sys.argv[1] == "probe":
        status, reason, fallback = choose(os.environ)
        with open(os.environ["GITHUB_OUTPUT"], "a") as output:
            print(f"status={status}\nuse_fallback={str(fallback).lower()}", file=output)
        print(reason)
        if status == "ready":
            return 0
    else:
        status = "passed" if os.environ["JOB_STATUS"] == "success" else "failed"
        reason = "Golden set completed" if status == "passed" else "Setup or evaluation failed"

    report = outcome(Path("eval-report.json"), status, reason)
    counts = report["summary"]
    message = (f"Golden set — {report['status'].upper()} · {counts['total']} executed · "
               f"{counts['passed']} passed · {counts['failed']} failed")
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as summary:
        print(f"## {message}\n\n{report['reason']}", file=summary)
    print(message)
    if report["status"] == "skipped":
        print("::warning::Evaluation skipped. Check model access and CI credentials.")
    return int(report["status"] == "failed")


if __name__ == "__main__":
    sys.exit(main())
