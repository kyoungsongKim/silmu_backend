"""Check release contents and account-specific IAM boundaries without AWS access."""
import importlib.util
import json
import os
from pathlib import Path
import sys
import tarfile
import tempfile
import unittest
from unittest.mock import patch

REPO = Path(__file__).resolve().parents[2]


def module(name):
    spec = importlib.util.spec_from_file_location(name, REPO / f"scripts/deploy/{name}.py")
    result = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(result)
    return result


class ReleaseTest(unittest.TestCase):
    def test_archive_contains_only_runtime_and_verified_deployment_files(self):
        package = module("package-release")
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            (root / "scripts/deploy").mkdir(parents=True)
            (root / "scripts/deploy/deploy.sh").write_text("#!/bin/bash\n")
            (root / ".env").write_text("DB_PASSWORD=private-checkout-secret")
            if package.COMPONENT == "fe":
                build = root / ".next/standalone"
                (build / ".next/static/chunks").mkdir(parents=True)
                (build / "server.js").write_text("runtime")
                (build / ".next/static/chunks/example.js").write_text("runtime JS")
                (build / ".env.local").write_text("JWT_SECRET=private-checkout-secret")
            else:
                (root / "build/libs").mkdir(parents=True)
                (root / "build/libs/example.jar").write_text("executable fixture")
            with patch.object(package, "ROOT", root), patch.object(sys, "argv", ["package", "42-1-abcdef0"]), patch.dict(os.environ, {"GITHUB_SHA": "a" * 40}):
                package.main()
            with tarfile.open(root / f"dist/silmu-{package.COMPONENT}.tar.gz") as archive:
                names = archive.getnames()
                self.assertIn("./build-info.json", names)
                self.assertIn("./release-manifest.sha256", names)
                self.assertIn("./scripts/deploy/deploy.sh", names)
                self.assertFalse(any(Path(n).name.startswith(".env") for n in names))
                metadata = json.load(archive.extractfile("./build-info.json"))
                self.assertEqual(metadata["version"], "42-1-abcdef0")

    def test_iam_is_scoped_to_this_repository_main_and_own_s3_prefix(self):
        render = module("render-aws")
        with tempfile.TemporaryDirectory() as temporary:
            arguments = ["render", "--account-id", "123456789012", "--bucket", "silmu-example-releases",
                         "--instance-id", "i-0123456789abcdef0", "--output-dir", temporary]
            with patch.object(sys, "argv", arguments):
                render.main()
            trust = json.loads((Path(temporary) / "github-trust.json").read_text())
            subjects = trust["Statement"][0]["Condition"]["StringEquals"]["token.actions.githubusercontent.com:sub"]
            self.assertTrue(all(render.REPOSITORY in s and s.endswith(":ref:refs/heads/main") for s in subjects))
            policy = json.loads((Path(temporary) / "github-deploy-policy.json").read_text())
            self.assertEqual(policy["Statement"][0]["Resource"], f"arn:aws:s3:::silmu-example-releases/silmu/{render.COMPONENT}/releases/*")
            self.assertNotIn("s3:DeleteObject", json.dumps(policy))


if __name__ == "__main__":
    unittest.main()
