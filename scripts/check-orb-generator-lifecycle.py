"""Check native orb-generator ticket handoff and clean restarts in an owned fixture."""
from __future__ import annotations

import argparse
import hashlib
import importlib.util
import json
import shutil
import socket
import subprocess
import time
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SERVER = (ROOT / ".tools/scanner-beam-check/server").resolve()
WORLD = (SERVER / "orb-generator-snapshot-world").resolve()
SOURCE_ID = "orb-generator-snapshot"
OWNER = ".gv2-orb-generator-snapshot-owner.json"
WORK = ROOT / ".tools/orb-generator-lifecycle"
PROBE_WORK = ROOT / ".tools/ronin-check"
MOD_JAR = ROOT / "build/libs/govnoshevanie2-0.1.0.jar"


def fail(message: str) -> None:
    raise SystemExit(message)


def import_snapshot():
    path = ROOT / "scripts/check-orb-generator-snapshot.py"
    spec = importlib.util.spec_from_file_location("orb_snapshot_helper", path)
    if spec is None or spec.loader is None:
        fail(f"could not load bounded fixture helper: {path}")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def compile_probe(old_jar: Path) -> Path:
    helper = ROOT / ".tools/ronin-check/run_scanner_map_render.py"
    namespace = {"__file__": str(helper)}
    source = helper.read_text(encoding="utf-8").split("server_classpath =", 1)[0]
    exec(compile(source, str(helper), "exec"), namespace)
    args = (ROOT / ".tools/scanner-beam-check/factory-render-server.args").read_text(
        encoding="utf-8").splitlines()
    classpath = old_jar.as_posix() + ";" + args[3].strip('"')
    return namespace["compile_probe"](
        "orb_generator_lifecycle_probe",
        [ROOT / "scripts/java" / name for name in ("OrbGeneratorLifecycleProbe.java", "OrbGeneratorIdleProbe.java", "ProbeActors.java")],
        classpath,
        "dev.govnoshevanie2.OrbGeneratorLifecycleProbe",
        "server",
    )


