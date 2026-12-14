"""Run bounded native and real vanilla GUI checks for expensive anvil jobs."""
from pathlib import Path
import json, os, shutil, socket, subprocess, sys, time, zipfile

ROOT = Path(__file__).resolve().parents[1]
W = ROOT / ".tools/ronin-check"
S = ROOT / ".tools/scanner-beam-check/server"
T = ROOT / ".tools/scope-render-client"
J = ROOT / ".tools/jdk-25.0.5+8/bin"
WORK = W / "anvil-real-client"
MAIN = S / "mods/govnoshevanie2-0.1.0.jar"
port_setting = os.environ.get("GV2_TEST_PORT", "auto")
if port_setting == "auto":
    with socket.socket() as reservation:
        reservation.bind(("0.0.0.0", 0))
        PORT = reservation.getsockname()[1]
else:
    PORT = int(port_setting)
REPORT = ROOT / "validation/anvil-real-client.json"
WORK.mkdir(parents=True, exist_ok=True)
WORK_GAME = WORK / "game"
for path in (WORK / "anvil-recipe.json", WORK / "crimson-native.json",
             WORK_GAME / "anvil-client.json", WORK_GAME / "anvil-paid.flag",
             WORK_GAME / "anvil-unaffordable.flag"):
    path.unlink(missing_ok=True)

helper = {"__file__": str(W / "run_scanner_map_render.py")}
prefix = (W / "run_scanner_map_render.py").read_text(encoding="utf-8").split("server_classpath =", 1)[0]
exec(prefix, helper)
compile_probe = helper["compile_probe"]
server_cp = (ROOT / "build/libs/govnoshevanie2-0.1.0.jar").as_posix() + ";" + \
    (ROOT / ".tools/scanner-beam-check/factory-render-server.args").read_text(encoding="utf-8").splitlines()[3].strip('"')
fixture = compile_probe("anvil_client_fixture",
    [ROOT / "scripts/java/AnvilRecipeProbe.java", ROOT / "scripts/java/NewContentFixture.java",
     ROOT / "scripts/java/ProbeActors.java"],
    server_cp, "dev.govnoshevanie2.AnvilRecipeProbe", "server")

def rewrite_metadata(jar_path, transform):
    replacement = jar_path.with_suffix(".rewritten.jar")
    with zipfile.ZipFile(jar_path) as source, zipfile.ZipFile(replacement, "w", zipfile.ZIP_DEFLATED) as target:
        for item in source.infolist():
            if item.filename == "fabric.mod.json":
                metadata = transform(json.loads(source.read(item)))
                target.writestr(item.filename, json.dumps(metadata))
            else:
                target.writestr(item, source.read(item))
    replacement.replace(jar_path)

rewrite_metadata(fixture, lambda metadata: {
    **metadata, "entrypoints": {**metadata["entrypoints"],
        "main": [*metadata["entrypoints"]["main"], "dev.govnoshevanie2.NewContentFixture"]}})

api_dir = W / "scanner-map-client-api"
api_dir.mkdir(parents=True, exist_ok=True)
launcher_root = Path("C:/Users/yarik_temp/AppData/Roaming/FreesmLauncher/instances/26.3/minecraft/mods")
fabric_api = next(launcher_root.glob("fabric-api-*.jar"))
with zipfile.ZipFile(fabric_api) as bundle:
    for name in bundle.namelist():
        if name.startswith(("META-INF/jars/fabric-api-base-", "META-INF/jars/fabric-lifecycle-events-v1-")) \
                and name.endswith(".jar"):
            (api_dir / Path(name).name).write_bytes(bundle.read(name))
client_cp = (T / "classpath.txt").read_text(encoding="utf-8").strip() + ";" + ";".join(
    path.as_posix() for path in api_dir.glob("*.jar"))
client_probe = compile_probe("anvil_point_client",
    [ROOT / "scripts/java/AnvilPointClientProbe.java", ROOT / "scripts/java/AnvilScreenProbeAccess.java",
     ROOT / "scripts/java/AnvilScreenNameProbeAccess.java",
     ROOT / "scripts/java/AnvilScreenLabelProbeMixin.java", ROOT / "scripts/java/probe/AnvilLabelState.java"], client_cp,
    "dev.govnoshevanie2.AnvilPointClientProbe", "client")
rewrite_metadata(client_probe, lambda metadata: {**metadata, "mixins": ["anvil-point-client.mixins.json"]})
with zipfile.ZipFile(client_probe, "a") as archive:
    archive.write(ROOT / "scripts/java/anvil-point-client.mixins.json", "anvil-point-client.mixins.json")

