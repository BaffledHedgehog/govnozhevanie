"""Capture stale phantom-outline projections while a private client turns quickly."""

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
W = ROOT / ".tools/ronin-check/phantom-camera-motion"
S = ROOT / ".tools/scanner-beam-check/server"
T = ROOT / ".tools/scope-render-client"
J = ROOT / ".tools/jdk-25.0.5+8/bin"
MAIN = S / "mods/govnoshevanie2-0.1.0.jar"
PORT = 25577

args = sys.argv[1:]
expect = "ghost"
night = "--night" in args
no_proxy = "--no-proxy" in args
sodium = "--sodium" in args
zoom = "--zoom" in args
hidden = "--hidden" in args
sky_block = "--sky-block" in args
body_sun = "--body-sun" in args
body_moon = "--body-moon" in args
body_kind = 1 if body_sun else 2 if body_moon else 0
clock_flags = [flag for flag in ("--night", "--dusk", "--dawn") if flag in args]
if "--time" in args or any(value.startswith("--time") for value in args):
    clock_flags.append("--time")
if len(clock_flags) > 1:
    raise ValueError("choose only one of --night, --dusk, --dawn or --time")
if body_sun and body_moon:
    raise ValueError("choose only one of --body-sun or --body-moon")
if hidden and body_kind == 0:
    raise ValueError("--hidden requires --body-sun or --body-moon")
if sky_block and body_kind == 0:
    raise ValueError("--sky-block requires --body-sun or --body-moon")
if "--time" in args:
    test_time = int(args[args.index("--time") + 1])
elif any(value.startswith("--time=") for value in args):
    test_time = int(next(value.split("=", 1)[1] for value in args if value.startswith("--time=")))
elif any(value.startswith("--time") and value[6:].isdigit() for value in args):
    test_time = int(next(value[6:] for value in args if value.startswith("--time") and value[6:].isdigit()))
elif "--dusk" in args:
    test_time = 12_500
elif "--dawn" in args:
    test_time = 23_500
else:
    test_time = 18_000 if night else 6_000
if not 0 <= test_time < 24_000:
    raise ValueError("--time must be between 0 and 23999")
parts = []
if hidden:
    parts.append("hidden")
if body_kind:
    parts.append("sun" if body_kind == 1 else "moon")
parts.append("time" + str(test_time))
parts.extend(("sky-block" if sky_block else "no-proxy" if no_proxy else "stale-proxy", "zoom" if zoom else "fixed-fov",
              "sodium" if sodium else "vanilla"))
label = "-".join(parts)
if not (night or no_proxy or sodium or zoom or hidden or sky_block or body_kind or clock_flags):
    label = "baseline"
if "--expect" in args:
    expect = args[args.index("--expect") + 1]
if "--label" in args:
    label = args[args.index("--label") + 1]
if expect not in ("ghost", "clean", "capture", "no-black", "no-body", "body-present"):
    raise ValueError("--expect must be ghost, clean, capture, no-black, no-body or body-present")
if expect in ("no-body", "body-present") and not sky_block:
    raise ValueError("--expect no-body/body-present requires --sky-block")
if expect == "no-body" and not hidden:
    raise ValueError("--expect no-body requires --hidden")
