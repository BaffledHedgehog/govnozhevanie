"""Run bounded isolated vanilla-client checks for phantom mining and sky rendering."""

from pathlib import Path
import hashlib
import json
import shutil
import socket
import subprocess
import sys
import time
import zipfile
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
W = ROOT / ".tools/ronin-check"
S = ROOT / ".tools/scanner-beam-check/server"
T = ROOT / ".tools/scope-render-client"
J = ROOT / ".tools/jdk-25.0.5+8/bin"
WORK = W / "phantom-sky-visual"
PORT = 25577
MAIN = S / "mods/govnoshevanie2-0.1.0.jar"
SODIUM = "--sodium" in sys.argv
REPORT = ROOT / ("validation/phantom-sky-client-sodium.json" if SODIUM else "validation/phantom-sky-client.json")
FIXTURE_ID = "phantom_sky_visual_fixture"
CLIENT_ID = "phantom_sky_visual_client"

helper = {"__file__": str(W / "run_scanner_map_render.py")}
prefix = (W / "run_scanner_map_render.py").read_text(encoding="utf-8").split("server_classpath =", 1)[0]
exec(prefix, helper)
compile_probe = helper["compile_probe"]

server_classpath = (ROOT / "build/libs/govnoshevanie2-0.1.0.jar").as_posix() + ";" + \
    (ROOT / ".tools/scanner-beam-check/factory-render-server.args").read_text(
        encoding="utf-8").splitlines()[3].strip('"')
fixture = compile_probe(FIXTURE_ID,
    [ROOT / "scripts/java/PhantomSkyVisualFixture.java"], server_classpath,
    "dev.govnoshevanie2.PhantomSkyVisualFixture", "server")
if "--diagnostic" in sys.argv or "--development" in sys.argv:
    with zipfile.ZipFile(fixture, "a") as diagnostic:
        vertex = (ROOT / "src/main/resources/assets/minecraft/shaders/core/text.vsh").read_text()
        if "--diagnostic" in sys.argv:
            vertex = vertex.replace("phantomGlyphToken = phantomGlyph(quadUv) ? 1 : 0;",
                                    "{int q=gl_VertexIndex%4;quadUv=vec2(q>=2?1:0,(q==1||q==2)?1:0);phantomGlyphToken=1;}")
        if "--screen-body" in sys.argv:
            vertex = vertex.replace("gl_Position = vec4(bodyClip.xy, bodyClip.w * 1.0e-7, bodyClip.w);",
                                    "gl_Position=vec4((quadUv*2.0-1.0)*vec2(0.4,-0.4),0.5,1.0);")
        elif "--near-body" in sys.argv:
            vertex = vertex.replace("bodyClip.w * 1.0e-7", "bodyClip.w * 0.5")
        diagnostic.writestr("assets/minecraft/shaders/core/text.vsh", vertex)
        diagnostic.writestr("assets/minecraft/shaders/core/text.fsh",
                            (ROOT / "src/main/resources/assets/minecraft/shaders/core/text.fsh").read_bytes())
        fragment = (ROOT / "src/main/resources/assets/govnoshevanie2/shaders/post/phantom_sky.fsh").read_text()
        if "--diagnostic" in sys.argv:
            fragment = fragment.replace("int sunHidden = controlValue", "if(pixel.x<16 && pixel.y<16){fragColor=vec4(validRow?vec3(0,1,0):vec3(1,0,0),1);return;}\n    int sunHidden = controlValue", 1)
        diagnostic.writestr("assets/govnoshevanie2/shaders/post/phantom_sky.fsh", fragment)

client_classpath = (T / "classpath.txt").read_text(encoding="utf-8").strip() + ";" + ";".join(
    path.as_posix() for path in (W / "scanner-map-client-api").glob("*.jar"))
client_probe = compile_probe(CLIENT_ID,
    [ROOT / "scripts/java/PhantomSkyClientProbe.java"], client_classpath,
    "PhantomSkyClientProbe", "client")

launch = (T / "launch.py").read_text(encoding="utf-8")
launch = launch.replace("GV2RenderTest", "GV2PhantomSky")
launch = launch.replace("127.0.0.1:25565", f"127.0.0.1:{PORT}")
launch = launch.replace("'-Xmx2G'", "'-Xmx1200M'")
launch = launch.replace("mods = []", "mods = [" + repr(str(client_probe)) + "]", 1)
launch = launch.replace("'-XX:ActiveProcessorCount=2',",
    "'-XX:ActiveProcessorCount=2', " + repr("-Dgv2.phantomSkyWork=" + str(WORK)) + ",", 1)
launch = launch.replace("args = [", "import sys\nsys.path.insert(0,str(project/'scripts'))\n"
    "from client_process import run_client\nargs = [", 1)
launch = launch.replace("'client-console.log'", "'phantom-sky-visual-client.log'")
launch = launch.replace("subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)",
    "run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT, timeout=250)")
launch_path = W / "launch_phantom_sky_visual.py"
launch_path.write_text(launch, encoding="utf-8")

WORK.mkdir(parents=True, exist_ok=True)
for name in ("phase.json", "phase.json.tmp", "command.txt", "command.txt.tmp", "result.json",
             "result.json.tmp", "server-result.json", "server-result.json.tmp"):
    (WORK / name).unlink(missing_ok=True)
client_game = W / "game"
capture_names = (
    "phantom-sky-marker-safety.png", "phantom-sun-before.png", "phantom-sun-during.png",
    "phantom-sun-after.png", "phantom-sun-return-night.png", "phantom-moon-before.png",
    "phantom-moon-during.png", "phantom-moon-after.png", "phantom-moon-return-day.png",
)
for name in capture_names:
    (client_game / "screenshots" / name).unlink(missing_ok=True)

