#!/usr/bin/env python3
"""Run offline profile tests with a signed SurvivalPlus skin-cache.yml fixture."""
import argparse
import re
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("skin_cache", type=Path, help="Existing signed skin-cache.yml")
    args = parser.parse_args()
    cache = args.skin_cache.read_text(encoding="utf-8")
    matches = re.findall(r"^    value: ([A-Za-z0-9+/=]+)\s*\n    signature: ([A-Za-z0-9+/=]+)\s*$", cache, re.M)
    if not matches:
        raise SystemExit("No signed profile found in the supplied cache.")

    with tempfile.TemporaryDirectory(prefix="npc-profile-test-") as temp:
        Path(temp, "fixture.properties").write_text(
            f"value={matches[0][0]}\nsignature={matches[0][1]}\n", encoding="ascii")
        for index, (value, signature) in enumerate(matches):
            Path(temp, f"fixture-{index}.properties").write_text(
                f"value={value}\nsignature={signature}\n", encoding="ascii")
        subprocess.run([
            "docker", "run", "--rm", "--user", "0",
            "--mount", f"type=bind,source={ROOT},target=/work,readonly",
            "--mount", f"type=bind,source={temp},target=/fixtures",
            "gradle:8.5-jdk17", "sh", "-c",
            "CP=/work/proxy-npc-skins/build/EaglerXServer-NPC.jar:/work/velocity/server.jar; "
            "javac -proc:none -cp \"$CP\" -d /tmp /work/proxy-npc-skins/test/NpcSkinProfilesTest.java && "
            "java -Deagler.npcSkinDirectory=/fixtures -cp \"/tmp:$CP\" "
            "net.lax1dude.eaglercraft.backend.server.base.skins.NpcSkinProfilesTest",
        ], check=True)


if __name__ == "__main__":
    main()
