"""Run the bounded real-client moving Nether-roof packet and safety capture."""

from pathlib import Path
import hashlib
import json
import shutil
import socket
import subprocess
import sys
import time
import zipfile

ROOT = Path(__file__).resolve().parents[1]
W = ROOT / ".tools/ronin-check"
S = ROOT / ".tools/scanner-beam-check/server"
T = ROOT / ".tools/scope-render-client"
J = ROOT / ".tools/jdk-25.0.5+8/bin"
WORK = W / "roof-wave-visual"
PORT = 25577
MAIN = S / "mods/govnoshevanie2-0.1.0.jar"
REPORT = ROOT / "validation/nether-roof-wave-client.json"

helper = {"__file__": str(W / "run_scanner_map_render.py")}
prefix = (W / "run_scanner_map_render.py").read_text(encoding="utf-8").split("server_classpath =", 1)[0]
exec(prefix, helper)
compile_probe = helper["compile_probe"]
server_classpath = (ROOT / "build/libs/govnoshevanie2-0.1.0.jar").as_posix() + ";" + \
    (ROOT / ".tools/scanner-beam-check/factory-render-server.args").read_text(
        encoding="utf-8").splitlines()[3].strip('"')
fixture = compile_probe("nether_roof_wave_visual_fixture",
    [ROOT / "scripts/java/NetherRoofWaveVisualFixture.java"], server_classpath,
    "dev.govnoshevanie2.NetherRoofWaveVisualFixture", "server")
client_classpath = (T / "classpath.txt").read_text(encoding="utf-8").strip()
client_classpath += ";" + ";".join(path.as_posix() for path in (W / "scanner-map-client-api").glob("*.jar"))
client_probe = compile_probe("nether_roof_wave_visual_client",
    [ROOT / "scripts/java/NetherRoofWaveVisualClientProbe.java"], client_classpath,
    "NetherRoofWaveVisualClientProbe", "client")

launch = (T / "launch.py").read_text(encoding="utf-8")
launch = launch.replace("127.0.0.1:25565", f"127.0.0.1:{PORT}")
launch = launch.replace("'-Xmx2G'", "'-Xmx1200M'")
launch = launch.replace("mods = []", "mods = [" + repr(str(client_probe)) + "]", 1)
launch = launch.replace("'-XX:ActiveProcessorCount=2',",
    "'-XX:ActiveProcessorCount=2', " + repr("-Dgv2.roofWaveWork=" + str(WORK)) + ",", 1)
launch = launch.replace("args = [", "import sys\nsys.path.insert(0,str(project/'scripts'))\n"
    "from client_process import run_client\nargs = [", 1)
launch = launch.replace("'client-console.log'", "'nether-roof-wave-client.log'")
launch = launch.replace("subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)",
    "run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT, timeout=220)")
launch_path = W / "launch_nether_roof_wave_visual.py"
launch_path.write_text(launch, encoding="utf-8")

WORK.mkdir(parents=True, exist_ok=True)
for name in ("phase.json", "command.txt", "result.json", "server-result.json", "before-top.txt", "before-player-y.txt"):
    (WORK / name).unlink(missing_ok=True)
screens = T.parent / "ronin-check/game/screenshots"
for name in ("nether-roof-wave-before.png", "nether-roof-wave-after.png"):
    (screens / name).unlink(missing_ok=True)
with socket.socket() as check:
    if check.connect_ex(("127.0.0.1", PORT)) == 0:
        raise RuntimeError(f"port {PORT} is busy")

original_mod = MAIN.read_bytes()
server_log = WORK / "server.log"
started = time.time()
disabled = ["easyauth", "lss", "skinrestorer"]
for path in (S / "mods").glob("*.jar"):
    try:
        with zipfile.ZipFile(path) as archive:
            mod_id = json.loads(archive.read("fabric.mod.json"))["id"]
        if "fixture" in mod_id or "probe" in mod_id:
            disabled.append(mod_id)
    except (KeyError, OSError, zipfile.BadZipFile, json.JSONDecodeError):
        pass

