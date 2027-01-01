"""Validate a full evaluation and an authenticated, read-only staging chat."""
import http.client
import json
import os
import sys
import uuid
from urllib.parse import urlsplit


def check_cases(cases, report):
    expected = {case["id"] for case in cases}
    results = report["results"]
    if (not expected or len(expected) != len(cases) or len(results) != len(cases)
            or report["status"] != "passed"
            or {row["id"] for row in results if row["passed"] is True} != expected):
        raise ValueError("Every golden case must run and pass exactly once")


def request(origin, token, path, payload=None):
    url = urlsplit(origin)
    if (url.scheme != "https" or not url.hostname or url.username is not None
            or url.path.strip("/") or url.query or url.fragment):
        raise ValueError("Set STAGING_ORIGIN to an HTTPS origin")
    conn = http.client.HTTPSConnection(url.hostname, url.port, timeout=120)
    try:
        conn.request("POST" if payload else "GET", path,
                     json.dumps(payload) if payload else None,
                     {"Authorization": "Bearer " + token, "Content-Type": "application/json",
                      "Accept": "text/event-stream" if payload else "application/json"})
        response = conn.getresponse()
        if response.status != 200:
            raise ValueError(f"Staging returned HTTP {response.status}")
        if not payload:
            return json.load(response)["messages"]
        if response.headers.get_content_type() != "text/event-stream":
            raise ValueError("Expected an SSE response")
        return read_answer(response, payload["conversationId"])
    finally:
        conn.close()


def read_answer(stream, conversation):
    event = None
    answer = []
    for line in stream:
        key, _, value = line.decode().strip().partition(":")
        if key == "event":
            event = value.strip()
        elif key == "data":
            data = json.loads(value)
            if event == "error":
                raise ValueError("Staging emitted an error")
            if event == "token":
                answer.append(data["delta"])
            if event == "completed" and data["conversationId"] == conversation:
                text = "".join(answer).strip()
                if text:
                    return text
                break
    raise ValueError("Missing answer or matching completion")


def smoke(env):
    origin, token = env["STAGING_ORIGIN"], env["STAGING_CHAT_TOKEN"]
    prompts = [env["STAGING_QUESTION"], env["STAGING_FOLLOW_UP"]]
    expected = [env["STAGING_EXPECTED"], env["STAGING_FOLLOW_UP_EXPECTED"]]
    if not all(x.strip() for x in [origin, token, *prompts, *expected]):
        raise ValueError("Incomplete staging configuration")
    conversation = str(uuid.uuid4())
    for question, match in zip(prompts, expected):
        answer = request(origin, token, "/api/agent/chat",
                         {"message": question, "conversationId": conversation})
        if match not in answer:
            raise ValueError("Unexpected staging answer")
    history = request(origin, token, "/api/agent/conversations/" + conversation)
    users = [m["content"] for m in history if m["type"] == "user"]
    answers = [m["content"] for m in history if m["type"] == "assistant" and m["content"]]
    if users != prompts or len(answers) < 2 or not all(
            match in text for match, text in zip(expected, answers[-2:])):
        raise ValueError("History did not retain both turns")


if __name__ == "__main__":
    try:
        if sys.argv[1:] == ["golden"]:
            import yaml
            with open("eval/golden.yaml", encoding="utf-8") as dataset, open("eval-report.json") as report:
                check_cases(yaml.safe_load(dataset)["cases"], json.load(report))
        elif sys.argv[1:] == ["staging"]:
            smoke(os.environ)
        else:
            raise ValueError("Choose golden or staging")
    except Exception as exc:
        # Keep prompts, tokens, response bodies and connection details out of logs.
        sys.exit(f"Release check failed ({type(exc).__name__})")
