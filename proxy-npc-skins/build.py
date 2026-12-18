#!/usr/bin/env python3
"""Build the optional NPC skin integration against the pinned EaglerXServer release."""
import argparse
import shutil
import subprocess
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
UPSTREAM = "https://github.com/lax1dude/eaglerxserver.git"
REVISION = "3822c777a960a15e519372399ccfda9190ad73ae"
PACKAGE = Path("net/lax1dude/eaglercraft/backend/server/base/skins")


def run(*args, **kwargs):
    subprocess.run(args, check=True, **kwargs)


def patch(source):
    folder = source / "core/src/main/java" / PACKAGE
    shutil.copy2(HERE / "NpcSkinProfiles.java", folder / "NpcSkinProfiles.java")
    resources = source / "core/src/main/resources"
    resources.mkdir(parents=True, exist_ok=True)
    shutil.copy2(HERE / "profile-keys.json", resources / "survivalplus-profile-keys.json")
    path = folder / "SkinManagerEagler.java"
    code = path.read_text(encoding="utf-8")
    lookup = "BasePlayerInstance<PlayerObject> target = player.getEaglerXServer().getPlayerByUUID(targetUUID);"
    injections = {
        "handlePacketGetOtherSkin(long": """skin -> player.sendEaglerMessage(skin.getSkinPacket(uuidMost, uuidLeast, player.getEaglerProtocol()))""",
        "handlePacketGetOtherSkinV5(int": """skin -> player.sendEaglerMessage(skin.getSkinPacket(requestId, player.getEaglerProtocol()))""",
        "handlePacketGetTexturesV5(int": """skin -> player.sendEaglerMessage(createV5Textures(requestId, skin, MissingCape.MISSING_CAPE))""",
    }
    for method, callback in injections.items():
        start = code.index("public void " + method)
        pos = code.index(lookup, start) + len(lookup)
        if "public void " in code[start + len("public void "):pos]:
            raise RuntimeError("Unexpected upstream method layout: " + method)
        code = code[:pos] + ("\n\t\tif (target == null && NpcSkinProfiles.resolve(targetUUID, skinService,\n\t\t\t\t" + callback + ")) return;") + code[pos:]
    path.write_text(code, encoding="utf-8", newline="\n")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", help="Optional local clone of the official upstream repository")
    parser.add_argument("--output", type=Path, default=HERE / "build/EaglerXServer-NPC.jar")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix="eagler-npc-") as tmp:
        source = Path(tmp) / "source"
        run("git", "clone", "--no-checkout", args.source or UPSTREAM, str(source))
        run("git", "-C", str(source), "checkout", "--detach", REVISION)
        patch(source)
        # Build in the official Gradle image so the host needs only Git, Python and Docker.
        run("docker", "run", "--rm", "--volume", "eagler-npc-gradle-cache:/home/gradle/.gradle",
            "--mount", f"type=bind,source={source},target=/src",
            "-w", "/src", "gradle:8.5-jdk17", "gradle", ":core:shadowJarVelocity", "--no-daemon")
        args.output.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source / "core/build/libs/EaglerXServer-Velocity.jar", args.output)
        print("Built", args.output)


if __name__ == "__main__":
    main()
