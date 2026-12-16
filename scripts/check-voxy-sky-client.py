"""Bounded real-client Voxy LOD rendering and resource-reload regression."""

from __future__ import annotations

import hashlib
import json
import math
import os
import shutil
import socket
import subprocess
import sys
import time
import zipfile
from pathlib import Path

from PIL import Image, ImageChops, ImageStat

ROOT = Path(__file__).resolve().parents[1]
W = ROOT / ".tools/ronin-check"
S = ROOT / ".tools/scanner-beam-check/server"
T = ROOT / ".tools/scope-render-client"
J = ROOT / ".tools/jdk-25.0.5+8/bin"
INSTANCE_MODS = Path("C:/Users/yarik_temp/AppData/Roaming/FreesmLauncher/instances/26.3/minecraft/mods")
WORK = W / "voxy-sky-client"
CLIENT_GAME = W / "voxy-sky-client-game"
VOXY_JAR = INSTANCE_MODS / "voxy-0.2.20-beta.jar"
COMPAT_JAR = ROOT / "voxy-compat/build/libs/govnoshevanie2-voxy-compat-0.1.0.jar"
MAIN = S / "mods/govnoshevanie2-0.1.0.jar"
USE_NVIDIUM = "--nvidium" in sys.argv
CAPTURE_PREFIX = "voxy-sky-nvidium-" if USE_NVIDIUM else "voxy-sky-"
REPORT = ROOT / ("validation/voxy-sky-client-nvidium.json" if USE_NVIDIUM else "validation/voxy-sky-client.json")
CAPTURE_NAMES = tuple(f"{base}-{when}.png" for base in (
    "voxy-native-day", "voxy-native-night", "voxy-lod-day",
    "voxy-lod-day-after-reload", "voxy-lod-night") for when in ("before", "after"))
PANEL_X = (-72, -24, 24, 72)
PANEL_Z = 252
REFERENCE_X = (-16, -5, 6, 15)
REFERENCE_Z = (60, 62, 56, 51)
PANEL_IDS = ("day", "night", "current", "end")
SKY_PACKET_BYTES = 83
SKY_PACKET_PIXELS = 116

WORK.mkdir(parents=True, exist_ok=True)

with socket.socket() as reservation:
    reservation.bind(("0.0.0.0", 0))
    PORT = reservation.getsockname()[1]


def mod_metadata(path: Path) -> dict:
    with zipfile.ZipFile(path) as archive:
        return json.loads(archive.read("fabric.mod.json"))


if not VOXY_JAR.is_file() or mod_metadata(VOXY_JAR).get("id") != "voxy":
    raise RuntimeError("The isolated client requires the installed Voxy 0.2.20-beta jar")
if not COMPAT_JAR.is_file() or mod_metadata(COMPAT_JAR).get("id") != "govnoshevanie2-voxy-compat":
    raise RuntimeError("Build the authorized Voxy compatibility client module before this check")

helper = {"__file__": str(W / "run_scanner_map_render.py")}
prefix = (W / "run_scanner_map_render.py").read_text(encoding="utf-8").split("server_classpath =", 1)[0]
exec(prefix, helper)
compile_probe = helper["compile_probe"]

server_classpath = (ROOT / "build/libs/govnoshevanie2-0.1.0.jar").as_posix() + ";" + \
    (ROOT / ".tools/scanner-beam-check/factory-render-server.args").read_text(
        encoding="utf-8").splitlines()[3].strip('"')
fixture = compile_probe("voxy_sky_visual_fixture", [ROOT / "scripts/java/VoxySkyVisualFixture.java"],
                        server_classpath, "dev.govnoshevanie2.VoxySkyVisualFixture", "server")

