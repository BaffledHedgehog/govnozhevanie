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
SKY_PACKET_BYTES = 83
SKY_PACKET_PIXELS = 116
SHIELD_TEST = "--shield" in sys.argv
MAP_TEST = "--map" in sys.argv
CLOUDS_TEST = "--clouds" in sys.argv
if sum((SHIELD_TEST, MAP_TEST, CLOUDS_TEST)) > 1:
    raise ValueError("choose only one of --shield, --map or --clouds")
ANGULAR_TEST = SHIELD_TEST or MAP_TEST
SCENE_Y_OFFSET = -100 if CLOUDS_TEST else 0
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
    if path.is_dir():
        for child in path.rglob("*"):
            if child.is_file():
                child.unlink(missing_ok=True)
    else:
        path.unlink(missing_ok=True)


for path in GENERATED:
    clear_generated(path)

helper = {"__file__": str(W / "run_scanner_map_render.py")}
prefix = (W / "run_scanner_map_render.py").read_text(encoding="utf-8").split("server_classpath =", 1)[0]
exec(prefix, helper)
compile_probe = helper["compile_probe"]

server_classpath = (ROOT / "build/libs/govnoshevanie2-0.1.0.jar").as_posix() + ";" + \
    (ROOT / ".tools/scanner-beam-check/factory-render-server.args").read_text(
        encoding="utf-8").splitlines()[3].strip('"')
fixture = compile_probe(FIXTURE_ID, [ROOT / "scripts/java/SkyBlockVisualFixture.java"], server_classpath,
                        "dev.govnoshevanie2.SkyBlockVisualFixture", "server")
client_classpath = (T / "classpath.txt").read_text(encoding="utf-8").strip() + ";" + ";".join(
    path.as_posix() for path in (W / "scanner-map-client-api").glob("*.jar"))
client_probe = compile_probe(CLIENT_ID,
    [ROOT / "scripts/java/SkyBlockClientProbe.java",
     ROOT / "scripts/java/PhantomSkySoundCaptureMixin.java",
     ROOT / "scripts/java/PhantomSkySoundEvents.java",
     ROOT / "scripts/java/probe/OrdinarySkyFrameCapture.java",
     ROOT / "scripts/java/probe/SkyBlockClientState.java",
     ROOT / "scripts/java/probe/SkyBlockEndReferenceMixin.java",
     ROOT / "scripts/java/probe/OrdinarySkyRenderCaptureMixin.java"],
    client_classpath, "SkyBlockClientProbe", "client", "sky-block-client.mixins.json")

launch = (T / "launch.py").read_text(encoding="utf-8")
launch = launch.replace("GV2RenderTest", "GV2SkyBlocks")
launch = launch.replace("127.0.0.1:25565", f"127.0.0.1:{PORT}")
launch = launch.replace("'-Xmx2G'", "'-Xmx1200M'")
launch = launch.replace("fov:1.0", "fov:0.0")
launch = launch.replace("mods = []", "mods = [" + repr(str(client_probe)) + "]", 1)
client_properties = ["-Dgv2.skyBlockWork=" + str(WORK)]
if SHIELD_TEST:
    client_properties.append("-Dgv2.skyBlockShield=true")
if MAP_TEST:
    client_properties.append("-Dgv2.skyBlockMap=true")
if CLOUDS_TEST:
    client_properties.append("-Dgv2.skyBlockClouds=true")
launch = launch.replace("'-XX:ActiveProcessorCount=2',",
    "'-XX:ActiveProcessorCount=2', " + ", ".join(repr(value) for value in client_properties) + ",", 1)
launch = launch.replace("args = [", "import sys\nsys.path.insert(0,str(project/'scripts'))\n"
    "from client_process import run_client\nargs = [", 1)
launch = launch.replace("'client-console.log'", "'sky-block-visual-client.log'")
launch = launch.replace("subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)",
    "run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT, timeout=250)")
launch_path = W / "launch_sky_block_visual.py"
launch_path.write_text(launch, encoding="utf-8")

NVIDIUM = "--nvidium" in sys.argv
SODIUM = "--sodium" in sys.argv or NVIDIUM
renderer_key = "nvidium" if NVIDIUM else "sodium" if SODIUM else "vanilla"
test_key = "shield" if SHIELD_TEST else "map" if MAP_TEST else "clouds" if CLOUDS_TEST else None
if test_key:
    renderer_key += "-" + test_key
    REPORT = ROOT / f"validation/sky-block-client-{renderer_key}.json"
