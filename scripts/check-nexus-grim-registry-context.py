"""Run the isolated, real-client Grim/Nexus enchantment transfer regression."""
from __future__ import annotations

from pathlib import Path
import hashlib
import json
import os
import shutil
import socket
import subprocess
import sys
import time
import zipfile

ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / ".tools/nexus-grim-registry-context"
SERVER_ROOT = ROOT / ".tools/scanner-beam-check/server"
CLIENT_TEMPLATE = ROOT / ".tools/scope-render-client"
RONIN = ROOT / ".tools/ronin-check"
JAVA = ROOT / ".tools/jdk-25.0.5+8/bin/java.exe"
WORLD_NAME = "nexus-grim-registry-context-world"
WORLD = SERVER_ROOT / WORLD_NAME
OWNER = WORK / "fixture-owner.json"
MAIN_MOD = SERVER_ROOT / "mods/govnoshevanie2-0.1.0.jar"
SOURCE_MOD = ROOT / "build/libs/govnoshevanie2-0.1.0.jar"
REPORT = ROOT / "validation/nexus-grim-registry-context.json"
PLAYER_NAME = "GV2NexusGrimTest"


def remove_owned_world() -> None:
    resolved_root = SERVER_ROOT.resolve()
    resolved_world = WORLD.resolve()
    if not resolved_world.is_relative_to(resolved_root) or resolved_world.name != WORLD_NAME:
        raise RuntimeError(f"refusing fixture cleanup outside its bounded world path: {resolved_world}")
    if not WORLD.exists():
        return
    if not OWNER.exists():
        raise RuntimeError(f"fixture world exists without this runner's owner marker: {WORLD}")
    marker = json.loads(OWNER.read_text(encoding="utf-8"))
    if marker.get("world") != WORLD_NAME:
        raise RuntimeError("fixture owner marker names a different world")
    shutil.rmtree(WORLD)


def mod_ids(folder: Path) -> dict[str, Path]:
    found: dict[str, Path] = {}
    for path in folder.glob("*.jar"):
        try:
            with zipfile.ZipFile(path) as archive:
                mod_id = json.loads(archive.read("fabric.mod.json"))["id"]
            found[mod_id] = path
        except (KeyError, zipfile.BadZipFile, json.JSONDecodeError):
            continue
    return found


def make_client_launcher(client_probe: Path, port: int) -> Path:
    source = CLIENT_TEMPLATE / "launch.py"
    launch = source.read_text(encoding="utf-8")
    launch = launch.replace("mods = []", "mods = [" + repr(str(client_probe)) + "]", 1)
    launch = launch.replace("GV2RenderTest", PLAYER_NAME)
    launch = launch.replace("127.0.0.1:25565", f"127.0.0.1:{port}")
    launch = launch.replace("'-Xmx2G'", "'-Xmx1200M'")
    launch = launch.replace("'-XX:ActiveProcessorCount=2',", "'-XX:ActiveProcessorCount=2', "
                          + repr("-Dgv2.nexusWork=" + str(WORK)) + ",", 1)
    launch = launch.replace("args = [", "import sys\nsys.path.insert(0,str(project/'scripts'))\n"
                          "from client_process import run_client\nargs = [", 1)
    launch = launch.replace("subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)",
                            "run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT, timeout=360)")
    output = WORK / "launch_nexus_grim_client.py"
    output.write_text(launch, encoding="utf-8")
    return output


