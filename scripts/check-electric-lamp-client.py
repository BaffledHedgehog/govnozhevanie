"""Run the bounded real-client electric-lamp light-packet capture."""

from pathlib import Path
import json
import hashlib
import argparse
import shutil
import socket
import subprocess
import sys
import time
import zipfile

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--sun", action="store_true", help="capture the SUN_BLOCK night/day sky-light fixture")
parser.add_argument("--sodium", action="store_true", help="run the visual client with Sodium enabled")
OPTIONS = parser.parse_args()
W = ROOT / ".tools/ronin-check"
S = ROOT / ".tools/scanner-beam-check/server"
T = ROOT / ".tools/scope-render-client"
J = ROOT / ".tools/jdk-25.0.5+8/bin"
WORK = W / "lamp-visual"
PORT = 25577
MAIN = S / "mods/govnoshevanie2-0.1.0.jar"
SUN_MODE = OPTIONS.sun
REPORT = ROOT / ("validation/sun-light-client.json" if SUN_MODE else "validation/electric-lamp-client.json")
if OPTIONS.sodium:
    REPORT = REPORT.with_name(REPORT.stem + "-sodium.json")

helper = {"__file__": str(W / "run_scanner_map_render.py")}
prefix = (W / "run_scanner_map_render.py").read_text(encoding="utf-8").split("server_classpath =", 1)[0]
exec(prefix, helper)
compile_probe = helper["compile_probe"]

server_classpath = (ROOT / "build/libs/govnoshevanie2-0.1.0.jar").as_posix() + ";" + \
    (ROOT / ".tools/scanner-beam-check/factory-render-server.args").read_text(
        encoding="utf-8").splitlines()[3].strip('"')
fixture = compile_probe("electric_lamp_visual_fixture",
    [ROOT / "scripts/java/ElectricLampVisualFixture.java"], server_classpath,
    "dev.govnoshevanie2.ElectricLampVisualFixture", "server")

client_classpath = (T / "classpath.txt").read_text(encoding="utf-8").strip() + ";" + ";".join(
    path.as_posix() for path in (W / "scanner-map-client-api").glob("*.jar"))
client_probe = compile_probe("electric_lamp_visual_client",
    [ROOT / "scripts/java/ElectricLampClientProbe.java"], client_classpath,
    "ElectricLampClientProbe", "client")

launch = (T / "launch.py").read_text(encoding="utf-8")
launch = launch.replace("127.0.0.1:25565", f"127.0.0.1:{PORT}")
launch = launch.replace("'-Xmx2G'", "'-Xmx1200M'")
launch = launch.replace("mods = []", "mods = [" + repr(str(client_probe)) + "]", 1)
launch = launch.replace("'-XX:ActiveProcessorCount=2',",
    "'-XX:ActiveProcessorCount=2', " + repr("-Dgv2.lampVisualWork=" + str(WORK)) + ","
    + ((" " + repr("-Dgv2.sunVisual=true") + ",") if SUN_MODE else ""), 1)
launch = launch.replace("args = [", "import sys\nsys.path.insert(0,str(project/'scripts'))\n"
    "from client_process import run_client\nargs = [", 1)
launch = launch.replace("'client-console.log'", "'electric-lamp-visual-client.log'")
launch = launch.replace("subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)",
    "run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT, timeout=220)")
launch_path = W / "launch_electric_lamp_visual.py"
launch_path.write_text(launch, encoding="utf-8")

WORK.mkdir(parents=True, exist_ok=True)
for name in ("phase.json", "command.txt", "result.json", "result.json.tmp",
             "server-result.json", "server-result.json.tmp"):
    (WORK / name).unlink(missing_ok=True)
client_game = W / "game"
screenshots = (["sun-asset.png", "sun-broken.png", "moon-broken.png"]
               + [f"sun-{phase}.png" for phase in ("night-off", "night-on", "day-off", "day-on")]
               if SUN_MODE else ["electric-lamp-on.png", "electric-lamp-off.png"])
for name in screenshots:
    (client_game / "screenshots" / name).unlink(missing_ok=True)

