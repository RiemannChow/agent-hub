import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from urllib.error import HTTPError

from eval_preflight import choose, outcome, probe


class GatewayTest(unittest.TestCase):
    def test_missing_key(self):
        self.assertEqual(probe("", "", "")[0], "skipped")

    @patch("eval_preflight.urllib.request.build_opener")
    def test_http_and_network_errors(self, opener):
        for code in (401, 403, 429, 500, 503):
            opener.return_value.open.side_effect = HTTPError("", code, "private", {}, None)
            status, reason = probe("https://example.org", "model", "test")
            self.assertEqual(status, "skipped" if code in (401, 403) else "failed")
            self.assertNotIn("private", reason)
        opener.return_value.open.side_effect = TimeoutError()
        self.assertEqual(probe("https://example.org", "model", "test")[0], "failed")

    @patch("eval_preflight.urllib.request.build_opener")
    def test_message_validation(self, opener):
        response = opener.return_value.open.return_value.__enter__.return_value
        for text in ("invalid", "{}", '{"error":"private"}', '{"content":[]}'):
            response.read.return_value = text
            self.assertEqual(probe("https://example.org", "model", "test")[0], "failed")
        response.read.return_value = json.dumps({"type":"message", "role":"assistant",
                                                "content":[{"type":"text", "text":"OK"}]})
        self.assertEqual(probe("https://example.org", "model", "test")[0], "ready")

    @patch("eval_preflight.probe")
    def test_fallback_must_pass_its_own_probe(self, check):
        env = dict(AGENT_MODEL_NAME="model", AGENT_MODEL_BASE_URL="url", AGENT_MODEL_API_KEY="key",
                   AGENT_FALLBACK_MODEL_NAME="secondary", AGENT_FALLBACK_API_KEY="other")
        for status in ("ready", "skipped", "failed"):
            check.side_effect = [("skipped", "HTTP 403"), (status, "fallback")]
            result, _, fallback = choose(env)
            self.assertEqual(result, status)
            self.assertEqual(fallback, status == "ready")

    def test_zero_cases_cannot_pass(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "report"
            self.assertEqual(outcome(path, "skipped", "HTTP 403")["status"], "skipped")
            self.assertEqual(outcome(path, "passed", "")["status"], "failed")
            path.write_text(json.dumps({"summary":{"total":1,"passed":1,"failed":0},"results":[{}]}))
            self.assertEqual(outcome(path, "passed", "")["status"], "passed")
            self.assertEqual(outcome(path, "failed", "")["status"], "failed")


if __name__ == "__main__":
    unittest.main()