def main() -> None:
    if not SOURCE_MOD.is_file():
        raise FileNotFoundError(f"current built mod is missing: {SOURCE_MOD}")
    with zipfile.ZipFile(SOURCE_MOD) as archive:
        if "dev/govnoshevanie2/mixin/NexusPacketContextRegistryMixin.class" not in archive.namelist():
            raise RuntimeError("build/libs mod does not include NexusPacketContextRegistryMixin yet")
    ids = mod_ids(SERVER_ROOT / "mods")
    grim_entry = next(((mod_id, path) for mod_id, path in ids.items() if "grim" in mod_id.lower()), None)
    if grim_entry is None:
        raise RuntimeError("the isolated server template has no Grim mod; this regression must run with Grim enabled")
    grim_id, grim = grim_entry
    if not (CLIENT_TEMPLATE / "classpath.txt").is_file():
        raise FileNotFoundError("prepare the existing private 26.3 client fixture before running this check")

    WORK.mkdir(parents=True, exist_ok=True)
    for filename in ("phase.json", "phase.tmp", "command.txt", "fail.txt", "abort.txt",
                     "server-result.json", "client-result.json", "client-session-1.json"):
        (WORK / filename).unlink(missing_ok=True)
    if WORLD.exists():
        remove_owned_world()
    OWNER.write_text(json.dumps({"world": WORLD_NAME, "purpose": "nexus-grim-registry-context"}), encoding="utf-8")

    helper = {"__file__": str(RONIN / "run_scanner_map_render.py")}
    helper_source = (RONIN / "run_scanner_map_render.py").read_text(encoding="utf-8")
    exec(helper_source.split("server_classpath =", 1)[0], helper)
    server_classpath = (ROOT / ".tools/scanner-beam-check/factory-render-server.args").read_text(
        encoding="utf-8").splitlines()[3].strip(chr(34))
    server_classpath = str(ROOT / "build/classes/java/main") + ";" + server_classpath
    server_probe = helper["compile_probe"](
        "nexus_grim_registry_context_fixture",
        [ROOT / "scripts/java/NexusGrimRegistryContextProbe.java",
         ROOT / "scripts/java/NexusRuntimeProbeAccess.java"],
        server_classpath,
        "dev.govnoshevanie2.NexusGrimRegistryContextProbe",
        "server",
        "nexus-runtime-probe.mixins.json")

    client_api = ROOT / ".tools/ronin-check/scanner-map-client-api"
    client_cp = (CLIENT_TEMPLATE / "classpath.txt").read_text(encoding="utf-8").strip()
    client_cp += ";" + ";".join(str(path) for path in client_api.glob("*.jar"))
    client_probe = helper["compile_probe"](
        "nexus_grim_registry_context_client",
        [ROOT / "scripts/java/NexusGrimRegistryContextClientProbe.java"],
        client_cp,
        "NexusGrimRegistryContextClientProbe",
        "client")

    with socket.socket() as test_socket:
        test_socket.bind(("127.0.0.1", 0))
        port = test_socket.getsockname()[1]
    client_launcher = make_client_launcher(client_probe, port)
    disabled = ["easyauth", "lss", "skinrestorer"]
    disabled.extend(mod_id for mod_id in ids if "fixture" in mod_id or "probe" in mod_id)
    old_mod = MAIN_MOD.read_bytes()
    tested_hash = hashlib.sha256(SOURCE_MOD.read_bytes()).hexdigest()
    log_path = WORK / "server.log"
    result: dict[str, object] = {"passed": False, "grim_mod": grim_id, "tested_mod_sha256": tested_hash}
    server: subprocess.Popen | None = None
    try:
        shutil.copyfile(SOURCE_MOD, MAIN_MOD)
        with log_path.open("w", encoding="utf-8") as output:
            server = subprocess.Popen(
                [str(JAVA), "-Xms256m", "-Xmx2G", "-XX:ActiveProcessorCount=2",
                 "-Dgv2.nexusWork=" + str(WORK), "-Dfabric.addMods=" + str(server_probe),
                 "-Dfabric.debug.disableModIds=" + ",".join(disabled), "-jar", "fabric-server-launch.jar",
                 "--world", WORLD_NAME, "--port", str(port), "nogui"],
                cwd=SERVER_ROOT, stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT,
                creationflags=0x4000)
            for _ in range(300):
                if server.poll() is not None:
                    raise RuntimeError("Grim regression server exited during startup")
                current_log = log_path.read_text(encoding="utf-8", errors="replace")
                if "Done (" in current_log:
                    break
                time.sleep(1)
            else:
                raise TimeoutError("Grim regression server did not finish startup")

        first_client = subprocess.run([sys.executable, str(client_launcher)], cwd=WORK, timeout=420)
        if first_client.returncode != 0:
            raise RuntimeError("first private client session failed")
        if not (WORK / "client-session-1.json").exists():
            raise RuntimeError("first client did not finish the reconfiguration session")
        second_client = subprocess.run([sys.executable, str(client_launcher)], cwd=WORK, timeout=420)
        if second_client.returncode != 0:
            raise RuntimeError("reconnected private client session failed")

        for _ in range(60):
            if (WORK / "server-result.json").exists():
                break
            time.sleep(.25)
        if not (WORK / "server-result.json").exists():
            raise TimeoutError("server did not publish its final conservation report")
        server_result = json.loads((WORK / "server-result.json").read_text(encoding="utf-8"))
        client_result = json.loads((WORK / "client-result.json").read_text(encoding="utf-8"))
        session_result = json.loads((WORK / "client-session-1.json").read_text(encoding="utf-8"))
        log_text = log_path.read_text(encoding="utf-8", errors="replace")
        grim_loaded = f"- {grim_id} " in log_text.lower()
        grim_errors = [line for line in log_text.splitlines()
                       if "Grim-Async" in line and "Failed to encode ItemStack" in line]
        result.update({"server": server_result, "client": client_result,
                       "reconfiguration_client": session_result, "grim_itemstack_errors": len(grim_errors),
                       "grim_loaded": grim_loaded,
                       "passed": bool(grim_loaded and server_result.get("passed") and client_result.get("passed")
                                      and session_result.get("passed") and not grim_errors)})
        if not result["passed"]:
            result["error_lines"] = grim_errors[:20]
            raise AssertionError(json.dumps(result, ensure_ascii=False))
    except Exception as failure:
        result["error"] = str(failure)
        raise
    finally:
        if server is not None and server.poll() is None:
            server.communicate(b"stop\n", timeout=180)
        if server is not None and server.poll() is not None:
            MAIN_MOD.write_bytes(old_mod)
            log_text = log_path.read_text(encoding="utf-8", errors="replace") if log_path.exists() else ""
            result["world_and_ledger_saved"] = server.returncode == 0 and "Successfully drained database queue" in log_text
            result["passed"] = bool(result.get("passed") and result["world_and_ledger_saved"])
        REPORT.write_text(json.dumps(result, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        if WORLD.exists():
            remove_owned_world()
        OWNER.unlink(missing_ok=True)
    if not result.get("passed"):
        raise AssertionError(json.dumps(result, ensure_ascii=False))
    print(json.dumps(result, ensure_ascii=False), flush=True)


if __name__ == "__main__":
    main()
