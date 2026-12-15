"""Prepare the exact PE types needed by optional Grim bridge mixins, offline."""

from __future__ import annotations

import sys
import zipfile
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
GRIM = ROOT / "server/mods/grimac-fabric-2.3.75-f319e16.jar"
OUTPUT = ROOT / ".tools/compile-libs"
PE_FABRIC = "META-INF/jars/packetevents-fabric-2.14.1+addb80e-SNAPSHOT.jar"
INNER = (
    "META-INF/jars/packetevents-api-2.14.1+addb80e-SNAPSHOT.jar",
    "META-INF/jars/adventure-api-4.26.1.jar",
    "META-INF/jars/adventure-key-4.26.1.jar",
    "META-INF/jars/examination-api-1.3.0.jar",
)


def copy_exact(data: bytes, name: str) -> None:
    target = OUTPUT / name
    if target.exists():
        if not target.is_file() or target.read_bytes() != data:
            raise RuntimeError(f"Refusing to replace nonmatching compile dependency: {target}")
        return
    temporary = target.with_name(target.name + ".tmp")
    temporary.write_bytes(data)
    temporary.replace(target)


def main() -> int:
    if not GRIM.is_file():
        absent = [name for name in INNER if not (OUTPUT / Path(name).name).is_file()]
        if absent:
            raise RuntimeError(
                f"Installed Grim jar is missing at {GRIM}; run the normal offline bootstrap or restore Grim."
            )
        return 0

    OUTPUT.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(GRIM) as grim:
        with zipfile.ZipFile(grim.open(PE_FABRIC)) as pe:
            for entry in INNER:
                data = pe.read(entry)
                copy_exact(data, Path(entry).name)
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, KeyError, zipfile.BadZipFile, RuntimeError) as error:
        print(f"PacketEvents compile API preparation failed: {error}", file=sys.stderr)
        raise SystemExit(1)
