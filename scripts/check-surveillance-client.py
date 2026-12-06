"""Check native surveillance dialogs and FPV with a private-desktop vanilla client."""

from __future__ import annotations

import importlib.util
import json
import os
from pathlib import Path
import shutil
import socket
import struct
import subprocess
import sys
import time
import uuid
import zipfile


ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / ".tools/scanner-beam-check"
SURVEILLANCE_WORK = WORK / "surveillance-client"
SERVER_DIR = WORK / "server"
CLIENT_WORK = ROOT / ".tools/scope-render-client"
CLIENT_GAME = CLIENT_WORK / "game"
LAUNCHER = Path("C:/Users/yarik_temp/AppData/Roaming/FreesmLauncher")
JAVA = ROOT / ".tools/jdk-25.0.5+8/bin/java.exe"
JAVAC = ROOT / ".tools/jdk-25.0.5+8/bin/javac.exe"
ADDRESS = ("127.0.0.1", 25577)
PLAYER = "GV2CameraTest"
SERVER_LOG = WORK / "surveillance-client-server.log"
CLIENT_LOG = CLIENT_WORK / "surveillance-client-console.log"
RESULT = CLIENT_GAME / "surveillance-client-result.json"


def java_classpath(args_file: Path) -> str:
    lines = args_file.read_text(encoding="utf-8").splitlines()
    value = lines[3].strip()
    return value[1:-1] if value.startswith('"') and value.endswith('"') else value


def compile_probe(side: str, source: Path, output: Path, cp: str, args_file: Path) -> None:
    output.mkdir(parents=True, exist_ok=True)
    cp = cp.replace("\\", "/")
    args_file.write_text(
        "-encoding\nUTF-8\n-cp\n\"" + cp + "\"\n-d\n\"" + output.as_posix()
        + "\"\n\"" + source.as_posix() + "\"\n",
        encoding="utf-8",
    )
    subprocess.run([str(JAVAC), "-J-Xmx256M", "@" + str(args_file)], check=True)


def package_probe(target: Path, classes: Path, class_name: str, side: str) -> None:
    entrypoint = "main" if side == "server" else "client"
    metadata = {
        "schemaVersion": 1,
        "id": "gv2_surveillance_" + side + "_probe",
        "version": "1.0",
        "environment": side,
        "entrypoints": {entrypoint: ["dev.govnoshevanie2." + class_name]},
    }
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as archive:
        archive.writestr("fabric.mod.json", json.dumps(metadata))
        for path in classes.rglob(class_name + "*.class"):
            archive.write(path, path.relative_to(classes).as_posix())


def write_server_list() -> None:
    def text(value: str) -> bytes:
        raw = value.encode("utf-8")
        return struct.pack(">H", len(raw)) + raw

    def string(key: str, value: str) -> bytes:
        return b"\x08" + text(key) + text(value)

    data = b"\x0a\x00\x00\x09" + text("servers") + b"\x0a" + struct.pack(">i", 1)
    data += string("name", "Local Surveillance check") + string("ip", "127.0.0.1:25577")
    data += b"\x01" + text("acceptTextures") + b"\x01\x00\x00"
    (CLIENT_GAME / "servers.dat").write_bytes(data)


def client_args(probe_jar: Path) -> list[str]:
    classpath = (CLIENT_WORK / "classpath.txt").read_text(encoding="utf-8").strip()
    fabric_api = next((LAUNCHER / "instances/26.3/minecraft/mods").glob("fabric-api-*.jar"))
    mods = str(fabric_api) + ";" + str(probe_jar)
    return [
        str(LAUNCHER / "java/java-runtime-epsilon/bin/java.exe"),
        "-Xms256M", "-Xmx1200M", "-XX:ActiveProcessorCount=2",
        "-Dgv2.surveillanceWork=" + str(SURVEILLANCE_WORK),
        "-XX:ErrorFile=" + str(CLIENT_WORK / "hs_err_pid%p.log"),
        "-Dfabric.addMods=" + mods,
        "-cp", classpath,
        "net.fabricmc.loader.impl.launch.knot.KnotClient",
        "--username", PLAYER,
        "--uuid", str(uuid.uuid3(uuid.NAMESPACE_DNS, PLAYER)),
        "--version", "26.3", "--accessToken", "0", "--userType", "legacy",
        "--lang", "en_us", "--gameDir", str(CLIENT_GAME),
        "--assetsDir", str(LAUNCHER / "assets"), "--assetIndex", "34",
        "--width", "960", "--height", "540", "--quickPlayMultiplayer", "127.0.0.1:25577",
    ]