def prepare(old_jar: Path, ticks: int, empty_server: bool = False) -> dict:
    if ticks < 1_000 or ticks > 50_000:
        fail("--ticks must be between 1000 and 50000")
    if not SERVER.is_dir() or not (SERVER / "fabric-server-launch.jar").is_file():
        fail(f"private scanner-beam server template missing: {SERVER}")
    if not old_jar.is_file() or old_jar.suffix.lower() != ".jar":
        fail(f"--old-jar must identify an existing JAR: {old_jar}")
    if WORLD.exists() and not (WORLD / OWNER).is_file():
        fail(f"refusing to overwrite an unowned world path: {WORLD}")

    fixture = import_snapshot()
    chunks = fixture.expected_source_chunks()
    pending, block_entities, snapshot_time = fixture.validate_machine(chunks)
    template_level = SERVER / "world/level.dat"
    if not template_level.is_file():
        fail(f"private level.dat template missing: {template_level}")
    template = fixture.nbtlib.load(template_level)
    fixture.safe_reset_fixture_world()

    data = template["Data"]
    data["LevelName"] = fixture.nbtlib.String(WORLD.name)
    template_time = int(data.get("Time", 0))
    spawn = data.get("spawn")
    if spawn is None:
        fail("template level.dat has no native spawn compound")
    spawn["pos"] = fixture.nbtlib.IntArray(list(fixture.SNAPSHOT))
    spawn["dimension"] = fixture.nbtlib.String("minecraft:overworld")
    template.save(WORLD / "level.dat")

    settings = SERVER / "world/data/minecraft/world_gen_settings.dat"
    target_settings = WORLD / "data/minecraft/world_gen_settings.dat"
    if not settings.is_file() or settings.stat().st_size > 1024 * 1024:
        fail("native 26.3 world generator settings are missing or oversized")
    target_settings.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(settings, target_settings)
    region = WORLD / "dimensions/minecraft/overworld/region/r.-2.2.mca"
    fixture.write_region(chunks, region)

    probe_jar = compile_probe(old_jar.resolve(strict=True))
    WORK.mkdir(parents=True, exist_ok=True)
    reports = {phase: str((WORK / f"{phase}.json").resolve())
               for phase in (("seed", "idle", "idle-restart", "verify") if empty_server else ("seed", "observe", "verify"))}
    phases = {}
    for phase in reports:
        phases[phase] = {
            "phase": phase,
            "ticks": ticks,
            "report": reports[phase],
            "fabric_add_mods": str(probe_jar.resolve()),
            "system_properties": {
                "gv2.orbLifecyclePhase": phase,
                "gv2.orbLifecycleTicks": str(ticks),
                "gv2.orbLifecycleReport": reports[phase],
            },
            "restart_required_after": phase != "verify",
        }
    manifest = {
        "prepared": True,
        "fixture": SOURCE_ID,
        "world": str(WORLD),
        "source_chunks": len(chunks),
        "source_block_entities": block_entities,
        "source_pending_block_ticks": pending,
        "source_snapshot_time": snapshot_time,
        "template_game_time": template_time,
        "probe_jar": str(probe_jar.resolve()),
        "tested_mod_source": str(old_jar.resolve()),
        "server_mods_untouched": True,
        "server_started": False,
        "phases": phases,
        "empty_server": empty_server,
        "operator_sequence": [
            "seed: start server with seed properties; allow 100 native warmup ticks, two native dropper dispenses, 100 normal ticks, then 12000 unforced observation ticks",
            "save and stop cleanly; allow Ledger and level saves to drain",
            "observe: restart same world with observe properties and no explicit force loading; let CopperNetworks restore saved tickets",
            "save and stop cleanly; allow Ledger and level saves to drain",
            "verify: restart with verify properties; the probe forces the owned nine chunks only for its final authoritative inventory",
        ],
        "native_geometry_of_observation": "probes call getChunkNow only; hoppers are read only when loaded and blocks are ticking",
        "clock_result_policy": "unloaded or non-ticking hopper samples are INCOMPLETE, not PASS; final forced audit reports item loss separately",
    }
    report = WORK / "prepared.json"
    report.write_text(json.dumps(manifest, indent=2), encoding="utf-8")
    return manifest


