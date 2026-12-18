import io
import os
from pathlib import Path
import subprocess
import tempfile
import threading
import unittest
from unittest.mock import Mock, patch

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


class StartupReadinessTests(unittest.TestCase):
    def test_only_paper_done_signals_readiness(self):
        ready = threading.Event()
        output = io.StringIO('[INFO]: Done preparing level "world" (12.5s)\n'
                             '[INFO]: Done (55.720s)! For help, type "help"\n')
        with patch.object(startup.sys, "stdout", new_callable=io.StringIO) as console:
            startup.forward_server_output(output, ready, startup.PAPER_DONE)
        self.assertTrue(ready.is_set())
        self.assertIn('Done (55.720s)!', console.getvalue())
        ready.clear()
        with patch.object(startup.sys, "stdout", new_callable=io.StringIO):
            startup.forward_server_output(io.StringIO('Done preparing level "world" (12.5s)\n'), ready,
                                          startup.PAPER_DONE)
        self.assertFalse(ready.is_set())

    def test_early_open_port_does_not_mark_paper_ready(self):
        ready = Mock()
        ready.is_set.side_effect = [False, False, True]
        with patch.object(startup, "stop_requested_now", return_value=False), \
             patch.object(startup, "process_exit", return_value=None), \
             patch.object(startup, "backend_listening", return_value=True) as listening, \
             patch.object(startup.time, "sleep") as sleep:
            self.assertIsNone(startup.wait_for_backend([], "server", 25565, ready))
        listening.assert_called_once_with(25565)
        self.assertEqual(sleep.call_count, 2)

    def test_exited_paper_during_loading_is_reported(self):
        ready = Mock()
        ready.is_set.return_value = False
        with patch.object(startup, "stop_requested_now", return_value=False), \
             patch.object(startup, "process_exit", return_value=("server", 137)), \
             patch.object(startup, "backend_listening") as listening:
            self.assertEqual(startup.wait_for_backend([], "server", 25565, ready), ("server", 137))
        listening.assert_not_called()

    def test_proxy_starts_after_paper_readiness_wait(self):
        processes = [Mock(), Mock(), Mock()]
        with patch.object(startup, "stop_requested_now", return_value=False), \
             patch.object(startup, "read_backend_port", return_value=25565), \
             patch.object(startup, "wait_for_backend", return_value=None) as wait, \
             patch.object(startup.subprocess, "Popen", side_effect=processes) as popen, \
             patch.object(startup.threading, "Thread"), \
             patch.object(startup, "jvm_flags", return_value=[]):
            started, error = startup.run_servers("java")
        self.assertIsNone(error)
        self.assertEqual([name for name, _ in started], ["limbo", "server", "velocity"])
        self.assertIsNotNone(wait.call_args_list[1].args[3])
        self.assertEqual(popen.call_args_list[1].kwargs["stdout"], subprocess.PIPE)
        for call in popen.call_args_list:
            self.assertEqual(call.kwargs["stdin"], subprocess.PIPE)
            if os.name == "posix":
                self.assertTrue(call.kwargs["start_new_session"])

    def test_proxy_first_waits_for_velocity_before_paper(self):
        with patch.object(startup, "stop_requested_now", return_value=False), \
             patch.object(startup, "read_backend_port", return_value=25565), \
             patch.object(startup, "wait_for_backend", return_value=None) as wait, \
             patch.object(startup.subprocess, "Popen"), \
             patch.object(startup.threading, "Thread"), \
             patch.object(startup, "jvm_flags", return_value=[]):
            started, error = startup.run_servers("java", proxy_first=True)
        self.assertIsNone(error)
        self.assertEqual([name for name, _ in started], ["limbo", "velocity", "server"])
        self.assertEqual([call.args[1] for call in wait.call_args_list], ["limbo", "velocity", "server"])

    def test_velocity_done_is_detected(self):
        ready = threading.Event()
        with patch.object(startup.sys, "stdout", new_callable=io.StringIO):
            startup.forward_server_output(io.StringIO('[INFO]: Done (13.07s)!\n'), ready,
                                          startup.VELOCITY_DONE)
        self.assertTrue(ready.is_set())

    def test_repeated_termination_retries_proxy_first_then_stops(self):
        with patch.object(startup, "stop_requested_now", return_value=False), \
             patch.object(startup, "run_servers", return_value=([], ("server", 143))) as run, \
             patch.object(startup, "stop_processes"), patch.object(startup, "wait_for_stop"), \
             patch.object(startup, "memory_diagnostics", return_value="test"), \
             patch.object(startup.sys, "stdout", new_callable=io.StringIO), \
             patch.object(startup.sys, "stderr", new_callable=io.StringIO) as errors:
            self.assertEqual(startup.supervise("java", 25565), 1)
        self.assertEqual([call.kwargs["proxy_first"] for call in run.call_args_list], [False, True, True])
        self.assertIn("Automatic restarts stopped", errors.getvalue())

    def test_transient_listener_failure_does_not_restart(self):
        failures = startup.BACKEND_PORT_FAILURE_LIMIT - 1
        with patch.object(startup, "stop_requested_now", return_value=False), \
             patch.object(startup, "process_exit", side_effect=[None] * (failures + 1) + [("server", 2)]), \
             patch.object(startup, "backend_listening", side_effect=[False] * failures + [True]), \
             patch.object(startup.time, "sleep"):
            self.assertEqual(startup.monitor_servers([], 25565), ("server", 2))


class ConsoleRoutingTests(unittest.TestCase):
    def test_commands_go_to_one_process(self):
        console = startup.ConsoleRouter()
        targets = {}
        for name in ("server", "velocity", "limbo"):
            process = Mock()
            process.poll.return_value = None
            process.stdin = io.StringIO()
            console.register(name, process)
            targets[name] = process
        console.send("say hello")
        console.send("@velocity plugins")
        console.send("@limbo help")
        self.assertEqual(targets["server"].stdin.getvalue(), "say hello\n")
        self.assertEqual(targets["velocity"].stdin.getvalue(), "plugins\n")
        self.assertEqual(targets["limbo"].stdin.getvalue(), "help\n")
        console.clear()
        with patch.object(startup.sys, "stderr", new_callable=io.StringIO) as errors:
            console.send("say after shutdown")
        self.assertIn("not running", errors.getvalue())

    def test_input_relay_handles_split_lines_and_eof(self):
        console = startup.ConsoleRouter()
        with patch.object(startup, "stop_requested_now", return_value=False), \
             patch.object(startup.os, "read", side_effect=[b"say hel", b"lo\n@velocity plugins\r\n", b""]), \
             patch.object(console, "send") as send:
            console.read_input(0, "utf-8")
        self.assertEqual([call.args[0] for call in send.call_args_list],
                         ["say hello", "@velocity plugins\r"])


if __name__ == "__main__":
    unittest.main()
