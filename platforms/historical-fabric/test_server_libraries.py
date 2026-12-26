"""Offline checks for installed Beta servers using the historical matrix's cached inputs."""

from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
from zipfile import ZipFile

from server_libraries import BETA_MAPPINGS, BETA_SERVER, ROOT, pinned


class QuiltBetaOverlayTest(unittest.TestCase):
    def setUp(self):
        if not BETA_SERVER.is_file():
            self.skipTest("Prepare the historical Beta server first")
        try:
            calamus, = pinned({"Ornithe-b1.7.3"}, offline=True)
        except FileNotFoundError:
            self.skipTest("Run the Gen2 Beta matrix once to cache Calamus")
        folder = tempfile.TemporaryDirectory(prefix="Quilt Beta ")
        self.addCleanup(folder.cleanup)
        self.home = Path(folder.name).resolve()
        for name in ("server_libraries.py", "server-libraries.lock"):
            shutil.copy(ROOT / name, self.home)
        self.server = self.home / "server.jar"
        self.calamus = self.home / "calamus.jar"
        shutil.copy(BETA_SERVER, self.server)
        shutil.copy(calamus, self.calamus)
        self.output = self.home / BETA_MAPPINGS.relative_to(ROOT)

    def helper(self, *inputs):
        return subprocess.run([sys.executable, "-B", "server_libraries.py", "--quilt-beta-overlay", *inputs],
                              cwd=self.home, text=True, capture_output=True)

    def test_offline_install(self):
        original = self.server.read_bytes(), self.calamus.read_bytes()
        for _ in range(2):
            result = self.helper(self.server, self.calamus)
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(result.stdout.strip(), "-Xbootclasspath/a:" + str(self.output))
            self.assertEqual(original, (self.server.read_bytes(), self.calamus.read_bytes()))
        with ZipFile(self.output) as jar:
            self.assertEqual(jar.namelist(), ["META-INF/MANIFEST.MF", "mappings/mappings.tiny"])
            self.assertEqual(jar.read("mappings/mappings.tiny").splitlines()[0], b"v1\tintermediary\tofficial")

    def test_rejects_wrong_inputs(self):
        for path in (self.server, self.calamus):
            with self.subTest(path=path):
                data = path.read_bytes()
                path.write_bytes(data + b"changed")
                result = self.helper(self.server, self.calamus)
                self.assertEqual(result.returncode, 2)
                self.assertIn("Unexpected digest", result.stderr)
                self.assertFalse(result.stdout)
                self.assertFalse(self.output.exists())
                path.write_bytes(data)

    def test_preserves_source_at_output_path(self):
        self.output.parent.mkdir(parents=True)
        shutil.copy(self.calamus, self.output)
        result = self.helper(self.server, self.output)
        self.assertEqual(result.returncode, 2)
        self.assertEqual(self.output.read_bytes(), self.calamus.read_bytes())


if __name__ == "__main__":
    unittest.main()