if not label or any(character not in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_" for character in label):
    raise ValueError("--label must contain only letters, numbers, hyphens or underscores")

# Reuse the repository's bounded real-client compiler/classpath helper.
helper = {"__file__": str(ROOT / ".tools/ronin-check/run_scanner_map_render.py")}
prefix = Path(helper["__file__"]).read_text(encoding="utf-8").split("server_classpath =", 1)[0]
exec(prefix, helper)
compile_probe = helper["compile_probe"]

FIXTURE_ID = "phantom_camera_motion_fixture"
CLIENT_ID = "phantom_camera_motion_client"
fixture_classpath = (ROOT / "build/classes/java/main").as_posix() + ";" + \
    (ROOT / ".tools/scanner-beam-check/factory-render-server.args").read_text(
        encoding="utf-8").splitlines()[3].strip('"')
server_probe = compile_probe(FIXTURE_ID, [ROOT / "scripts/java/PhantomCameraMotionFixture.java"],
    fixture_classpath, "dev.govnoshevanie2.PhantomCameraMotionFixture", "server")

api_dir = W / "client-api"
api_dir.mkdir(parents=True, exist_ok=True)
fabric_api = next(Path("C:/Users/yarik_temp/AppData/Roaming/FreesmLauncher/instances/26.3/minecraft/mods")
                  .glob("fabric-api-*.jar"))
with zipfile.ZipFile(fabric_api) as bundle:
    for entry in bundle.namelist():
        if entry.startswith(("META-INF/jars/fabric-api-base-", "META-INF/jars/fabric-lifecycle-events-v1-")) \
                and entry.endswith(".jar"):
            target = api_dir / Path(entry).name
            if not target.exists():
                target.write_bytes(bundle.read(entry))

client_classpath = (T / "classpath.txt").read_text(encoding="utf-8").strip() + ";" + ";".join(
    path.as_posix() for path in api_dir.glob("*.jar"))
client_sources = [ROOT / "scripts/java/PhantomCameraMotionClient.java",
                  ROOT / "scripts/java/probe/OrdinarySkyFrameCapture.java",
                  ROOT / "scripts/java/probe/OrdinarySkyRenderCaptureMixin.java",
                  ROOT / "scripts/java/probe/PhantomCameraZoomMixin.java"]
classes = W / (CLIENT_ID + "-classes")
classes.mkdir(exist_ok=True)
compile_args = W / (CLIENT_ID + ".args")
compile_args.write_text("-encoding\nUTF-8\n-cp\n\"" + client_classpath.replace("\\", "/") +
    "\"\n-d\n\"" + classes.as_posix() + "\"\n" +
    "\n".join('"' + source.as_posix() + '"' for source in client_sources) + "\n", encoding="utf-8")
subprocess.run([str(J / "javac.exe"), "-J-Xmx256m", "@" + str(compile_args)], cwd=ROOT, check=True)
client_probe = W / (CLIENT_ID + ".jar")
with zipfile.ZipFile(client_probe, "w", zipfile.ZIP_DEFLATED) as jar:
    jar.writestr("fabric.mod.json", json.dumps({
        "schemaVersion": 1, "id": CLIENT_ID, "version": "1", "environment": "client",
        "entrypoints": {"client": ["dev.govnoshevanie2.cameraprobe.PhantomCameraMotionClient"]},
        "mixins": ["phantom-camera-motion.mixins.json"], "depends": {"fabric-api": "*"}}))
    jar.writestr("phantom-camera-motion.mixins.json", json.dumps({
        "required": True, "package": "dev.govnoshevanie2.probe.mixin", "compatibilityLevel": "JAVA_25",
        "client": ["OrdinarySkyRenderCaptureMixin", "PhantomCameraZoomMixin"],
        "injectors": {"defaultRequire": 1}}))
    for compiled in classes.rglob("*.class"):
        jar.write(compiled, compiled.relative_to(classes).as_posix())

# Derive a private-desktop launch from the already provisioned 26.3 client.
launch = (T / "launch.py").read_text(encoding="utf-8")
launch = launch.replace("project = Path(__file__).resolve().parents[2]", "project = Path(" + repr(str(ROOT)) + ")", 1)
launch = launch.replace("GV2RenderTest", "GV2BloomCheck").replace("127.0.0.1:25565", f"127.0.0.1:{PORT}")
launch = launch.replace("'-Xmx2G'", "'-Xmx1200M'")
launch = launch.replace("mods = []", "mods = [" + repr(str(client_probe)) + "]", 1)
launch = launch.replace("args = [", "import sys\nsys.path.insert(0,str(project/'scripts'))\n"
    "from client_process import run_client\nargs = [", 1)
client_properties = ["-Dgv2.phantomCameraMotionWork=" + str(W)]
if zoom:
    client_properties.append("-Dgv2.phantomCameraMotionZoom=true")
if body_kind:
    client_properties.append("-Dgv2.phantomCameraMotionBodyKind=" + str(body_kind))
launch = launch.replace("'-XX:ActiveProcessorCount=2',", "'-XX:ActiveProcessorCount=2', " +
    ", ".join(repr(value) for value in client_properties) + ",", 1)
launch = launch.replace("subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)",
    "run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT, timeout=180)")
launch_path = W / "launch_phantom_camera_motion.py"
launch_path.write_text(launch, encoding="utf-8")

W.mkdir(parents=True, exist_ok=True)
for name in ("ready.txt", "result.json", "server-result.json", "server.log", "client.log"):
    (W / name).unlink(missing_ok=True)
screenshots = W / "game/screenshots"
capture_names = [f"phantom-camera-motion-{index:02d}-{edge}.png"
                 for index in range(6) for edge in ("before", "after")]
for name in capture_names:
    (screenshots / name).unlink(missing_ok=True)
with socket.socket() as check:
    if check.connect_ex(("127.0.0.1", PORT)) == 0:
        raise RuntimeError(f"test port {PORT} is busy")

disabled = ["easyauth", "lss", "skinrestorer"]
for path in (S / "mods").glob("*.jar"):
    try:
        with zipfile.ZipFile(path) as archive:
            mod_id = json.loads(archive.read("fabric.mod.json")).get("id", "")
        if "fixture" in mod_id or "probe" in mod_id:
            disabled.append(mod_id)
    except (KeyError, OSError, zipfile.BadZipFile, json.JSONDecodeError):
        pass

old_main = MAIN.read_bytes()
server = None
started = time.time()
try:
    shutil.copyfile(ROOT / "build/libs/govnoshevanie2-0.1.0.jar", MAIN)
    with (W / "server.log").open("w", encoding="utf-8") as output:
        server = subprocess.Popen([str(J / "java.exe"), "-Xms256m", "-Xmx2G", "-XX:ActiveProcessorCount=2",
            "-Dgv2.phantomCameraMotionWork=" + str(W),
            "-Dgv2.phantomCameraMotionTime=" + str(test_time),
            *( ["-Dgv2.phantomCameraMotionNight=true"] if night else []),
            *( ["-Dgv2.phantomCameraMotionNoProxy=true"] if no_proxy else []),
            *( ["-Dgv2.phantomCameraMotionBodyKind=" + str(body_kind)] if body_kind else []),
            *( ["-Dgv2.phantomCameraMotionHiddenBody=true"] if hidden else []),
            *( ["-Dgv2.phantomCameraMotionSkyBlock=true"] if sky_block else []),
            "-Dfabric.addMods=" + str(server_probe),
            "-Dfabric.debug.disableModIds=" + ",".join(disabled), "-jar", "fabric-server-launch.jar", "nogui"],
            cwd=S, stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT, creationflags=0x00004000)
        for _ in range(120):
            if server.poll() is not None:
                raise RuntimeError("camera-motion fixture server exited; inspect server.log")
            if "Done (" in (W / "server.log").read_text(encoding="utf-8", errors="replace"):
                break
            time.sleep(1)
        else:
            raise TimeoutError("camera-motion fixture server startup timed out")

    renderer = ["--no-nvidium"] if sodium else ["--vanilla-renderer"]
    subprocess.run([sys.executable, str(launch_path), *renderer], cwd=W, timeout=220, check=True)
    deadline = time.time() + 60
    while not (W / "server-result.json").exists():
        if server.poll() is not None:
            raise RuntimeError("fixture server exited before cleanup")
        if time.time() >= deadline:
            raise TimeoutError("camera-motion fixture did not finish cleanup")
        time.sleep(0.1)
    server.communicate(b"stop\n", timeout=300)
    log = (W / "server.log").read_text(encoding="utf-8", errors="replace")
    if server.returncode != 0 or "Successfully drained database queue" not in log:
        raise RuntimeError("camera-motion server did not stop cleanly and drain Ledger")
finally:
    if server is not None and server.poll() is None:
        server.communicate(b"stop\n", timeout=300)
    MAIN.write_bytes(old_main)

client_result = json.loads((W / "result.json").read_text(encoding="utf-8"))
server_result = json.loads((W / "server-result.json").read_text(encoding="utf-8"))
if server_result.get("passed") is not True:
    raise AssertionError(server_result)
if len(client_result.get("paired_frames", [])) != 12:
    raise AssertionError("client did not capture all six before/after pairs")

validation_frames = ROOT / "validation/phantom-camera-motion" / label
validation_frames.mkdir(parents=True, exist_ok=True)
comparisons = []
ghost_pixels = 0
new_black_pixels = 0
center_bright_counts = []
for index in range(6):
    before_name = f"phantom-camera-motion-{index:02d}-before.png"
    after_name = f"phantom-camera-motion-{index:02d}-after.png"
    before_path, after_path = screenshots / before_name, screenshots / after_name
    for capture in (before_path, after_path):
        if not capture.exists() or capture.stat().st_mtime < started:
            raise RuntimeError(f"missing current framebuffer capture: {capture}")
    before, after = Image.open(before_path).convert("RGB"), Image.open(after_path).convert("RGB")
    if before.size != after.size:
        raise AssertionError(f"paired framebuffer sizes differ: {before.size} vs {after.size}")
    width, height = before.size
    if index in (0, 5):
        left, top = width // 2 - 15, height // 2 - 15
        bright = sum(1 for y in range(max(0, top), min(height, top + 30))
                     for x in range(max(0, left), min(width, left + 30))
                     if min(after.getpixel((x, y))) > 160)
        center_bright_counts.append({"view": index, "bright_pixels_rgb_over_160": bright})
    changed = []
    for y in range(height):
        for x in range(width):
            # The 81 physical bottom-left pixels carry sky controls, camera,
            # environment and outline payload; the post graph intentionally clears them.
            if y == height - 1 and x < 81:
                continue
            original, rendered = before.getpixel((x,y)), after.getpixel((x,y))
            if max(original) >= 32 and max(rendered) <= 16:
                new_black_pixels += 1
            if original != rendered:
                changed.append((x, y))
    ghost_pixels += len(changed)
    bounds = None if not changed else [min(x for x, _ in changed), min(y for _, y in changed),
                                       max(x for x, _ in changed), max(y for _, y in changed)]
    comparisons.append({"view": index, "changed_scene_pixels": len(changed), "changed_bounds": bounds})
    shutil.copyfile(before_path, validation_frames / before_name)
    shutil.copyfile(after_path, validation_frames / after_name)

passed = (True if expect == "capture" else new_black_pixels == 0 if expect == "no-black"
          else all(item["bright_pixels_rgb_over_160"] <= 8 for item in center_bright_counts) if expect == "no-body"
          else all(item["bright_pixels_rgb_over_160"] > 8 for item in center_bright_counts) if expect == "body-present"
          else ghost_pixels > 0 if expect == "ghost" else ghost_pixels == 0)
status = "CAPTURED" if expect == "capture" else "PASS" if passed else "FAIL"
report = {
    "status": status, "expectation": expect, "ghost_pixels_outside_data_row": ghost_pixels,
    "new_black_pixels_on_visible_background": new_black_pixels,
    "scenario": {"time": test_time, "night": night, "proxy_outline_present": not no_proxy,
                 "sky_block": sky_block,
                 "body_kind": body_kind, "hidden": hidden, "zoom": zoom,
                 "renderer": "sodium" if sodium else "vanilla"},
    "comparisons": comparisons, "center_bright_counts": center_bright_counts,
    "angles_yaw_pitch": client_result["angles_yaw_pitch"],
    "frames": [str((validation_frames / name).relative_to(ROOT)).replace("\\", "/") for name in capture_names],
    "server_fixture": server_result, "client_fixture": client_result,
    "tested_mod_sha256": hashlib.sha256((ROOT / "build/libs/govnoshevanie2-0.1.0.jar").read_bytes()).hexdigest(),
    "world_and_ledger_saved": True,
    "comparison_rule": "raw and post-effect framebuffer must match outside the 81 reserved bottom-left data pixels",
}
report_path = ROOT / f"validation/phantom-camera-motion-{label}.json"
report_path.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
print(json.dumps({"status": report["status"], "expectation": expect,
                  "ghost_pixels_outside_data_row": ghost_pixels,
                  "center_bright_counts": center_bright_counts, "report": str(report_path)}))
if not passed:
    raise SystemExit(2)
