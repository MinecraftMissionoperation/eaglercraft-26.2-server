#!/usr/bin/env python3
"""Initialize an isolated production runtime without changing the source worlds."""
import argparse
import gzip
import os
from pathlib import Path
import re
import shutil
import struct
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parent
RUNTIME = Path(os.environ.get("EAGLER_RUNTIME", ROOT / ".production")).resolve()
GENERATED = {".paper-remapped", "bStats", "session.lock", ".console_history"}
SERVER_CACHE = {"cache", "libraries", "versions", "logs", "crash-reports", ".paper"}


def copy_tree(source, destination, *, server=False):
    def ignore(directory, names):
        skipped = set(names) & GENERATED
        if server and Path(directory) == source:
            skipped.update(set(names) & SERVER_CACHE)
        return skipped
    shutil.copytree(source, destination, ignore=ignore)


def merge_missing(source, destination):
    """Merge disjoint data. Refuse to overwrite a differing existing file."""
    if not source.exists():
        return
    if source.is_dir():
        destination.mkdir(parents=True, exist_ok=True)
        for child in source.iterdir():
            if child.name not in GENERATED:
                merge_missing(child, destination / child.name)
    elif destination.exists():
        if not destination.is_file() or source.read_bytes() != destination.read_bytes():
            raise ValueError(f"Conflicting data requires review: {destination}")
    else:
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, destination)


def plugin_name(jar):
    with zipfile.ZipFile(jar) as archive:
        descriptor = next((name for name in ("paper-plugin.yml", "plugin.yml")
                           if name in archive.namelist()), None)
        if descriptor:
            match = re.search(r"(?m)^name:\s*['\"]?([^\s'\"]+)",
                              archive.read(descriptor).decode("utf-8"))
            if match:
                return match.group(1).lower()
    raise ValueError(f"Cannot identify plugin in {jar.name}")


def property_value(path, key, value):
    lines = path.read_text(encoding="utf-8").splitlines()
    matches = [i for i, line in enumerate(lines) if line.partition("=")[0].strip() == key]
    if len(matches) > 1:
        raise ValueError(f"Duplicate property {key} in {path}")
    if matches:
        lines[matches[0]] = f"{key}={value}"
    else:
        lines.append(f"{key}={value}")
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")


def proxy_servers(path):
    text = path.read_text(encoding="utf-8")
    pattern = r"(?ms)^\[servers\][^\n]*\n.*?(?=^\[|\Z)"
    replacement = '[servers]\nauth = "127.0.0.1:25566"\nsurvival = "127.0.0.1:25565"\ntry = ["auth"]\n\n'
    text, count = re.subn(pattern, replacement, text)
    if count != 1:
        raise ValueError("Expected one Velocity servers section")
    pattern = r"(?ms)^\[forced-hosts\][^\n]*\n.*?(?=^\[|\Z)"
    text, count = re.subn(pattern, "[forced-hosts]\n\n", text)
    if count != 1:
        raise ValueError("Expected one Velocity forced-hosts section")
    path.write_text(text, encoding="utf-8")


class NbtReader:
    """Locate string lists in NBT without rewriting unrelated tags."""
    def __init__(self, data):
        self.data = data
        self.pos = 0
        self.lists = {}

    def take(self, n):
        if n < 0 or self.pos + n > len(self.data):
            raise ValueError("Invalid NBT length")
        result = self.data[self.pos:self.pos + n]
        self.pos += n
        return result

    def number(self, fmt):
        return struct.unpack(fmt, self.take(struct.calcsize(fmt)))[0]

    def string(self):
        return self.take(self.number(">H")).decode("utf-8", errors="replace")

    def payload(self, tag, path):
        sizes = {1: 1, 2: 2, 3: 4, 4: 8, 5: 4, 6: 8}
        if tag in sizes:
            self.take(sizes[tag])
        elif tag == 8:
            self.string()
        elif tag in (7, 11, 12):
            count = self.number(">i")
            self.take(count * {7: 1, 11: 4, 12: 8}[tag])
        elif tag == 9:
            start = self.pos
            item = self.number(">B")
            count = self.number(">i")
            if count < 0 or count > len(self.data):
                raise ValueError("Invalid NBT list length")
            if item == 8:
                values = [self.string() for _ in range(count)]
                self.lists[path] = (start, self.pos, values)
            else:
                for _ in range(count):
                    self.payload(item, path + ("[]",))
        elif tag == 10:
            while (child := self.number(">B")) != 0:
                name = self.string()
                self.payload(child, path + (name,))
        else:
            raise ValueError(f"Unknown NBT tag {tag}")

    def read(self):
        if self.number(">B") != 10:
            raise ValueError("Expected an NBT compound")
        self.string()
        self.payload(10, ())
        return self.lists


def encode_strings(values):
    result = bytearray(b"\x08" + struct.pack(">i", len(values)))
    for value in values:
        encoded = value.encode("utf-8")
        result.extend(struct.pack(">H", len(encoded)) + encoded)
    return result


def enable_packs(level, pack_names):
    raw = gzip.decompress(level.read_bytes())
    lists = NbtReader(raw).read()
    enabled_key = ("Data", "DataPacks", "Enabled")
    disabled_key = ("Data", "DataPacks", "Disabled")
    if enabled_key not in lists:
        raise ValueError(f"No enabled datapack list in {level}")
    updates = []
    for key in (enabled_key, disabled_key):
        if key not in lists:
            continue
        start, end, values = lists[key]
        if key == enabled_key:
            values = [v for v in values if v not in pack_names] + pack_names
        else:
            values = [v for v in values if v not in pack_names]
        updates.append((start, end, encode_strings(values)))
    data = bytearray(raw)
    for start, end, value in sorted(updates, reverse=True):
        data[start:end] = value
    level.write_bytes(gzip.compress(data, mtime=0))