def run_phases(manifest: dict) -> None:
    source = Path(manifest["tested_mod_source"])
    main = SERVER / "mods/govnoshevanie2-0.1.0.jar"
    original = main.read_bytes()
    expected_hash = hashlib.sha256(source.read_bytes()).hexdigest()
    disabled = ["easyauth", "lss", "skinrestorer"]
    for path in (SERVER / "mods").glob("*.jar"):
        try:
            with zipfile.ZipFile(path) as archive:
                mid = json.loads(archive.read("fabric.mod.json"))["id"]
            if "probe" in mid or "fixture" in mid:
                disabled.append(mid)
        except (KeyError, zipfile.BadZipFile):
            pass
    chunks = sorted((ROOT / ".tools/orb-recycle-fixture").glob("chunk.*.nbt"))
    result = {"tested_mod_sha256": expected_hash, "phases": {}, "result": "INCOMPLETE",
              "world_and_ledger_saved": True, "production_orb_code_changed": False,
              "source_native_chunk_count": len(chunks),
              "source_chunk_bytes_sha256": hashlib.sha256(b"".join(p.read_bytes() for p in chunks)).hexdigest()}
    output = ROOT / ("validation/orb-generator-idle.json" if manifest.get("empty_server") else "validation/orb-generator-lifecycle.json")
    server = None
    try:
        if source.resolve() != main.resolve():
            shutil.copyfile(source, main)
        if hashlib.sha256(main.read_bytes()).hexdigest() != expected_hash:
            raise RuntimeError("fixture mod does not match the requested artifact")
        for phase, settings in manifest["phases"].items():
            report = Path(settings["report"]); report.unlink(missing_ok=True)
            log = WORK / (phase + ".log")
            with socket.socket() as available:
                available.bind(("0.0.0.0", 0)); port = available.getsockname()[1]
            with log.open("w", encoding="utf8") as console:
                server = subprocess.Popen([str(ROOT / ".tools/jdk-25.0.5+8/bin/java.exe"),
                    "-Xms256m", "-Xmx2G", "-XX:ActiveProcessorCount=2",
                    *["-D" + k + "=" + v for k, v in settings["system_properties"].items()],
                    "-Dfabric.addMods=" + manifest["probe_jar"],
                    "-Dfabric.debug.disableModIds=" + ",".join(disabled),
                    "-jar", "fabric-server-launch.jar", "--world", WORLD.name,
                    "--port", str(port), "nogui"], cwd=SERVER, stdin=subprocess.PIPE,
                    stdout=console, stderr=subprocess.STDOUT, creationflags=0x4000)
                try:
                    for elapsed in range(180):
                        if server.poll() is not None:
                            break
                        if elapsed and elapsed % 30 == 0:
                            print("Orb lifecycle:", phase, elapsed, "seconds", flush=True)
                        time.sleep(1)
                    else:
                        raise TimeoutError("lifecycle phase timed out: " + phase)
                finally:
                    if server.poll() is None:
                        server.communicate(b"stop\n", timeout=180)
            saved = server.returncode == 0 and "Successfully drained database queue" in log.read_text(encoding="utf8", errors="replace")
            result["world_and_ledger_saved"] &= saved
            data = json.loads(report.read_text(encoding="utf8"))
            data["world_and_ledger_saved"] = saved
            for name in ("samples", "entity_age_samples"):
                rows = data.pop(name, [])
                data[name + "_count"] = len(rows)
                if rows:
                    data[name] = [rows[0], rows[-1]]
            result["phases"][phase] = data
            output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf8")
            print("Orb lifecycle:", phase, data.get("status"), "saved:", saved, flush=True)
            if not saved or data.get("error"):
                raise RuntimeError("lifecycle phase did not complete cleanly: " + phase)
        final = result["phases"]["verify"]
        result["bug_reproduced"] = final.get("total_ball_items") != 2 or final.get("total_suspensions") != 0
        result["result"] = "REPRODUCED" if result["bug_reproduced"] else "NOT_REPRODUCED"
        print("Orb lifecycle:", result["result"], "artifact:", expected_hash, flush=True)
    finally:
        if server is None or server.poll() is not None:
            main.write_bytes(original)
        output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf8")


def cleanup() -> None:
    expected_parent = SERVER.resolve()
    if WORLD.parent != expected_parent or WORLD != expected_parent / "orb-generator-snapshot-world":
        fail("refusing cleanup because exact owned world path check failed")
    marker = WORLD / OWNER
    if not marker.is_file():
        fail(f"refusing cleanup of missing/unowned fixture world: {WORLD}")
    owner = json.loads(marker.read_text(encoding="utf-8"))
    if owner.get("fixture") != SOURCE_ID or owner.get("root") != str(ROOT):
        fail("refusing cleanup: fixture ownership marker does not match")
    shutil.rmtree(WORLD)
    print(json.dumps({"cleaned_owned_fixture": str(WORLD)}, indent=2))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    action = parser.add_mutually_exclusive_group(required=True)
    action.add_argument("--prepare", action="store_true", help="prepare and compile; never run the server")
    action.add_argument("--run", action="store_true", help="prepare and run serial phases using the requested mod artifact")
    action.add_argument("--cleanup", action="store_true", help="delete only the exact marked fixture world")
    parser.add_argument("--mod-jar", "--old-jar", dest="mod_jar", type=Path, default=MOD_JAR,
                        help="mod artifact used for both compilation and runtime; defaults to the current build")
    parser.add_argument("--ticks", type=int, default=12_000,
                        help="unforced observation ticks per seed/observe phase (1000..50000)")
    parser.add_argument("--empty-server", action="store_true", help="include native one-second empty-server pause and resume phases")
    args = parser.parse_args()
    if args.prepare or args.run:
        manifest = prepare(args.mod_jar.resolve(), args.ticks, args.empty_server)
        if args.run:
            run_phases(manifest)
        else:
            print(json.dumps(manifest, indent=2), flush=True)
    else:
        cleanup()


if __name__ == "__main__":
    main()
