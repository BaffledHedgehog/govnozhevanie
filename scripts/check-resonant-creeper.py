#!/usr/bin/env python3
"""Run the native Resonant Creeper fixture with an isolated vanilla client.

Requires the current offline build, pinned Java 25 tools, the scanner-beam test
server, and the prepared scope-render client. Uses only loopback port 25577.
"""
from __future__ import annotations

import json
import os
from pathlib import Path
import shutil
import socket
import subprocess
import sys
import time
import uuid
import zipfile

ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / ".tools/resonant-creeper-check"
SERVER_DIR = ROOT / ".tools/scanner-beam-check/server"
CLIENT_DIR = ROOT / ".tools/scope-render-client"
CLIENT_GAME = CLIENT_DIR / "game"
LAUNCHER = Path("C:/Users/yarik_temp/AppData/Roaming/FreesmLauncher")
JAVA_HOME = ROOT / ".tools/jdk-25.0.5+8/bin"
JAVA = JAVA_HOME / "java.exe"
JAVAC = JAVA_HOME / "javac.exe"
PORT = 25577
PLAYER = "GV2CreeperTest"
SERVER_ID = "gv2_resonant_creeper_fixture"
CLIENT_ID = "gv2_resonant_creeper_client_probe"
MAIN_JAR = SERVER_DIR / "mods/govnoshevanie2-0.1.0.jar"
FIXTURE_JAR = WORK / "resonant-creeper-fixture.jar"
CLIENT_JAR = CLIENT_GAME / "mods/resonant-creeper-client-probe.jar"
SERVER_REPORT = SERVER_DIR.parent / ".tools/creeper-server-result.json"
CLIENT_REPORT = CLIENT_GAME / "creeper-client-result.json"
SERVER_LOG = WORK / "server.log"
CLIENT_LOG = WORK / "client.log"
SCREENSHOTS = ["creeper-moving.png", "creeper-spheres.png", "creeper-death.png", "creeper-hurt.png"]


def java_classpath(path: Path) -> str:
    lines = path.read_text(encoding="utf-8").splitlines()
    value = lines[3].strip()
    return value[1:-1] if value.startswith('"') and value.endswith('"') else value


def compile_probe(name: str, source: Path, classes: Path, classpath: str) -> None:
    classes.mkdir(parents=True, exist_ok=True)
    args = WORK / (name + ".args")
    args.write_text(
        "-encoding\nUTF-8\n-cp\n\"" + classpath.replace("\\", "/") + "\"\n-d\n\""
        + classes.as_posix() + "\"\n\"" + source.as_posix() + "\"\n",
        encoding="utf-8",
    )
    subprocess.run([str(JAVAC), "-J-Xmx256m", "@" + str(args)], cwd=ROOT, check=True)


def package_probe(target: Path, classes: Path, mod_id: str, side: str, entrypoint: str) -> None:
    key = "main" if side == "server" else "client"
    metadata = {
        "schemaVersion": 1, "id": mod_id, "version": "1.0", "environment": side,
        "entrypoints": {key: [entrypoint]},
    }
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as archive:
        archive.writestr("fabric.mod.json", json.dumps(metadata))
        for path in classes.rglob("*.class"):
            archive.write(path, path.relative_to(classes).as_posix())


def client_args() -> list[str]:
    classpath = (CLIENT_DIR / "classpath.txt").read_text(encoding="utf-8").strip()
    mods_dir = LAUNCHER / "instances/26.3/minecraft/mods"
    mods = [next(mods_dir.glob(pattern)) for pattern in
            ("fabric-api-*.jar", "sodium-fabric-0.9.2+mc26.3.jar", "nvidium*.jar")]
    mods.append(CLIENT_JAR)
    return [
        str(LAUNCHER / "java/java-runtime-epsilon/bin/java.exe"), "-Xms256M", "-Xmx1200M",
        "-XX:ActiveProcessorCount=2", "-XX:ErrorFile=" + str(WORK / "client-hs_err_pid%p.log"),
        "-Dfabric.addMods=" + ";".join(map(str, mods)), "-cp", classpath,
        "net.fabricmc.loader.impl.launch.knot.KnotClient", "--username", PLAYER,
        "--uuid", str(uuid.uuid3(uuid.NAMESPACE_DNS, PLAYER)), "--version", "26.3",
        "--accessToken", "0", "--userType", "legacy", "--lang", "ru_ru",
        "--gameDir", str(CLIENT_GAME), "--assetsDir", str(LAUNCHER / "assets"),
        "--assetIndex", "34", "--width", "960", "--height", "540",
        "--quickPlayMultiplayer", "127.0.0.1:" + str(PORT),
    ]