with socket.socket() as check:
    if check.connect_ex(("127.0.0.1", PORT)) == 0:
        raise RuntimeError(f"port {PORT} is busy")

original_mod = MAIN.read_bytes()
server_log = W / "phantom-sky-visual-server.log"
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
            "-Dgv2.phantomSkyWork=" + str(WORK), "-Dfabric.addMods=" + str(fixture),
            "-Dfabric.debug.disableModIds=" + ",".join(disabled),
            "-jar", "fabric-server-launch.jar", "nogui"],
            cwd=S, stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT,
            creationflags=0x00004000)
        for _ in range(100):
            if server.poll() is not None:
                raise RuntimeError("isolated phantom sky fixture server exited; inspect server log")
            if "Done (" in server_log.read_text(encoding="utf-8", errors="replace"):
                break
            time.sleep(1)
        else:
            raise TimeoutError("phantom sky fixture server startup timed out")

    subprocess.run([sys.executable, str(launch_path), "--no-nvidium" if SODIUM else "--vanilla-renderer"],
                   cwd=W, timeout=260, check=True)
    for _ in range(300):
        if (WORK / "server-result.json").exists():
            break
        if server.poll() is not None:
            raise RuntimeError("visual server exited before fixture cleanup")
        time.sleep(0.1)
    else:
        raise TimeoutError("phantom sky fixture cleanup timed out")
    server.communicate(b"stop\n", timeout=100)
    server_log_text = server_log.read_text(encoding="utf-8", errors="replace")
    if server.returncode != 0 or "Successfully drained database queue" not in server_log_text:
        raise RuntimeError("fixture server did not stop cleanly and drain the Ledger queue")

    client_result_path = WORK / "result.json"
    server_result_path = WORK / "server-result.json"
    if not client_result_path.exists() or not server_result_path.exists():
        raise RuntimeError("missing phantom sky client or server result")
    client_result = json.loads(client_result_path.read_text(encoding="utf-8"))
    server_result = json.loads(server_result_path.read_text(encoding="utf-8"))
    if not client_result.get("passed") or not server_result.get("passed"):
        raise AssertionError({"client": client_result, "server": server_result})

    images = {}
    for name in capture_names:
        image = client_game / "screenshots" / name
        if not image.exists() or image.stat().st_mtime < started:
            raise RuntimeError(f"missing current framebuffer capture: {image}")
        destination = ROOT / "validation" / (("sodium-" if SODIUM else "") + name)
        shutil.copyfile(image, destination)
        images[name] = destination.name

    visibility = {}
    for body, threshold in (("sun", 225), ("moon", 20)):
        counts = []
        for moment in ("before", "after"):
            frame = Image.open(client_game / "screenshots" / f"phantom-{body}-{moment}.png").convert("RGB")
            cx, cy = frame.width // 2, frame.height // 2
            counts.append(sum(min(frame.getpixel((x, y))) > threshold
                              for y in range(cy - 30, cy + 30) for x in range(cx - 30, cx + 30)
                              if (abs(x - cx) > 5 or abs(y - cy) > 5)
                              and not (cy + 6 <= y <= cy + 18)))
        visibility[body] = {"before": counts[0], "after": counts[1]}
        if counts[0] < 30 or counts[1] > max(20, counts[0] // 4):
            raise AssertionError(f"{body} remains visible in framebuffer after mining: {counts}")

    crack_white = []
    for moment in ("before", "during"):
        frame = Image.open(client_game / "screenshots" / f"phantom-sun-{moment}.png").convert("RGB")
        cx, cy = frame.width // 2, frame.height // 2
        crack_white.append(sum(min(frame.getpixel((x, y))) > 225
                               for y in range(cy - 12, cy + 12) for x in range(cx - 12, cx + 12)
                               if abs(x - cx) > 5 or abs(y - cy) > 5))
    if crack_white[0] < 100 or crack_white[1] >= crack_white[0] * 0.9:
        raise AssertionError(f"mining cracks do not visibly darken the sun: {crack_white}")

    REPORT.parent.mkdir(parents=True, exist_ok=True)
    report = {
        "passed": True,
        "renderer": "Sodium" if SODIUM else "vanilla",
        "tested_mod_sha256": hashlib.sha256((ROOT / "build/libs/govnoshevanie2-0.1.0.jar").read_bytes()).hexdigest(),
        "tested_pack_sha256": hashlib.sha256((S / "polymer/resource_pack.zip").read_bytes()).hexdigest(),
        "world_and_player_restored": server_result.get("world_and_player_restored"),
        "server_fixture": server_result,
        "vanilla_client": client_result,
        "framebuffer_screenshots": images,
        "celestial_framebuffer_visibility": visibility,
        "sun_crack_white_pixels_before_during": crack_white,
    }
    REPORT.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"passed": True, "server_fixture": server_result,
                      "vanilla_client": client_result, "screenshots": images}))
except Exception as failure:
    REPORT.parent.mkdir(parents=True, exist_ok=True)
    report = {"passed": False, "error": repr(failure), "server_log": str(server_log),
              "client_result": str(WORK / "result.json"), "server_result": str(WORK / "server-result.json")}
    REPORT.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    raise
finally:
    if server is not None and server.poll() is None:
        try:
            server.communicate(b"stop\n", timeout=100)
        except subprocess.TimeoutExpired:
            server.kill()
            server.wait(timeout=10)
    MAIN.write_bytes(original_mod)
