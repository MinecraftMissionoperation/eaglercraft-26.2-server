#!/usr/bin/env python3
"""Start and supervise the unified survival server and authentication services."""

import argparse
import os
import re
import shutil
import signal
import socket
import subprocess
import sys
import threading
import time
from pathlib import Path

import fetch_content
import production


ROOT = Path(__file__).resolve().parent
SERVERS = ("limbo", "server", "velocity")
START_DELAY_SECONDS = 1
INITIAL_RESTART_DELAY_SECONDS = 5
MAX_RESTART_DELAY_SECONDS = 60
SHUTDOWN_TIMEOUT_SECONDS = 120
BACKEND_READY_TIMEOUT_SECONDS = 600
BACKEND_PORT_FAILURE_LIMIT = 15
STABLE_UPTIME_SECONDS = 60
MAX_EARLY_FAILURES = 3
PAPER_DONE = re.compile(r'\bDone \(\d+(?:\.\d+)?s\)! For help, type')
VELOCITY_DONE = re.compile(r'\bDone \(\d+(?:\.\d+)?s\)!')
RUNTIME_DIR = production.RUNTIME / ".supervisor"
PID_FILE = RUNTIME_DIR / "supervisor.pid"
STOP_FILE = RUNTIME_DIR / "stop.request"
LOG_FILE = RUNTIME_DIR / "supervisor.log"
stop_requested = False
# Paper's recommended G1 flags for 26.2 (valid on Java 21-25); without -Xmx the JVM takes 1/4 of RAM.
G1_FLAGS = [
    "-XX:+UseG1GC", "-XX:+ParallelRefProcEnabled", "-XX:MaxGCPauseMillis=200",
    "-XX:+UnlockExperimentalVMOptions", "-XX:+DisableExplicitGC",
    "-XX:G1NewSizePercent=30", "-XX:G1MaxNewSizePercent=40", "-XX:G1HeapRegionSize=8M",
    "-XX:G1ReservePercent=20", "-XX:G1HeapWastePercent=5", "-XX:G1MixedGCCountTarget=4",
    "-XX:InitiatingHeapOccupancyPercent=15", "-XX:G1MixedGCLiveThresholdPercent=90",
    "-XX:G1RSetUpdatingPauseTimePercent=5", "-XX:SurvivorRatio=32",
    "-XX:MaxTenuringThreshold=1", "-XX:+PerfDisableSharedMem",
    # GC pause log (logs/gc.log, 5 x 5 MB rotation): the only way to read pause times,
    # since PerfDisableSharedMem blocks jstat and attaching jcmd crashed a live JVM in testing.
    "-Xlog:gc:file=logs/gc.log:uptime:filecount=5,filesize=5M",
]
PAPER_BACKENDS = ("server",)
RESERVED_MB = 2048  # OS + Velocity (512M) + limbo (256M) + headroom


def cgroup_memory_dirs(root=Path("/sys/fs/cgroup"), membership=Path("/proc/self/cgroup")):
    """Return visible memory cgroups, including parents that may impose limits."""
    directories = {root, root / "memory"}
    try:
        lines = membership.read_text().splitlines()
    except OSError:
        return directories
    for line in lines:
        fields = line.split(":", 2)
        if len(fields) != 3:
            continue
        _, controllers, location = fields
        if controllers == "":
            base = root
        elif "memory" in controllers.split(","):
            base = root / "memory"
        else:
            continue
        candidate = (base / location.lstrip("/")).resolve()
        base = base.resolve()
        if not candidate.is_relative_to(base):
            continue
        while candidate != base:
            directories.add(candidate)
            candidate = candidate.parent
        directories.add(base)
    return directories


