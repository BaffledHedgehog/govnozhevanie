"""Prepare a disposable world from the nine bounded native generator chunks."""
from __future__ import annotations

import argparse
import gzip
import importlib.util
import io
import json
import math
import shutil
import struct
import sys
import zlib
from pathlib import Path

import nbtlib

ROOT = Path(__file__).resolve().parents[1]
SERVER = (ROOT / ".tools/scanner-beam-check/server").resolve()
SOURCE = (ROOT / ".tools/orb-recycle-fixture").resolve()
OUTPUT = (SERVER / "orb-generator-snapshot-world").resolve()
OWNER = ".gv2-orb-generator-snapshot-owner.json"
FIXTURE_ID = "orb-generator-snapshot"
SNAPSHOT = (-592, 65, 1420)
EXPECTED_CHUNKS = {(cx, cz) for cx in range(-38, -35) for cz in range(87, 90)}
DROP_POSITIONS = {(-592, 65, 1415), (-592, 65, 1425)}
MAIN_CLOCK_HOPPERS = {(-600, 63, 1421), (-600, 63, 1422)}
CHAMBER_HOPPERS = {(-592, 64, 1417), (-592, 64, 1423)}
BALL = "govnoshevanie2:obscene_ball"


def fail(message: str) -> None:
    raise SystemExit(message)


def parse_nbt(path: Path) -> tuple[nbtlib.File, bytes]:
    raw = path.read_bytes()
    if len(raw) > 8 * 1024 * 1024:
        fail(f"refusing oversized snapshot chunk: {path.name}")
    try:
        parsed = nbtlib.File.parse(io.BytesIO(raw))
    except Exception as error:
        fail(f"invalid uncompressed NBT {path.name}: {error}")
    return parsed, raw


def expected_source_chunks() -> dict[tuple[int, int], tuple[Path, nbtlib.File, bytes]]:
    result = {}
    for path in SOURCE.glob("chunk.*.nbt"):
        parts = path.stem.split(".")
        if len(parts) != 3:
            fail(f"unexpected snapshot filename: {path.name}")
        coords = (int(parts[1]), int(parts[2]))
        if coords in result:
            fail(f"duplicate source chunk coordinates: {coords}")
        parsed, raw = parse_nbt(path)
        embedded = (int(parsed.get("xPos", 2**31)), int(parsed.get("zPos", 2**31)))
        if embedded != coords:
            fail(f"filename/NBT coordinate mismatch for {path.name}: {coords} != {embedded}")
        if coords not in EXPECTED_CHUNKS:
            fail(f"unexpected chunk outside bounded 3x3 snapshot: {coords}")
        result[coords] = (path, parsed, raw)
    if set(result) != EXPECTED_CHUNKS:
        fail(f"expected exactly nine chunks {sorted(EXPECTED_CHUNKS)}, found {sorted(result)}")
    return result


def nbt_string(tag) -> str:
    return str(tag) if tag is not None else ""


def validate_machine(chunks: dict[tuple[int, int], tuple[Path, nbtlib.File, bytes]]) -> tuple[list[dict], int, int]:
    seen_drop = set()
    seen_main_hoppers = set()
    seen_chamber_hoppers = set()
    pending = []
    block_entities = 0
    last_updates = []
    for (cx, cz), (path, chunk, _raw) in chunks.items():
        block_entities += len(chunk.get("block_entities", []))
        last_updates.append(int(chunk.get("LastUpdate", 0)))
        for tick in chunk.get("block_ticks", []):
            pending.append({
                "id": nbt_string(tick.get("i")),
                "position": [int(tick.get("x", 0)), int(tick.get("y", 0)), int(tick.get("z", 0))],
                "delay": int(tick.get("t", 0)),
                "priority": int(tick.get("p", 0)),
                "chunk": [cx, cz],
            })
        for entity in chunk.get("block_entities", []):
            pos = tuple(int(entity.get(k, 0)) for k in ("x", "y", "z"))
            identifier = nbt_string(entity.get("id"))
            if identifier == "minecraft:dropper" and pos in DROP_POSITIONS:
                seen_drop.add(pos)
            if identifier == "minecraft:hopper" and pos in MAIN_CLOCK_HOPPERS:
                seen_main_hoppers.add(pos)
            if identifier == "minecraft:hopper" and pos in CHAMBER_HOPPERS:
                seen_chamber_hoppers.add(pos)
    if seen_drop != DROP_POSITIONS:
        fail(f"snapshot lacks expected native dropper block entities: {sorted(DROP_POSITIONS - seen_drop)}")
    if seen_main_hoppers != MAIN_CLOCK_HOPPERS:
        fail(f"snapshot lacks expected Etho clock hopper block entities: {sorted(MAIN_CLOCK_HOPPERS - seen_main_hoppers)}")
    if seen_chamber_hoppers != CHAMBER_HOPPERS:
        fail(f"snapshot lacks expected chamber hopper block entities: {sorted(CHAMBER_HOPPERS - seen_chamber_hoppers)}")
    # Pending ticks depend on the exact clock phase at autosave. Preserve even
    # an empty list: requiring the first snapshot's count hides stalled clocks.
    return pending, block_entities, max(last_updates)


