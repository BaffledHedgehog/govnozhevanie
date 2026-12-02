"""Run the bounded real-client native spear movement / Grim correction probe."""

from pathlib import Path
import json
import shutil
import socket
import subprocess
import sys
import time
import zipfile

ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / ".tools/ronin-check/grim-movement"
SERVER_DIR = ROOT / ".tools/scanner-beam-check/server"
CLIENT_BASE = ROOT / ".tools/scope-render-client"
JDK = ROOT / ".tools/jdk-25.0.5+8/bin"
PORT = 25577
MOD_ID = "gv2_grim_movement_probe"


def run(args, **kwargs):
    subprocess.run(args, cwd=ROOT, check=True, **kwargs)


def compile_sources(name, sources, classpath, classes):
    classes.mkdir(parents=True, exist_ok=True)
    args = WORK / (name + ".args")
    quoted = ["\"" + source.as_posix() + "\"" for source in sources]
    args.write_text("-encoding\nUTF-8\n-cp\n\"" + classpath.replace("\\", "/")
                    + "\"\n-d\n\"" + classes.as_posix() + "\"\n"
                    + "\n".join(quoted) + "\n", encoding="utf-8")
    run([str(JDK / "javac.exe"), "-J-Xmx256m", "@" + str(args)])


WORK.mkdir(parents=True, exist_ok=True)
classes = WORK / "classes"
classes.mkdir(parents=True, exist_ok=True)
server_args = (ROOT / ".tools/scanner-beam-check/factory-render-server.args").read_text(
    encoding="utf-8").splitlines()
server_cp = server_args[3].strip('"')
compile_sources("grim-movement-server", [ROOT / "scripts/java/GrimMovementFixture.java"],
                (ROOT / "build/classes/java/main").as_posix() + ";" + server_cp, classes)

api_dir = WORK / "client-api"
api_dir.mkdir(exist_ok=True)
run([sys.executable, str(CLIENT_BASE / "launch.py"), "--prepare"])
fabric_api = next(Path("C:/Users/yarik_temp/AppData/Roaming/FreesmLauncher/instances/26.3/minecraft/mods")
                  .glob("fabric-api-*.jar"))
with zipfile.ZipFile(fabric_api) as bundle:
    for entry in bundle.namelist():
        if entry.startswith(("META-INF/jars/fabric-api-base-", "META-INF/jars/fabric-lifecycle-events-v1-")) and entry.endswith(".jar"):
            (api_dir / Path(entry).name).write_bytes(bundle.read(entry))
client_cp = (CLIENT_BASE / "classpath.txt").read_text(encoding="utf-8").strip()
client_cp += ";" + ";".join(path.as_posix() for path in api_dir.glob("*.jar"))
compile_sources("grim-movement-client", [ROOT / "scripts/java/GrimMovementClientProbe.java",
                ROOT / "scripts/java/grimmovementprobe/mixin/GrimMovementClientMixin.java",
                ROOT / "scripts/java/grimmovementprobe/mixin/GrimMovementAttackInvoker.java"],
                client_cp, classes)

probe_jar = WORK / (MOD_ID + ".jar")
with zipfile.ZipFile(probe_jar, "w", zipfile.ZIP_DEFLATED) as archive:
    metadata = json.loads((ROOT / "scripts/java/grim-movement-test.mod.json").read_text(encoding="utf-8"))
    archive.writestr("fabric.mod.json", json.dumps(metadata))
    archive.write(ROOT / "scripts/java/grim-movement-client.mixins.json", "grim-movement-client.mixins.json")
    for path in classes.rglob("*.class"):
        archive.write(path, path.relative_to(classes).as_posix())

# Use the existing vanilla client launcher configuration but its own game directory and port.
launcher = (CLIENT_BASE / "launch.py").read_text(encoding="utf-8")
launcher = launcher.replace("project = Path(__file__).resolve().parents[2]",
                            "project = Path(r'" + str(ROOT) + "')")
launcher = launcher.replace("127.0.0.1:25565", f"127.0.0.1:{PORT}")
launcher = launcher.replace("GV2RenderTest", "GV2GrimMove")
launcher = launcher.replace("'-Xmx2G'", "'-Xmx1200M'")
launcher = launcher.replace("args = [", "mods.append(str(work/'" + MOD_ID + ".jar'))\nargs = [", 1)
launcher = launcher.replace("'-XX:ActiveProcessorCount=2',", "'-XX:ActiveProcessorCount=2', '-Dgv2.grimMoveWork='+str(work),", 1)
launcher = launcher.replace("args = [", "import sys\nsys.path.insert(0,str(project/'scripts'))\nfrom client_process import run_client\nargs = [", 1)
launcher = launcher.replace("subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)",
                            "run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT,timeout=180)")
client_launcher = WORK / "launch_grim_movement.py"
client_launcher.write_text(launcher, encoding="utf-8")

for name in ("server-ready.json", "fixture-ready.json", "client-start.json", "client-result.json",
             "server-result.json", "client-failed"):
    (WORK / name).unlink(missing_ok=True)
with socket.socket() as sock:
    if sock.connect_ex(("127.0.0.1", PORT)) == 0:
        raise RuntimeError(f"probe port {PORT} is already in use")

main_mod = SERVER_DIR / "mods/govnoshevanie2-0.1.0.jar"
backup = main_mod.read_bytes()
disabled = []
for mod in (SERVER_DIR / "mods").glob("*.jar"):
    try:
        with zipfile.ZipFile(mod) as archive:
            metadata = json.loads(archive.read("fabric.mod.json"))
        if "probe" in metadata.get("id", "") or "fixture" in metadata.get("id", ""):
            disabled.append(metadata["id"])
    except (KeyError, zipfile.BadZipFile):
        continue
server = None
log = None
try:
    shutil.copyfile(ROOT / "build/libs/govnoshevanie2-0.1.0.jar", main_mod)
    log = (WORK / "server.log").open("w", encoding="utf-8")
    server = subprocess.Popen([str(JDK / "java.exe"), "-Xms256m", "-Xmx2G", "-XX:ActiveProcessorCount=2",
        "-Dgv2.grimMoveWork=" + str(WORK), "-Dfabric.addMods=" + str(probe_jar),
        "-Dfabric.debug.disableModIds=" + ",".join(disabled), "-jar", "fabric-server-launch.jar", "nogui"],
        cwd=SERVER_DIR, stdin=subprocess.PIPE, stdout=log, stderr=subprocess.STDOUT, creationflags=0x00004000)
    for _ in range(120):
        if server.poll() is not None:
            raise RuntimeError("probe server exited during startup; see server.log")
        if "Done (" in (WORK / "server.log").read_text(encoding="utf-8", errors="replace"):
            break
        time.sleep(1)
    else:
        raise RuntimeError("probe server startup timed out")
    subprocess.run([sys.executable, str(client_launcher)], cwd=WORK, timeout=220, check=True)
    for _ in range(30):
        if (WORK / "server-result.json").exists():
            break
        time.sleep(1)
    client_report = json.loads((WORK / "client-result.json").read_text(encoding="utf-8"))
    server_report = json.loads((WORK / "server-result.json").read_text(encoding="utf-8"))
    print(json.dumps({"client": client_report, "server": server_report}, indent=2))
    if client_report.get("status") != "PASS" or server_report.get("status") != "PASS":
        raise AssertionError("native spear movement / Grim correction probe failed")
finally:
    if server is not None and server.poll() is None:
        server.communicate(b"stop\n", timeout=100)
    if log is not None:
        log.close()
    main_mod.write_bytes(backup)