def total_memory_mb():
    """Use the smallest visible host or cgroup memory limit."""
    limits = []
    try:
        for line in Path("/proc/meminfo").read_text().splitlines():
            if line.startswith("MemTotal:"):
                limits.append(int(line.split()[1]) // 1024)
    except OSError:
        pass
    for directory in cgroup_memory_dirs():
        for filename in ("memory.max", "memory.limit_in_bytes"):
            try:
                value = (directory / filename).read_text().strip()
                if value.isdigit() and int(value) > 0:
                    limits.append(int(value) // (1024 * 1024))
            except OSError:
                pass
    return min(limits) if limits else None


def paper_memory():
    if os.environ.get("PAPER_MEMORY"):
        value = os.environ["PAPER_MEMORY"]
        memory_bytes(value)
        return value
    total = total_memory_mb()
    if total is None:
        return "2G"
    share = (total - RESERVED_MB) // len(PAPER_BACKENDS)
    return f"{max(1024, min(share, 4096))}M"


def memory_bytes(value):
    match = re.fullmatch(r"([1-9][0-9]*)([kKmMgG]?)", value)
    if not match:
        raise ValueError("PAPER_MEMORY must be a positive JVM size such as 2G or 2048M")
    return int(match[1]) * {"": 1, "k": 1024, "m": 1024**2, "g": 1024**3}[match[2].lower()]


def memory_diagnostics():
    """Read cgroup counters useful when a process is terminated during startup."""
    results = []
    for directory in sorted(cgroup_memory_dirs()):
        for filename in ("memory.current", "memory.max", "memory.events", "memory.failcnt"):
            try:
                value = (directory / filename).read_text().strip().replace("\n", ", ")
            except OSError:
                continue
            results.append(f"{directory}/{filename}={value}")
    return "; ".join(results) or "cgroup memory counters unavailable"


def jvm_flags(name):
    if name in PAPER_BACKENDS:
        memory = paper_memory()
        initial = min(512 * 1024**2, memory_bytes(memory))
        return [f"-Xms{initial}", f"-Xmx{memory}", *G1_FLAGS]
    return {"velocity": ["-Xmx512M"], "limbo": ["-Xmx256M"]}.get(name, [])


def stop_requested_now():
    global stop_requested
    if STOP_FILE.exists():
        stop_requested = True
    return stop_requested


def stop_processes(processes):
    for process in reversed(processes):
        if process.poll() is None:
            try:
                process.terminate()
            except ProcessLookupError:
                pass

        if process.poll() is None:
            try:
                process.wait(timeout=SHUTDOWN_TIMEOUT_SECONDS)
            except subprocess.TimeoutExpired:
                try:
                    process.kill()
                except ProcessLookupError:
                    pass
                process.wait()
        if process.stdin is not None:
            try:
                process.stdin.close()
            except (OSError, ValueError):
                pass


class ConsoleRouter:
    """Give each Java process its own input stream and route operator commands."""

    def __init__(self):
        self.targets = {}
        self.lock = threading.Lock()

    def register(self, name, process):
        with self.lock:
            self.targets[name] = process

    def clear(self):
        with self.lock:
            self.targets.clear()

    def send(self, line):
        target = "server"
        command = line.strip()
        if not command:
            return
        prefix, _, remainder = command.partition(" ")
        aliases = {"@paper": "server", "@velocity": "velocity", "@limbo": "limbo"}
        if prefix in aliases:
            target, command = aliases[prefix], remainder.strip()
        if not command:
            return
        with self.lock:
            process = self.targets.get(target)
            if process is None or process.poll() is not None or process.stdin is None:
                print(f"Console target {target} is not running.", file=sys.stderr, flush=True)
                return
            try:
                process.stdin.write(command + "\n")
                process.stdin.flush()
            except (OSError, ValueError, UnicodeError) as error:
                print(f"Could not send command to {target}: {error}", file=sys.stderr, flush=True)

    def read_input(self, descriptor, encoding):
        # Read the descriptor directly so a blocked console read cannot hold the
        # interpreter's buffered stdin lock during shutdown.
        pending = b""
        try:
            while not stop_requested_now():
                chunk = os.read(descriptor, 4096)
                if not chunk:
                    if pending:
                        self.send(pending.decode(encoding, errors="replace"))
                    return
                pending += chunk
                while b"\n" in pending:
                    line, pending = pending.split(b"\n", 1)
                    self.send(line.decode(encoding, errors="replace"))
        except (OSError, ValueError):
            return

    def start(self):
        try:
            descriptor = sys.stdin.fileno()
            encoding = sys.stdin.encoding or "utf-8"
        except (AttributeError, OSError, ValueError):
            return
        threading.Thread(target=self.read_input, args=(descriptor, encoding), daemon=True).start()


def child_process_options():
    """Keep terminal signals and input under the supervisor's control."""
    options = {"stdin": subprocess.PIPE, "text": True, "encoding": "utf-8", "errors": "replace"}
    if os.name == "posix":
        options["start_new_session"] = True
    elif os.name == "nt":
        options["creationflags"] = subprocess.CREATE_NEW_PROCESS_GROUP
    return options


def request_stop(signum, frame):
    global stop_requested
    stop_requested = True


def process_exit(processes):
    for name, process in processes:
        return_code = process.poll()
        if return_code is not None:
            return name, return_code
    return None


def backend_listening(port):
    try:
        with socket.create_connection(("127.0.0.1", port), timeout=1):
            return True
    except OSError:
        return False


def forward_server_output(stream, ready, pattern):
    """Relay a server console and signal when initialization is complete."""
    output_available = True
    with stream:
        for line in stream:
            if pattern.search(line):
                ready.set()
            if output_available:
                try:
                    sys.stdout.write(line)
                    sys.stdout.flush()
                except (OSError, UnicodeError):
                    output_available = False


def wait_for_backend(processes, name, port, ready=None):
    """Wait for the current process to finish loading before testing its port."""
    deadline = time.monotonic() + BACKEND_READY_TIMEOUT_SECONDS
    while not stop_requested_now():
        exited = process_exit(processes)
        if exited is not None:
            return exited
        if (ready is None or ready.is_set()) and (port is None or backend_listening(port)):
            return None
        if time.monotonic() >= deadline:
            return (f"{name} startup", 1)
        time.sleep(0.5)
    return None


def monitor_servers(processes, backend_port):
    consecutive_failures = 0

    while not stop_requested_now():
        exited = process_exit(processes)
        if exited is not None:
            return exited

        if backend_listening(backend_port):
            consecutive_failures = 0
        else:
            consecutive_failures += 1
            if consecutive_failures >= BACKEND_PORT_FAILURE_LIMIT:
                return ("Paper backend listener", 1)

        time.sleep(1)
    return None


def wait_for_processes(processes, seconds):
    deadline = time.monotonic() + seconds
    while not stop_requested_now():
        exited = process_exit(processes)
        if exited is not None:
            return exited

        remaining = deadline - time.monotonic()
        if remaining <= 0:
            return None
        time.sleep(min(0.25, remaining))
    return None


def run_servers(java, console=None, proxy_first=False):
    processes = []
    try:
        order = ("limbo", "velocity", "server") if proxy_first else SERVERS
        for name in order:
            if stop_requested_now():
                break

            if name in PAPER_BACKENDS:
                (production.RUNTIME / name / "logs").mkdir(parents=True, exist_ok=True)
                print(f"Paper maximum heap {paper_memory()}, initial heap at most 512M.", flush=True)
            print(f"Starting {name}...", flush=True)
            ready = threading.Event() if name in (*PAPER_BACKENDS, "velocity") else None
            options = {**child_process_options(), "cwd": production.RUNTIME / name}
            if ready is not None:
                options.update(stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                               bufsize=1)
            process = subprocess.Popen([java, *jvm_flags(name), "-jar", "server.jar"], **options)
            processes.append((name, process))
            if console is not None:
                console.register(name, process)
            if ready is not None:
                pattern = PAPER_DONE if name in PAPER_BACKENDS else VELOCITY_DONE
                threading.Thread(target=forward_server_output, args=(process.stdout, ready, pattern),
                                 daemon=True).start()
                if name in PAPER_BACKENDS:
                    print("Waiting for Paper to finish loading the world...", flush=True)
                else:
                    print("Waiting for Velocity to finish starting...", flush=True)

            port = 25566 if name == "limbo" else read_backend_port() if name in PAPER_BACKENDS else None
            exited = wait_for_backend(processes, name, port, ready)
            if exited is not None or stop_requested_now():
                return processes, exited
            if name in PAPER_BACKENDS:
                print("Paper is ready and accepting connections.", flush=True)
            elif name == "velocity":
                print("Velocity is ready.", flush=True)

        return processes, None
    except OSError:
        stop_processes([process for _, process in processes])
        raise


def supervise(java, backend_port):
    global stop_requested
    stop_requested = False
    previous_handlers = {}
    for signum in (signal.SIGINT, signal.SIGTERM):
        previous_handlers[signum] = signal.signal(signum, request_stop)
    if hasattr(signal, "SIGHUP"):
        previous_handlers[signal.SIGHUP] = signal.signal(
            signal.SIGHUP, request_stop
        )

    restart_delay = INITIAL_RESTART_DELAY_SECONDS
    early_failures = 0
    proxy_first = False
    result = 0
    console = ConsoleRouter()
    console.start()
    try:
        while not stop_requested_now():
            ready_at = None
            try:
                processes, exited = run_servers(java, console, proxy_first=proxy_first)
            except OSError as error:
                print(f"Error: Could not start a server: {error}", file=sys.stderr)
                processes = []
                exited = ("server process", 1)

            if exited is None and not stop_requested_now():
                ready_at = time.monotonic()
                exited = monitor_servers(processes, backend_port)

            stable = ready_at is not None and time.monotonic() - ready_at >= STABLE_UPTIME_SECONDS
            if not stop_requested_now():
                name, return_code = exited or ("server startup", 1)
                if return_code in (143, -15, 137, -9):
                    print(f"Process termination diagnostics: {memory_diagnostics()}", file=sys.stderr, flush=True)
                print(f"Error: {name} failed (code {return_code}); stopping servers for restart.",
                      file=sys.stderr, flush=True)
            console.clear()
            stop_processes([process for _, process in processes])
            if stop_requested_now():
                break
            if stable:
                early_failures = 0
                restart_delay = INITIAL_RESTART_DELAY_SECONDS
            early_failures += 1
            if early_failures >= MAX_EARLY_FAILURES:
                print(f"Error: {early_failures} consecutive early failures. Automatic restarts stopped. "
                      "Review the preceding error and system logs before starting again.",
                      file=sys.stderr, flush=True)
                result = 1
                break
            if not proxy_first and name == "server" and return_code in (143, -15):
                proxy_first = True
                print("Retrying with Velocity fully initialized before starting Paper.", flush=True)
            print(f"Retrying in {restart_delay} seconds...", flush=True)
            if not wait_for_stop(restart_delay):
                restart_delay = min(restart_delay * 2, MAX_RESTART_DELAY_SECONDS)
    finally:
        for signum, handler in previous_handlers.items():
            signal.signal(signum, handler)
        print("Stopping servers...", flush=True)
    return result


def wait_for_stop(seconds):
    deadline = time.monotonic() + seconds
    while not stop_requested_now():
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            return False
        time.sleep(min(0.25, remaining))
    return True


def is_supervisor_running(pid):
    try:
        os.kill(pid, 0)
    except ProcessLookupError:
        return False
    except PermissionError:
        return True

    if sys.platform.startswith("linux"):
        try:
            command_line = Path(f"/proc/{pid}/cmdline").read_bytes().split(b"\0")
        except FileNotFoundError:
            return False
        return any(
            Path(arg.decode(errors="ignore")).name == Path(__file__).name
            for arg in command_line
            if arg
        )
    return True


def read_supervisor_pid():
    try:
        return int(PID_FILE.read_text(encoding="ascii").strip())
    except (OSError, ValueError):
        return None


def read_backend_port():
    properties = production.RUNTIME / "server" / "server.properties"
    for line in properties.read_text(encoding="utf-8").splitlines():
        key, separator, value = line.partition("=")
        if separator and key.strip() == "server-port":
            port = int(value.strip())
            if not 1 <= port <= 65535:
                raise ValueError(f"Invalid server-port value in {properties}: {port}")
            return port
    raise ValueError(f"server-port is missing from {properties}")


def claim_supervisor(pid):
    RUNTIME_DIR.mkdir(parents=True, exist_ok=True)
    if PID_FILE.exists():
        existing_pid = read_supervisor_pid()
        # Our own PID in the file is a leftover from before a container restart (PIDs get reused).
        if existing_pid is not None and existing_pid != pid and is_supervisor_running(existing_pid):
            print(f"Server supervisor is already running (PID {existing_pid}).")
            return False
        if existing_pid is None:
            age = time.time() - PID_FILE.stat().st_mtime
            if age < 10:
                print("Another server supervisor is starting.")
                return False
        PID_FILE.unlink()

    try:
        descriptor = os.open(PID_FILE, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
    except FileExistsError:
        print("Another server supervisor is starting.")
        return False

    with os.fdopen(descriptor, "w", encoding="ascii") as pid_file:
        pid_file.write(f"{pid}\n")
    return True


def release_supervisor(pid):
    if read_supervisor_pid() == pid:
        PID_FILE.unlink(missing_ok=True)
        STOP_FILE.unlink(missing_ok=True)


def start_background():
    if not claim_supervisor(os.getpid()):
        return 1
    STOP_FILE.unlink(missing_ok=True)

    try:
        production.update_surface_alignment()
        production.update_managed_plugins()
        with LOG_FILE.open("a", encoding="utf-8") as log_file:
            options = {
                "cwd": ROOT,
                "stdin": subprocess.DEVNULL,
                "stdout": log_file,
                "stderr": subprocess.STDOUT,
            }
            if os.name == "nt":
                options["creationflags"] = (
                    subprocess.DETACHED_PROCESS | subprocess.CREATE_NEW_PROCESS_GROUP
                )
            else:
                options["start_new_session"] = True
            process = subprocess.Popen(
                [sys.executable, str(Path(__file__).resolve()), "--_supervise"],
                **options,
            )
    except (OSError, ValueError) as error:
        release_supervisor(os.getpid())
        print(f"Error: Could not start the background supervisor: {error}", file=sys.stderr)
        return 1

    PID_FILE.write_text(f"{process.pid}\n", encoding="ascii")
    print(
        f"Server supervisor started in the background (PID {process.pid}). "
        f"Logs: {LOG_FILE}"
    )
    return 0


def stop_background():
    pid = read_supervisor_pid()
    if pid is None or not is_supervisor_running(pid):
        if PID_FILE.exists():
            PID_FILE.unlink()
        print("No background server supervisor is running.")
        return 1

    STOP_FILE.write_text("stop\n", encoding="ascii")
    print(f"Stop requested for server supervisor (PID {pid}).")
    return 0


def run_background_supervisor():
    try:
        java = shutil.which("java")
        if java is None:
            print("Error: Java was not found on PATH.", file=sys.stderr)
            return 1

        if not fetch_content.ensure():
            return 1
        production.ensure()

        for name in SERVERS:
            jar = production.RUNTIME / name / "server.jar"
            if not jar.is_file():
                print(f"Error: Required JAR not found: {jar}", file=sys.stderr)
                return 1

        backend_port = read_backend_port()
        paper_memory()
        return supervise(java, backend_port)
    except (OSError, ValueError) as error:
        print(
            f"Error: Could not configure the server supervisor: {error}",
            file=sys.stderr,
        )
        return 1
    finally:
        release_supervisor(os.getpid())


def docker_compose(args):
    if shutil.which("docker") is None:
        print("Error: Docker is required when Java is unavailable.", file=sys.stderr)
        return 1
    command = ["docker", "compose", "-f", str(ROOT / "compose.yml")]
    if args.stop:
        command.extend(["down", "--timeout", "240"])
    else:
        command.extend(["up", "--build"])
        if args.background:
            command.append("--detach")
    return subprocess.call(command, cwd=ROOT)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument(
        "--background",
        action="store_true",
        help="run the supervisor detached from this terminal",
    )
    mode.add_argument(
        "--stop",
        action="store_true",
        help="stop the managed server supervisor",
    )
    mode.add_argument("--_supervise", action="store_true", help=argparse.SUPPRESS)
    parser.add_argument("--docker", action="store_true", help="use Docker Compose")
    args = parser.parse_args()

    if not args._supervise and (args.docker or shutil.which("java") is None):
        return docker_compose(args)
    if args._supervise:
        return run_background_supervisor()
    if args.stop:
        return stop_background()

    if not fetch_content.ensure():
        return 1
    try:
        production.ensure()
    except (OSError, ValueError) as error:
        print(f"Error: Could not initialize the runtime: {error}", file=sys.stderr)
        return 1
    if args.background:
        return start_background()

    java = shutil.which("java")
    if java is None:
        print("Error: Java was not found on PATH.", file=sys.stderr)
        return 1

    for name in SERVERS:
        jar = production.RUNTIME / name / "server.jar"
        if not jar.is_file():
            print(f"Error: Required JAR not found: {jar}", file=sys.stderr)
            return 1

    try:
        backend_port = read_backend_port()
        paper_memory()
    except (OSError, ValueError) as error:
        print(
            f"Error: Could not configure the server supervisor: {error}",
            file=sys.stderr,
        )
        return 1

    if not claim_supervisor(os.getpid()):
        return 1
    try:
        try:
            production.update_surface_alignment()
            production.update_managed_plugins()
        except (OSError, ValueError) as error:
            print(f"Error: Could not update the production runtime: {error}", file=sys.stderr)
            return 1
        return supervise(java, backend_port)
    finally:
        release_supervisor(os.getpid())


if __name__ == "__main__":
    raise SystemExit(main())