def load_report(path: Path) -> dict:
    if not path.is_file():
        raise RuntimeError("Missing fixture result: " + str(path))
    return json.loads(path.read_text(encoding="utf-8"))


def main() -> int:
    if os.name != "nt":
        raise RuntimeError("The client fixture requires the private Windows desktop runner")
    if not (ROOT / "build/libs/govnoshevanie2-0.1.0.jar").is_file():
        raise FileNotFoundError("Build the current mod before running this fixture")
    if not MAIN_JAR.is_file():
        raise FileNotFoundError("Expected isolated scanner-beam test server mod jar")
    WORK.mkdir(parents=True, exist_ok=True)
    (CLIENT_GAME / "mods").mkdir(parents=True, exist_ok=True)
    (CLIENT_GAME / "screenshots").mkdir(parents=True, exist_ok=True)
    with socket.socket() as check:
        if check.connect_ex(("127.0.0.1", PORT)) == 0:
            raise RuntimeError("Loopback test port 25577 is already in use")
    for path in (FIXTURE_JAR, CLIENT_JAR):
        if path.exists():
            raise RuntimeError("Stale fixture jar exists: " + str(path))

    if not (CLIENT_DIR / "launch.py").is_file():
        raise FileNotFoundError("Prepared scope-render client launcher is missing")
    subprocess.run([sys.executable, str(CLIENT_DIR / "launch.py"), "--prepare"], cwd=ROOT, check=True)
    server_classes = WORK / "server-classes"
    client_classes = WORK / "client-classes"
    server_cp = (ROOT / "build/classes/java/main").as_posix() + ";" + java_classpath(
        ROOT / ".tools/scanner-beam-check/factory-render-server.args")
    client_cp = (CLIENT_DIR / "classpath.txt").read_text(encoding="utf-8").strip()
    api_dir = WORK / "client-api"
    api_dir.mkdir(exist_ok=True)
    fabric_api = next((LAUNCHER / "instances/26.3/minecraft/mods").glob("fabric-api-*.jar"))
    with zipfile.ZipFile(fabric_api) as api:
        for name in api.namelist():
            if name.startswith(("META-INF/jars/fabric-api-base-", "META-INF/jars/fabric-lifecycle-events-v1-")) and name.endswith(".jar"):
                (api_dir / Path(name).name).write_bytes(api.read(name))
    client_cp += ";" + ";".join(path.as_posix() for path in api_dir.glob("*.jar"))
    compile_probe("resonant-creeper-server", ROOT / "scripts/java/ResonantCreeperFixture.java", server_classes, server_cp)
    compile_probe("resonant-creeper-client", ROOT / "scripts/java/ResonantCreeperClientProbe.java", client_classes, client_cp)
    package_probe(FIXTURE_JAR, server_classes, SERVER_ID, "server", "dev.govnoshevanie2.ResonantCreeperFixture")
    package_probe(CLIENT_JAR, client_classes, CLIENT_ID, "client", "dev.govnoshevanie2.ResonantCreeperClientProbe")

    for path in (CLIENT_REPORT, SERVER_REPORT, *(CLIENT_GAME / "screenshots" / name for name in SCREENSHOTS)):
        path.unlink(missing_ok=True)
    import importlib.util
    menu_spec=importlib.util.spec_from_file_location("surveillance_menu_setup",ROOT/"scripts/check-surveillance-client.py")
    menu_setup=importlib.util.module_from_spec(menu_spec)
    menu_spec.loader.exec_module(menu_setup)
    menu_setup.write_server_list()
    (CLIENT_GAME/"options.txt").write_text("renderDistance:4\nsimulationDistance:5\nmaxFps:30\nguiScale:1\nlang:ru_ru\npauseOnLostFocus:false\n",encoding="utf-8")
    old_main = MAIN_JAR.read_bytes()
    server: subprocess.Popen | None = None
    installed_main = False
    log_stream = None
    began = time.time()
    try:
        shutil.copy2(ROOT / "build/libs/govnoshevanie2-0.1.0.jar", MAIN_JAR)
        installed_main = True
        disabled = ["easyauth", "skinrestorer", "lss"]
        for candidate in (SERVER_DIR / "mods").glob("*.jar"):
            if candidate == MAIN_JAR:
                continue
            try:
                with zipfile.ZipFile(candidate) as archive:
                    mod_id = json.loads(archive.read("fabric.mod.json")).get("id", "")
                if "probe" in mod_id or "fixture" in mod_id:
                    disabled.append(mod_id)
            except (KeyError, zipfile.BadZipFile, json.JSONDecodeError):
                continue
        command = [str(JAVA), "-Xms256M", "-Xmx2G", "-XX:ActiveProcessorCount=2",
                   "-Dfabric.addMods=" + str(FIXTURE_JAR),
                   "-Dfabric.debug.disableModIds=" + ",".join(disabled),
                   "-jar", "fabric-server-launch.jar", "nogui"]
        log_stream = SERVER_LOG.open("w", encoding="utf-8")
        server = subprocess.Popen(command, cwd=SERVER_DIR, stdin=subprocess.PIPE, stdout=log_stream,
                                  stderr=subprocess.STDOUT,
                                  creationflags=getattr(subprocess, "BELOW_NORMAL_PRIORITY_CLASS", 0))
        deadline = time.monotonic() + 180
        while time.monotonic() < deadline:
            log = SERVER_LOG.read_text(encoding="utf-8", errors="replace") if SERVER_LOG.exists() else ""
            if "Done (" in log and "Resource pack created successfully" in log:
                break
            if server.poll() is not None:
                raise RuntimeError("Fixture server exited during startup; see " + str(SERVER_LOG))
            time.sleep(.25)
        else:
            raise RuntimeError("Fixture server startup timed out")

        import importlib.util
        spec = importlib.util.spec_from_file_location("client_process", ROOT / "scripts/client_process.py")
        client_process = importlib.util.module_from_spec(spec)
        assert spec.loader is not None
        spec.loader.exec_module(client_process)
        with CLIENT_LOG.open("w", encoding="utf-8") as output:
            exit_code = client_process.run_client(client_args(), cwd=CLIENT_GAME, stdout=output,
                                                  stderr=subprocess.STDOUT, timeout=360)
        if exit_code != 0:
            raise RuntimeError("Private vanilla client exited with status " + str(exit_code))
        client_report = load_report(CLIENT_REPORT)
        server_report = load_report(SERVER_REPORT)
        if CLIENT_REPORT.stat().st_mtime < began or SERVER_REPORT.stat().st_mtime < began:
            raise RuntimeError("Fixture result is stale")
        if not client_report.get("passed") or server_report.get("status") != "PASS":
            raise AssertionError("Resonant Creeper client/server regression failed")
        for name in SCREENSHOTS:
            screenshot = CLIENT_GAME / "screenshots" / name
            if not screenshot.is_file() or screenshot.stat().st_mtime < began:
                raise RuntimeError("Missing fresh client screenshot: " + name)
        validation = ROOT / "validation/resonant-creeper.json"
        validation.write_text(json.dumps({"client": client_report, "server": server_report}, indent=2) + "\n",
                              encoding="utf-8")
        for name in SCREENSHOTS:
            shutil.copy2(CLIENT_GAME / "screenshots" / name, ROOT / "validation" / name)
        print(json.dumps({"client_passed":client_report["passed"],"server_status":server_report["status"],
                          "checks":len(server_report.get("checks",[])),"concurrent_flee_fire":server_report.get("concurrent_flee_fire"),
                          "death_sphere_survived":server_report.get("death_sphere_survived")}),flush=True)
    finally:
        stop_failure = None
        if server is not None and server.poll() is None:
            try:
                server.communicate(b"stop\n", timeout=300)
            except Exception as failure:
                stop_failure = failure
                server.terminate()
                try:
                    server.wait(timeout=15)
                except subprocess.TimeoutExpired:
                    server.kill()
                    server.wait(timeout=15)
        if log_stream is not None:
            log_stream.close()
        if installed_main:
            MAIN_JAR.write_bytes(old_main)
        if FIXTURE_JAR.exists():
            FIXTURE_JAR.unlink()
        if CLIENT_JAR.exists():
            CLIENT_JAR.unlink()
        for path in (WORK / "resonant-creeper-server.args", WORK / "resonant-creeper-client.args"):
            path.unlink(missing_ok=True)
        for path in (server_classes, client_classes, api_dir):
            if path.exists():
                if not path.resolve().is_relative_to(WORK.resolve()):
                    raise RuntimeError("Refusing cleanup outside fixture workspace: " + str(path))
                shutil.rmtree(path)
        if server is not None:
            log = SERVER_LOG.read_text(encoding="utf-8", errors="replace") if SERVER_LOG.exists() else ""
            if stop_failure is not None:
                raise RuntimeError("Fixture server required forced shutdown; world and Ledger save are unverified") from stop_failure
            if server.returncode != 0 or "Successfully drained database queue" not in log:
                raise RuntimeError("Fixture server did not stop cleanly with world and Ledger saved")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
