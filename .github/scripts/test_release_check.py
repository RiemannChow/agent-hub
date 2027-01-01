import unittest
from unittest.mock import patch

from release_check import check_cases, read_answer, smoke


class ReleaseTest(unittest.TestCase):
    def test_golden_requires_exact_set(self):
        cases = [{"id": "a"}, {"id": "b"}]
        report = {"status": "passed", "results": [dict(x, passed=True) for x in cases]}
        check_cases(cases, report)
        for results in [[], report["results"][:1], report["results"][:1] * 2,
                        [dict(x, passed=False) for x in cases]]:
            with self.assertRaises(ValueError):
                check_cases(cases, dict(report, results=results))
        with self.assertRaises(ValueError):
            check_cases(cases, dict(report, status="skipped"))

    def test_stream_needs_tokens_and_matching_completion(self):
        tokens = [b'event:token', b'data:{"delta":"answer"}']
        end = [b'event:completed', b'data:{"conversationId":"c"}']
        self.assertEqual("answer", read_answer(tokens + end, "c"))
        for stream in [tokens, end, tokens + [b'event:error', b'data:{}'] + end]:
            with self.assertRaises(ValueError):
                read_answer(stream, "c")
        with self.assertRaises(ValueError):
            read_answer(tokens + end, "wrong")

    @patch("release_check.request")
    def test_history_and_follow_up(self, request):
        env = dict(STAGING_ORIGIN="https://localhost", STAGING_CHAT_TOKEN="test",
                   STAGING_QUESTION="one", STAGING_FOLLOW_UP="two",
                   STAGING_EXPECTED="alpha", STAGING_FOLLOW_UP_EXPECTED="beta")
        history = [dict(type=kind, content=text) for kind, text in
                   zip(["user", "assistant"] * 2, ["one", "alpha", "two", "beta"])]
        request.side_effect = ["alpha", "beta", history]
        smoke(env)
        first, second, reload = request.call_args_list
        self.assertEqual(first.args[3]["conversationId"], second.args[3]["conversationId"])
        self.assertTrue(reload.args[2].endswith(first.args[3]["conversationId"]))
        request.side_effect = ["alpha", "beta", history[:-1]]
        with self.assertRaises(ValueError):
            smoke(env)


if __name__ == "__main__":
    unittest.main()
