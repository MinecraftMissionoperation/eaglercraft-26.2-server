"""Start a disposable, isolated NPC test container. Never run against a live server."""
import os
import re
import secrets
import shutil
import signal
import subprocess
import time
from pathlib import Path

if not Path("/.dockerenv").exists() or os.environ.get("SURVIVALPLUS_DISPOSABLE_TEST") != "1":
    raise SystemExit("This script requires a disposable Docker container and explicit test flag.")

root = Path("/srv")
workspace = Path("/workspace")
if not (workspace / "velocity/server.jar").is_file() or (root / "modded").exists():
    raise SystemExit("Mount the workspace read-only into a fresh disposable container.")
fixture = Path("/fixtures/skin-cache.yml")
if not fixture.is_file():
    raise SystemExit("Mount an existing signed skin-cache.yml at /fixtures/skin-cache.yml.")
(root / ".survivalplus-disposable").touch()

# Copy configuration and binaries only. Worlds and player databases are never copied.
for name in ("limbo", "velocity", "modded"):
    dest = root / name
    dest.mkdir()
    for source in (workspace / name).iterdir():
        if source.is_file() and (source.name in ("server.jar", "server-icon.png")
                                 or source.suffix in (".yml", ".toml", ".properties", ".txt")):
            shutil.copy2(source, dest / source.name)
for name in ("config", "world/datapacks"):
    source = workspace / "modded" / name
    if source.exists():
        shutil.copytree(source, root / "modded" / name, ignore=shutil.ignore_patterns("*.db", "*.tmp", "logs", ".paper-remapped", "players"))
for name in ("modded", "velocity"):
    dest = root / name / "plugins"
    dest.mkdir(exist_ok=True)
    for jar in (workspace / name / "plugins").glob("*.jar"):
        shutil.copy2(jar, dest / jar.name)

# Copy configuration and installed libraries only, never account databases or logs.
for pattern in ("nlogin/*.yml", "nlogin/proxy/*.yml", "nlogin/lang/*.yml",
                "eaglerxserver/*.toml", "eaglerxserver/*.png", "eaglerxserver/drivers/*.jar",
                "eaglerxserver/eagcert/*.cert", "ncore/libraries/**/*.jar"):
    for source in (workspace / "velocity/plugins").glob(pattern):
        dest = root / "velocity/plugins" / source.relative_to(workspace / "velocity/plugins")
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, dest)

# These forwarding modes are disabled in the test, but keep their secrets disposable.
secret = secrets.token_hex(32)
(root / "velocity/forwarding.secret").write_text(secret, encoding="ascii")
for path in (root / "limbo/settings.yml", root / "modded/config/paper-global.yml"):
    content = path.read_text(encoding="utf-8")
    path.write_text(re.sub(r"(?m)^(\s*secret:)\s*[^\n]*$", r"\1 " + secret, content), encoding="utf-8")
shutil.copy2(workspace / "survival-plus/build/libs/SurvivalPlus.jar", root / "modded/plugins/SurvivalPlus.jar")
qa_jar = workspace / "survival-plus/build/libs/SurvivalPlusQA.jar"
if qa_jar.is_file():
    shutil.copy2(qa_jar, root / "modded/plugins/SurvivalPlusQA.jar")
shutil.copy2(workspace / "proxy-npc-skins/build/EaglerXServer-NPC.jar", root / "velocity/plugins/EaglerXServer.jar")
(root / "modded/plugins/SurvivalPlus").mkdir(exist_ok=True)
shutil.copy2(fixture, root / "modded/plugins/SurvivalPlus/skin-cache.yml")

config = root / "velocity/plugins/nlogin/proxy/config.yml"
text = config.read_text(encoding="utf-8")
old = '      - "survival"'
if old not in text:
    raise SystemExit("Unexpected nLogin configuration")
config.write_text(text.replace(old, '      - "modded"', 1), encoding="utf-8")
if not re.search(r"(?m)^  type: SQLite\s*$", (root / "velocity/plugins/nlogin/config.yml").read_text(encoding="utf-8")):
    raise SystemExit("Disposable tests require nLogin's local SQLite database.")
props = root / "modded/server.properties"
lines = props.read_text(encoding="utf-8").splitlines()
lines = [line for line in lines if not line.startswith(("enable-rcon=", "rcon.password="))]
lines += ["enable-rcon=true", "rcon.password=" + secrets.token_hex(24)]
props.write_text("\n".join(lines) + "\n", encoding="utf-8")

processes = []
def stop(signum, frame):
    raise SystemExit(0)

signal.signal(signal.SIGTERM, stop)
signal.signal(signal.SIGINT, stop)
try:
    for name, heap in (("limbo", "256M"), ("modded", "1100M"), ("velocity", "512M")):
        processes.append(subprocess.Popen(["java", "-Xmx" + heap, "-jar", "server.jar"], cwd=root / name))
        time.sleep(2)
    while all(p.poll() is None for p in processes):
        marker = root / "restart-modded"
        if marker.exists():
            marker.unlink()
            subprocess.run(["python3", str(workspace / "proxy-npc-skins/test/rcon.py"), "stop"], check=True)
            processes[1].wait(timeout=60)
            shutil.copy2(workspace / "modded/plugins/SurvivalPlus.jar", root / "modded/plugins/SurvivalPlus.jar")
            if qa_jar.is_file():
                shutil.copy2(qa_jar, root / "modded/plugins/SurvivalPlusQA.jar")
            processes[1] = subprocess.Popen(["java", "-Xmx1100M", "-jar", "server.jar"], cwd=root / "modded")
        time.sleep(1)
finally:
    for p in processes:
        if p.poll() is None:
            p.terminate()
    for p in processes:
        try:
            p.wait(timeout=20)
        except subprocess.TimeoutExpired:
            p.kill()