client_api = W / "scanner-map-client-api"
client_api.mkdir(parents=True, exist_ok=True)
fabric_api = next(INSTANCE_MODS.glob("fabric-api-*.jar"))
with zipfile.ZipFile(fabric_api) as bundle:
    for item in bundle.namelist():
        if item.startswith(("META-INF/jars/fabric-api-base-", "META-INF/jars/fabric-lifecycle-events-v1-")) \
                and item.endswith(".jar"):
            target = client_api / Path(item).name
            if not target.exists():
                target.write_bytes(bundle.read(item))
client_classpath = (T / "classpath.txt").read_text(encoding="utf-8").strip() + ";" + ";".join(
    path.as_posix() for path in client_api.glob("*.jar"))
client_probe = compile_probe("voxy_sky_client_probe",
    [ROOT / "scripts/java/VoxySkyClientProbe.java",
     ROOT / "scripts/java/probe/OrdinarySkyFrameCapture.java",
     ROOT / "scripts/java/probe/OrdinarySkyRenderCaptureMixin.java",
     ROOT / "scripts/java/probe/VoxySparseBiomeEvidence.java",
     ROOT / "scripts/java/probe/VoxySparseBiomeProbeMixin.java"],
    client_classpath, "dev.govnoshevanie2.VoxySkyClientProbe", "client", "voxy-sky-client.mixins.json")

for path in (WORK / "phase.json", WORK / "phase.json.tmp", WORK / "command.txt", WORK / "command.txt.tmp",
             WORK / "client-result.json", WORK / "server-result.json"):
    path.unlink(missing_ok=True)
for name in CAPTURE_NAMES:
    (CLIENT_GAME / "screenshots" / name).unlink(missing_ok=True)

launch = (T / "launch.py").read_text(encoding="utf-8")
launch = launch.replace("GV2RenderTest", "GV2VoxySky")
launch = launch.replace("127.0.0.1:25565", f"127.0.0.1:{PORT}")
launch = launch.replace("game = work / 'game'", "game = Path(" + repr(str(CLIENT_GAME)) + ")")
launch = launch.replace("'-Xmx2G'", "'-Xmx1200M'")
launch = launch.replace("fov:1.0", "fov:0.0")
extra_mods = [str(VOXY_JAR), str(COMPAT_JAR), str(client_probe)]
launch = launch.replace("mods = []", "mods = " + repr(extra_mods), 1)
launch = launch.replace("args = [", "import sys\nsys.path.insert(0,str(project/'scripts'))\n"
    "from client_process import run_client\nargs = [", 1)
launch = launch.replace("'-XX:ActiveProcessorCount=2',", "'-XX:ActiveProcessorCount=2', "
    + repr("-Dgv2.voxySkyWork=" + str(WORK)) + ",", 1)
launch = launch.replace("'client-console.log'", "'voxy-sky-client-console.log'")
launch = launch.replace("subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)",
    "run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT, timeout=600)")
launch_path = W / "launch_voxy_sky_client.py"
launch_path.write_text(launch, encoding="utf-8")

# Voxy gets a test-only config. The launcher instance's normal config is read-only.
config_dir = CLIENT_GAME / "config"
config_dir.mkdir(parents=True, exist_ok=True)
voxy_config = json.loads((INSTANCE_MODS.parent / "config/voxy-config.json").read_text(encoding="utf-8"))
voxy_config.update(enabled=True, enable_rendering=True, ingest_enabled=True,
                   section_render_distance=64.0, service_threads=1)
(config_dir / "voxy-config.json").write_text(json.dumps(voxy_config, indent=2) + "\n", encoding="utf-8")

with socket.socket() as check:
    try:
        check.bind(("0.0.0.0", PORT))
    except OSError as error:
        raise RuntimeError(f"test port {PORT} is busy") from error

