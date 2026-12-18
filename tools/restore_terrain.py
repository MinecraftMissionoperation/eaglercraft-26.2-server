#!/usr/bin/env python3
"""Restore selected vanilla dimension terrain from a stopped server's backup.

The default is a read-only preview. This deliberately leaves player records,
plugins, datapacks, custom dimensions and world metadata in the live runtime.
"""
import argparse
from contextlib import contextmanager
from datetime import datetime, timezone
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import sys
import tarfile
import uuid

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import production
import startup


DIMENSIONS = {
    "overworld": ("overworld", "world"),
    "nether": ("the_nether", "world_nether/DIM-1"),
    "end": ("the_end", "world_the_end/DIM1"),
}
KINDS = ("region", "entities", "poi")
REGION_FILE = re.compile(r"(?:r\.-?\d+\.-?\d+\.mca|c\.-?\d+\.-?\d+\.mcc)\Z")


def bases(dimension):
    modern, legacy = DIMENSIONS[dimension]
    return (f"server/world/dimensions/minecraft/{modern}", f"server/{legacy}")


def check_name(name):
    if not REGION_FILE.fullmatch(name):
        raise ValueError(f"Unexpected terrain filename: {name}")


def checked_directory(path, root):
    """Reject symlinked paths inside the supplied root."""
    relative = path.relative_to(root)
    current = root
    for part in relative.parts:
        current = current / part
        if current.is_symlink():
            raise ValueError(f"Refusing symlink: {current}")
    if not path.is_dir():
        raise ValueError(f"Missing directory: {path}")


def add_entry(entries, origins, dimension, kind, name, source, origin):
    check_name(name)
    if dimension in origins and origins[dimension] != origin:
        raise ValueError(f"Multiple source layouts for {dimension}; choose one backup")
    origins[dimension] = origin
    key = (dimension, kind, name)
    if key in entries:
        raise ValueError(f"Duplicate terrain file: {key}")
    entries[key] = source


def scan_source(source, dimensions):
    entries, origins = {}, {}
    if source.is_dir():
        for dimension in dimensions:
            for base in bases(dimension):
                directory = source / base
                if not directory.exists():
                    continue
                checked_directory(directory, source)
                for kind in KINDS:
                    folder = directory / kind
                    if not folder.exists():
                        continue
                    checked_directory(folder, source)
                    for file in folder.iterdir():
                        if file.is_symlink() or not file.is_file():
                            raise ValueError(f"Unexpected terrain entry: {file}")
                        add_entry(entries, origins, dimension, kind, file.name, file, base)
    elif source.is_file():
        prefixes = {}
        for dimension in dimensions:
            for base in bases(dimension):
                for root in ("", ".production/", "production/"):
                    prefixes[root + base] = (dimension, root + base)
        with tarfile.open(source, "r|*") as archive:
            for member in archive:
                parts = PurePosixPath(member.name).parts
                if len(parts) < 3 or ".." in parts or parts[0] == "/":
                    continue
                base, kind, name = "/".join(parts[:-2]), parts[-2], parts[-1]
                if base not in prefixes or kind not in KINDS or member.isdir():
                    continue
                if not member.isfile():
                    raise ValueError(f"Non-file terrain entry: {member.name}")
                dimension, origin = prefixes[base]
                add_entry(entries, origins, dimension, kind, name, (member.name, member.size), origin)
    else:
        raise ValueError(f"Backup does not exist: {source}")
    for dimension in dimensions:
        if not any(d == dimension and k == "region" and n.endswith(".mca")
                   for d, k, n in entries):
            raise ValueError(f"No region files found for {dimension} in {source}")
    return entries


def target_directory(runtime, dimension):
    modern, _ = DIMENSIONS[dimension]
    target = runtime / "server/world/dimensions/minecraft" / modern
    checked_directory(target, runtime)
    for kind in KINDS:
        path = target / kind
        if path.is_symlink() or (path.exists() and not path.is_dir()):
            raise ValueError(f"Unsafe target: {path}")
    return target


