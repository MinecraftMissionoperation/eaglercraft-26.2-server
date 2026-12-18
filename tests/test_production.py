import tempfile
import unittest
import zipfile
import gzip
import json
import struct
import tarfile
from unittest.mock import patch
from pathlib import Path

import production


def plugin_jar(path, name, content):
    path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(path, "w") as jar:
        jar.writestr("plugin.yml", f"name: {name}\n")
        jar.writestr("content", content)


class ManagedPluginTests(unittest.TestCase):
    def test_update_backs_up_old_plugin_and_is_idempotent(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / "source.jar"
            installed = root / "runtime/server/plugins/SurvivalPlus.jar"
            plugin_jar(source, "SurvivalPlus", "new")
            plugin_jar(installed, "SurvivalPlus", "old")
            previous = installed.read_bytes()
            production.update_managed_plugins(root / "runtime", source)
            self.assertEqual(installed.read_bytes(), source.read_bytes())
            backups = list((root / "runtime/migrations/plugin-backups").glob("*.jar"))
            self.assertEqual(len(backups), 1)
            self.assertEqual(backups[0].read_bytes(), previous)
            production.update_managed_plugins(root / "runtime", source)
            self.assertEqual(len(list(backups[0].parent.glob("*.jar"))), 1)

    def test_wrong_plugin_is_never_replaced(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / "source.jar"
            installed = root / "runtime/server/plugins/SurvivalPlus.jar"
            plugin_jar(source, "SurvivalPlus", "new")
            plugin_jar(installed, "OtherPlugin", "old")
            previous = installed.read_bytes()
            with self.assertRaises(ValueError):
                production.update_managed_plugins(root / "runtime", source)
            self.assertEqual(installed.read_bytes(), previous)


def nbt_name(name):
    data = name.encode()
    return struct.pack(">H", len(data)) + data


def world_level():
    return gzip.compress(b"\x0a\x00\x00" + b"\x0a" + nbt_name("Data")
                         + b"\x0a" + nbt_name("DataPacks")
                         + b"\x09" + nbt_name("Enabled") + production.encode_strings(["vanilla", "file/structures.zip"])
                         + b"\x00\x00\x00")


class SurfaceAlignmentTests(unittest.TestCase):
    def test_aligns_only_the_surface_villa_and_preserves_level(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            world = root / "runtime/server/world"
            world.mkdir(parents=True)
            (root / "runtime/.unified-runtime").write_text("1\n")
            level = world / "level.dat"
            level.write_bytes(world_level())
            original = level.read_bytes()
            archive = root / "structures.zip"
            entry = "data/nova_structures/worldgen/structure/witch_villa.json"
            with zipfile.ZipFile(archive, "w") as pack:
                pack.writestr(entry, json.dumps({"type": "minecraft:jigsaw", "start_height": {"absolute": 63}, "size": 7}))
                pack.writestr("pack.mcmeta", json.dumps({"pack": {"min_format": [107, 1], "max_format": [107, 1]}}))
            production.update_surface_alignment(root / "runtime", archive)
            definition = json.loads((world / "datapacks/eagler-surface-alignment" / entry).read_text())
            self.assertEqual(definition["start_height"], {"absolute": 0})
            self.assertEqual(definition["project_start_to_heightmap"], "WORLD_SURFACE_WG")
            enabled = production.NbtReader(gzip.decompress(level.read_bytes())).read()[("Data", "DataPacks", "Enabled")][2]
            self.assertEqual(enabled[-1], "file/eagler-surface-alignment")
            backups = list((root / "runtime/migrations/surface-alignment").glob("*-level.dat"))
            self.assertEqual([p.read_bytes() for p in backups], [original])
            full_backup, = (root / "recovery-backups").glob("*.tar.gz")
            with tarfile.open(full_backup) as saved:
                self.assertEqual(saved.extractfile("production/server/world/level.dat").read(), original)
            updated = level.read_bytes()
            production.update_surface_alignment(root / "runtime", archive)
            self.assertEqual(level.read_bytes(), updated)
            self.assertEqual(len(list((root / "recovery-backups").glob("*.tar.gz"))), 1)

    def test_backup_failure_leaves_world_untouched(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            world = root / "runtime/server/world"
            world.mkdir(parents=True)
            level = world / "level.dat"
            original = world_level()
            level.write_bytes(original)
            archive = root / "structures.zip"
            with zipfile.ZipFile(archive, "w") as pack:
                pack.writestr("data/nova_structures/worldgen/structure/witch_villa.json",
                              json.dumps({"type": "minecraft:jigsaw", "start_height": {"absolute": 63}}))
                pack.writestr("pack.mcmeta", json.dumps({"pack": {"min_format": [107, 1], "max_format": [107, 1]}}))
            with patch.object(production, "save_runtime", side_effect=OSError("disk full")):
                with self.assertRaises(OSError):
                    production.update_surface_alignment(root / "runtime", archive)
            self.assertEqual(level.read_bytes(), original)
            self.assertFalse((world / "datapacks").exists())
