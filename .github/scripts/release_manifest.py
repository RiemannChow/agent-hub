"""Render one immutable deployment for the published application image."""
import os
from pathlib import Path
import re


def render(template, digest):
    if not re.fullmatch(r"sha256:[0-9a-f]{64}", digest):
        raise ValueError("Expected the SHA-256 digest of the published image")
    if template.count("@__IMAGE_DIGEST__") != 1:
        raise ValueError("Expected exactly one application image placeholder")
    return template.replace("@__IMAGE_DIGEST__", "@" + digest)


if __name__ == "__main__":
    print(render(Path("k8s/deployment.yaml").read_text(), os.environ["IMAGE_DIGEST"]), end="")
