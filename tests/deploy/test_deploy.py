"""Exercise real deployment control flow with isolated files and fake OS services."""
import fcntl
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

REPO = Path(__file__).resolve().parents[2]
COMPONENT = "fe" if (REPO / "package.json").is_file() else "be"
BLUE = 8194 if COMPONENT == "fe" else 8196
GREEN = BLUE + 1
PROXY = 8094 if COMPONENT == "fe" else 8095
VERSION = "42-1-abcdef0"

FAKE = r"""#!/usr/bin/env python3
import json, os, pathlib, subprocess, sys
name = pathlib.Path(sys.argv[0]).name
args = sys.argv[1:]
root = pathlib.Path(os.environ['SANDBOX'])
scenario = os.environ['SCENARIO']
with (root/'events').open('a') as out:
    out.write(json.dumps([name, *args]) + '\n')
if name == 'pgrep':
    sys.exit(0 if scenario.endswith('drain-pending') else 1)
if name == 'systemctl':
    sys.exit(1 if args[0] == 'is-enabled' else 0)
if name == 'id':
    sys.exit(0)
if name == 'chown':
    sys.exit(0)
if name == 'sleep':
    sys.exit(0)
if name == 'install':
    clean=[]
    i=0
    while i < len(args):
        if args[i] in ('-o', '-g'):
            i+=2
        else:
            clean.append(args[i]); i+=1
    sys.exit(subprocess.call(['/usr/bin/install', *clean]))
if name == 'runuser':
    if args[-1] == '--version':
        print('v24.13.1')
    sys.exit(1 if scenario == 'install-fails' and 'yarn' in args else 0)
if name == 'ss':
    if scenario == 'busy-port': print('LISTEN another-application')
    sys.exit(0)
if name == 'curl':
    url=args[-1]
    if url.endswith('/backend/api/system/status'):
        print('/backend/api/system/status/')  # Next trailingSlash returns a 308 body.
        sys.exit(0)
    port=int(url.split(':')[2].split('/')[0])
    if scenario == 'new-unhealthy' and port == int(os.environ['TARGET']): sys.exit(22)
    if scenario.startswith('proxy-unhealthy') and port == int(os.environ['PROXY']): sys.exit(22)
    version = 'old-release' if scenario == 'wrong-release' or scenario == 'proxy-old-release' and port == int(os.environ['PROXY']) else '42-1-abcdef0'
    if '-D' in args:
        pathlib.Path(args[args.index('-D')+1]).write_text('HTTP/1.1 200 OK\r\nX-Silmu-Release: '+version+'\r\n')
    print(json.dumps({'status': 'UP', 'release': version}))
    sys.exit(0)
if name == 'nginx':
    switched = f":{os.environ['TARGET']};" in (root/'upstream.conf').read_text()
    if switched and scenario in ('nginx-invalid', 'rollback-fails') and '-t' in args: sys.exit(1)
    if not switched and scenario == 'rollback-fails' and 'reload' in args: sys.exit(1)
    if switched and scenario == 'reload-fails' and 'reload' in args: sys.exit(1)
    sys.exit(0)
raise SystemExit('Unexpected fake command: '+name)
"""


class DeploymentTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="silmu-deploy-test-")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.app = self.root / "app"
        self.bin = self.root / "bin"
        self.bin.mkdir()
        for name in ("systemctl", "id", "chown", "sleep", "install", "runuser", "ss", "curl", "nginx", "pgrep"):
            command = self.bin / name
            command.write_text(FAKE)
            command.chmod(0o755)
        (self.root / "service").write_text("fixture")
        (self.root / "environment").write_text("fixture")
        self.payload = self.root / "payload"
        self.payload.mkdir()
        (self.payload / "build-info.json").write_text(json.dumps({"version": VERSION}))
        (self.payload / "app.jar").write_text("isolated fixture")
        (self.payload / "server.js").write_text("fixture")
        static = self.payload / ".next/static/chunks"
        static.mkdir(parents=True)
        (static / "original-hash.js").write_text("fixture JS")
        import hashlib
        with (self.payload / "release-manifest.sha256").open("w") as manifest:
            for path in sorted(self.payload.rglob("*")):
                if path.is_file() and path.name != "release-manifest.sha256":
                    manifest.write(hashlib.sha256(path.read_bytes()).hexdigest()+"  ./"+str(path.relative_to(self.payload))+"\n")
        script = (REPO / "scripts/deploy/deploy.sh").read_text()
        script = script.replace('[[ $EUID -eq 0 ]]', '[[ 1 -eq 1 ]]')
        script = script.replace('ROOT="/opt/silmu/$COMPONENT"', 'ROOT="'+str(self.app)+'"')
        script = script.replace('UPSTREAM="/etc/nginx/conf.d/$SERVICE-upstream.conf"', 'UPSTREAM="'+str(self.root/'upstream.conf')+'"')
        script = script.replace('ENV_FILE="/etc/silmu/$SERVICE.env"', 'ENV_FILE="'+str(self.root/'environment')+'"')
        script = script.replace('"/etc/systemd/system/$SERVICE@.service"', '"' + str(self.root / "service") + '"')
        script = script.replace("/run/lock/", str(self.root) + "/")
        script = script.replace('while ((SECONDS < deadline)); do', 'for _ in {1..2}; do')
        script = script.replace('deadline=$((SECONDS + 60))', 'deadline=$((SECONDS - 1))')
        self.script = self.root / "deploy.sh"
        self.script.write_text(script)

    def deploy(self, scenario="success", active=BLUE, version=VERSION):
        self.before = f"upstream silmu_{COMPONENT} {{\n    server 127.0.0.1:{active};\n}}\n"
        (self.root / "upstream.conf").write_text(self.before)
        self.target = GREEN if active == BLUE else BLUE
        env = {**os.environ, "PATH": str(self.bin) + ":" + os.environ["PATH"],
               "SANDBOX": str(self.root), "SCENARIO": scenario, "TARGET": str(self.target), "PROXY": str(PROXY)}
        return subprocess.run(["bash", str(self.script), version, str(self.payload)],
                              env=env, capture_output=True, text=True, timeout=15)

    def events(self):
        return [json.loads(line) for line in (self.root / "events").read_text().splitlines()]

    def assert_previous_preserved(self):
        self.assertEqual((self.root / "upstream.conf").read_text(), self.before)
        stopped_old = ["systemctl", "stop", f"silmu-{COMPONENT}@{BLUE}.service"]
        self.assertNotIn(stopped_old, self.events())

    def test_success_switches_then_stops_previous_slot(self):
        result = self.deploy()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(f":{GREEN};", (self.root / "upstream.conf").read_text())
        events = self.events()
        self.assertLess(events.index(["nginx", "-s", "reload"]), events.index(["systemctl", "stop", f"silmu-{COMPONENT}@{BLUE}.service"]))
        status = json.loads((self.app / "state/last-deploy.json").read_text())
        self.assertEqual(status["status"], "SUCCESS")
        self.assertEqual((self.app / f"slots/{GREEN}").resolve(), self.app / f"releases/{VERSION}")

    def test_next_deploy_alternates_to_blue(self):
        result = self.deploy(active=GREEN)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(f":{BLUE};", (self.root / "upstream.conf").read_text())

    def test_health_and_nginx_failures_preserve_previous_service(self):
        for scenario in ("new-unhealthy", "nginx-invalid", "reload-fails", "proxy-unhealthy", "busy-port", "wrong-release", "proxy-old-release"):
            with self.subTest(scenario=scenario):
                (self.root / "events").write_text("")
                result = self.deploy(scenario)
                self.assertNotEqual(result.returncode, 0)
                self.assert_previous_preserved()
                self.assertFalse((self.app / f"slots/{GREEN}").exists())

    def test_corrupt_artifact_never_touches_service(self):
        (self.payload / "app.jar").write_text("corrupted")
        result = self.deploy()
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse(any(event[0] == "systemctl" for event in self.events()))

    def test_long_running_nginx_worker_keeps_old_slot(self):
        result = self.deploy("drain-pending")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertNotIn(["systemctl", "stop", f"silmu-{COMPONENT}@{BLUE}.service"], self.events())
        status = json.loads((self.app / "state/last-deploy.json").read_text())
        self.assertEqual(status["stage"], "completed-old-slot-retained")

    def test_rollback_waits_for_workers_before_stopping_candidate(self):
        result = self.deploy("proxy-unhealthy-drain-pending")
        self.assertNotEqual(result.returncode, 0)
        self.assert_previous_preserved()
        stops = [e for e in self.events() if e == ["systemctl", "stop", f"silmu-{COMPONENT}@{GREEN}.service"]]
        self.assertEqual(len(stops), 1)
        self.assertTrue((self.app / f"slots/{GREEN}").exists())

    def test_existing_inactive_link_is_restored_on_failure(self):
        slots = self.app / "slots"
        slots.mkdir(parents=True)
        previous = self.root / "previous-release"
        previous.mkdir()
        (slots / str(GREEN)).symlink_to(previous)
        result = self.deploy("proxy-unhealthy")
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual((slots / str(GREEN)).resolve(), previous)
        self.assert_previous_preserved()

    def test_failed_nginx_restoration_keeps_both_slots_available(self):
        result = self.deploy("rollback-fails")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("both slots are retained", result.stderr)
        self.assert_previous_preserved()
        stops = [event for event in self.events() if event == ["systemctl", "stop", f"silmu-{COMPONENT}@{GREEN}.service"]]
        self.assertEqual(len(stops), 1)  # Only the stop before starting the candidate.
        self.assertTrue((self.app / f"slots/{GREEN}").exists())

    def test_concurrent_deployment_refuses_to_mutate_the_server(self):
        with (self.root / f"silmu-{COMPONENT}-deploy.lock").open("w") as lock:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            result = self.deploy()
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse((self.root / "events").exists())

    def test_unknown_upstream_refuses_to_touch_services(self):
        result = self.deploy(active=9999)
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual((self.root / "upstream.conf").read_text(), self.before)
        self.assertFalse(any(event[0] == "systemctl" for event in self.events()))

    def test_version_rejects_shell_input_before_os_mutations(self):
        result = self.deploy(version="42; touch unsafe")
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse((self.root / "events").exists())


if __name__ == "__main__":
    unittest.main()