elif NVIDIUM:
    REPORT = ROOT / "validation/sky-block-client-nvidium.json"
elif SODIUM:
    REPORT = ROOT / "validation/sky-block-client-sodium.json"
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

WORK.mkdir(parents=True, exist_ok=True)
for name in ("phase.json", "phase.json.tmp", "command.txt", "command.txt.tmp", "result.json",
             "result.json.tmp", "server-result.json", "server-result.json.tmp", "client-result.json"):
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
for name in all_capture_files:
    (client_game / "screenshots" / name).unlink(missing_ok=True)

with socket.socket() as check:
    try:
        check.bind(("0.0.0.0", PORT))
    except OSError as error:
        raise RuntimeError(f"port {PORT} is busy") from error

TESTED_ARTIFACT_HASH = hashlib.sha256((ROOT / "build/libs/govnoshevanie2-0.1.0.jar").read_bytes()).hexdigest()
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
    shutil.copyfile(ROOT / "build/libs/govnoshevanie2-0.1.0.jar", MAIN)
    with server_log.open("w", encoding="utf-8") as output:
        server = subprocess.Popen([
            str(J / "java.exe"), "-Xms256m", "-Xmx2G", "-XX:ActiveProcessorCount=2",
            "-Dgv2.skyBlockWork=" + str(WORK),
            *(["-Dgv2.skyBlockShield=true"] if SHIELD_TEST else []),
            *(["-Dgv2.skyBlockMap=true"] if MAP_TEST else []),
            *(["-Dgv2.skyBlockClouds=true"] if CLOUDS_TEST else []),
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

    camera_metadata = client.get("camera_metadata")
    if not camera_metadata or len(camera_metadata) != len(capture_names) + (ANGLE_COUNT if ANGULAR_TEST else 0):
        raise AssertionError("client report lacks per-capture camera metadata")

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
    current_sky_point = scene_point(10.5, 283.5, 13.0)
    # This point projects between the day/night lower panels without grazing
    # either panel edge; the dirt backing row is present at x=7,z=15.
    ordinary_point = scene_point(7.25, 278.5, 15.0)
    # Keep the ray left of the lower day panel at x=6 while sampling the exposed back dirt row.
    terrain_point = scene_point(4.5, 278.5, 15.0)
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
    cloud_layer_visible = not CLOUDS_TEST or (
        client.get("cloud_status_fancy") is True and cloud_pixels >= 20 and cloud_edges >= 8)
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
                   and (not ANGULAR_TEST or shield_row_valid),
        "renderer": "Sodium + Nvidium" if NVIDIUM else "Sodium" if SODIUM else "vanilla",
        "tested_artifact_sha256": TESTED_ARTIFACT_HASH,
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
        "cloud_comparison_rgb_mean_limit": panel_match_limit,
        "cloud_comparison_limit_note": ("Cloud mode allows <5 mean RGB and <5 orbit difference for cloud animation/compositing; "
                                         "world gameTime is frozen. The star signal check is skipped because cloud edges/dithering trigger it."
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
            failure_payload = {
                "passed": False,
                "variant": renderer_key,
                "error": f"{type(failure).__name__}: {failure}" if failure is not None else "test ended before success",
                "phase": read_json_or_none(WORK / "phase.json"),
                "command": tail_or_empty(WORK / "command.txt", 1, 200),
                "server_result": read_json_or_none(WORK / "server-result.json"),
                "client_result": read_json_or_none(WORK / "client-result.json"),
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
    for name in all_capture_files:
        generated_frame = (client_game / "screenshots" / name).resolve()
        if not generated_frame.is_relative_to(ROOT.resolve()):
            raise AssertionError(f"capture cleanup escaped workspace: {generated_frame}")
        generated_frame.unlink(missing_ok=True)
    for path in GENERATED:
        clear_generated(path)
    for name in ("phase.json", "phase.json.tmp", "command.txt", "command.txt.tmp", "result.json",
                 "result.json.tmp", "server-result.json", "server-result.json.tmp", "client-result.json"):
        (WORK / name).unlink(missing_ok=True)