launch = (T / "launch.py").read_text(encoding="utf-8")
launch = launch.replace("project = Path(__file__).resolve().parents[2]", "project = Path(r'" + str(ROOT) + "')")
launch = launch.replace("127.0.0.1:25565", f"127.0.0.1:{PORT}").replace("GV2RenderTest", "GV2AnvilTest")
launch = launch.replace("'-Xmx2G'", "'-Xmx1200M'")
launch = launch.replace("mods = []", "mods = [" + repr(str(client_probe)) + "]", 1)
launch = launch.replace("args = [", "import sys\nsys.path.insert(0,str(project/'scripts'))\nfrom client_process import run_client\nargs = [", 1)
launch = launch.replace("subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)",
                        "run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT,timeout=180)")
launch = launch.replace("'client-console.log'", "'anvil-point-client.log'")
launcher = WORK / "launch_anvil_client.py"
launcher.write_text(launch, encoding="utf-8")

with socket.socket() as check:
    if check.connect_ex(("127.0.0.1", PORT)) == 0:
        raise RuntimeError(f"port {PORT} is busy")
disabled = ["easyauth", "lss", "skinrestorer"]
for path in (S / "mods").glob("*.jar"):
    try:
        with zipfile.ZipFile(path) as archive:
            mid = json.loads(archive.read("fabric.mod.json"))["id"]
        if "fixture" in mid or "probe" in mid:
            disabled.append(mid)
    except (KeyError, OSError, zipfile.BadZipFile, json.JSONDecodeError):
        pass
old_main = MAIN.read_bytes()
server = None
server_log = WORK / "server.log"
result = {"status": "FAIL"}
try:
    shutil.copyfile(ROOT / "build/libs/govnoshevanie2-0.1.0.jar", MAIN)
    started = time.time()
    with server_log.open("w", encoding="utf-8") as output:
        server = subprocess.Popen([str(J / "java.exe"), "-Xms256m", "-Xmx2G", "-XX:ActiveProcessorCount=2",
            "-Dgv2.contentWork=" + str(WORK), "-Dgv2.anvilOnly=true",
            "-Dgv2.anvilRecipeOutput=" + str(WORK / "anvil-recipe.json"),
            "-Dfabric.addMods=" + str(fixture), "-Dfabric.debug.disableModIds=" + ",".join(disabled),
            "-jar", "fabric-server-launch.jar", "--port", str(PORT), "nogui"], cwd=S, stdin=subprocess.PIPE,
            stdout=output, stderr=subprocess.STDOUT, creationflags=0x4000)
        for _ in range(300):
            if server.poll() is not None:
                raise RuntimeError("anvil fixture server exited during startup")
            if "Done (" in server_log.read_text(encoding="utf-8", errors="replace"):
                break
            time.sleep(1)
        else:
            raise TimeoutError("anvil fixture server did not start")
        subprocess.run([sys.executable, str(launcher), "--vanilla-renderer"], cwd=WORK, timeout=220, check=True)
        client_path = WORK_GAME / "anvil-client.json"
        native_path = WORK / "anvil-recipe.json"
        if not all(path.exists() for path in (client_path, native_path)):
            raise RuntimeError("missing native or real-client anvil report")
        client = json.loads(client_path.read_text(encoding="utf-8"))
        native = json.loads(native_path.read_text(encoding="utf-8"))
        result = {"status": "PASS" if client.get("status") == "PASS" and native.get("passed")
                  else "FAIL", "native_anvil": native, "real_client": client}
        server.communicate(b"stop\n", timeout=300)
        log_text = server_log.read_text(encoding="utf-8", errors="replace")
        if server.returncode != 0 or "Successfully drained database queue" not in log_text:
            raise RuntimeError("fixture server did not stop cleanly and drain the Ledger queue")
        result["world_and_ledger_saved"] = True
finally:
    if server is not None and server.poll() is None:
        try:
            server.communicate(b"stop\n", timeout=300)
        except subprocess.TimeoutExpired:
            server.kill(); server.wait(timeout=10)
    MAIN.write_bytes(old_main)
    REPORT.parent.mkdir(parents=True, exist_ok=True)
    REPORT.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    temporary = (fixture, W / "anvil_client_fixture.args", W / "anvil_client_fixture-classes",
                 W / "anvil_point_client.jar", W / "anvil_point_client.args",
                 W / "anvil_point_client-classes", launcher)
    for path in temporary:
        if not path.resolve().is_relative_to(W.resolve()):
            raise RuntimeError("probe cleanup path escaped the bounded work directory")
        if path.is_dir():
            for child in sorted(path.rglob("*"), reverse=True):
                if child.is_file():
                    child.unlink()
                elif child.is_dir():
                    child.rmdir()
            path.rmdir()
        else:
            path.unlink(missing_ok=True)
print(json.dumps({"status": result.get("status"), "report": str(REPORT)}), flush=True)
if result.get("status") != "PASS":
    raise SystemExit(2)
