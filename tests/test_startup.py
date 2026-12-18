import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import startup
import production


class MemoryTests(unittest.TestCase):
    def test_default_heap_is_capped_and_initial_heap_is_small(self):
        with patch.dict(os.environ, {}, clear=True), patch.object(startup, "total_memory_mb", return_value=32768):
            flags = startup.jvm_flags("server")
            self.assertIn("-Xmx4096M", flags)
            self.assertIn("-Xms536870912", flags)

    def test_small_machine_and_override(self):
        with patch.dict(os.environ, {}, clear=True), patch.object(startup, "total_memory_mb", return_value=4096):
            self.assertEqual(startup.paper_memory(), "2048M")
        with patch.dict(os.environ, {"PAPER_MEMORY": "256M"}, clear=True):
            self.assertIn("-Xms268435456", startup.jvm_flags("server"))
        with patch.dict(os.environ, {"PAPER_MEMORY": "oops"}, clear=True):
            with self.assertRaises(ValueError):
                startup.paper_memory()

    def test_nested_cgroups_include_parent_limits(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            membership = root / "membership"
            membership.write_text("0::/codespace/session\n")
            dirs = startup.cgroup_memory_dirs(root, membership)
            self.assertIn(root / "codespace/session", dirs)
            self.assertIn(root / "codespace", dirs)
            self.assertIn(root, dirs)

    def test_existing_runtime_game_rules_are_migrated_once(self):
        with tempfile.TemporaryDirectory() as directory:
            runtime = Path(directory)
            function = runtime / "server/world/datapacks/entity-cramming/data/eaglercraft/function/load.mcfunction"
            function.parent.mkdir(parents=True)
            original = b"gamerule maxEntityCramming 0\ngamerule sendCommandFeedback false\n"
            function.write_bytes(original)
            production.update_legacy_game_rules(runtime)
            self.assertEqual(function.read_bytes(), b"gamerule minecraft:max_entity_cramming 0\ngamerule minecraft:send_command_feedback false\n")
            backup = runtime / "migrations/entity-cramming-load.pre-26.2.mcfunction"
            self.assertEqual(backup.read_bytes(), original)
            production.update_legacy_game_rules(runtime)
            self.assertEqual(backup.read_bytes(), original)


if __name__ == "__main__":
    unittest.main()
