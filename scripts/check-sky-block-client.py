"""Run isolated vanilla-client framebuffer checks for day/night sky blocks."""

from __future__ import annotations

import json
import io
import hashlib
import math
import os
import shutil
import socket
import subprocess
import sys
import time
import zipfile
from pathlib import Path

from PIL import Image, ImageChops, ImageFilter, ImageStat

ROOT = Path(__file__).resolve().parents[1]
def argument(name, default=None):
    if name not in sys.argv:
        return default
    index = sys.argv.index(name) + 1
    if index >= len(sys.argv):
        raise ValueError(f"{name} requires a value")
    return sys.argv[index]

SOURCE_JAR = Path(argument("--jar", ROOT / "build/libs/govnoshevanie2-0.1.0.jar")).resolve()
if not SOURCE_JAR.is_file():
    raise FileNotFoundError(SOURCE_JAR)
INSTANCE = Path("C:/Users/yarik_temp/AppData/Roaming/FreesmLauncher/instances/26.3/minecraft")
SODIUM_EXTRA = "--sodium-extra" in sys.argv
NVIDIUM = "--nvidium" in sys.argv
COMPAT_JAR = Path(argument("--compat-jar")).resolve() if "--compat-jar" in sys.argv else None
if "--sky-compat" in sys.argv and COMPAT_JAR is None:
    candidates = [path for path in (ROOT / "voxy-compat/build/libs").glob("*.jar")
                  if not path.name.endswith("-sources.jar")]
    if len(candidates) != 1:
        raise ValueError("choose the exact compatibility addon with --compat-jar")
    COMPAT_JAR = candidates[0].resolve()
compat_metadata = {}
if COMPAT_JAR is not None:
    with zipfile.ZipFile(COMPAT_JAR) as archive:
        compat_metadata = json.loads(archive.read("fabric.mod.json"))
VOXY = "--voxy" in sys.argv or "voxy" in compat_metadata.get("depends", {})
SODIUM = "--sodium" in sys.argv or NVIDIUM or SODIUM_EXTRA or VOXY
CLOUD_STATUS = argument("--cloud-status", "fancy").lower()
if CLOUD_STATUS not in ("fancy", "fast", "off"):
    raise ValueError("--cloud-status must be fancy, fast or off")
extra_config = json.loads((INSTANCE / "config/sodium-extra-options.json").read_text(encoding="utf-8")) if SODIUM_EXTRA else {}
extra_settings = extra_config.get("extra_settings", {})
CLOUD_HEIGHT_OVERRIDE = (float(extra_settings["cloud_height"])
                         if extra_settings.get("cloud_height_override") else None)