def initialize(source, destination):
    source, destination = source.resolve(), destination.resolve()
    if destination.exists():
        raise FileExistsError(f"Runtime already exists: {destination}")
    for name in ("server", "modded", "velocity", "limbo"):
        if not (source / name).is_dir():
            raise ValueError(f"Missing source directory: {name}")
    destination.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix=".unify-", dir=destination.parent) as temp:
        work = Path(temp) / "runtime"
        work.mkdir()
        copy_tree(source / "server", work / "server", server=True)
        for name in ("velocity", "limbo"):
            copy_tree(source / name, work / name, server=True)
        server = work / "server"
        shutil.copy2(ROOT / "modded/server.jar", server / "server.jar")
        plugins = server / "plugins"
        originals = {}
        for jar in sorted(plugins.glob("*.jar")):
            name = plugin_name(jar)
            if name in originals:
                raise ValueError(f"Duplicate original plugin: {name}")
            originals[name] = jar
        incoming = {}
        for jar in sorted((ROOT / "modded/plugins").glob("*.jar")):
            name = plugin_name(jar)
            if name in incoming:
                raise ValueError(f"Duplicate incoming plugin: {name}")
            incoming[name] = jar
        if not {"survivalplus", "npcplugin-paper", "viaversion", "viabackwards", "viarewind", "chunky"} <= incoming.keys():
            raise ValueError("Required modded plugins are missing")
        for name, jar in incoming.items():
            if name in originals:
                originals[name].unlink()
            shutil.copy2(jar, plugins / jar.name)
        shutil.copy2(ROOT / "unified-routing/UnifiedRouting.jar", work / "velocity/plugins/UnifiedRouting.jar")
        merge_missing(source / "modded/plugins/SurvivalPlus", plugins / "SurvivalPlus")
        village = plugins / "SurvivalPlus/village.yml"
        if village.exists():
            village.rename(village.with_name("legacy-modded-village.yml"))
        world = server / "world"
        packs = ROOT / "modded/world/datapacks"
        if not packs.is_dir() or not list(packs.glob("*.zip")):
            raise ValueError("Pinned datapacks are missing")
        merge_missing(packs, world / "datapacks")
        order = ("t_and_t-", "Terralith_", "terratonic-", "Incendium_", "Nullscape_",
                 "Structory_", "Dungeons and Taverns", "Explorify")
        pack_files = sorted(packs.glob("*.zip"))
        pack_files.sort(key=lambda p: next((i for i, prefix in enumerate(order) if p.name.startswith(prefix)), len(order)))
        enable_packs(world / "level.dat", ["file/" + p.name for p in pack_files])
        # Paper 26.2 stores player records under players and dimensions under dimensions.
        merge_missing(source / "modded/world/players", world / "players")
        dimensions = source / "modded/world/dimensions/minecraft"
        if dimensions.is_dir():
            for realm in sorted(dimensions.glob("realm_*")):
                merge_missing(realm, world / "dimensions/minecraft" / realm.name)
        legacy = work / "legacy-modded"
        legacy.mkdir()
        copy_tree(source / "modded/world", legacy / "world")
        npc_data = source / "modded/plugins/NpcPlugin-Paper"
        if npc_data.exists():
            copy_tree(npc_data, legacy / "NpcPlugin-Paper")
        property_value(server / "server.properties", "server-port", "25565")
        property_value(server / "server.properties", "server-ip", "127.0.0.1")
        property_value(server / "server.properties", "enable-rcon", "false")
        property_value(server / "server.properties", "enable-query", "false")
        proxy_servers(work / "velocity/velocity.toml")
        (work / ".unified-runtime").write_text("1\n", encoding="ascii")
        work.rename(destination)


def update_legacy_game_rules(runtime):
    """Update the bundled 1.21.5 function in an already initialized runtime."""
    function = runtime / "server/world/datapacks/entity-cramming/data/eaglercraft/function/load.mcfunction"
    if not function.is_file():
        return
    original = function.read_bytes()
    updated = original.replace(b"gamerule maxEntityCramming ", b"gamerule minecraft:max_entity_cramming ")
    updated = updated.replace(b"gamerule sendCommandFeedback ", b"gamerule minecraft:send_command_feedback ")
    if updated == original:
        return
    backup = runtime / "migrations/entity-cramming-load.pre-26.2.mcfunction"
    backup.parent.mkdir(parents=True, exist_ok=True)
    try:
        with backup.open("xb") as saved:
            saved.write(original)
    except FileExistsError:
        pass
    with tempfile.NamedTemporaryFile(dir=function.parent, delete=False) as temporary:
        temporary.write(updated)
        temporary_path = Path(temporary.name)
    temporary_path.replace(function)
    print("Updated legacy game rules for Paper 26.2.", flush=True)


def ensure():
    if RUNTIME.exists():
        if not (RUNTIME / ".unified-runtime").is_file():
            raise ValueError(f"Unrecognized runtime directory: {RUNTIME}")
    else:
        initialize(Path(os.environ.get("EAGLER_SOURCE", ROOT)), RUNTIME)
    update_legacy_game_rules(RUNTIME)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=ROOT)
    parser.add_argument("--destination", type=Path, default=RUNTIME)
    args = parser.parse_args()
    initialize(args.source, args.destination)
    print(f"Initialized {args.destination}")
