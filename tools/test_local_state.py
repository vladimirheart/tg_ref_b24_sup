"""Isolated checks for local state retention; never use the working deployment."""
import importlib.util
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

TOOLS = Path(__file__).resolve().parent


def run(script, *args, ok=True):
    result = subprocess.run([sys.executable, str(TOOLS / script), *map(str, args)], capture_output=True, text=True)
    if ok and result.returncode:
        raise AssertionError(result.stderr)
    return result


class LocalStateRetentionTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="iguana-state-qa-")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.repo = self.root / "repo"
        self.repo.mkdir()
        self.settings = self.repo / "config/shared/settings.json"
        self.settings.parent.mkdir(parents=True)
        self.settings.write_bytes(b'{"local":true}\n')
        self.db = self.repo / "panel_identity.db"
        self.db.write_bytes(b"fixture-database\x00\xff")
        self.snapshot = self.root / "snapshot"

    def backup(self):
        run("preserve-local-state.py", "backup", "--repo", self.repo, "--snapshot", self.snapshot)

    def restore(self, ok=True):
        return run("preserve-local-state.py", "restore", "--repo", self.repo, "--snapshot", self.snapshot, ok=ok)

    def test_roundtrip_restores_only_missing_files(self):
        self.backup()
        before = self.db.read_bytes()
        self.db.unlink()
        self.restore()
        self.assertEqual(self.db.read_bytes(), before)
        self.assertEqual(json.loads(self.restore().stdout)["restored"], 0)

    def test_differing_existing_file_aborts_before_any_restore(self):
        self.backup()
        self.settings.write_bytes(b"different-current-settings")
        self.db.unlink()
        self.assertNotEqual(self.restore(ok=False).returncode, 0)
        self.assertFalse(self.db.exists())
        self.assertEqual(self.settings.read_bytes(), b"different-current-settings")

    def test_corrupt_snapshot_aborts_before_any_restore(self):
        self.backup()
        (self.snapshot / "files/panel_identity.db").write_bytes(b"corrupt")
        self.db.unlink()
        self.assertNotEqual(self.restore(ok=False).returncode, 0)
        self.assertFalse(self.db.exists())

    def test_snapshot_cannot_be_inside_repo(self):
        result = run("preserve-local-state.py", "backup", "--repo", self.repo, "--snapshot", self.repo / "backup", ok=False)
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse((self.repo / "backup").exists())

    def test_untracking_retains_exact_bytes_and_unrelated_fixture(self):
        (self.settings.parent / "settings.example.json").write_bytes(b"{}\n")
        fixture = self.repo / "tests/fixture.db"
        fixture.parent.mkdir()
        fixture.write_bytes(b"test-fixture")
        subprocess.run(["git", "init", "-q", str(self.repo)], check=True)
        subprocess.run(["git", "-C", str(self.repo), "add", "."], check=True)
        expected = {p: p.read_bytes() for p in (self.settings, self.db, fixture)}
        inspected = json.loads(run("untrack-local-state.py", "--repo", self.repo).stdout)
        self.assertFalse(inspected["applied"])
        applied = json.loads(run("untrack-local-state.py", "--repo", self.repo, "--apply").stdout)
        self.assertEqual(len(applied["files"]), 2)
        for path, content in expected.items():
            self.assertEqual(path.read_bytes(), content)
        tracked = subprocess.check_output(["git", "-C", str(self.repo), "ls-files"], text=True)
        self.assertIn("tests/fixture.db", tracked)
        self.assertNotIn("panel_identity.db", tracked)
        self.assertNotIn("config/shared/settings.json", tracked)


if __name__ == "__main__":
    unittest.main()
