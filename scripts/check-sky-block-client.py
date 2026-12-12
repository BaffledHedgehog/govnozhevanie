"""Run isolated vanilla-client framebuffer checks for day/night sky blocks."""

from __future__ import annotations

import json
import io
import hashlib
import math
import shutil
import socket
import subprocess
import sys
import time
import zipfile
from pathlib import Path

from PIL import Image, ImageChops, ImageFilter, ImageStat

ROOT = Path(__file__).resolve().parents[1]
W = ROOT / ".tools/ronin-check"
S = ROOT / ".tools/scanner-beam-check/server"
T = ROOT / ".tools/scope-render-client"
J = ROOT / ".tools/jdk-25.0.5+8/bin"
WORK = W / "sky-block-visual"
PORT = 25577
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
launch = launch.replace("'-XX:ActiveProcessorCount=2',",
    "'-XX:ActiveProcessorCount=2', " + repr("-Dgv2.skyBlockWork=" + str(WORK)) + ",", 1)
launch = launch.replace("args = [", "import sys\nsys.path.insert(0,str(project/'scripts'))\n"
    "from client_process import run_client\nargs = [", 1)
launch = launch.replace("'client-console.log'", "'sky-block-visual-client.log'")
launch = launch.replace("subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)",
    "run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT, timeout=250)")
launch_path = W / "launch_sky_block_visual.py"
launch_path.write_text(launch, encoding="utf-8")

SODIUM = "--sodium" in sys.argv
if SODIUM:
    REPORT = ROOT / "validation/sky-block-client-sodium.json"
PRESERVED_FRAMES = {"day-pack.png", "sky-reference-end.png"}

WORK.mkdir(parents=True, exist_ok=True)
for name in ("phase.json", "phase.json.tmp", "command.txt", "command.txt.tmp", "result.json",
             "result.json.tmp", "server-result.json", "server-result.json.tmp", "client-result.json"):
    (WORK / name).unlink(missing_ok=True)
client_game = W / "game"
capture_names = [f"{stem}-{suffix}.png" for stem in ("day", "night")
                 for suffix in ("native", "pack", *(f"orbit-{i}" for i in range(8)))]
capture_names += ["sky-reference-day.png", "sky-reference-night.png", "sky-reference-end.png"]
for name in capture_names:
    (client_game / "screenshots" / name).unlink(missing_ok=True)