tested_hash = hashlib.sha256((ROOT / "build/libs/govnoshevanie2-0.1.0.jar").read_bytes()).hexdigest()
original_mod = MAIN.read_bytes()
server_log = WORK / "server.log"
client_log = W / "voxy-sky-client-console.log"
server = None
try:
    shutil.copyfile(ROOT / "build/libs/govnoshevanie2-0.1.0.jar", MAIN)
    with server_log.open("w", encoding="utf-8") as output:
        disabled = ["easyauth", "lss", "skinrestorer"]
        for path in (S / "mods").glob("*.jar"):
            try:
                with zipfile.ZipFile(path) as archive:
                    mod_id = json.loads(archive.read("fabric.mod.json"))["id"]
                if "fixture" in mod_id or "probe" in mod_id:
                    disabled.append(mod_id)
            except (KeyError, OSError, zipfile.BadZipFile, json.JSONDecodeError):
                pass
        server = subprocess.Popen([str(J / "java.exe"), "-Xms256m", "-Xmx2G", "-XX:ActiveProcessorCount=2",
            "-Dgv2.voxySkyWork=" + str(WORK), "-Dfabric.addMods=" + str(fixture),
            "-Dfabric.debug.disableModIds=" + ",".join(disabled), "-jar", "fabric-server-launch.jar",
            "--port", str(PORT), "nogui"], cwd=S, stdin=subprocess.PIPE, stdout=output,
            stderr=subprocess.STDOUT, creationflags=0x00004000)
        for _ in range(180):
            if server.poll() is not None:
                raise RuntimeError("Voxy sky fixture server exited; inspect server.log")
            if "Done (" in server_log.read_text(encoding="utf-8", errors="replace"):
                break
            time.sleep(1)
        else:
            raise TimeoutError("Voxy sky fixture server did not start")

    renderer_args = [] if USE_NVIDIUM else ["--no-nvidium"]
    subprocess.run([sys.executable, str(launch_path), *renderer_args], cwd=W, timeout=620, check=True)
    for _ in range(300):
        if (WORK / "server-result.json").exists():
            break
        if server.poll() is not None:
            raise RuntimeError("Voxy sky server exited before cleanup")
        time.sleep(0.1)
    else:
        raise TimeoutError("Voxy fixture cleanup timed out")
    server.communicate(b"stop\n", timeout=120)
    server_text = server_log.read_text(encoding="utf-8", errors="replace")
    if server.returncode != 0 or "Successfully drained database queue" not in server_text:
        raise RuntimeError("Voxy fixture server did not stop cleanly and drain Ledger")

    client = json.loads((WORK / "client-result.json").read_text(encoding="utf-8"))
    server_result = json.loads((WORK / "server-result.json").read_text(encoding="utf-8"))
    nvidium_enabled = "Enabling Nvidium" in client_log.read_text(encoding="utf-8", errors="replace")
    if USE_NVIDIUM and not nvidium_enabled:
        raise AssertionError("requested Nvidium renderer did not activate")
    if not client.get("passed") or not server_result.get("passed"):
        raise AssertionError({"client": client, "server": server_result})
    images = {}
    for name in CAPTURE_NAMES:
        path = CLIENT_GAME / "screenshots" / name
        if not path.is_file():
            raise RuntimeError("missing real framebuffer capture: " + str(path))
        dest = ROOT / "validation" / (CAPTURE_PREFIX + name)
        shutil.copyfile(path, dest)
        images[name] = dest.name

    def rgb(name):
        return Image.open(CLIENT_GAME / "screenshots" / name).convert("RGB")

    camera = client["camera_metadata"]
    def project(name, point):
        frame = rgb(name)
        info = camera[name]
        width, height = frame.size
        px, py, pz = info["x"], info["y"], info["z"]
        yaw, pitch, fov = map(math.radians, (info["yaw"], info["pitch"], info["fov"]))
        focal = height / (2 * math.tan(fov / 2))
        forward = (-math.sin(yaw) * math.cos(pitch), -math.sin(pitch), math.cos(yaw) * math.cos(pitch))
        right = (-math.cos(yaw), 0.0, -math.sin(yaw))
        up = (-math.sin(yaw) * math.sin(pitch), math.cos(pitch), math.cos(yaw) * math.sin(pitch))
        delta = (point[0] - px, point[1] - py, point[2] - pz)
        depth = sum(delta[i] * forward[i] for i in range(3))
        if depth <= 0:
            raise AssertionError(f"capture target is behind camera: {name} depth={depth}")
        return (round(width / 2 + focal * sum(delta[i] * right[i] for i in range(3)) / depth),
                round(height / 2 - focal * sum(delta[i] * up[i] for i in range(3)) / depth))

    def crop(name, center, radius=4):
        frame = rgb(name)
        x, y = project(name, center)
        return crop_at(name, (x, y), radius)

    def crop_at(name, pixel, radius=4):
        frame = rgb(name)
        x, y = pixel
        box = (x - radius, y - radius, x + radius + 1, y + radius + 1)
        if box[0] < 0 or box[1] < 0 or box[2] > frame.width or box[3] > frame.height:
            raise AssertionError(f"target crop outside framebuffer: {name} {box}")
        return frame.crop(box)

    def mean_rgb(image):
        return tuple(round(value, 3) for value in ImageStat.Stat(image).mean)

    def delta(a, b):
        diff = ImageChops.difference(a, b)
        return round(sum(ImageStat.Stat(diff).mean) / 3, 3)

    far_names = {"day": "voxy-lod-day-after.png", "day_reload": "voxy-lod-day-after-reload-after.png",
                 "night": "voxy-lod-night-after.png"}
    near_names = {"day": "voxy-native-day-after.png", "night": "voxy-native-night-after.png"}
    raw_far_names = {"day": "voxy-lod-day-before.png", "day_reload": "voxy-lod-day-after-reload-before.png",
                     "night": "voxy-lod-night-before.png"}
    raw_near_names = {"day": "voxy-native-day-before.png", "night": "voxy-native-night-before.png"}

    def rgba_pixel(name, pixel):
        return Image.open(CLIENT_GAME / "screenshots" / name).convert("RGBA").getpixel(pixel)

    def decode_packet_copies(name):
        image = Image.open(CLIENT_GAME / "screenshots" / name).convert("RGBA")
        bottom = image.height - 1
        copies = max(1, min(3, image.width // SKY_PACKET_PIXELS))
        right = max(image.width - SKY_PACKET_PIXELS, 0)
        offsets = ([0] if copies == 1 else [0, right] if copies == 2
                   else [0, min(image.width // 2, right - SKY_PACKET_PIXELS), right])
        control_markers = (231, 240, 244)
        environment_markers = (238, 243, 247)
        decoded = []
        for copy, offset in enumerate(offsets):
            control = [image.getpixel((offset + slot, bottom)) for slot in range(7)]
            environment = [image.getpixel((offset + 25 + slot, bottom))
                           for slot in range(SKY_PACKET_BYTES)]
            decoded.append({
                "offset": offset,
                "control_marker_valid": all(pixel[0] == control_markers[copy] and pixel[1] == slot
                                             for slot, pixel in enumerate(control)),
                "environment_marker_valid": all(pixel[0] == environment_markers[copy] and pixel[1] == slot
                                                 for slot, pixel in enumerate(environment)),
                "control_values": [pixel[2] for pixel in control],
                "environment_bytes": [pixel[2] for pixel in environment],
            })
        return decoded

    lod_reference = {}
    screen_center_offsets = {}
    pre_post_marker_pixels = {}
    controller_checks = {}
    frozen_snapshots = server_result["native_sky_environment_at_freeze"]
    phase_frames = {
        "native_day": raw_near_names["day"],
        "native_night": raw_near_names["night"],
        "lod_day": raw_far_names["day"],
        "lod_day_after_reload": raw_far_names["day_reload"],
        "lod_night": raw_far_names["night"],
    }
    snapshot_keys = {"native_day": "native_day", "native_night": "native_night",
                     "lod_day": "lod_day", "lod_day_after_reload": "lod_day", "lod_night": "lod_night"}
    for phase_name, frame_name in phase_frames.items():
        snapshot = frozen_snapshots[snapshot_keys[phase_name]]
        server_packet = snapshot["packet_83_bytes"]
        clock = snapshot["clock_time"] % 24_000
        expected_time = (((clock * 4096) // 24_000) << 4) & 0xFFFF
        expected_controls = {4: (expected_time >> 8) & 0xFF, 5: expected_time & 0xFF,
                             6: server_packet[19]}
        copies = decode_packet_copies(frame_name)
        for copy in copies:
            captured = copy["environment_bytes"]
            server_cloud_ticks = int.from_bytes(bytes(server_packet[76:82]), "big")
            captured_cloud_ticks = int.from_bytes(bytes(captured[76:82]), "big")
            cloud_tick_delay = (server_cloud_ticks - captured_cloud_ticks) & ((1 << 48) - 1)
            copy["environment_fields_match_server_snapshot"] = (
                captured[:76] == server_packet[:76] and captured[82] == server_packet[82])
            copy["cloud_tick_delay_ticks"] = cloud_tick_delay
            copy["environment_matches_server_packet"] = (
                copy["environment_fields_match_server_snapshot"] and cloud_tick_delay in (0, 1))
            copy["control_time_and_moon_match_server"] = all(
                copy["control_values"][slot] == value for slot, value in expected_controls.items())
        controller_checks[phase_name] = {
            "clock_time": snapshot["clock_time"], "game_time": snapshot["game_time"],
            "expected_control_time_hi_lo": [expected_controls[4], expected_controls[5]],
            "expected_moon_phase": expected_controls[6], "copies": copies,
        }
    for phase, far_name in far_names.items():
        native_phase = "night" if phase == "night" else "day"
        near_name = near_names[native_phase]
        lod_reference[phase] = {}
        for i, marker in enumerate(PANEL_IDS):
            # Geometric centers of the block faces, projected at identical rays.
            far_point = (PANEL_X[i] - 0.5, 281.5, PANEL_Z - 0.5)
            near_point = (REFERENCE_X[i] - 0.5, 281.5, REFERENCE_Z[i] - 0.5)
            far_screen = project(far_name, far_point)
            near_screen = project(near_name, near_point)
            screen_center_offsets[f"{phase}:{marker}"] = math.hypot(
                far_screen[0] - near_screen[0], far_screen[1] - near_screen[1])
            pre_post_marker_pixels[f"{phase}:{marker}"] = {
                "far_before_rgba": rgba_pixel(raw_far_names[phase], far_screen),
                "native_before_rgba": rgba_pixel(raw_near_names[native_phase], far_screen),
            }
            lod_reference[phase][marker] = {
                "sample_pixel": far_screen,
                "far_mean_rgb": mean_rgb(crop_at(far_name, far_screen)),
                # Sample the native image at the identical screen pixel. The
                # near panel is wider than the subpixel-rounded center offset.
                "native_mean_rgb": mean_rgb(crop_at(near_name, far_screen)),
                "mean_rgb_delta": delta(crop_at(far_name, far_screen), crop_at(near_name, far_screen)),
            }
    reload_delta = {marker: delta(
        crop(far_names["day"], (PANEL_X[i] - 0.5, 281.5, PANEL_Z - 0.5)),
        crop(far_names["day_reload"], (PANEL_X[i] - 0.5, 281.5, PANEL_Z - 0.5)))
        for i, marker in enumerate(PANEL_IDS)}

    near_current_delta = delta(crop(near_names["day"], (REFERENCE_X[2] - 0.5, 281.5, REFERENCE_Z[2] - 0.5)),
                               crop(near_names["night"], (REFERENCE_X[2] - 0.5, 281.5, REFERENCE_Z[2] - 0.5)))
    target_distances = [math.hypot(x, PANEL_Z) / 16 for x in PANEL_X]
    assertions = {
        "every_far_marker_matches_native_reference_day_and_night": all(
            values["mean_rgb_delta"] < 4 for phase in lod_reference.values() for values in phase.values()),
        "native_and_lod_panel_centers_align_within_two_pixels": max(screen_center_offsets.values()) <= 2,
        "current_native_reference_changes_with_clock": near_current_delta > 5,
        "resource_pack_reload_preserves_all_far_marker_pixels": max(reload_delta.values()) < 4,
        "raw_client_environment_packets_match_server_snapshots": all(
            copy["control_marker_valid"] and copy["environment_marker_valid"]
            and copy["environment_matches_server_packet"] and copy["control_time_and_moon_match_server"]
            for phase in controller_checks.values() for copy in phase["copies"]),
        "targets_are_outside_vanilla_and_inside_voxy_range": all(4 < distance < 64 for distance in target_distances),
        "visited_targets_were_full_then_unloaded": len(client.get("visits", [])) == 4
            and len(client.get("lod_chunk_evidence", [])) == 3
            and all(row.get("all_panel_center_chunks_not_full") for row in client["lod_chunk_evidence"]),
    }
    result = {
        "status": "PASS" if all(assertions.values()) else "FAIL",
        "tested_mod_sha256": tested_hash,
        "compat_jar_sha256": hashlib.sha256(COMPAT_JAR.read_bytes()).hexdigest(),
        "voxy_version": mod_metadata(VOXY_JAR).get("version"),
        "nvidium_requested": USE_NVIDIUM,
        "nvidium_enabled": nvidium_enabled,
        "compat_version": mod_metadata(COMPAT_JAR).get("version"),
        "voxy_lod_section_distance": voxy_config["section_render_distance"],
        "vanilla_client_render_distance": 4,
        "target_distance_chunks": [round(distance, 2) for distance in target_distances],
        "client": client,
        "server": server_result,
        "lod_native_reference_rgb": lod_reference,
        "pre_post_marker_pixels_rgba": pre_post_marker_pixels,
        "pre_post_controller_packets": controller_checks,
        "native_lod_screen_center_offsets_px": screen_center_offsets,
        "native_current_day_night_delta": near_current_delta,
        "pack_reload_rgb_delta": reload_delta,
        "assertions": assertions,
        "framebuffer_captures": images,
        "server_stopped_and_ledger_drained": True,
    }
    REPORT.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"status": result["status"], "report": str(REPORT), "assertions": assertions}), flush=True)
    if result["status"] != "PASS":
        raise AssertionError(assertions)
finally:
    if server is not None and server.poll() is None:
        try:
            (WORK / "command.txt").write_text("fail", encoding="utf-8")
            for _ in range(120):
                if (WORK / "server-result.json").exists():
                    break
                time.sleep(0.5)
            server.communicate(b"stop\n", timeout=120)
        except Exception:
            server.kill(); server.wait(timeout=20)
    if server is None or server.poll() is not None:
        MAIN.write_bytes(original_mod)
    if client_log.is_file():
        shutil.copyfile(client_log, ROOT / ("validation/voxy-sky-client-nvidium-console.log"
                                          if USE_NVIDIUM else "validation/voxy-sky-client-console.log"))
    for name in ("voxy_sky_visual_fixture-classes", "voxy_sky_visual_fixture.args",
                 "voxy_sky_visual_fixture.jar", "voxy_sky_client_probe-classes",
                 "voxy_sky_client_probe.args", "voxy_sky_client_probe.jar", "launch_voxy_sky_client.py"):
        generated = W / name
        if generated.exists():
            resolved = generated.resolve()
            if not resolved.is_relative_to(W.resolve()):
                raise RuntimeError("probe cleanup escaped its work directory")
            shutil.rmtree(resolved) if resolved.is_dir() else resolved.unlink()
    if CLIENT_GAME.exists():
        resolved = CLIENT_GAME.resolve()
        if resolved.parent != W.resolve():
            raise RuntimeError("client game cleanup escaped its private work directory")
        shutil.rmtree(resolved)