LABEL = argument("--label")
if LABEL is not None and (not LABEL or any(c not in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_" for c in LABEL)):
    raise ValueError("--label must contain only letters, numbers, hyphens or underscores")
NEXUS_SKYBOX = argument("--nexus-skybox")
if NEXUS_SKYBOX is not None:
    NEXUS_SKYBOX = NEXUS_SKYBOX.lower()
    if NEXUS_SKYBOX not in ("overworld", "end", "none"):
        raise ValueError("--nexus-skybox must be overworld, end or none")
SKY_PACKET_BYTES = 83
SKY_PACKET_PIXELS = 116
SHIELD_TEST = "--shield" in sys.argv
MAP_TEST = "--map" in sys.argv
CELESTIAL_TEST = "--celestial-alignment" in sys.argv
CLOUDS_TEST = "--clouds" in sys.argv or (NEXUS_SKYBOX is not None and not CELESTIAL_TEST)
RAIN_TEST = "--rain" in sys.argv
if CELESTIAL_TEST and NEXUS_SKYBOX not in (None, "overworld"):
    raise ValueError("celestial alignment requires an Overworld-style skybox")
if sum((SHIELD_TEST, MAP_TEST, CLOUDS_TEST, RAIN_TEST, CELESTIAL_TEST)) > 1:
    raise ValueError("choose one visual test mode")
ANGULAR_TEST = SHIELD_TEST or MAP_TEST
if "--cloud-status" in sys.argv and not CLOUDS_TEST:
    raise ValueError("--cloud-status requires --clouds")
# Keep the tested native cloud/camera gap while moving the whole reversible scene.
SCENE_Y_OFFSET = int(argument("--scene-y-offset", round(CLOUD_HEIGHT_OVERRIDE) - 292
                             if CLOUDS_TEST and CLOUD_HEIGHT_OVERRIDE is not None else -100 if CLOUDS_TEST or RAIN_TEST else 0))
if (CLOUDS_TEST or RAIN_TEST) and not -280 <= SCENE_Y_OFFSET <= 35:
    raise ValueError("weather fixture must remain within the Overworld build height")
ANGLE_COUNT = 24
W = ROOT / ".tools/ronin-check"
S = ROOT / ".tools/scanner-beam-check/server"
T = ROOT / ".tools/scope-render-client"
J = ROOT / ".tools/jdk-25.0.5+8/bin"
WORK = W / "sky-block-visual"
port_setting = os.environ.get("GV2_TEST_PORT", "auto")
if port_setting == "auto":
    with socket.socket() as reservation:
        reservation.bind(("0.0.0.0", 0))
        PORT = reservation.getsockname()[1]
else:
    PORT = int(port_setting)
MAIN = S / "mods/govnoshevanie2-0.1.0.jar"
REPORT = ROOT / "validation/sky-block-client.json"
FIXTURE_ID = "sky_block_visual_fixture"
CLIENT_ID = "sky_block_visual_client"
GENERATED = [W / f"{name}{suffix}" for name in (FIXTURE_ID, CLIENT_ID)
             for suffix in ("-classes", ".args", ".jar")]
GENERATED.append(W / "launch_sky_block_visual.py")


def clear_generated(path: Path) -> None:
    if not path.resolve().is_relative_to(W.resolve()) or path.resolve() == W.resolve():
        raise AssertionError(f"generated cleanup escaped fixture directory: {path}")
    if path.is_dir():
        shutil.rmtree(path)
    else:
        path.unlink(missing_ok=True)


for path in GENERATED:
    clear_generated(path)

helper = {"__file__": str(W / "run_scanner_map_render.py")}
prefix = (W / "run_scanner_map_render.py").read_text(encoding="utf-8").split("server_classpath =", 1)[0]
exec(prefix, helper)
compile_probe = helper["compile_probe"]

def relocate(text):
    return text.replace("E:/servers_mew/govnozhevanie", ROOT.as_posix()).replace("E:\\servers_mew\\govnozhevanie", str(ROOT))

server_classpath = SOURCE_JAR.as_posix() + ";" + \
    (ROOT / ".tools/scanner-beam-check/factory-render-server.args").read_text(
        encoding="utf-8").splitlines()[3].strip('"')
server_classpath = relocate(server_classpath)
fixture = compile_probe(FIXTURE_ID, [ROOT / "scripts/java/SkyBlockVisualFixture.java", ROOT / "scripts/java/NexusSkyFixture.java"], server_classpath,
                        "dev.govnoshevanie2.SkyBlockVisualFixture", "server")
client_classpath = (T / "classpath.txt").read_text(encoding="utf-8").strip() + ";" + ";".join(
    path.as_posix() for path in (W / "scanner-map-client-api").glob("*.jar"))
client_classpath = relocate(client_classpath)
client_probe = compile_probe(CLIENT_ID,
    [ROOT / "scripts/java/SkyBlockClientProbe.java",
     ROOT / "scripts/java/PhantomSkySoundCaptureMixin.java",
     ROOT / "scripts/java/PhantomSkySoundEvents.java",
     ROOT / "scripts/java/probe/OrdinarySkyFrameCapture.java",
     ROOT / "scripts/java/probe/SkyBlockClientState.java",
     ROOT / "scripts/java/probe/SkyCloudProbeState.java",
     ROOT / "scripts/java/probe/SkyCloudRendererProbeMixin.java",
     ROOT / "scripts/java/probe/SkyRainProbeState.java",
     ROOT / "scripts/java/probe/SkyRainRendererProbeMixin.java",
     ROOT / "scripts/java/probe/SkyBlockEndReferenceMixin.java",
     ROOT / "scripts/java/probe/OrdinarySkyRenderCaptureMixin.java"],
    client_classpath, "SkyBlockClientProbe", "client", "sky-block-client.mixins.json")

launch = relocate((T / "launch.py").read_text(encoding="utf-8"))
launch = launch.replace("GV2RenderTest", "GV2SkyBlocks")
launch = launch.replace("127.0.0.1:25565", f"127.0.0.1:{PORT}")
launch = launch.replace("'-Xmx2G'", "'-Xmx1200M'")
launch = launch.replace("fov:1.0", "fov:0.0")
private_mod_copies = []
private_config_originals = {}
client_mods = [str(client_probe)]
private_mod_dir = W / "game/gv2-sky-regression-mods"
def add_private_mod(source):
    target = private_mod_dir / source.name
    if not any(existing == target for _, existing in private_mod_copies):
        private_mod_copies.append((source, target))
        client_mods.append(str(target))
        GENERATED.append(target)

if COMPAT_JAR is not None:
    add_private_mod(COMPAT_JAR)
if SODIUM_EXTRA:
    extra_jar = next((INSTANCE / "mods").glob("sodium-extra*.jar"))
    add_private_mod(extra_jar)
    with zipfile.ZipFile(extra_jar) as archive:
        dependencies = json.loads(archive.read("fabric.mod.json")).get("depends", {})
    for dependency, pattern in (("cloth-config", "cloth-config*.jar"), ("cloth_config", "cloth-config*.jar"),
                                ("yet_another_config_lib_v3", "yet_another_config_lib_v3*.jar"),
                                ("fabric-language-kotlin", "fabric-language-kotlin*.jar")):
        if dependency in dependencies:
            add_private_mod(next((INSTANCE / "mods").glob(pattern)))
if VOXY:
    add_private_mod(next((INSTANCE / "mods").glob("voxy-*.jar")))
launch = launch.replace("mods = []", "mods = " + repr(client_mods), 1)
client_properties = ["-Dgv2.skyBlockWork=" + str(WORK)]
if SHIELD_TEST:
    client_properties.append("-Dgv2.skyBlockShield=true")
if MAP_TEST:
    client_properties.append("-Dgv2.skyBlockMap=true")
if CLOUDS_TEST:
    client_properties.append("-Dgv2.skyBlockClouds=true")
    client_properties.append("-Dgv2.skyBlockCloudStatus=" + CLOUD_STATUS)
if RAIN_TEST:
    client_properties.append("-Dgv2.skyBlockRain=true")
if CELESTIAL_TEST:
    client_properties.append("-Dgv2.skyBlockCelestial=true")
launch = launch.replace("'-XX:ActiveProcessorCount=2',",
    "'-XX:ActiveProcessorCount=2', " + ", ".join(repr(value) for value in client_properties) + ",", 1)
launch = launch.replace("args = [", "import sys\nsys.path.insert(0,str(project/'scripts'))\n"
    "from client_process import run_client\nargs = [", 1)
launch = launch.replace("'client-console.log'", "'sky-block-visual-client.log'")
launch = launch.replace("subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)",
    "run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT, timeout=250)")
launch_path = W / "launch_sky_block_visual.py"
launch_path.write_text(launch, encoding="utf-8")

renderer_key = "nvidium" if NVIDIUM else "sodium" if SODIUM else "vanilla"
test_key = "celestial" if CELESTIAL_TEST else "shield" if SHIELD_TEST else "map" if MAP_TEST else "clouds" if CLOUDS_TEST else "rain" if RAIN_TEST else None
if test_key:
    renderer_key += "-" + test_key
    REPORT = ROOT / f"validation/sky-block-client-{renderer_key}.json"
elif NVIDIUM:
    REPORT = ROOT / "validation/sky-block-client-nvidium.json"
elif SODIUM:
    REPORT = ROOT / "validation/sky-block-client-sodium.json"
if COMPAT_JAR is not None:
    version = "".join(c if c.isalnum() or c in "-_" else "-" for c in compat_metadata.get("version", "unknown"))
    renderer_key += "-compat-" + version
if SODIUM_EXTRA:
    renderer_key += "-extra"
if CLOUDS_TEST and CLOUD_STATUS != "fancy":
    renderer_key += "-" + CLOUD_STATUS
if NEXUS_SKYBOX:
    renderer_key += "-nexus-" + NEXUS_SKYBOX
if LABEL:
    renderer_key += "-" + LABEL
if COMPAT_JAR is not None or SODIUM_EXTRA or LABEL or NEXUS_SKYBOX or (CLOUDS_TEST and CLOUD_STATUS != "fancy"):
    REPORT = ROOT / f"validation/sky-block-client-{renderer_key}.json"
PRESERVED_FRAMES = {"day-native.png", "day-pack.png", "night-native.png",
                    "sky-reference-day.png", "sky-reference-night.png", "sky-reference-end.png"}
if CLOUDS_TEST:
    PRESERVED_FRAMES.update({"day-native.png", "night-native.png", "night-pack.png",
                             "sky-reference-day.png", "sky-reference-night.png"})
else:
    PRESERVED_FRAMES.update({"nether-day.png", "nether-night.png"})
if ANGULAR_TEST:
    PRESERVED_FRAMES.update(f"night-angle-{i:02d}-{edge}.png"
                            for i in (0, 4, 8, 12, 16, 20) for edge in ("before", "after"))

def cleanup_nexus_sky_fixture():
    if NEXUS_SKYBOX is None:
        return
    properties = dict(line.split("=", 1) for line in (S / "server.properties").read_text().splitlines()
                      if "=" in line and not line.startswith("#"))
    nexus_root = (S / properties.get("level-name", "world") / "dimensions/govnoshevanie2/nexus").resolve()
    if not nexus_root.is_relative_to(S.resolve()):
        raise AssertionError("Nexus sky fixture escaped isolated server")
    def base36(value):
        result = ""
        while value:
            result = "0123456789abcdefghijklmnopqrstuvwxyz"[value % 36] + result
            value //= 36
        return result or "0"
    for value in range(770001,770004):
        target = (nexus_root / base36(value)).resolve()
        marker = target / ".gv2-sky-fixture"
        if target.is_relative_to(nexus_root) and marker.is_file() and marker.read_text() == "native-nexus-sky-fixture":
            shutil.rmtree(target)

cleanup_nexus_sky_fixture()
WORK.mkdir(parents=True, exist_ok=True)
for name in ("phase.json", "phase.json.tmp", "command.txt", "command.txt.tmp", "result.json",
             "result.json.tmp", "server-result.json", "server-result.json.tmp", "client-result.json", "celestial-wait.json"):
    (WORK / name).unlink(missing_ok=True)
client_game = W / "game"
capture_names = [f"{stem}-{suffix}.png" for stem in ("day", "night")
                 for suffix in ("native", "pack", *(f"orbit-{i}" for i in range(8)))]
capture_names += ["sky-reference-day.png", "sky-reference-night.png", "sky-reference-end.png"]
if not CLOUDS_TEST:
    capture_names += ["nether-day.png", "nether-night.png"]
angle_capture_files = ([f"night-angle-{i:02d}-{edge}.png" for i in range(ANGLE_COUNT)
                        for edge in ("before", "after")] if ANGULAR_TEST else [])
all_capture_files = capture_names + angle_capture_files
if RAIN_TEST:
    capture_names = [f"rain_{material}-{sample}-{weather}.png"
                     for material in ("sky", "white", "black", "gray") for sample in range(4) for weather in ("dry", "wet")]
    all_capture_files = capture_names
    # All 32 captures feed the measurements; retain the first matched pair for
    # each material as compact visual evidence without duplicating animation frames.
    PRESERVED_FRAMES = {name for name in capture_names if "-0-" in name}
if CELESTIAL_TEST:
    capture_names = [f"celestial_{index}_{material}-{edge}.png" for index in range(8)
                     for material in ("native", "block") for edge in ("before", "after")]
    all_capture_files = capture_names
    PRESERVED_FRAMES = {name for name in capture_names if name.endswith("-after.png")}
    PRESERVED_FRAMES.update(f"celestial_{index}_{material}-before.png" for index in (0, 4) for material in ("native", "block"))
for name in all_capture_files:
    (client_game / "screenshots" / name).unlink(missing_ok=True)

with socket.socket() as check:
    try:
        check.bind(("0.0.0.0", PORT))
    except OSError as error:
        raise RuntimeError(f"port {PORT} is busy") from error

TESTED_ARTIFACT_HASH = hashlib.sha256(SOURCE_JAR.read_bytes()).hexdigest()
TESTED_COMPAT_HASH = hashlib.sha256(COMPAT_JAR.read_bytes()).hexdigest() if COMPAT_JAR else None
original_mod = MAIN.read_bytes()
server_log = W / "sky-block-visual-server.log"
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
test_succeeded = False
FAILURE_REPORT = ROOT / "validation" / f"sky-block-client-{renderer_key}-failure.json"
try:
    private_mod_dir.mkdir(parents=True, exist_ok=True)
    for mod_source, target in private_mod_copies:
        shutil.copyfile(mod_source, target)
    def private_config(name, content):
        target = W / "game/config" / name
        target.parent.mkdir(parents=True, exist_ok=True)
        private_config_originals[target] = target.read_bytes() if target.exists() else None
        target.write_bytes(content)
    if SODIUM_EXTRA:
        private_config("sodium-extra-options.json", json.dumps(extra_config, indent=2).encode("utf-8"))
    if VOXY:
        config = json.loads((INSTANCE / "config/voxy-config.json").read_text(encoding="utf-8"))
        config.update(enabled=True, enable_rendering=True, ingest_enabled=True, section_render_distance=16.0, service_threads=1)
        private_config("voxy-config.json", json.dumps(config).encode("utf-8"))
    shutil.copyfile(SOURCE_JAR, MAIN)
    with server_log.open("w", encoding="utf-8") as output:
        server = subprocess.Popen([
            str(J / "java.exe"), "-Xms256m", "-Xmx2G", "-XX:ActiveProcessorCount=2",
            "-Dgv2.skyBlockWork=" + str(WORK),
            "-Dgv2.skyBlockSceneYOffset=" + str(SCENE_Y_OFFSET),
            *(["-Dgv2.nexusSkybox=" + NEXUS_SKYBOX] if NEXUS_SKYBOX else []),
            *(["-Dgv2.skyBlockShield=true"] if SHIELD_TEST else []),
            *(["-Dgv2.skyBlockMap=true"] if MAP_TEST else []),
            *(["-Dgv2.skyBlockClouds=true"] if CLOUDS_TEST else []),
            *(["-Dgv2.skyBlockRain=true"] if RAIN_TEST else []),
            *(["-Dgv2.skyBlockCelestial=true"] if CELESTIAL_TEST else []),
            "-Dfabric.addMods=" + str(fixture),
            "-Dfabric.debug.disableModIds=" + ",".join(disabled),
            "-jar", "fabric-server-launch.jar", "--port", str(PORT), "nogui"],
            cwd=S, stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT,
            creationflags=0x00004000)
        for _ in range(120):
            if server.poll() is not None:
                raise RuntimeError("isolated sky block fixture server exited; inspect server log")
            if "Done (" in server_log.read_text(encoding="utf-8", errors="replace"):
                break
            time.sleep(1)
        else:
            raise TimeoutError("sky block fixture server startup timed out")

    renderer_args = [] if NVIDIUM else ["--no-nvidium"] if SODIUM else ["--vanilla-renderer"]
    subprocess.run([sys.executable, str(launch_path), *renderer_args], cwd=W, timeout=260, check=True)
    for _ in range(300):
        if (WORK / "server-result.json").exists():
            break
        if server.poll() is not None:
            raise RuntimeError("visual server exited before fixture cleanup")
        time.sleep(0.1)
    else:
        raise TimeoutError("sky block fixture cleanup timed out")
    server.communicate(b"stop\n", timeout=100)
    log = server_log.read_text(encoding="utf-8", errors="replace")
    if server.returncode != 0 or "Successfully drained database queue" not in log:
        raise RuntimeError("fixture server did not stop cleanly and drain the Ledger queue")

    client = json.loads((WORK / "result.json").read_text(encoding="utf-8"))
    server_result = json.loads((WORK / "server-result.json").read_text(encoding="utf-8"))
    if not client.get("passed") or not server_result.get("passed"):
        raise AssertionError({"client": client, "server": server_result})
    def row_validity(path):
        frame = Image.open(path).convert("RGB")
        row_y = frame.height - 1
        matches = lambda actual, expected: all(abs(actual[i] - expected[i]) <= 2 for i in range(3))
        count = min(3, max(1, frame.width // SKY_PACKET_PIXELS))
        right = max(frame.width - SKY_PACKET_PIXELS, 0)
        starts = [0] if count == 1 else [0, right] if count == 2 else [0, min(frame.width // 2, right - SKY_PACKET_PIXELS), right]
        markers = ((231, 237, 238), (240, 242, 243), (244, 246, 247))
        copies = []
        for copy in range(count):
            row = [frame.getpixel((starts[copy] + x, row_y)) for x in range(SKY_PACKET_PIXELS)]
            control = all(matches(row[i], (markers[copy][0], i, row[i][2])) for i in range(7))
            camera = matches(row[24], (markers[copy][1], 81, 153))
            for corner in range(4):
                a, b = row[16 + corner * 2], row[17 + corner * 2]
                ray = (((a[0] << 8) | a[1]) / 65535 * 2 - 1,
                       ((a[2] << 8) | b[0]) / 65535 * 2 - 1,
                       ((b[1] << 8) | b[2]) / 65535 * 2 - 1)
                camera = camera and abs(sum(value * value for value in ray) - 1) <= 0.001
            mismatches = [i for i in range(SKY_PACKET_BYTES)
                          if not matches(row[25 + i], (markers[copy][2], i, row[25 + i][2]))]
            sentinel = row[25 + SKY_PACKET_BYTES - 1][2]
            copies.append({"copy": copy, "start_x": starts[copy], "control_valid": control,
                           "camera_header_valid": camera, "environment_valid": not mismatches
                           and row[25 + 47][2] == 179 and sentinel == 194,
                           "environment_bad_slots": mismatches, "sentinel": sentinel})
        selected = next((entry["copy"] for entry in copies if entry["control_valid"]
                         and entry["camera_header_valid"] and entry["environment_valid"]), None)
        sections = {name: next((entry["copy"] for entry in copies if entry[key]), None)
                    for name, key in (("control", "control_valid"), ("camera", "camera_header_valid"),
                                      ("environment", "environment_valid"))}
        return {"selected_copy": selected, "selected_section_copies": sections, "copies": copies,
                "packet_valid": all(copy is not None for copy in sections.values())}

    angle_rows = []
    if ANGULAR_TEST:
        for index in range(ANGLE_COUNT):
            name = f"night-angle-{index:02d}"
            raw_path = client_game / "screenshots" / f"{name}-before.png"
            output_path = client_game / "screenshots" / f"{name}-after.png"
            raw = row_validity(raw_path)
            output = Image.open(output_path).convert("RGB")
            center = output.crop((output.width // 2 - 60, output.height // 2 - 60,
                                  output.width // 2 + 60, output.height // 2 + 60))
            luma = center.convert("L")
            local = ImageChops.difference(luma, luma.filter(ImageFilter.MedianFilter(3)))
            angle_rows.append({"index": index, "yaw_step": index % 8,
                               "pitch": (-60, 0, 60)[index // 8], **raw,
                               "center_mean_luma": round(ImageStat.Stat(luma).mean[0], 3),
                               "center_local_contrast_pixels": sum(value >= 8 and delta >= 2
                                   for value, delta in zip(luma.getdata(), local.getdata()))})
    shield_row_valid = all(row["packet_valid"] for row in angle_rows)
    images = {}
    for name in all_capture_files:
        image = client_game / "screenshots" / name
        if not image.exists() or image.stat().st_mtime < started:
            raise RuntimeError(f"missing current framebuffer capture: {image}")
        renderer_prefix = f"sky-block-{renderer_key}-" if test_key else f"sky-block-{renderer_key}-"
        destination = ROOT / "validation" / (renderer_prefix + name)
        if name in PRESERVED_FRAMES:
            shutil.copyfile(image, destination)
            images[name] = destination.name

    def rgb(name):
        return Image.open(client_game / "screenshots" / name).convert("RGB")

    def rgb_delta(a, b):
        if a.size != b.size:
            raise AssertionError(f"frame sizes differ: {a.size} vs {b.size}")
        diff = ImageChops.difference(a, b)
        return round(sum(ImageStat.Stat(diff).mean) / 3, 3)

    if CELESTIAL_TEST:
        def body_center(name):
            image = rgb(name)
            width, height = image.size
            radius = round(height * .38)
            left, top = width // 2 - radius, height // 2 - radius
            region = image.crop((left, top, left + radius * 2, top + radius * 2))
            pixels = list(region.getdata())
            side = radius * 2
            bright = bytearray(min(color) >= 95 and max(color) - min(color) <= 38 for color in pixels)
            largest = None
            for start in range(len(bright)):
                if not bright[start]:
                    continue
                bright[start] = 0
                todo = [start]
                count = 0
                x0 = y0 = side
                x1 = y1 = 0
                while todo:
                    point = todo.pop()
                    y, x = divmod(point, side)
                    count += 1
                    x0, x1, y0, y1 = min(x0, x), max(x1, x), min(y0, y), max(y1, y)
                    for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
                        if 0 <= nx < side and 0 <= ny < side:
                            neighbor = ny * side + nx
                            if bright[neighbor]:
                                bright[neighbor] = 0
                                todo.append(neighbor)
                if largest is None or count > largest[0]:
                    largest = count, x0, y0, x1, y1
            if largest is None or largest[0] < 30:
                raise AssertionError(f"no rendered celestial body in {name}: {largest}")
            count, x0, y0, x1, y1 = largest
            return {"center": [left + (x0 + x1) / 2, top + (y0 + y1) / 2],
                    "bbox": [left + x0, top + y0, left + x1, top + y1], "pixels": count,
                    "frame_center_distance": round(math.hypot((x0 + x1) / 2 - radius, (y0 + y1) / 2 - radius), 4)}

        metadata = client.get("camera_metadata", {})
        rows = []
        for index in range(8):
            native_name = f"celestial_{index}_native-after.png"
            block_name = f"celestial_{index}_block-after.png"
            native, counterpart = body_center(native_name), body_center(block_name)
            ordinary_raw = body_center(f"celestial_{index}_native-before.png")
            center_distance = math.dist(native["center"], counterpart["center"])
            natural_distance = math.dist(native["center"], ordinary_raw["center"])
            fov = 70 if index % 2 == 0 else 30
            cameras = [metadata[f"celestial_{index}_{kind}"] for kind in ("native", "block")]
            camera_match = all(abs(camera["fov"] - fov) < .15 for camera in cameras)
            camera_match &= all(abs(cameras[0][key] - cameras[1][key]) < .001 for key in ("x", "y", "z", "yaw", "pitch"))
            packet = row_validity(client_game / "screenshots" / f"celestial_{index}_block-before.png")
            passed = center_distance <= 3 and natural_distance <= 1 and camera_match and packet["packet_valid"]
            passed &= native["frame_center_distance"] <= 12 and counterpart["frame_center_distance"] <= 12
            rows.append({"case": index, "clock": (2000, 10000, 14000, 22000)[index // 2],
                         "native_body": "sun" if index < 4 else "moon", "opposite_body": "moon" if index < 4 else "sun",
                         "fov": fov, "native": native, "opposite_block": counterpart,
                         "center_distance_px": round(center_distance, 4), "ordinary_before_after_center_distance_px": round(natural_distance, 4),
                         "same_camera_and_fov": camera_match, "raw_packet": packet, "passed": passed})
        report = {"passed": all(row["passed"] for row in rows), "variant": renderer_key,
                  "tested_artifact_sha256": TESTED_ARTIFACT_HASH, "tested_compat_sha256": TESTED_COMPAT_HASH,
                  "celestial_alignment": rows, "framebuffer_captures": images,
                  "server": server_result, "client": client,
                  "measurement": "largest neutral bright celestial texture component bbox center; native/current vs opposite block, same camera; tolerance3px normal+zoom"}
        REPORT.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
        if not report["passed"]:
            raise AssertionError({"celestial_alignment": rows})
        test_succeeded = True
        print(json.dumps({"passed": True, "report": str(REPORT), "cases": len(rows)}))
        raise SystemExit(0)

    camera_metadata = client.get("camera_metadata")
    if not camera_metadata or len(camera_metadata) != len(capture_names) + (ANGLE_COUNT if ANGULAR_TEST else 0):
        raise AssertionError("client report lacks per-capture camera metadata")
    native_cloud_frames = client.get("native_cloud_renderer_captures", {})
    cloud_diagnostics = {"requested_status": CLOUD_STATUS.upper(), "height_override": CLOUD_HEIGHT_OVERRIDE,
                         "scene_y_offset": SCENE_Y_OFFSET, "captured_frames": native_cloud_frames}
    native_cloud_arguments_match = True
    native_camera_height_matches = True
    if CLOUDS_TEST:
        diagnostic_names = ("day-native.png", "day-pack.png", "night-native.png", "night-pack.png",
                            "sky-reference-day.png", "sky-reference-night.png")
        if any(name not in native_cloud_frames for name in diagnostic_names):
            raise AssertionError("native CloudRenderer diagnostics are missing capture frames")
        expected_height = CLOUD_HEIGHT_OVERRIDE + 0.33 if CLOUD_HEIGHT_OVERRIDE is not None else None
        for name in diagnostic_names:
            native = native_cloud_frames[name]
            if CLOUD_STATUS == "off":
                native_cloud_arguments_match &= not native.get("native_prepare_called", False)
                native_cloud_arguments_match &= native.get("extracted_status") == "OFF"
                native_camera_height_matches &= abs(native["extracted_camera_y"] - camera_metadata[name]["y"]) < 0.05
            else:
                native_cloud_arguments_match &= native.get("native_prepare_called", False)
                native_cloud_arguments_match &= native.get("native_status") == CLOUD_STATUS.upper()
                if expected_height is not None:
                    native_cloud_arguments_match &= abs(native.get("native_height", -1e9) - expected_height) < 0.08
                native_camera_height_matches &= abs(native.get("native_camera_y", -1e9) - camera_metadata[name]["y"]) < 0.05
                native_cloud_arguments_match &= native.get("native_game_time") == native.get("extracted_game_time")
        cloud_diagnostics.update(expected_native_height=expected_height,
                                 actual_native_arguments_match=native_cloud_arguments_match,
                                 native_camera_height_matches_framebuffer_camera=native_camera_height_matches,
                                 native_camera_below_clouds=all(native_cloud_frames[name].get("native_height_above_camera", 1) > 1
                                                              for name in diagnostic_names))

    def project_world(capture_name, point):
        image = rgb(capture_name)
        camera = camera_metadata[capture_name]
        width, height = image.size
        px, py, pz = camera["x"], camera["y"], camera["z"]
        yaw, pitch = math.radians(camera["yaw"]), math.radians(camera["pitch"])
        fov = math.radians(camera["fov"])
        focal = height / (2 * math.tan(fov / 2))
        forward = (-math.sin(yaw) * math.cos(pitch), -math.sin(pitch), math.cos(yaw) * math.cos(pitch))
        # Minecraft yaw 0 faces +Z, so screen right points toward -X.
        right = (-math.cos(yaw), 0.0, -math.sin(yaw))
        up = (-math.sin(yaw) * math.sin(pitch), math.cos(pitch), math.cos(yaw) * math.sin(pitch))
        delta = (point[0] - px, point[1] - py, point[2] - pz)
        depth = sum(delta[i] * forward[i] for i in range(3))
        if depth <= 0:
            raise AssertionError(f"fixture target behind camera for {capture_name}: depth={depth}")
        horizontal = sum(delta[i] * right[i] for i in range(3))
        vertical = sum(delta[i] * up[i] for i in range(3))
        return width / 2 + focal * horizontal / depth, height / 2 - focal * vertical / depth

    def world_crop(capture_name, point, half_width, half_height=None):
        image = rgb(capture_name)
        center = project_world(capture_name, point)
        if half_height is None:
            half_height = half_width
        x, y = center
        bounds = (round(x-half_width), round(y-half_height), round(x+half_width), round(y+half_height))
        crop = image.crop(bounds)
        if crop.size != (2*half_width, 2*half_height):
            raise AssertionError(f"projected crop falls outside {capture_name}: {bounds} / {image.size}")
        return crop

    def scene_point(x, y, z):
        return (x, y + SCENE_Y_OFFSET, z)

    if RAIN_TEST:
        # Vanilla rain.png is blue (approximately RGB 70/103/193), rather than
        # grayscale. Use the measured white/black foreground as the color truth;
        # the independent gray backing validates that native opacity/color model.
        rain_color_note = ("Vanilla rain is blue, not grayscale. Native rain color and opacity are measured "
                           "from matched white/black controls and independently validated against gray concrete; "
                           "sky rain must preserve that measured full RGB foreground.")
        with zipfile.ZipFile(Path.home() / ".gradle/caches/fabric-loom/26.3/minecraft-merged.jar") as native:
            rain_texture_bytes = native.read("assets/minecraft/textures/environment/rain.png")
        rain_texture = Image.open(io.BytesIO(rain_texture_bytes)).convert("RGBA")
        rain_texels = [pixel for pixel in rain_texture.getdata() if pixel[3] >= 32]
        rain_texture_reference = {"asset": "assets/minecraft/textures/environment/rain.png",
            "sha256": hashlib.sha256(rain_texture_bytes).hexdigest(), "visible_texel_alpha_cutoff": 32,
            "alpha_weighted_mean_rgb": [round(sum(pixel[c] * pixel[3] for pixel in rain_texels) /
                sum(pixel[3] for pixel in rain_texels), 3) for c in range(3)]}
        panels = {"day": 6.5, "night": 8.5, "current": 10.5, "end": 12.5}
        weather_frames = client.get("native_rain_renderer_captures", {})
        clocks = (706515, 706518, 706522, 706528)
        native_arguments_valid = len(weather_frames) == 32
        for material in ("sky", "white", "black", "gray"):
            for sample in range(4):
                for weather in ("dry", "wet"):
                    state = weather_frames.get(f"rain_{material}-{sample}-{weather}.png", {})
                    native_arguments_valid &= (state.get("rain_columns", 0) > 0 and state.get("snow_columns", -1) == 0
                        and state.get("intensity", 0) >= .99 and state.get("animation_clock") == clocks[sample]
                        and state.get("partial_tick") == 0 and state.get("geometry_visible") == (weather == "wet"))
        game_times = {state.get("actual_game_time") for state in weather_frames.values()}
        native_arguments_valid &= len(game_times) == 1
        pose_values = list(camera_metadata.values())
        same_camera = all(all(abs(value[key] - pose_values[0][key]) < .0001
                             for key in ("x", "y", "z", "yaw", "pitch", "fov")) for value in pose_values)
        samples = {}
        for panel, x in panels.items():
            for sample in range(4):
                samples[panel, sample] = {
                    (material, weather): list(world_crop(f"rain_{material}-{sample}-{weather}.png",
                        scene_point(x, 283.5, 13.0), 30, 32).getdata())
                    for material in ("sky", "white", "black", "gray") for weather in ("dry", "wet")}

        def decode(value, space):
            value /= 255
            return value if space == "raw_rgb" else value / 12.92 if value <= .04045 else ((value + .055) / 1.055) ** 2.4

        def encode(value, space):
            value = max(0, min(1, value))
            return value * 255 if space == "raw_rgb" else (12.92 * value if value <= .0031308 else 1.055 * value ** (1 / 2.4) - .055) * 255

        def calibrated_pixels(data, space):
            for index in range(len(data["white", "dry"])):
                raw = {key: pixels[index] for key, pixels in data.items()}
                if min(raw["white", "dry"][c] - raw["black", "dry"][c] for c in range(3)) < 70:
                    continue
                values = {key: [decode(v, space) for v in color] for key, color in raw.items()}
                transmissions = [(values["white", "wet"][c] - values["black", "wet"][c]) /
                    (values["white", "dry"][c] - values["black", "dry"][c]) for c in range(3)]
                transmission = sorted(transmissions)[1]
                opacity = 1 - transmission
                if not .08 <= opacity <= .95 or max(transmissions) - min(transmissions) > .05:
                    continue
                foreground = [values["black", "wet"][c] - transmission * values["black", "dry"][c] for c in range(3)]
                predicted = {material: [encode(transmission * values[material, "dry"][c] + foreground[c], space)
                              for c in range(3)] for material in ("gray", "sky")}
                native_color = [encode(v / opacity, space) for v in foreground]
                yield raw, predicted, native_color

        # Select the actual framebuffer blend space using an independent native gray
        # material. Neither sky pixels nor the red-rain result influence this choice.
        gray_models = {}
        for space in ("raw_rgb", "linear_srgb"):
            errors = [abs(raw["gray", "wet"][c] - predicted["gray"][c])
                      for data in samples.values() for raw, predicted, _ in calibrated_pixels(data, space) for c in range(3)]
            gray_models[space] = sum(errors) / len(errors) if errors else 1e9
        blend_space = min(gray_models, key=gray_models.get)
        panel_results = {}
        def percentile(values, fraction):
            return sorted(values)[min(len(values) - 1, int((len(values) - 1) * fraction))] if values else 1e9
        for panel in panels:
            errors, red_excesses, native_spreads = [], [], []
            red_pixels = count = 0
            for sample in range(4):
                for raw, predicted, native_color in calibrated_pixels(samples[panel, sample], blend_space):
                    residual = [raw["sky", "wet"][c] - predicted["sky"][c] for c in range(3)]
                    errors.extend(abs(v) for v in residual)
                    red_excess = residual[0] - max(residual[1:])
                    red_excesses.append(red_excess)
                    red_pixels += residual[0] > 10 and red_excess > 8
                    native_spreads.append(max(native_color) - min(native_color))
                    count += 1
            mae = sum(errors) / len(errors) if errors else 1e9
            spread = sum(native_spreads) / len(native_spreads) if native_spreads else 1e9
            red_fraction = red_pixels / count if count else 1
            red_p95 = percentile(red_excesses, .95)
            panel_results[panel] = {"strong_native_rain_pixels": count,
                "rain_foreground_mean_rgb_error": round(mae, 3), "native_rain_mean_channel_spread": round(spread, 3),
                "red_excess_p95": round(red_p95, 3), "red_pixel_fraction": round(red_fraction, 5),
                "passed": count >= 80 and mae < 3 and red_p95 < 6 and red_fraction <= .01}
        animation_changes = []
        for sample in range(1, 4):
            animation_changes.append(sum(max(abs(a[c] - b[c]) for c in range(3)) >= 3
                for panel in panels for a, b in zip(samples[panel, 0]["white", "wet"], samples[panel, sample]["white", "wet"])))
        checks = {"native_rain_only_no_snow": bool(native_arguments_valid), "identical_camera_all_captures": same_camera,
            "independent_gray_opacity_reference_matches": gray_models[blend_space] < 1.5,
            "four_distinct_native_rain_animation_frames": all(count >= 20 for count in animation_changes),
            "all_four_sky_types_preserve_native_rain": all(value["passed"] for value in panel_results.values())}
        passed = all(checks.values())
        report = {"passed": passed, "variant": renderer_key, "tested_server_jar": str(SOURCE_JAR),
            "tested_artifact_sha256": TESTED_ARTIFACT_HASH, "tested_compat_jar": str(COMPAT_JAR) if COMPAT_JAR else None,
            "tested_compat_sha256": TESTED_COMPAT_HASH, "tested_compat_version": compat_metadata.get("version"),
            "cloned_client_mods": private_mod_copies and [{"name": source.name, "sha256": hashlib.sha256(source.read_bytes()).hexdigest()} for source, _ in private_mod_copies],
            "scene_y_offset": SCENE_Y_OFFSET, "server_fixture": server_result,
            "rain_blend_space": blend_space, "independent_gray_reference_mean_rgb_error": {key: round(value, 3) for key, value in gray_models.items()},
            "native_rain_color_note": rain_color_note, "native_rain_texture_reference": rain_texture_reference,
            "native_rain_animation_changed_pixels": animation_changes, "sky_panels": panel_results,
            "capture_counts": {"measured": len(capture_names), "preserved": len(images)},
            "framebuffer_captures": images, "checks": checks}
        REPORT.parent.mkdir(parents=True, exist_ok=True)
        REPORT.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
        print(json.dumps({"passed": passed, "report": str(REPORT), "checks": checks, "sky_panels": panel_results}, indent=2))
        test_succeeded = passed
        raise SystemExit(0 if passed else 2)

    # Verify the rendered End panel against the native source image and
    # SkyRenderer's six rotated quads, independently from the post shader.
    with zipfile.ZipFile(Path.home() / ".gradle/caches/fabric-loom/26.3/minecraft-merged.jar") as native:
        end_texture = Image.open(io.BytesIO(native.read("assets/minecraft/textures/environment/end_sky.png"))).convert("RGB")

    def native_end_panel_delta(capture_name):
        frame = rgb(capture_name)
        camera = camera_metadata[capture_name]
        yaw, pitch = math.radians(camera["yaw"]), math.radians(camera["pitch"])
        forward = (-math.sin(yaw) * math.cos(pitch), -math.sin(pitch), math.cos(yaw) * math.cos(pitch))
        right = (-math.cos(yaw), 0.0, -math.sin(yaw))
        up = (-math.sin(yaw) * math.sin(pitch), math.cos(pitch), math.cos(yaw) * math.sin(pitch))
        focal = frame.height / (2 * math.tan(math.radians(camera["fov"]) / 2))
        center = project_world(capture_name, scene_point(12.5, 283.5, 13.0))
        errors, expected_values, actual_values = [], [], []
        for y in range(round(center[1])-24, round(center[1])+24):
            for x in range(round(center[0])-24, round(center[0])+24):
                screen_x = (x + .5 - frame.width / 2) / focal
                screen_y = (frame.height / 2 - y - .5) / focal
                ray = tuple(forward[i] + right[i] * screen_x + up[i] * screen_y for i in range(3))
                a, b, c = ray
                if abs(b) >= abs(a) and abs(b) >= abs(c):
                    local = ray if b < 0 else (a,-b,-c)
                elif abs(c) >= abs(a):
                    local = (a,c,-b) if c < 0 else (a,-c,b)
                else:
                    local = (b,-a,c) if a > 0 else (-b,a,c)
                u, v = ((local[0] / -local[1] + 1)*8)%1, ((local[2] / -local[1] + 1)*8)%1
                source = end_texture.getpixel((int(u*end_texture.width),int(v*end_texture.height)))
                expected = tuple(round(value*40/255) for value in source)
                actual = frame.getpixel((x,y))
                errors.extend(abs(expected[i]-actual[i]) for i in range(3))
                expected_values.append(sum(expected)); actual_values.append(sum(actual))
        return {"mean_rgb_delta": round(sum(errors)/len(errors),3),
                "expected_luma_range": max(expected_values)-min(expected_values),
                "actual_luma_range": max(actual_values)-min(actual_values)}

    end_panels = {name: native_end_panel_delta(name) for name in ("day-pack.png", "night-pack.png")}
    end_native_frame_match = {
        name: rgb_delta(world_crop(name, scene_point(12.5, 283.5, 13.0), 24),
                        world_crop("sky-reference-end.png", scene_point(12.5, 283.5, 13.0), 24))
        for name in ("day-pack.png", "night-pack.png")
    }
    end_panels_match = all(values["mean_rgb_delta"] < 3 and values["actual_luma_range"] > 3
                           for values in end_panels.values()) and max(end_native_frame_match.values()) < 2

    day_point = scene_point(6.5, 283.5, 13.0)
    night_point = scene_point(8.5, 283.5, 13.0)
    current_sky_point = scene_point(4.5 if CLOUDS_TEST else 10.5, 283.5, 13.0)
    # This point projects between the day/night lower panels without grazing
    # either panel edge; the dirt backing row is present at x=7,z=15.
    ordinary_point = scene_point(7.25, 278.5, 15.0)
    # Sample the exposed backing dirt row opposite the current-sky panels:
    # cloud scenes place those at x=4, while legacy scenes place them at x=10.
    terrain_point = scene_point(10.5 if CLOUDS_TEST else 4.5, 278.5, 15.0)
    # A 60x64 interior crop covers most of each visible panel front face.
    panel_crop = lambda name, point: world_crop(name, point, 30, 32)
    day_panel = panel_crop("day-pack.png", day_point)
    night_panel = panel_crop("day-pack.png", night_point)
    night_native_opposite = panel_crop("sky-reference-night.png", night_point)
    panel_clock_match = {
        "day_block_at_06000_vs_native_06000": rgb_delta(day_panel,
            panel_crop("sky-reference-day.png", day_point)),
        "night_block_at_06000_vs_native_18000": rgb_delta(night_panel, night_native_opposite),
        "day_block_at_18000_vs_native_06000": rgb_delta(
            panel_crop("night-pack.png", day_point), panel_crop("sky-reference-day.png", day_point)),
        "night_block_at_18000_vs_native_18000": rgb_delta(
            panel_crop("night-pack.png", night_point), panel_crop("sky-reference-night.png", night_point)),
    }
    current_sky_clock_match = {
        "current_block_at_06000_vs_native_06000": rgb_delta(
            panel_crop("day-pack.png", current_sky_point), panel_crop("sky-reference-day.png", current_sky_point)),
        "current_block_at_18000_vs_native_18000": rgb_delta(
            panel_crop("night-pack.png", current_sky_point), panel_crop("sky-reference-night.png", current_sky_point)),
    }
    day_pack = rgb("day-pack.png")
    night_pack = rgb("night-pack.png")
    # Adjacent native/pack frames have identical geometry. Later sky-only
    # reference frames remove panels and can change terrain shading.
    ordinary = {
        "day_reference_vs_pack_red_concrete_crop": rgb_delta(
            world_crop("day-native.png", ordinary_point, 14), world_crop("day-pack.png", ordinary_point, 14)),
        "night_reference_vs_pack_red_concrete_crop": rgb_delta(
            world_crop("night-native.png", ordinary_point, 14), world_crop("night-pack.png", ordinary_point, 14)),
        "day_reference_vs_pack_terrain_crop": rgb_delta(
            world_crop("day-native.png", terrain_point, 14), world_crop("day-pack.png", terrain_point, 14)),
        "night_reference_vs_pack_terrain_crop": rgb_delta(
            world_crop("night-native.png", terrain_point, 14), world_crop("night-pack.png", terrain_point, 14)),
    }
    orbit_stability = {
        "day_pack_vs_same_direction_return_crop": rgb_delta(
            panel_crop("day-pack.png", night_point), panel_crop("day-orbit-7.png", night_point)),
        "night_pack_vs_same_direction_return_crop": rgb_delta(
            panel_crop("night-pack.png", night_point), panel_crop("night-orbit-7.png", night_point)),
    }

    def star_signal_pixels(image):
        luminance = image.convert("L")
        local_background = luminance.filter(ImageFilter.MedianFilter(3))
        contrast = ImageChops.difference(luminance, local_background)
        return sum(1 for value, delta in zip(luminance.getdata(), contrast.getdata())
                   if value >= 8 and delta >= 2)

    star_count = star_signal_pixels(night_panel)
    native_star_count = star_signal_pixels(night_native_opposite)
    star_signal_matches = native_star_count >= 1 and star_count >= max(1, math.ceil(native_star_count * 0.4))
    cloud_pixels = cloud_edges = 0
    if CLOUDS_TEST:
        cloud_reference = panel_crop("sky-reference-day.png", night_point)
        gray = cloud_reference.convert("L")
        # A median filter preserves straight cloud edges, so measure an actual
        # interior gradient rather than counting only texture/dither noise.
        cloud_edges = sum(1 for y in range(1, gray.height) for x in range(1, gray.width)
                          if gray.getpixel((x,y)) >= 100 and max(
                              abs(gray.getpixel((x,y))-gray.getpixel((x-1,y))),
                              abs(gray.getpixel((x,y))-gray.getpixel((x,y-1)))) >= 7)
        cloud_pixels = sum(1 for red, green, blue in cloud_reference.getdata()
                           if min(red, green, blue) >= 150 and max(red, green, blue) - min(red, green, blue) <= 35)
    cloud_layer_visible = not CLOUDS_TEST or CLOUD_STATUS == "off" or (
        client.get("cloud_status_matches_requested") is True and cloud_pixels >= 20 and cloud_edges >= 8)

    def cloud_alignment(actual, reference):
        def masks(image):
            gray = image.convert("L")
            bright = Image.new("L", image.size)
            bright.putdata([255 if min(pixel) >= 130 and max(pixel) - min(pixel) <= 45 else 0
                            for pixel in image.getdata()])
            edge = Image.new("L", image.size)
            for y in range(1, gray.height):
                for x in range(1, gray.width):
                    value = gray.getpixel((x, y))
                    if value >= 100 and max(abs(value-gray.getpixel((x-1, y))),
                                            abs(value-gray.getpixel((x, y-1)))) >= 7:
                        edge.putpixel((x, y), 255)
            return bright, edge
        actual_bright, actual_edge = masks(actual)
        reference_bright, reference_edge = masks(reference)
        ab, rb = list(actual_bright.getdata()), list(reference_bright.getdata())
        union = sum(bool(a or b) for a, b in zip(ab, rb))
        intersection = sum(bool(a and b) for a, b in zip(ab, rb))
        reference_edges = list(reference_edge.getdata())
        expanded = list(actual_edge.filter(ImageFilter.MaxFilter(3)).getdata())
        edge_count = sum(bool(value) for value in reference_edges)
        edge_hits = sum(bool(a and b) for a, b in zip(reference_edges, expanded))
        return {"mean_rgb_delta": rgb_delta(actual, reference),
                "reference_cloud_pixels": sum(bool(value) for value in rb),
                "reference_edge_pixels": edge_count,
                "cloud_mask_iou": round(intersection / union, 4) if union else 1.0,
                "edge_recall_within_one_pixel": round(edge_hits / edge_count, 4) if edge_count else 1.0}

    cloud_alignment_metrics = {}
    cloud_positions_match = True
    if CLOUDS_TEST and CLOUD_STATUS != "off":
        for label, frame, point in (("day_panel_current_clock", "day-pack.png", day_point),
                                    ("day_panel_opposite_clock", "night-pack.png", day_point),
                                    ("current_panel_current_clock", "day-pack.png", current_sky_point)):
            cloud_alignment_metrics[label] = cloud_alignment(panel_crop(frame, point),
                                                              panel_crop("sky-reference-day.png", point))
        for metric in cloud_alignment_metrics.values():
            if metric["reference_edge_pixels"] >= 8:
                cloud_positions_match &= metric["edge_recall_within_one_pixel"] >= 0.85
            if metric["reference_cloud_pixels"] >= 20:
                cloud_positions_match &= metric["cloud_mask_iou"] >= 0.85
        cloud_positions_match &= cloud_alignment_metrics["day_panel_opposite_clock"]["reference_edge_pixels"] >= 8
        cloud_positions_match &= cloud_alignment_metrics["current_panel_current_clock"]["reference_edge_pixels"] >= 8
    panel_match_limit = 3
    orbit_match_limit = 1
    if CLOUDS_TEST:
        nether_night_day_clock_match = nether_night_night_clock_match = nether_night_clock_stability = None
    else:
        nether_night_point = (8.5, 100.5, 13.0)
        overworld_night_point = scene_point(8.5, 283.5, 13.0)
        nether_night_day_clock_match = rgb_delta(
            world_crop("nether-day.png", nether_night_point, 30, 32),
            world_crop("sky-reference-night.png", overworld_night_point, 30, 32))
        nether_night_night_clock_match = rgb_delta(
            world_crop("nether-night.png", nether_night_point, 30, 32),
            world_crop("sky-reference-night.png", overworld_night_point, 30, 32))
        nether_night_clock_stability = rgb_delta(
            world_crop("nether-day.png", nether_night_point, 30, 32),
            world_crop("nether-night.png", nether_night_point, 30, 32))
    if not CLOUDS_TEST:
        nether_current_point = (10.5, 100.5, 13.0)
        nether_current_clock_match = {
            "current_block_in_nether_at_overworld_06000": rgb_delta(
                world_crop("nether-day.png", nether_current_point, 30, 32),
                world_crop("sky-reference-day.png", current_sky_point, 30, 32)),
            "current_block_in_nether_at_overworld_18000": rgb_delta(
                world_crop("nether-night.png", nether_current_point, 30, 32),
                world_crop("sky-reference-night.png", current_sky_point, 30, 32)),
        }
    else:
        nether_current_clock_match = None
    client["captured_frame_count"] = len(all_capture_files)
    client["captures"] = [name for name in client["captures"] if name in PRESERVED_FRAMES]
    if "client" in server_result:
        server_result["client"] = client
    result = {
        "passed": all(value < panel_match_limit for value in panel_clock_match.values())
                   and all(value < panel_match_limit for value in current_sky_clock_match.values())
                   and (CLOUDS_TEST or nether_night_day_clock_match < 5)
                   and (CLOUDS_TEST or nether_night_night_clock_match < 5)
                   and (CLOUDS_TEST or nether_night_clock_stability < 2)
                   and (CLOUDS_TEST or all(value < 5 for value in nether_current_clock_match.values()))
                   and all(value < 1 for value in ordinary.values())
                   and all(value < orbit_match_limit for value in orbit_stability.values())
                   and (CLOUDS_TEST or star_signal_matches) and end_panels_match
                   and cloud_layer_visible
                   and native_cloud_arguments_match and native_camera_height_matches and cloud_positions_match
                   and (not ANGULAR_TEST or shield_row_valid),
        "nexus_skybox": NEXUS_SKYBOX,
        "renderer": "Sodium + Nvidium" if NVIDIUM else "Sodium" if SODIUM else "vanilla",
        "tested_artifact_sha256": TESTED_ARTIFACT_HASH,
        "tested_server_jar": str(SOURCE_JAR),
        "tested_compat_jar": str(COMPAT_JAR) if COMPAT_JAR else None,
        "tested_compat_sha256": TESTED_COMPAT_HASH,
        "tested_compat_version": compat_metadata.get("version"),
        "cloned_client_mods": [{"name": source.name, "sha256": hashlib.sha256(source.read_bytes()).hexdigest()}
                               for source, _ in private_mod_copies],
        "sodium_extra_cloned_into_private_fixture": SODIUM_EXTRA,
        "sodium_extra_cloud_override": {"enabled": CLOUD_HEIGHT_OVERRIDE is not None, "height": CLOUD_HEIGHT_OVERRIDE},
        "voxy": VOXY,
        "end_panels_native_panorama_comparison": end_panels,
        "end_panels_native_rendered_backdrop_mean_rgb_delta": end_native_frame_match,
        "server_fixture": server_result,
        "private_client": client,
        "panel_native_opposite_clock_mean_rgb_delta": panel_clock_match,
        "current_sky_native_clock_mean_rgb_delta": current_sky_clock_match,
        "ordinary_scene_reference_vs_pack_mean_rgb_delta": ordinary,
        "same_direction_orbit_return_panel_mean_rgb_delta": orbit_stability,
        "night_block_local_star_contrast_pixels": star_count,
        "native_opposite_sky_local_star_contrast_pixels": native_star_count,
        "night_block_star_signal_matches_native": None if CLOUDS_TEST else star_signal_matches,
        "cloud_mode": CLOUDS_TEST,
        "native_cloud_neutral_bright_pixels": cloud_pixels,
        "native_cloud_boundary_pixels": cloud_edges,
        "native_cloud_renderer_diagnostics": cloud_diagnostics,
        "cloud_position_alignment": cloud_alignment_metrics,
        "cloud_positions_match_native": cloud_positions_match,
        "cloud_comparison_rgb_mean_limit": panel_match_limit,
        "cloud_comparison_limit_note": ("Cloud mode requires <3 mean RGB, <1 orbit difference, >=0.85 cloud-mask IoU and edge recall "
                                         "where native cloud edges exist. World gameTime is frozen; actual renderer arguments are captured independently."
                                         if CLOUDS_TEST else None),
        "native_cloud_layer_visible": cloud_layer_visible,
        "nether_night_block_6000_vs_native_night_mean_rgb_delta": nether_night_day_clock_match,
        "nether_night_block_18000_vs_native_night_mean_rgb_delta": nether_night_night_clock_match,
        "nether_night_block_6000_vs_18000_mean_rgb_delta": nether_night_clock_stability,
        "current_sky_in_nether_tracks_overworld_clock_mean_rgb_delta": nether_current_clock_match,
        "night_block_star_crop": "60x64 projected front-face interior; 3x3 local-median contrast at day clock",
        "terrain_crop_world_position": {"x": terrain_point[0], "y": terrain_point[1], "z": terrain_point[2],
                                        "description": "exposed back dirt row, clear of lower sky panels"},
        "preserved_captures_directory": "validation",
        "captured_frame_count": len(all_capture_files),
        "discarded_frame_count": len(all_capture_files) - len(images),
        "framebuffer_captures": images,
        "angular_test_mode": test_key,
        "angular_angle_raw_packet_rows": angle_rows,
        "angular_angle_packet_rows_all_valid": shield_row_valid if ANGULAR_TEST else None,
        "assertions": {
            "day_night_blocks_match_native_sky_at_clock_plus_12000": max(panel_clock_match.values()) < panel_match_limit,
            "ordinary_scene_crop_unchanged_by_pack_graph": max(ordinary.values()) < 1,
            "return_direction_has_no_visible_flicker_or_tearing": max(orbit_stability.values()) < orbit_match_limit,
            "opposite_clock_night_stars_visible": None if CLOUDS_TEST else star_signal_matches,
            "fancy_native_cloud_layer_visible": cloud_layer_visible if CLOUDS_TEST else None,
            "actual_native_cloud_arguments_match_requested_override": native_cloud_arguments_match if CLOUDS_TEST else None,
            "native_camera_height_matches_captured_frame": native_camera_height_matches if CLOUDS_TEST else None,
            "current_and_opposite_cloud_positions_match_native": cloud_positions_match if CLOUDS_TEST else None,
            "nether_night_block_matches_night_at_both_overworld_times":
                None if CLOUDS_TEST else nether_night_day_clock_match < 5 and nether_night_night_clock_match < 5,
            "nether_night_block_is_clock_stable": None if CLOUDS_TEST else nether_night_clock_stability < 2,
            "end_sky_panels_match_native_world_ray_panorama": end_panels_match,
            "angular_angle_packet_rows_valid": shield_row_valid if ANGULAR_TEST else None,
        },
    }
    REPORT.parent.mkdir(parents=True, exist_ok=True)
    REPORT.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"passed": result["passed"], "report": str(REPORT), "captures": len(capture_names), "preserved_captures": len(images),
                      "renderer": result["renderer"], "panel_match": panel_clock_match, "stars": star_count}))
    if not result["passed"]:
        raise SystemExit(2)
    test_succeeded = True
finally:
    if server is not None and server.poll() is None:
        try:
            server.communicate(b"stop\n", timeout=100)
        except Exception:
            server.terminate()
            server.wait(timeout=20)
    if not test_succeeded:
        try:
            failure = sys.exc_info()[1]
            def read_json_or_none(path):
                try:
                    return json.loads(path.read_text(encoding="utf-8")) if path.exists() else None
                except (OSError, json.JSONDecodeError):
                    return None
            def tail_or_empty(path, line_count=80, char_count=10000):
                try:
                    lines = path.read_text(encoding="utf-8", errors="replace").splitlines()[-line_count:]
                    return "\n".join(lines)[-char_count:]
                except OSError:
                    return ""
            failure_captures = {}
            for name in PRESERVED_FRAMES:
                capture = client_game / "screenshots" / name
                if capture.is_file() and capture.stat().st_mtime >= started:
                    destination = ROOT / "validation" / f"sky-block-{renderer_key}-{name}"
                    if not destination.exists() or destination.stat().st_mtime < started:
                        shutil.copyfile(capture, destination)
                    failure_captures[name] = destination.name
            failure_payload = {
                "passed": False,
                "variant": renderer_key,
                "tested_artifact_sha256": TESTED_ARTIFACT_HASH,
                "tested_compat_sha256": TESTED_COMPAT_HASH,
                "sodium_extra": SODIUM_EXTRA,
                "scene_y_offset": SCENE_Y_OFFSET,
                "requested_cloud_status": CLOUD_STATUS,
                "framebuffer_captures": failure_captures,
                "error": f"{type(failure).__name__}: {failure}" if failure is not None else "test ended before success",
                "phase": read_json_or_none(WORK / "phase.json"),
                "command": tail_or_empty(WORK / "command.txt", 1, 200),
                "server_result": read_json_or_none(WORK / "server-result.json"),
                "client_result": read_json_or_none(WORK / "client-result.json"),
                "celestial_wait": read_json_or_none(WORK / "celestial-wait.json"),
                "server_exit_code": server.returncode if server is not None else None,
                "server_log_tail": tail_or_empty(server_log),
                "client_log_tail": tail_or_empty(W / "sky-block-visual-client.log", 60),
            }
            FAILURE_REPORT.parent.mkdir(parents=True, exist_ok=True)
            FAILURE_REPORT.write_text(json.dumps(failure_payload, indent=2) + "\n", encoding="utf-8")
            print(f"sky block fixture failure report: {FAILURE_REPORT}", file=sys.stderr)
        except Exception as report_error:
            print(f"failed to preserve sky fixture diagnostics: {report_error}", file=sys.stderr)
    else:
        FAILURE_REPORT.unlink(missing_ok=True)
    MAIN.write_bytes(original_mod)
    cleanup_nexus_sky_fixture()
    for path, original in private_config_originals.items():
        if original is None:
            path.unlink(missing_ok=True)
        else:
            path.write_bytes(original)
    for name in all_capture_files:
        generated_frame = (client_game / "screenshots" / name).resolve()
        if not generated_frame.is_relative_to(ROOT.resolve()):
            raise AssertionError(f"capture cleanup escaped workspace: {generated_frame}")
        generated_frame.unlink(missing_ok=True)
    (WORK / "celestial-wait.json").unlink(missing_ok=True)
    for path in GENERATED:
        clear_generated(path)
    if private_mod_dir.is_dir() and not any(private_mod_dir.iterdir()):
        private_mod_dir.rmdir()
    for name in ("phase.json", "phase.json.tmp", "command.txt", "command.txt.tmp", "result.json",
                 "result.json.tmp", "server-result.json", "server-result.json.tmp", "client-result.json"):
        (WORK / name).unlink(missing_ok=True)
