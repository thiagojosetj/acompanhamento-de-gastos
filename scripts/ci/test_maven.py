"""Exercise CI Maven resolution with isolated, local-only repositories."""
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from threading import Thread
import unittest
from xml.etree import ElementTree as ET


SETTINGS = Path(__file__).resolve().parents[2] / ".github/maven-settings.xml"
CACHE = "https://maven-central.storage-download.googleapis.com/maven2/"
PARENT = b"""<project><modelVersion>4.0.0</modelVersion>
<groupId>synthetic</groupId><artifactId>parent</artifactId>
<version>1</version><packaging>pom</packaging></project>"""
CHILD = """<project><modelVersion>4.0.0</modelVersion>
<parent><groupId>synthetic</groupId><artifactId>parent</artifactId>
<version>1</version><relativePath/></parent>
<artifactId>child</artifactId><packaging>pom</packaging></project>"""


class ResolutionTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory(prefix="gastos-maven-")
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        self.status = {"cache": 200, "central": 429}
        self.requests = []
        self.checksum = hashlib.sha1(PARENT).hexdigest().encode()
        test = self

        class Repository(BaseHTTPRequestHandler):
            def log_message(self, *_):
                pass

            def do_GET(self):
                _, site, resource = self.path.split("/", 2)
                if resource == "synthetic/parent/1/parent-1.pom":
                    test.requests.append(site)
                    code, data = test.status[site], PARENT
                elif resource == "synthetic/parent/1/parent-1.pom.sha1":
                    code, data = 200, test.checksum
                else:
                    code, data = 404, b""
                if code != 200:
                    data = b""
                self.send_response(code)
                if code == 429:
                    self.send_header("Retry-After", "1")
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)

        server = ThreadingHTTPServer(("127.0.0.1", 0), Repository)
        self.addCleanup(server.server_close)
        Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.shutdown)
        url = f"http://127.0.0.1:{server.server_port}"
        # Redirect Maven's built-in Central, including plugin lookups, to the fixture.
        global_settings = f"""<settings><mirrors><mirror>
        <id>fixture</id><mirrorOf>central</mirrorOf><url>{url}/central/</url>
        </mirror></mirrors></settings>"""
        settings = SETTINGS.read_text(encoding="utf-8")
        root = ET.fromstring(settings)
        for kind in ("repository", "pluginRepository"):
            entries = root.findall(f".//{{*}}{kind}")
            self.assertEqual(len(entries), 1)
            self.assertEqual(entries[0].findtext("{*}url"), CACHE)
            self.assertEqual(entries[0].findtext("{*}snapshots/{*}enabled"), "false")
        settings = settings.replace(CACHE, url + "/cache/")
        endpoints = [element.text for element in ET.fromstring(settings).iterfind(".//{*}url")]
        self.assertEqual(endpoints, [url + "/cache/"] * 2)
        (self.root / "global.xml").write_text(global_settings, encoding="utf-8")
        (self.root / "settings.xml").write_text(settings, encoding="utf-8")
        (self.root / "pom.xml").write_text(CHILD, encoding="utf-8")

    def validate(self, success=True):
        command = [shutil.which("mvn"), "-B", "-ntp", "-gs", "global.xml",
                   "-Dmaven.repo.local=repository", "validate"]
        env = dict(os.environ, MAVEN_ARGS="-C -s settings.xml")
        result = subprocess.run(command, cwd=self.root, env=env, timeout=90,
                                stderr=subprocess.STDOUT, stdout=subprocess.PIPE)
        self.assertEqual(result.returncode == 0, success, result.stdout[-1200:])

    def test_cold_build_and_local_reuse_when_central_is_rate_limited(self):
        self.validate()
        self.assertEqual(self.requests, ["cache"])
        self.status["cache"] = 503
        self.validate()
        self.assertEqual(self.requests, ["cache"])

    def test_cache_miss_falls_back_to_central(self):
        self.status.update(cache=404, central=200)
        self.validate()
        self.assertEqual(self.requests, ["cache", "central"])

    def test_rate_limited_cache_can_also_use_central(self):
        self.status.update(cache=429, central=200)
        self.validate()
        self.assertEqual(self.requests[0], "cache")
        self.assertEqual(self.requests[-1], "central")

    def test_both_sources_unavailable(self):
        self.status.update(cache=404, central=404)
        self.validate(success=False)
        self.assertIn("cache", self.requests)
        self.assertIn("central", self.requests)

    def test_wrong_checksum_cannot_give_a_green_build(self):
        self.status["central"] = 404
        self.checksum = b"0" * 40
        self.validate(success=False)
        self.assertIn("cache", self.requests)


if __name__ == "__main__":
    unittest.main()