with socket.socket() as check:
    if check.connect_ex(("127.0.0.1", PORT)) == 0:
        raise RuntimeError(f"port {PORT} is busy")

original_mod = MAIN.read_bytes()
server_log = W / "electric-lamp-visual-server.log"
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
            "-Dgv2.lampVisualWork=" + str(WORK),
            *( ["-Dgv2.sunVisual=true"] if SUN_MODE else [] ), "-Dfabric.addMods=" + str(fixture),
            "-Dfabric.debug.disableModIds=" + ",".join(disabled),
            "-jar", "fabric-server-launch.jar", "nogui"],
            cwd=S, stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT,
            creationflags=0x00004000)
        for _ in range(120):
            if server.poll() is not None:
                raise RuntimeError("isolated lamp visual server exited; inspect server log")
            if "Done (" in server_log.read_text(encoding="utf-8", errors="replace"):
                break
            time.sleep(1)
        else:
            raise TimeoutError("lamp visual server startup timed out")

    client_renderer_args = ["--no-nvidium"] if OPTIONS.sodium else ["--vanilla-renderer"]
    subprocess.run([sys.executable, str(launch_path), *client_renderer_args],
                   cwd=W, timeout=260, check=True)
    for _ in range(100):
        if (WORK / "server-result.json").exists():
            break
        if server.poll() is not None:
            raise RuntimeError("visual server exited before fixture cleanup")
        time.sleep(0.1)
    else:
        raise TimeoutError("lamp visual fixture did not finish cleanup")
    server.communicate(b"stop\n", timeout=100)
    server_log_text = server_log.read_text(encoding="utf-8", errors="replace")
    if server.returncode != 0 or "Successfully drained database queue" not in server_log_text:
        raise RuntimeError("server did not stop cleanly and drain the Ledger queue")

    client_result_path = WORK / "result.json"
    server_result_path = WORK / "server-result.json"
    if not client_result_path.exists() or not server_result_path.exists():
        raise RuntimeError("missing client or server result")
    client_result = json.loads(client_result_path.read_text(encoding="utf-8"))
    server_result = json.loads(server_result_path.read_text(encoding="utf-8"))
    if not client_result.get("passed") or not server_result.get("passed"):
        raise AssertionError({"client": client_result, "server": server_result})

    images = {}
    capture_keys = ([ ("asset", "sun-asset.png"), ("sun_broken", "sun-broken.png"),
                      ("moon_broken", "moon-broken.png") ] + [(phase.replace("-", "_"), f"sun-{phase}.png")
                     for phase in ("night-off", "night-on", "day-off", "day-on")]
                    if SUN_MODE else [("on", "electric-lamp-on.png"), ("off", "electric-lamp-off.png")])
    for key, name in capture_keys:
        image = client_game / "screenshots" / name
        if not image.exists() or image.stat().st_mtime < started:
            raise RuntimeError(f"missing current framebuffer capture: {image}")
        prefix = "sun-light-client" if SUN_MODE else "electric-lamp-client"
        destination = ROOT / "validation" / f"{prefix}{'-sodium' if OPTIONS.sodium else ''}-{key}.png"
        shutil.copyfile(image, destination)
        images[key] = destination.name

    REPORT.parent.mkdir(parents=True, exist_ok=True)
    report = {
        "passed": True,
        "tested_mod_sha256": hashlib.sha256((ROOT / "build/libs/govnoshevanie2-0.1.0.jar").read_bytes()).hexdigest(),
        "client_renderer": "sodium" if OPTIONS.sodium else "vanilla",
        "world_and_ledger_saved": True,
        "server_fixture": server_result,
        "vanilla_client": client_result,
        "framebuffer_screenshots": images,
    }
    REPORT.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"passed": True, "client": client_result,
                      "world_and_ledger_saved": True, "screenshots": images}))
finally:
    if server is not None and server.poll() is None:
        try:
            server.communicate(b"stop\n", timeout=100)
        except subprocess.TimeoutExpired:
            server.kill()
            server.wait(timeout=10)
    MAIN.write_bytes(original_mod)