with socket.socket() as check:
    if check.connect_ex(("127.0.0.1", PORT)) == 0:
        raise RuntimeError(f"port {PORT} is busy")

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
try:
    shutil.copyfile(ROOT / "build/libs/govnoshevanie2-0.1.0.jar", MAIN)
    with server_log.open("w", encoding="utf-8") as output:
        server = subprocess.Popen([
            str(J / "java.exe"), "-Xms256m", "-Xmx2G", "-XX:ActiveProcessorCount=2",
            "-Dgv2.skyBlockWork=" + str(WORK), "-Dfabric.addMods=" + str(fixture),
            "-Dfabric.debug.disableModIds=" + ",".join(disabled),
            "-jar", "fabric-server-launch.jar", "nogui"],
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

    renderer_args = ["--no-nvidium"] if SODIUM else ["--vanilla-renderer"]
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
    images = {}
    for name in capture_names:
        image = client_game / "screenshots" / name
        if not image.exists() or image.stat().st_mtime < started:
            raise RuntimeError(f"missing current framebuffer capture: {image}")
        destination = ROOT / "validation" / (("sky-block-sodium-" if SODIUM else "sky-block-") + name)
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
    if not camera_metadata or len(camera_metadata) != len(capture_names):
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
        center = project_world(capture_name, (12.5, 283.5, 13.0))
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
        name: rgb_delta(world_crop(name, (12.5, 283.5, 13.0), 24),
                        world_crop("sky-reference-end.png", (12.5, 283.5, 13.0), 24))
        for name in ("day-pack.png", "night-pack.png")
    }
    end_panels_match = all(values["mean_rgb_delta"] < 3 and values["actual_luma_range"] > 3
                           for values in end_panels.values()) and max(end_native_frame_match.values()) < 2

    day_point = (6.5, 283.5, 13.0)
    night_point = (8.5, 283.5, 13.0)
    ordinary_point = (10.5, 283.5, 13.0)
    # Keep the ray left of the lower day panel at x=6 while sampling the exposed back dirt row.
    terrain_point = (4.5, 278.5, 15.0)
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
    day_pack = rgb("day-pack.png")
    night_pack = rgb("night-pack.png")
    ordinary = {
        "day_reference_vs_pack_red_concrete_crop": rgb_delta(
            world_crop("sky-reference-day.png", ordinary_point, 14), world_crop("day-pack.png", ordinary_point, 14)),
        "night_reference_vs_pack_red_concrete_crop": rgb_delta(
            world_crop("sky-reference-night.png", ordinary_point, 14), world_crop("night-pack.png", ordinary_point, 14)),
        "day_reference_vs_pack_terrain_crop": rgb_delta(
            world_crop("sky-reference-day.png", terrain_point, 14), world_crop("day-pack.png", terrain_point, 14)),
        "night_reference_vs_pack_terrain_crop": rgb_delta(
            world_crop("sky-reference-night.png", terrain_point, 14), world_crop("night-pack.png", terrain_point, 14)),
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
    client["captured_frame_count"] = len(client["captures"])
    client["captures"] = [name for name in client["captures"] if name in PRESERVED_FRAMES]
    if "client" in server_result:
        server_result["client"] = client
    result = {
        "passed": all(value < 3 for value in panel_clock_match.values())
                   and all(value < 1 for value in ordinary.values())
                   and all(value < 1 for value in orbit_stability.values())
                   and star_signal_matches and end_panels_match,
        "renderer": "Sodium" if SODIUM else "vanilla",
        "tested_artifact_sha256": TESTED_ARTIFACT_HASH,
        "end_panels_native_panorama_comparison": end_panels,
        "end_panels_native_rendered_backdrop_mean_rgb_delta": end_native_frame_match,
        "server_fixture": server_result,
        "private_client": client,
        "panel_native_opposite_clock_mean_rgb_delta": panel_clock_match,
        "ordinary_scene_reference_vs_pack_mean_rgb_delta": ordinary,
        "same_direction_orbit_return_panel_mean_rgb_delta": orbit_stability,
        "night_block_local_star_contrast_pixels": star_count,
        "native_opposite_sky_local_star_contrast_pixels": native_star_count,
        "night_block_star_signal_matches_native": star_signal_matches,
        "night_block_star_crop": "60x64 projected front-face interior; 3x3 local-median contrast at day clock",
        "terrain_crop_world_position": {"x": terrain_point[0], "y": terrain_point[1], "z": terrain_point[2],
                                        "description": "exposed back dirt row, clear of lower sky panels"},
        "preserved_captures_directory": "validation",
        "captured_frame_count": len(capture_names),
        "discarded_frame_count": len(capture_names) - len(images),
        "framebuffer_captures": images,
        "assertions": {
            "day_night_blocks_match_native_sky_at_clock_plus_12000": max(panel_clock_match.values()) < 3,
            "ordinary_scene_crop_unchanged_by_pack_graph": max(ordinary.values()) < 1,
            "return_direction_has_no_visible_flicker_or_tearing": max(orbit_stability.values()) < 1,
            "opposite_clock_night_stars_visible": star_signal_matches,
            "end_sky_panels_match_native_world_ray_panorama": end_panels_match,
        },
    }
    REPORT.parent.mkdir(parents=True, exist_ok=True)
    REPORT.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"passed": result["passed"], "report": str(REPORT), "captures": len(capture_names), "preserved_captures": len(images),
                      "renderer": result["renderer"], "panel_match": panel_clock_match, "stars": star_count}))
    if not result["passed"]:
        raise SystemExit(2)
finally:
    if server is not None and server.poll() is None:
        try:
            server.communicate(b"stop\n", timeout=100)
        except Exception:
            server.terminate()
            server.wait(timeout=20)
    MAIN.write_bytes(original_mod)
    for name in capture_names:
        generated_frame = (client_game / "screenshots" / name).resolve()
        if not generated_frame.is_relative_to(ROOT.resolve()):
            raise AssertionError(f"capture cleanup escaped workspace: {generated_frame}")
        generated_frame.unlink(missing_ok=True)
    for path in GENERATED:
        clear_generated(path)
    for name in ("phase.json", "phase.json.tmp", "command.txt", "command.txt.tmp", "result.json",
                 "result.json.tmp", "server-result.json", "server-result.json.tmp", "client-result.json"):
        (WORK / name).unlink(missing_ok=True)
