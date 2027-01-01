from pathlib import Path
import unittest

from release_manifest import render


class ManifestTest(unittest.TestCase):
    def test_render_current_deployment(self):
        digest = "sha256:" + "a" * 64
        template = Path("k8s/deployment.yaml").read_text()
        result = render(template, digest)
        self.assertIn("image: ghcr.io/riemannchow/agent-hub@" + digest, result)
        self.assertNotIn(":latest", result)
        self.assertNotIn("__IMAGE_DIGEST__", result)
        for invalid in ["latest", "", digest[:-1], digest + "\n", digest + ":tag"]:
            with self.assertRaises(ValueError):
                render(template, invalid)
        for invalid in [result, template + template]:
            with self.assertRaises(ValueError):
                render(invalid, digest)


if __name__ == "__main__":
    unittest.main()
