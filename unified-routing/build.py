#!/usr/bin/env python3
"""Build the first-party Velocity plugin with the bundled proxy JAR and a JDK."""
from pathlib import Path
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parent
with tempfile.TemporaryDirectory() as directory:
    output = Path(directory)
    source = ROOT / "src/main/java/local/server/routing/UnifiedRouting.java"
    subprocess.run(["javac", "-proc:none", "--release", "21", "-classpath",
                    str(ROOT.parent / "velocity/server.jar"), "-d", str(output), str(source)], check=True)
    with zipfile.ZipFile(ROOT / "UnifiedRouting.jar", "w", zipfile.ZIP_DEFLATED) as jar:
        for file in sorted(output.rglob("*.class")):
            jar.write(file, file.relative_to(output).as_posix())
        jar.write(ROOT / "src/main/resources/velocity-plugin.json", "velocity-plugin.json")
