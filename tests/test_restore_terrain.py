import io
from pathlib import Path
import tarfile
import tempfile
import unittest
from unittest.mock import patch

from tools import restore_terrain as recovery


def write(path, content):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(content)


class TerrainRestoreTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.runtime = self.root / ".production"
        self.world = self.runtime / "server/world"
        self.overworld = self.world / "dimensions/minecraft/overworld"
        self.source = self.root / "old"
        write(self.runtime / ".unified-runtime", b"1")
        write(self.world / "level.dat", b"current metadata")
        write(self.world / "players/data", b"current inventory")
        write(self.world / "datapacks/custom.zip", b"pack")
        write(self.runtime / "server/plugins/SurvivalPlus/data.yml", b"economy")
        write(self.runtime / "velocity/auth.db", b"accounts")
        write(self.world / "dimensions/minecraft/realm_skylands/region/r.0.0.mca", b"realm")
        for kind in recovery.KINDS:
            write(self.overworld / kind / "r.1.1.mca", b"current " + kind.encode())
            write(self.source / "server/world" / kind / "r.0.0.mca", b"old " + kind.encode())

    def test_restore_preserves_plugins_players_realms_and_full_backup(self):
        entries = recovery.scan_source(self.source, ["overworld"])
        recovery.restore(self.runtime, self.source, entries, ["overworld"])
        for kind in recovery.KINDS:
            self.assertFalse((self.overworld / kind / "r.1.1.mca").exists())
            self.assertEqual((self.overworld / kind / "r.0.0.mca").read_bytes(), b"old " + kind.encode())
        self.assertEqual((self.world / "players/data").read_bytes(), b"current inventory")
        self.assertEqual((self.world / "datapacks/custom.zip").read_bytes(), b"pack")
        self.assertEqual((self.runtime / "server/plugins/SurvivalPlus/data.yml").read_bytes(), b"economy")
        self.assertEqual((self.runtime / "velocity/auth.db").read_bytes(), b"accounts")
        self.assertEqual((self.world / "dimensions/minecraft/realm_skylands/region/r.0.0.mca").read_bytes(), b"realm")
        backup, = (self.root / "recovery-backups").glob("*.tar.gz")
        with tarfile.open(backup) as archive:
            self.assertEqual(archive.extractfile("production/server/world/dimensions/minecraft/overworld/region/r.1.1.mca").read(), b"current region")
        previous, = self.runtime.glob(".terrain-restore-*/previous/overworld/region/r.1.1.mca")
        self.assertEqual(previous.read_bytes(), b"current region")

    def test_modern_archive_can_be_used_as_source(self):
        archive_path = self.root / "modern.tar.gz"
        with tarfile.open(archive_path, "w:gz") as archive:
            archive.add(self.runtime, arcname="production")
        entries = recovery.scan_source(archive_path, ["overworld"])
        stage = self.root / "stage"
        recovery.stage_files(archive_path, entries, stage)
        self.assertEqual((stage / "overworld/region/r.1.1.mca").read_bytes(), b"current region")

    def test_legacy_archive_and_unsafe_entries(self):
        archive_path = self.root / "legacy.tar.gz"
        with tarfile.open(archive_path, "w:gz") as archive:
            for name in ("server/world/region/r.0.0.mca", "../../outside"):
                info = tarfile.TarInfo(name)
                info.size = 3
                archive.addfile(info, io.BytesIO(b"old"))
        entries = recovery.scan_source(archive_path, ["overworld"])
        recovery.stage_files(archive_path, entries, self.root / "stage")
        self.assertFalse((self.root / "outside").exists())
        with tarfile.open(archive_path, "w:gz") as archive:
            info = tarfile.TarInfo("server/world/region/r.0.0.mca")
            info.type = tarfile.SYMTYPE
            info.linkname = "/outside"
            archive.addfile(info)
        with self.assertRaisesRegex(ValueError, "Non-file"):
            recovery.scan_source(archive_path, ["overworld"])

    def test_failed_backup_never_changes_terrain(self):
        entries = recovery.scan_source(self.source, ["overworld"])
        with patch.object(recovery, "save_runtime", side_effect=OSError("disk full")):
            with self.assertRaises(OSError):
                recovery.restore(self.runtime, self.source, entries, ["overworld"])
        self.assertEqual((self.overworld / "region/r.1.1.mca").read_bytes(), b"current region")

    def test_failed_swap_restores_original_directories(self):
        entries = recovery.scan_source(self.source, ["overworld"])
        rename = Path.rename
        def fail_once(path, destination):
            if "staged" in path.parts and path.name == "entities":
                raise OSError("simulated rename failure")
            return rename(path, destination)
        with patch.object(Path, "rename", fail_once):
            with self.assertRaisesRegex(OSError, "simulated"):
                recovery.restore(self.runtime, self.source, entries, ["overworld"])
        for kind in recovery.KINDS:
            self.assertEqual((self.overworld / kind / "r.1.1.mca").read_bytes(), b"current " + kind.encode())

    def test_refuses_running_supervisor(self):
        write(self.runtime / ".supervisor/supervisor.pid", b"123")
        with patch.object(recovery.startup, "is_supervisor_running", return_value=True):
            with self.assertRaisesRegex(ValueError, "supervisor is running"):
                with recovery.world_lock(self.runtime):
                    self.fail("Lock should not be acquired")

    def test_refuses_missing_region_and_unexpected_files(self):
        with self.assertRaisesRegex(ValueError, "No region files"):
            recovery.scan_source(self.source, ["nether"])
        write(self.source / "server/world/region/unexpected.txt", b"unknown")
        with self.assertRaisesRegex(ValueError, "Unexpected terrain filename"):
            recovery.scan_source(self.source, ["overworld"])


if __name__ == "__main__":
    unittest.main()