def main() -> int:
    if os.name != "nt":
        raise RuntimeError("This fixture uses the private Windows desktop client runner")
    if not JAVA.is_file() or not JAVAC.is_file():
        raise FileNotFoundError("Expected local Java 25 tools under .tools")
    WORK.mkdir(parents=True, exist_ok=True)
    SURVEILLANCE_WORK.mkdir(parents=True, exist_ok=True)
    CLIENT_GAME.mkdir(parents=True, exist_ok=True)
    (CLIENT_GAME / "mods").mkdir(parents=True, exist_ok=True)
    (CLIENT_GAME / "screenshots").mkdir(parents=True, exist_ok=True)
    with socket.socket() as check:
        if check.connect_ex(ADDRESS) == 0:
            raise RuntimeError("Surveillance probe port 25577 is already in use")

    server_classes = WORK / "surveillance-server-classes"
    client_classes = WORK / "surveillance-client-classes"
    server_jar = WORK / "surveillance-server-probe.jar"
    client_jar = CLIENT_GAME / "mods/gv2-surveillance-client-probe.jar"
    fixture_mod = SERVER_DIR / "mods/gv2-surveillance-fixture.jar"
    main_mod = SERVER_DIR / "mods/govnoshevanie2-0.1.0.jar"
    api_dir = WORK / "surveillance-client-api"
    sources = ROOT / "scripts/java"
    server_backup: dict[Path, Path] = {}
    client_backup: Path | None = None
    server: subprocess.Popen | None = None
    client_exit: int | None = None
    began = time.time()
    installed_main = installed_fixture = installed_client = False

    try:
        if not main_mod.is_file():
            raise FileNotFoundError("Expected installed server mod jar to preserve and restore")
        # Keep the existing server/mods contents intact while disabling unrelated probes and auth.
        disabled = []
        for candidate in (SERVER_DIR / "mods").glob("*.jar"):
            if candidate == fixture_mod:
                continue
            try:
                with zipfile.ZipFile(candidate) as archive:
                    metadata = json.loads(archive.read("fabric.mod.json"))
                mod_id = metadata.get("id", "")
                if mod_id == "easyauth" or "probe" in mod_id or "fixture" in mod_id:
                    disabled.append(candidate)
            except (KeyError, zipfile.BadZipFile, json.JSONDecodeError):
                continue
        for path in [main_mod, fixture_mod, *disabled]:
            if path.exists():
                backup = WORK / "surveillance-backup" / path.name
                backup.parent.mkdir(exist_ok=True)
                if backup.exists():
                    raise RuntimeError("Stale Surveillance backup exists: " + str(backup))
                shutil.move(path, backup)
                server_backup[path] = backup
        if client_jar.exists():
            client_backup = WORK / "surveillance-backup" / client_jar.name
            if client_backup.exists():
                raise RuntimeError("Stale Surveillance client backup exists: " + str(client_backup))
            shutil.move(client_jar, client_backup)

        if not (CLIENT_WORK / "launch.py").is_file():
            raise FileNotFoundError("client launch.py missing")
        subprocess.run([sys.executable, str(CLIENT_WORK / "launch.py"), "--prepare"], cwd=ROOT, check=True)
        api_dir.mkdir(exist_ok=True)
        fabric_api = next((LAUNCHER / "instances/26.3/minecraft/mods").glob("fabric-api-*.jar"))
        with zipfile.ZipFile(fabric_api) as api:
            for name in api.namelist():
                if name.startswith(("META-INF/jars/fabric-api-base-", "META-INF/jars/fabric-lifecycle-events-v1-")) and name.endswith(".jar"):
                    (api_dir / Path(name).name).write_bytes(api.read(name))
        server_cp = (ROOT / "build/classes/java/main").as_posix() + ";" + java_classpath(WORK / "factory-render-server.args")
        compile_probe("server", sources / "SurveillanceClientFixture.java", server_classes,
                      server_cp, WORK / "surveillance-server.args")
        compile_probe("client", sources / "SurveillanceClientProbe.java", client_classes,
                      (CLIENT_WORK / "classpath.txt").read_text(encoding="utf-8").strip() + ";" +
                      ";".join(path.as_posix() for path in api_dir.glob("*.jar")), WORK / "surveillance-client.args")
        package_probe(server_jar, server_classes, "SurveillanceClientFixture", "server")
        package_probe(client_jar, client_classes, "SurveillanceClientProbe", "client")
        installed_client = True
        if not (ROOT / "build/libs/govnoshevanie2-0.1.0.jar").is_file():
            raise FileNotFoundError("Build the current mod before running the native-client fixture")
        shutil.copy2(ROOT / "build/libs/govnoshevanie2-0.1.0.jar", main_mod)
        installed_main = True
        shutil.copy2(server_jar, fixture_mod)
        installed_fixture = True
        write_server_list()
        (CLIENT_GAME / "options.txt").write_text(
            "renderDistance:4\nsimulationDistance:5\nmaxFps:30\nguiScale:1\n"
            "lang:en_us\npauseOnLostFocus:false\n",
            encoding="utf-8",
        )
        for stale in (RESULT, SURVEILLANCE_WORK / "surveillance-server-result.json",
                      SURVEILLANCE_WORK / "near-ready.json", SURVEILLANCE_WORK / "far-ready.json",
                      SURVEILLANCE_WORK / "near-returned.flag", SURVEILLANCE_WORK / "far-returned.flag",
                      SURVEILLANCE_WORK / "nether-ready.json", SURVEILLANCE_WORK / "end-ready.json",
                      SURVEILLANCE_WORK / "nether-returned.flag", SURVEILLANCE_WORK / "end-watched.flag",
                      SURVEILLANCE_WORK / "waiting-unload.flag", SURVEILLANCE_WORK / "server-done.flag",
                      SURVEILLANCE_WORK / "client-verified.flag"):
            stale.unlink(missing_ok=True)

        disabled_ids = ["skinrestorer", "lss"]
        for backup in server_backup.values():
            if backup.name in (main_mod.name, fixture_mod.name):
                continue
            if backup.suffix != ".jar":
                continue
            try:
                with zipfile.ZipFile(backup) as archive:
                    disabled_ids.append(json.loads(archive.read("fabric.mod.json")).get("id", ""))
            except (KeyError, zipfile.BadZipFile, json.JSONDecodeError):
                continue
        command = [str(JAVA), "-Xms256M", "-Xmx2G", "-XX:ActiveProcessorCount=2",
                   "-Dgv2.surveillanceWork=" + str(SURVEILLANCE_WORK),
                   "-Dfabric.debug.disableModIds=" + ",".join(filter(None, disabled_ids)),
                   "-jar", "fabric-server-launch.jar", "nogui"]
        creationflags = getattr(subprocess, "BELOW_NORMAL_PRIORITY_CLASS", 0)
        with SERVER_LOG.open("w", encoding="utf-8") as output:
            server = subprocess.Popen(command, cwd=SERVER_DIR, stdin=subprocess.PIPE,
                                      stdout=output, stderr=subprocess.STDOUT, creationflags=creationflags)
            deadline = time.monotonic() + 180
            while time.monotonic() < deadline:
                log = SERVER_LOG.read_text(encoding="utf-8", errors="replace") if SERVER_LOG.exists() else ""
                if "Done (" in log and "Resource pack created successfully" in log:
                    break
                if server.poll() is not None:
                    raise RuntimeError("Probe server exited during startup")
                time.sleep(.25)
            else:
                raise RuntimeError("Probe server startup timed out")

            client_tool_spec = importlib.util.spec_from_file_location("client_process", ROOT / "scripts/client_process.py")
            client_tool = importlib.util.module_from_spec(client_tool_spec)
            assert client_tool_spec.loader is not None
            client_tool_spec.loader.exec_module(client_tool)
            print("Surveillance fixture ready; launching isolated vanilla client", flush=True)
            with CLIENT_LOG.open("w", encoding="utf-8") as client_output:
                client_exit = client_tool.run_client(client_args(client_jar), cwd=CLIENT_GAME,
                                                     stdout=client_output, stderr=subprocess.STDOUT, timeout=300)
            if client_exit != 0:
                raise RuntimeError("Private vanilla client exited with status " + str(client_exit))

            if not RESULT.is_file() or RESULT.stat().st_mtime < began:
                raise RuntimeError("No fresh client result JSON")
            result = json.loads(RESULT.read_text(encoding="utf-8"))
            print(json.dumps({"client_exit": client_exit, **result}, ensure_ascii=False), flush=True)
            if result.get("status") != "PASS":
                raise RuntimeError("Surveillance native client assertions failed")
            for name in ("surveillance-dialog-near.png", "surveillance-dialog-unloaded.png",
                         "surveillance-own-body.png", "surveillance-unloaded-target.png",
                         "surveillance-nether.png", "surveillance-end.png"):
                screenshot = CLIENT_GAME / "screenshots" / name
                if not screenshot.is_file() or screenshot.stat().st_mtime < began:
                    raise RuntimeError("Missing fresh client screenshot: " + name)
            server_result_path = SURVEILLANCE_WORK / "surveillance-server-result.json"
            if not server_result_path.is_file():
                raise RuntimeError("No server-authoritative fixture result")
            server_result = json.loads(server_result_path.read_text(encoding="utf-8"))
            if server_result.get("status") != "PASS":
                raise RuntimeError("Server-authoritative Surveillance checks failed: " + json.dumps(server_result))
            (ROOT / "validation/surveillance-client.json").write_text(json.dumps({
                "client": result, "server": server_result
            }, indent=2) + "\n", encoding="utf-8")
    finally:
        if server is not None and server.poll() is None:
            try:
                assert server.stdin is not None
                server.stdin.write(b"stop\n")
                server.stdin.flush()
                server.wait(timeout=300)
            except Exception:
                server.terminate()
                server.wait(timeout=15)
        if installed_client and client_jar.exists():
            client_jar.unlink()
        if installed_fixture and fixture_mod.exists():
            fixture_mod.unlink()
        if installed_main and main_mod.exists():
            main_mod.unlink()
        for original, backup in server_backup.items():
            if backup.exists():
                original.parent.mkdir(parents=True, exist_ok=True)
                shutil.move(backup, original)
        if client_backup and client_backup.exists():
            shutil.move(client_backup, client_jar)
        for path in [server_jar, WORK / "surveillance-server.args", WORK / "surveillance-client.args"]:
            path.unlink(missing_ok=True)
        for temporary in (server_classes, client_classes, api_dir):
            if not temporary.resolve().is_relative_to(WORK.resolve()):
                raise RuntimeError("Refusing cleanup outside fixture workspace: " + str(temporary))
            shutil.rmtree(temporary, ignore_errors=True)
        backup_dir = WORK / "surveillance-backup"
        if backup_dir.exists() and not any(backup_dir.iterdir()):
            backup_dir.rmdir()
        if server is not None:
            log = SERVER_LOG.read_text(encoding="utf-8", errors="replace") if SERVER_LOG.exists() else ""
            drained = "Successfully drained database queue" in log
            print("Server exit", server.returncode, "Ledger drained", drained)
            if server.returncode != 0 or not drained:
                raise RuntimeError("Probe server did not stop cleanly with Ledger saved")

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