@contextmanager
def world_lock(runtime):
    pid_file = runtime / ".supervisor/supervisor.pid"
    if pid_file.exists():
        try:
            pid = int(pid_file.read_text(encoding="ascii").strip())
        except ValueError as error:
            raise ValueError(f"Invalid supervisor PID file: {pid_file}") from error
        if pid > 0 and startup.is_supervisor_running(pid):
            raise ValueError("Server supervisor is running. Stop it and wait for shutdown first.")
    lock_file = runtime / "server/world/session.lock"
    if lock_file.is_symlink():
        raise ValueError(f"Refusing symlink: {lock_file}")
    with lock_file.open("a+b") as handle:
        if os.name == "nt":
            import msvcrt
            handle.seek(0)
            try:
                msvcrt.locking(handle.fileno(), msvcrt.LK_NBLCK, 1)
            except OSError as error:
                raise ValueError("World is in use. Stop the server first.") from error
            try:
                yield
            finally:
                handle.seek(0)
                msvcrt.locking(handle.fileno(), msvcrt.LK_UNLCK, 1)
        else:
            import fcntl
            try:
                fcntl.lockf(handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
            except OSError as error:
                raise ValueError("World is in use. Stop the server first.") from error
            try:
                yield
            finally:
                fcntl.lockf(handle, fcntl.LOCK_UN)


def save_runtime(runtime, backup):
    """Write and verify a private full backup before touching terrain."""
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
        raise ValueError(f"Backup verification failed; partial backup retained at {partial}")
    partial.rename(backup)


def stage_files(source, entries, stage):
    def copy_file(key, stream):
        dimension, kind, name = key
        destination = stage / dimension / kind / name
        destination.parent.mkdir(parents=True, exist_ok=True)
        with destination.open("xb") as output:
            shutil.copyfileobj(stream, output)

    if source.is_dir():
        for key, file in entries.items():
            with file.open("rb") as stream:
                copy_file(key, stream)
    else:
        wanted = {name: key for key, (name, _) in entries.items()}
        copied = set()
        with tarfile.open(source, "r|*") as archive:
            for member in archive:
                if member.name in wanted:
                    key = wanted[member.name]
                    if not member.isfile() or member.size != entries[key][1] or key in copied:
                        raise ValueError(f"Backup changed while reading: {member.name}")
                    with archive.extractfile(member) as stream:
                        copy_file(key, stream)
                    copied.add(key)
        if len(copied) != len(entries):
            raise ValueError("Backup changed while reading")


def restore(runtime, source, entries, dimensions):
    with world_lock(runtime):
        targets = {d: target_directory(runtime, d) for d in dimensions}
        backup_root = runtime.parent / "recovery-backups"
        if backup_root.is_symlink():
            raise ValueError(f"Refusing symlink: {backup_root}")
        backup_root.mkdir(mode=0o700, exist_ok=True)
        stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ") + "-" + uuid.uuid4().hex[:8]
        backup = backup_root / f"{stamp}-runtime.tar.gz"
        print(f"Saving full runtime backup to {backup} (this may take a while)", flush=True)
        save_runtime(runtime, backup)
        work = runtime / f".terrain-restore-{stamp}"
        stage, previous = work / "staged", work / "previous"
        work.mkdir(mode=0o700)
        print(f"Staging terrain in {work}", flush=True)
        stage_files(source, entries, stage)
        for dimension in dimensions:
            for kind in KINDS:
                (stage / dimension / kind).mkdir(parents=True, exist_ok=True)
        moved = []
        try:
            for dimension, target in targets.items():
                for kind in KINDS:
                    live = target / kind
                    old = previous / dimension / kind
                    old.parent.mkdir(parents=True, exist_ok=True)
                    if live.exists():
                        live.rename(old)
                    moved.append((live, old))
                    (stage / dimension / kind).rename(live)
        except OSError:
            # Keep the staged data and full backup for recovery if a rollback also fails.
            for live, old in reversed(moved):
                if live.exists():
                    live.rename(work / ("failed-" + uuid.uuid4().hex))
                if old.exists():
                    old.rename(live)
            raise
        print(f"Restored terrain. Previous terrain is retained in {previous}")
        print(f"Full pre-restore backup: {backup}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", required=True, type=Path,
                        help="repository root or a legacy/production .tar.gz backup")
    parser.add_argument("--dimension", action="append", choices=DIMENSIONS,
                        help="dimension to restore; repeat for multiple (default overworld)")
    parser.add_argument("--runtime", type=Path, default=production.RUNTIME)
    parser.add_argument("--apply", action="store_true", help="perform the restore after making a backup")
    args = parser.parse_args()
    dimensions = list(dict.fromkeys(args.dimension or ["overworld"]))
    runtime, source = args.runtime.resolve(), args.source.resolve()
    if not (runtime / ".unified-runtime").is_file() or not (runtime / "server/world/level.dat").is_file():
        parser.error(f"Not an initialized unified runtime: {runtime}")
    try:
        checked_directory(runtime / "server/world", runtime)
        for dimension in dimensions:
            target_directory(runtime, dimension)
        entries = scan_source(source, dimensions)
        print(f"Source: {source}\nRuntime: {runtime}")
        for dimension in dimensions:
            counts = ", ".join(f"{kind}={sum(d == dimension and k == kind for d, k, _ in entries)}"
                               for kind in KINDS)
            print(f"{dimension}: {counts}")
        if not args.apply:
            print("Preview only. Stop the server, then add --apply to restore.")
            return 0
        restore(runtime, source, entries, dimensions)
        return 0
    except (OSError, ValueError, tarfile.TarError) as error:
        print(f"Restore failed: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