server = None
try:
    shutil.copyfile(ROOT / "build/libs/govnoshevanie2-0.1.0.jar", MAIN)
    with server_log.open("w", encoding="utf-8") as output:
        server = subprocess.Popen([
            str(J / "java.exe"), "-Xms256m", "-Xmx2G", "-XX:ActiveProcessorCount=2",
            "-Dgv2.roofWaveWork=" + str(WORK), "-Dfabric.addMods=" + str(fixture),
            "-Dfabric.debug.disableModIds=" + ",".join(disabled),
            "-jar", "fabric-server-launch.jar", "nogui"],
            cwd=S, stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT,
            creationflags=0x00004000)
        for _ in range(120):
            if server.poll() is not None:
                raise RuntimeError("isolated roof wave server exited; inspect server log")
            if "Done (" in server_log.read_text(encoding="utf-8", errors="replace"):
                break
            time.sleep(1)
        else:
            raise TimeoutError("roof wave server startup timed out")
    subprocess.run([sys.executable, str(launch_path), "--vanilla-renderer"],
                   cwd=W, timeout=260, check=True)
    for _ in range(1200):
        if (WORK / "server-result.json").exists():
            break
        if server.poll() is not None:
            raise RuntimeError("roof wave server exited before fixture cleanup")
        time.sleep(0.1)
    else:
        raise TimeoutError("roof wave fixture did not finish cleanup")
    server.communicate(b"stop\n", timeout=100)
    log = server_log.read_text(encoding="utf-8", errors="replace")
    if server.returncode != 0 or "Successfully drained database queue" not in log:
        raise RuntimeError("server did not stop cleanly and drain the Ledger queue")
    client = json.loads((WORK / "result.json").read_text(encoding="utf-8"))
    server_result = json.loads((WORK / "server-result.json").read_text(encoding="utf-8"))
    if not client.get("passed") or not server_result.get("passed"):
        raise AssertionError({"client": client, "server": server_result})
    images = {}
    for key, name in (("before", "nether-roof-wave-before.png"), ("after", "nether-roof-wave-after.png")):
        image = screens / name
        if not image.exists() or image.stat().st_mtime < started:
            raise RuntimeError(f"missing current framebuffer capture: {image}")
        target = ROOT / "validation" / name
        shutil.copyfile(image, target)
        images[key] = target.name
    REPORT.parent.mkdir(parents=True, exist_ok=True)
    report = {"passed": True, "tested_mod_sha256": hashlib.sha256(
        (ROOT / "build/libs/govnoshevanie2-0.1.0.jar").read_bytes()).hexdigest(),
        "client_renderer": "vanilla", "world_and_ledger_saved": True,
        "server_fixture": server_result, "vanilla_client": client, "framebuffer_screenshots": images}
    REPORT.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"passed": True, "server": server_result, "client": client,
                      "world_and_ledger_saved": True, "screenshots": images}))
    for name in ("phase.json", "command.txt", "result.json", "server-result.json", "before-top.txt",
                 "before-player-y.txt", "server.log"):
        (WORK / name).unlink(missing_ok=True)
    launch_path.unlink(missing_ok=True)
    (W / "nether-roof-wave-client.log").unlink(missing_ok=True)
    for name in ("nether-roof-wave-before.png", "nether-roof-wave-after.png"):
        (screens / name).unlink(missing_ok=True)
    for name in ("nether_roof_wave_visual_fixture", "nether_roof_wave_visual_client"):
        shutil.rmtree(W / (name + "-classes"), ignore_errors=True)
        (W / (name + ".args")).unlink(missing_ok=True)
        (W / (name + ".jar")).unlink(missing_ok=True)
finally:
    if server is not None and server.poll() is None:
        try:
            server.communicate(b"stop\n", timeout=100)
        except subprocess.TimeoutExpired:
            server.kill(); server.wait(timeout=10)
    MAIN.write_bytes(original_mod)
