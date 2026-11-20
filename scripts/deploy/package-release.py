#!/usr/bin/env python3
"""Package exactly the tested production files; never package checkout-local env files."""
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
from datetime import datetime, timezone

COMPONENT = "be"
ROOT = Path(__file__).resolve().parents[2]


def main():
    version = sys.argv[1]
    if not re.fullmatch(r"[0-9]+-[0-9]+-[0-9a-f]{7}", version):
        raise SystemExit("Expected run-attempt-short-sha deployment version")
    dist = ROOT / "dist"
    dist.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="release-", dir=dist) as temporary:
        payload = Path(temporary) / "payload"
        if COMPONENT == "fe":
            source = ROOT / ".next/standalone"
            if not (source / "server.js").is_file():
                raise SystemExit("Run yarn build first")
            shutil.copytree(source, payload, symlinks=True)
            shutil.rmtree(payload / ".next/cache", ignore_errors=True)
            for path in payload.glob(".env*"):
                if path.is_file():
                    path.unlink()
        else:
            payload.mkdir()
            jars = [p for p in (ROOT / "build/libs").glob("*.jar") if not p.name.endswith("-plain.jar")]
            if len(jars) != 1:
                raise SystemExit("Expected exactly one executable JAR; run ./gradlew clean bootJar")
            shutil.copy2(jars[0], payload / "app.jar")
        script = payload / "scripts/deploy/deploy.sh"
        script.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(ROOT / "scripts/deploy/deploy.sh", script)
        commit = os.getenv("GITHUB_SHA") or subprocess.check_output(
            ["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
        (payload / "build-info.json").write_text(json.dumps({
            "component": COMPONENT, "version": version, "commit": commit,
            "built_at": datetime.now(timezone.utc).isoformat(),
        }) + "\n")
        (payload / "release.env").write_text(f"SILMU_RELEASE_VERSION={version}\n")
        with (payload / "release-manifest.sha256").open("w") as manifest:
            for path in sorted(payload.rglob("*")):
                if not path.is_file() or path.is_symlink() or path.name == "release-manifest.sha256":
                    continue
                name = "./" + path.relative_to(payload).as_posix()
                if any(c in name for c in "\\\n\r"):
                    raise SystemExit("Unexpected release filename")
                digest = hashlib.sha256(path.read_bytes()).hexdigest()
                manifest.write(f"{digest}  {name}\n")
        archive = dist / f"silmu-{COMPONENT}.tar.gz"
        with tarfile.open(archive, "w:gz", dereference=False) as bundle:
            bundle.add(payload, arcname=".")
        digest = hashlib.sha256(archive.read_bytes()).hexdigest()
        archive.with_name(archive.name + ".sha256").write_text(f"{digest}  {archive.name}\n")
        print(f"Packaged {COMPONENT} {version}: {archive.name} sha256={digest}")


if __name__ == "__main__":
    main()