def write_region(chunks: dict[tuple[int, int], tuple[Path, nbtlib.File, bytes]], target: Path) -> None:
    region_x, region_z = -2, 2
    header = bytearray(8192)
    records: list[tuple[int, int, bytes, int]] = []
    sector_offset = 2
    for (cx, cz), (_path, _parsed, raw) in sorted(chunks.items()):
        if (cx // 32, cz // 32) != (region_x, region_z):
            fail(f"snapshot chunk {cx},{cz} does not belong to region {region_x},{region_z}")
        compressed = zlib.compress(raw, 6)
        record = struct.pack(">I", len(compressed) + 1) + b"\x02" + compressed
        sectors = math.ceil(len(record) / 4096)
        if sectors < 1 or sectors > 255 or sector_offset > 0xFFFFFF:
            fail("snapshot chunk cannot be represented in the bounded MCA region")
        slot = (cx & 31) + (cz & 31) * 32
        header[slot * 4:slot * 4 + 4] = sector_offset.to_bytes(3, "big") + bytes((sectors,))
        records.append((cx, cz, record, sectors))
        sector_offset += sectors
    payload = bytearray(header)
    for _cx, _cz, record, sectors in records:
        payload.extend(record)
        payload.extend(b"\0" * (sectors * 4096 - len(record)))
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(payload)
    if len(payload) != sector_offset * 4096:
        fail("MCA sector accounting failed")
    # Check every record after encoding; decompressed bytes must be identical,
    # preserving block entities and the native pending block_ticks list.
    for cx, cz, _record, _sectors in records:
        slot = (cx & 31) + (cz & 31) * 32
        location = int.from_bytes(payload[slot * 4:slot * 4 + 4], "big")
        start, sector_count = location >> 8, location & 255
        at = start * 4096
        length = int.from_bytes(payload[at:at + 4], "big")
        if payload[at + 4] != 2:
            fail("MCA chunk compression marker changed")
        decompressed = zlib.decompress(payload[at + 5:at + 4 + length])
        if decompressed != chunks[cx, cz][2] or sector_count != _sectors_for_record(_record):
            fail(f"MCA round-trip mismatch for chunk {cx},{cz}")


def _sectors_for_record(record: bytes) -> int:
    return math.ceil(len(record) / 4096)


def safe_reset_fixture_world() -> None:
    expected_parent = SERVER.resolve()
    if OUTPUT.parent != expected_parent or OUTPUT != expected_parent / "orb-generator-snapshot-world":
        fail("fixture world path escaped its approved exact destination")
    if not SERVER.is_dir():
        fail(f"private server template is missing: {SERVER}")
    if OUTPUT.exists():
        marker = OUTPUT / OWNER
        if not marker.is_file():
            fail(f"refusing to delete unowned path: {OUTPUT}")
        try:
            owner = json.loads(marker.read_text(encoding="utf-8"))
        except Exception as error:
            fail(f"refusing to delete fixture with unreadable ownership marker: {error}")
        if owner.get("fixture") != FIXTURE_ID or owner.get("root") != str(ROOT):
            fail("refusing to delete fixture with mismatched ownership marker")
        shutil.rmtree(OUTPUT)
    OUTPUT.mkdir(parents=True)
    (OUTPUT / OWNER).write_text(json.dumps({"fixture": FIXTURE_ID, "root": str(ROOT)}), encoding="utf-8")


def compile_probe(old_jar: Path) -> Path:
    helper = ROOT / ".tools/ronin-check/run_scanner_map_render.py"
    helper_namespace = {"__file__": str(helper)}
    source = helper.read_text(encoding="utf-8").split("server_classpath =", 1)[0]
    exec(compile(source, str(helper), "exec"), helper_namespace)
    server_args = ROOT / ".tools/scanner-beam-check/factory-render-server.args"
    args = server_args.read_text(encoding="utf-8").splitlines()
    classpath = args[3].strip('"')
    compile_classpath = old_jar.as_posix() + ";" + classpath
    return helper_namespace["compile_probe"](
        "orb_generator_snapshot_probe",
        [ROOT / "scripts/java/OrbGeneratorSnapshotProbe.java"],
        compile_classpath,
        "dev.govnoshevanie2.OrbGeneratorSnapshotProbe",
        "server",
    )


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--old-jar", required=True, type=Path,
                        help="read-only source mod JAR used to compile the diagnostic probe")
    args = parser.parse_args()
    old_jar = args.old_jar.resolve(strict=True)
    if not old_jar.is_file() or old_jar.suffix.lower() != ".jar":
        fail("--old-jar must identify an existing JAR file")

    chunks = expected_source_chunks()
    pending_ticks, block_entity_count, snapshot_time = validate_machine(chunks)
    template_level = SERVER / "world/level.dat"
    if not template_level.is_file():
        fail(f"bounded level.dat template is missing: {template_level}")
    template = nbtlib.load(template_level)
    safe_reset_fixture_world()

    data = template["Data"]
    data["LevelName"] = nbtlib.String(OUTPUT.name)
    template_time = int(data.get("Time", 0))
    spawn = data.get("spawn")
    if spawn is None:
        fail("template level.dat has no native spawn compound")
    spawn["pos"] = nbtlib.IntArray(list(SNAPSHOT))
    spawn["dimension"] = nbtlib.String("minecraft:overworld")
    template.save(OUTPUT / "level.dat")
    # 26.3 moved the dimension generators out of level.dat into native saved data.
    worldgen_source=SERVER / "world/data/minecraft/world_gen_settings.dat"
    worldgen_target=OUTPUT / "data/minecraft/world_gen_settings.dat"
    if not worldgen_source.is_file() or worldgen_source.stat().st_size>1024*1024:
        fail("missing or oversized private template world generator settings")
    worldgen_target.parent.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(worldgen_source,worldgen_target)

    region_path = OUTPUT / "dimensions/minecraft/overworld/region/r.-2.2.mca"
    write_region(chunks, region_path)
    probe_jar = compile_probe(old_jar)

    manifest = {
        "prepared": True,
        "fixture": FIXTURE_ID,
        "world": str(OUTPUT),
        "region": str(region_path),
        "source_chunks": [{"file": path.name, "position": list(position),
                           "last_update": int(chunk.get("LastUpdate", 0)),
                           "block_entities": len(chunk.get("block_entities", [])),
                           "native_block_ticks": len(chunk.get("block_ticks", []))}
                          for position, (path, chunk, _raw) in sorted(chunks.items())],
        "source_block_entity_count": block_entity_count,
        "ethos_clock_hoppers": [list(pos) for pos in sorted(MAIN_CLOCK_HOPPERS)],
        "chamber_hoppers": [list(pos) for pos in sorted(CHAMBER_HOPPERS)],
        "source_pending_block_ticks": pending_ticks,
        "source_snapshot_time": snapshot_time,
        "template_game_time_preserved": template_time,
        "spawn": list(SNAPSHOT),
        "region_records": len(chunks),
        "probe_jar": str(probe_jar),
        "old_jar_compile_classpath": str(old_jar),
        "server_template_level_dat_read_only": str(template_level),
        "server_mods_untouched": True,
        "user_worlds_untouched": True,
    }
    report_dir = ROOT / ".tools/orb-generator-snapshot"
    report_dir.mkdir(exist_ok=True)
    report = report_dir / "prepared.json"
    report.write_text(json.dumps(manifest, indent=2), encoding="utf-8")
    print(json.dumps(manifest, indent=2), flush=True)


if __name__ == "__main__":
    main()
