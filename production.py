#!/usr/bin/env python3
"""Initialize an isolated production runtime without changing the source worlds."""
import argparse
import gzip
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import struct
import tarfile
import tempfile
import uuid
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


def save_runtime(runtime, backup):
    """Write and verify a private full runtime backup before migration."""
    partial = backup.with_suffix(backup.suffix + ".partial")

    def omit_lock(info):
        return None if info.name.endswith("/session.lock") else info

    fd = os.open(partial, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(fd, "wb") as output, tarfile.open(fileobj=output, mode="w:gz") as archive:
        archive.add(runtime, arcname="production", filter=omit_lock)
    with tarfile.open(partial, "r|gz") as archive:
        found = set()
        for member in archive:
            found.add(member.name)
            if member.isfile():
                with archive.extractfile(member) as stream:
                    while stream.read(1024 * 1024):
                        pass
    if not {"production/.unified-runtime", "production/server/world/level.dat"} <= found:
        raise ValueError(f"Backup verification failed. Partial backup retained at {partial}")
    partial.rename(backup)


def update_managed_plugins(runtime=None, source=None):
    """Update the bundled SurvivalPlus plugin while the supervisor owns the runtime."""
    runtime = RUNTIME if runtime is None else runtime
    source = ROOT / "modded/plugins/SurvivalPlus.jar" if source is None else source
    destination = runtime / "server/plugins/SurvivalPlus.jar"
    if not source.is_file() or not destination.is_file():
        raise ValueError("The bundled and installed SurvivalPlus.jar are required")
    if plugin_name(source) != "survivalplus" or plugin_name(destination) != "survivalplus":
        raise ValueError("Unexpected SurvivalPlus plugin descriptor")
    incoming, previous = source.read_bytes(), destination.read_bytes()
    if incoming == previous:
        return
    backup = runtime / "migrations/plugin-backups" / ("SurvivalPlus-" + hashlib.sha256(previous).hexdigest() + ".jar")
    backup.parent.mkdir(parents=True, exist_ok=True)
    if not backup.exists():
        shutil.copy2(destination, backup)
    with tempfile.NamedTemporaryFile(dir=destination.parent, suffix=".tmp", delete=False) as temporary:
        temporary.write(incoming)
        staged = Path(temporary.name)
    try:
        staged.replace(destination)
    finally:
        staged.unlink(missing_ok=True)
    print(f"Updated SurvivalPlus. Previous version saved to {backup}.", flush=True)


def update_surface_alignment(runtime=None, archive=None):
    """Align the surface witch villa to terrain in newly generated chunks only."""
    runtime = RUNTIME if runtime is None else runtime
    archive = ROOT / "modded/world/datapacks/Dungeons and Taverns v5.3.2.zip" if archive is None else archive
    entry = "data/nova_structures/worldgen/structure/witch_villa.json"
    with zipfile.ZipFile(archive) as pack:
        definition = json.loads(pack.read(entry))
        formats = json.loads(pack.read("pack.mcmeta"))["pack"]
    if definition.get("type") != "minecraft:jigsaw" or definition.get("start_height") != {"absolute": 63}:
        raise ValueError("Unexpected witch villa definition; surface alignment needs review")
    definition["start_height"] = {"absolute": 0}
    definition["project_start_to_heightmap"] = "WORLD_SURFACE_WG"
    metadata = {"pack": {"description": "Eaglercraft surface alignment",
                         "min_format": formats["min_format"], "max_format": formats["max_format"]}}
    pack_name = "eagler-surface-alignment"
    world = runtime / "server/world"
    level = world / "level.dat"
    if not level.is_file():
        raise ValueError("World level.dat is missing; cannot enable surface alignment")
    enabled_key = ("Data", "DataPacks", "Enabled")
    lists = NbtReader(gzip.decompress(level.read_bytes())).read()
    if enabled_key not in lists:
        raise ValueError("World level.dat has no enabled datapack list")
    enabled = lists[enabled_key][2]
    pack_id = "file/" + pack_name
    if "file/" + archive.name not in enabled:
        if pack_id in enabled:
            raise ValueError("Surface alignment requires the Dungeons and Taverns datapack")
        return
    packs = world / "datapacks"
    destination = packs / pack_name
    marker = destination / ".eagler-managed"
    if destination.exists() and not marker.is_file():
        raise ValueError(f"Refusing to overwrite an unmanaged datapack: {destination}")
    if destination.exists():
        target = destination / entry
        if (not target.is_file() or json.loads(target.read_text(encoding="utf-8")) != definition
                or not (destination / "pack.mcmeta").is_file()
                or json.loads((destination / "pack.mcmeta").read_text(encoding="utf-8")) != metadata):
            raise ValueError(f"Managed surface alignment pack was edited: {destination}")
    if destination.exists() and enabled and enabled[-1] == pack_id:
        return

    backup_root = runtime.parent / "recovery-backups"
    if backup_root.is_symlink():
        raise ValueError(f"Refusing symlink: {backup_root}")
    backup_root.mkdir(mode=0o700, parents=True, exist_ok=True)
    backup = backup_root / ("surface-alignment-" + uuid.uuid4().hex + ".tar.gz")
    print(f"Saving full runtime backup to {backup} before surface alignment.", flush=True)
    save_runtime(runtime, backup)
    if not destination.exists():
        packs.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(prefix=".surface-", dir=packs) as temporary:
            staged = Path(temporary) / pack_name
            target = staged / entry
            target.parent.mkdir(parents=True)
            target.write_text(json.dumps(definition, indent=2) + "\n", encoding="utf-8")
            (staged / "pack.mcmeta").write_text(json.dumps(metadata, indent=2) + "\n", encoding="utf-8")
            (staged / ".eagler-managed").write_text("1\n", encoding="ascii")
            staged.rename(destination)
    if enabled and enabled[-1] == pack_id:
        return
    original = level.read_bytes()
    backup = runtime / "migrations/surface-alignment" / (hashlib.sha256(original).hexdigest() + "-level.dat")
    backup.parent.mkdir(parents=True, exist_ok=True)
    if not backup.exists():
        backup.write_bytes(original)
    with tempfile.NamedTemporaryFile(dir=world, suffix=".tmp", delete=False) as temporary:
        staged_level = Path(temporary.name)
    try:
        shutil.copy2(level, staged_level)
        enable_packs(staged_level, [pack_id])
        staged_level.replace(level)
    finally:
        staged_level.unlink(missing_ok=True)
    print("Enabled surface alignment for new witch villa generation. Previous level.dat backed up.", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=ROOT)
    parser.add_argument("--destination", type=Path, default=RUNTIME)
    args = parser.parse_args()
    initialize(args.source, args.destination)
    print(f"Initialized {args.destination}")
