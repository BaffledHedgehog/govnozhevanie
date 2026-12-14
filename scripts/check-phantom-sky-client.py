"""Run bounded isolated vanilla-client checks for phantom mining and sky rendering."""

from pathlib import Path
import hashlib
import json
import os
import shutil
import socket
import statistics
import subprocess
import sys
import time
import zipfile
from PIL import Image, ImageChops, ImageStat, ImageFilter

ROOT = Path(__file__).resolve().parents[1]
SKY_PACKET_BYTES = 83
SKY_PACKET_PIXELS = 116
W = ROOT / ".tools/ronin-check"
S = ROOT / ".tools/scanner-beam-check/server"
T = ROOT / ".tools/scope-render-client"
J = ROOT / ".tools/jdk-25.0.5+8/bin"
WORK = W / "phantom-sky-visual"
port_option = os.environ.get("GV2_TEST_PORT", "25577")
if port_option == "auto":
    with socket.socket() as reserve:
        reserve.bind(("0.0.0.0",0))
        PORT = reserve.getsockname()[1]
else:
    PORT = int(port_option)
assert 1 <= PORT <= 65535
MAIN = S / "mods/govnoshevanie2-0.1.0.jar"
NVIDIUM = "--nvidium" in sys.argv
SODIUM = "--sodium" in sys.argv or NVIDIUM
RENDERER = "Nvidium" if NVIDIUM else "Sodium" if SODIUM else "vanilla"
DIAGNOSE_SKY = "--diagnose-sky" in sys.argv
ORDINARY_SKY_ONLY = "--ordinary-sky-only" in sys.argv or DIAGNOSE_SKY
TEST_RAIN = "--rain" in sys.argv
TEST_NIGHT_VISION = "--night-vision" in sys.argv
LABEL = None
if "--label" in sys.argv:
    LABEL = sys.argv[sys.argv.index("--label") + 1]
    if not LABEL or any(character not in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_" for character in LABEL):
        raise ValueError("--label must contain only letters, numbers, hyphens or underscores")
REPORT = ROOT / ("validation/phantom-sky-sky-diagnostic-sodium.json" if DIAGNOSE_SKY and SODIUM else
                 "validation/phantom-sky-sky-diagnostic.json" if DIAGNOSE_SKY else
                 "validation/phantom-sky-ordinary-sky-sodium.json" if ORDINARY_SKY_ONLY and SODIUM else
                 "validation/phantom-sky-ordinary-sky.json" if ORDINARY_SKY_ONLY else
                 "validation/phantom-sky-client-sodium.json" if SODIUM else "validation/phantom-sky-client.json")
FIXTURE_ID = "phantom_sky_visual_fixture"
if NVIDIUM:
    REPORT = REPORT.with_name(REPORT.name.replace("-sodium", "-nvidium"))
if LABEL:
    REPORT = REPORT.with_name(REPORT.stem + "-" + LABEL + REPORT.suffix)
CLIENT_ID = "phantom_sky_visual_client"

helper = {"__file__": str(W / "run_scanner_map_render.py")}
prefix = (W / "run_scanner_map_render.py").read_text(encoding="utf-8").split("server_classpath =", 1)[0]
exec(prefix, helper)
compile_probe = helper["compile_probe"]

server_classpath = (ROOT / "build/libs/govnoshevanie2-0.1.0.jar").as_posix() + ";" + \
    (ROOT / ".tools/scanner-beam-check/factory-render-server.args").read_text(
        encoding="utf-8").splitlines()[3].strip('"')
fixture = compile_probe(FIXTURE_ID,
    [ROOT / "scripts/java/PhantomSkyVisualFixture.java", ROOT / "scripts/java/PhantomInputTrace.java",
     ROOT / "scripts/java/PhantomInputTraceMixin.java", ROOT / "scripts/java/SolarSleepProbeAccess.java"], server_classpath,
    "dev.govnoshevanie2.PhantomSkyVisualFixture", "server", "phantom-input-trace-test.mixins.json")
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
if DIAGNOSE_SKY:
    with zipfile.ZipFile(fixture, "a") as diagnostic:
        source_graph = json.loads((ROOT / "src/main/resources/assets/minecraft/post_effect/end_of_frame.json")
                                  .read_text(encoding="utf-8"))
        passes = source_graph["passes"]
        graphs = {
            "diag_identity": {
                "targets": {"gv2_diag_copy": {}},
                "passes": [
                    {"vertex_shader": "minecraft:core/screenquad", "fragment_shader": "minecraft:post/blit",
                     "inputs": [{"sampler_name": "In", "target": "minecraft:main"}], "output": "gv2_diag_copy",
                     "uniforms": {"BlitConfig": [{"name": "ColorModulate", "type": "vec4", "value": [1, 1, 1, 1]}]}},
                    {"vertex_shader": "minecraft:core/screenquad", "fragment_shader": "minecraft:post/blit",
                     "inputs": [{"sampler_name": "In", "target": "gv2_diag_copy"}], "output": "minecraft:main",
                     "uniforms": {"BlitConfig": [{"name": "ColorModulate", "type": "vec4", "value": [1, 1, 1, 1]}]}},
                ],
            },
            "diag_phantom": {
                "targets": {name: source_graph["targets"][name] for name in
                            ("gv2_phantom_state", "gv2_phantom_sky_scene")},
                "passes": passes[:3],
            },
            "diag_laser": {
                "targets": {name: target for name, target in source_graph["targets"].items()
                            if name.startswith("gv2_laser_bloom_")},
                "passes": passes[3:],
            },
        }
        for name, graph in graphs.items():
            diagnostic.writestr(f"assets/phantom_sky_visual_fixture/post_effect/{name}.json",
                                json.dumps(graph, separators=(",", ":")))

client_classpath = (T / "classpath.txt").read_text(encoding="utf-8").strip() + ";" + ";".join(
    path.as_posix() for path in (W / "scanner-map-client-api").glob("*.jar"))
client_probe = compile_probe(CLIENT_ID,
    [ROOT / "scripts/java/PhantomSkyClientProbe.java",
     ROOT / "scripts/java/PhantomSkySoundCaptureMixin.java",
     ROOT / "scripts/java/PhantomSkySoundEvents.java",
     ROOT / "scripts/java/probe/OrdinarySkyFrameCapture.java",
     ROOT / "scripts/java/probe/OrdinarySkyRenderCaptureMixin.java"], client_classpath,
    "PhantomSkyClientProbe", "client", "phantom-sky-client.mixins.json")

launch = (T / "launch.py").read_text(encoding="utf-8")
launch = launch.replace("GV2RenderTest", "GV2PhantomSky")
launch = launch.replace("127.0.0.1:25565", f"127.0.0.1:{PORT}")
launch = launch.replace("'-Xmx2G'", "'-Xmx1200M'")
if "--width" in sys.argv:
    width = int(sys.argv[sys.argv.index("--width") + 1])
    height = int(sys.argv[sys.argv.index("--height") + 1])
    assert 320 <= width <= 3840 and 240 <= height <= 2160
    launch = launch.replace("'--width', '960', '--height', '540'",
                            f"'--width', '{width}', '--height', '{height}'")
launch = launch.replace("mods = []", "mods = [" + repr(str(client_probe)) + "]", 1)
launch = launch.replace("'-XX:ActiveProcessorCount=2',",
    "'-XX:ActiveProcessorCount=2', " + repr("-Dgv2.phantomSkyWork=" + str(WORK)) + "," +
    (" " + repr("-Dgv2.phantomSkyDiagnostic=true") + "," if DIAGNOSE_SKY else ""), 1)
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
if DIAGNOSE_SKY:
    capture_names = tuple(f"ordinary-sun-{name}-{edge}.png"
                          for name in ("native", "identity", "phantom", "laser", "full")
                          for edge in ("before", "after"))
elif ORDINARY_SKY_ONLY:
    capture_names = tuple(f"ordinary-{phase}-{pass_name}.png"
                          for phase in ("sun", *(f"moon_{index}" for index in range(1, 9)))
                          for pass_name in ("baseline", "pack"))
else:
    capture_names = (
        "phantom-data-row-before.png", "phantom-data-row-after.png",
        "phantom-sky-marker-safety.png", "phantom-sun-before.png", "phantom-sun-during.png",
        "phantom-sun-mining-before.png", "phantom-sun-mining-after.png",
        "phantom-sun-after.png", "phantom-sun-return-night.png", "phantom-moon-before.png",
        "phantom-moon-start.png", "phantom-moon-during.png", "phantom-moon-after.png", "phantom-moon-return-day.png",
    )
for name in capture_names:
    (client_game / "screenshots" / name).unlink(missing_ok=True)

with socket.socket() as check:
    try: check.bind(("0.0.0.0",PORT))
    except OSError as busy: raise RuntimeError(f"port {PORT} is busy") from busy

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
            "-Dgv2.phantomSkyWork=" + str(WORK),
            *( ["-Dgv2.phantomSkyRain=true"] if TEST_RAIN else []),
            *( ["-Dgv2.phantomSkyNightVision=true"] if TEST_NIGHT_VISION else []),
            *( ["-Dgv2.phantomSkyLabel=" + LABEL] if LABEL else []),
            *( ["-Dgv2.phantomSkyOrdinaryOnly=true"] if ORDINARY_SKY_ONLY else []),
            *( ["-Dgv2.phantomSkyOrdinarySunOnly=true"] if DIAGNOSE_SKY else []),
            "-Dfabric.addMods=" + str(fixture),
            "-Dfabric.debug.disableModIds=" + ",".join(disabled),
            "-jar", "fabric-server-launch.jar", "--port", str(PORT), "nogui"],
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

    subprocess.run([sys.executable, str(launch_path), *([] if NVIDIUM else ["--no-nvidium" if SODIUM else "--vanilla-renderer"])],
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
    client_ok = (client_result.get("diagnostic_captures_complete") if DIAGNOSE_SKY
                 else client_result.get("passed"))
    if not client_ok or not server_result.get("passed"):
        raise AssertionError({"client": client_result, "server": server_result})

    images = {}
    for name in capture_names:
        image = client_game / "screenshots" / name
        if not image.exists() or image.stat().st_mtime < started:
            raise RuntimeError(f"missing current framebuffer capture: {image}")
        validation_dir = ROOT / "validation" / ("phantom-sky-" + LABEL if LABEL else "")
        validation_dir.mkdir(parents=True, exist_ok=True)
        destination = validation_dir / (("nvidium-" if NVIDIUM else "sodium-" if SODIUM else "") + name)
        shutil.copyfile(image, destination)
        images[name] = destination.name

    if ORDINARY_SKY_ONLY:
        comparison = {}
        visual_pass = True

        def image_stats(before_path, after_path):
            before = Image.open(before_path).convert("RGB")
            after = Image.open(after_path).convert("RGB")
            if before.size != after.size:
                raise AssertionError(f"same-frame framebuffer sizes differ: {before.size} vs {after.size}")
            before_luma, after_luma = before.convert("L"), after.convert("L")
            pixels = before.width * before.height
            delta_histogram = ImageChops.difference(before_luma, after_luma).histogram()
            return {
                "before_mean_luma": round(ImageStat.Stat(before_luma).mean[0], 3),
                "after_mean_luma": round(ImageStat.Stat(after_luma).mean[0], 3),
                "mean_absolute_luma_delta": round(sum(value * count for value, count
                                                       in enumerate(delta_histogram)) / pixels, 3),
                "pixels_over_8_luma_delta": sum(delta_histogram[9:]),
                "after_center_white_pixels": center_white_pixels(after),
            }

        def center_white_pixels(image):
            cx, cy = image.width // 2, image.height // 2
            region = image.crop((max(0, cx - 40), max(0, cy - 40),
                                 min(image.width, cx + 40), min(image.height, cy + 40)))
            return sum(1 for red, green, blue in region.getdata()
                       if min(red, green, blue) >= 225
                       and max(red, green, blue) - min(red, green, blue) <= 35)

        if DIAGNOSE_SKY:
            stages = ("native", "identity", "phantom", "laser", "full")
            for stage in stages:
                before_path = client_game / "screenshots" / f"ordinary-sun-{stage}-before.png"
                after_path = client_game / "screenshots" / f"ordinary-sun-{stage}-after.png"
                comparison[stage] = image_stats(before_path, after_path)
            native_white = comparison["native"]["after_center_white_pixels"]
            if native_white < 50:
                visual_pass = False
            for stage in stages:
                count = comparison[stage]["after_center_white_pixels"]
                comparison[stage]["white_pixels_vs_native"] = round(count / max(1, native_white), 4)
                comparison[stage]["sun_preserved"] = native_white >= 50 and count >= native_white * 0.70
                visual_pass &= comparison[stage]["sun_preserved"]
        else:
            for phase in ("sun", *(f"moon_{index}" for index in range(1, 9))):
                baseline = client_game / "screenshots" / f"ordinary-{phase}-baseline.png"
                packed = client_game / "screenshots" / f"ordinary-{phase}-pack.png"
                luma_a = Image.open(baseline).convert("L")
                luma_b = Image.open(packed).convert("L")
                pixels = luma_a.width * luma_a.height
                delta_histogram = ImageChops.difference(luma_a, luma_b).histogram()
                baseline_rgb = Image.open(baseline).convert("RGB")
                packed_rgb = Image.open(packed).convert("RGB")
                baseline_white = center_white_pixels(baseline_rgb)
                pack_white = center_white_pixels(packed_rgb)
                comparison[phase] = {
                    "baseline_mean_luma": round(ImageStat.Stat(luma_a).mean[0], 3),
                    "pack_mean_luma": round(ImageStat.Stat(luma_b).mean[0], 3),
                    "mean_absolute_luma_delta": round(sum(value * count for value, count
                                                           in enumerate(delta_histogram)) / pixels, 3),
                    "pixels_over_8_luma_delta": sum(delta_histogram[9:]),
                    "baseline_center_white_pixels": baseline_white,
                    "pack_center_white_pixels": pack_white,
                    "center_white_ratio": round(pack_white / max(1, baseline_white), 4),
                }
                if phase == "sun":
                    comparison[phase]["sun_preserved"] = baseline_white >= 50 and pack_white >= baseline_white * 0.70
                    visual_pass &= comparison[phase]["sun_preserved"]
        REPORT.parent.mkdir(parents=True, exist_ok=True)
        report = {
            "passed": visual_pass,
            **({"diagnostic_harness_completed": True,
                "ordinary_sun_preserved": visual_pass,
                "white_pixel_rule": "center 80x80, RGB min >=225, channel spread <=35; each graph >=70% of native"}
               if DIAGNOSE_SKY else {"ordinary_sun_preserved": visual_pass}),
            "mode": "ordinary_sky_diagnostic" if DIAGNOSE_SKY else "ordinary_sky_only",
            "renderer": RENDERER,
            "scenario": {"label": LABEL, "rain": TEST_RAIN, "night_vision": TEST_NIGHT_VISION},
            "tested_mod_sha256": hashlib.sha256((ROOT / "build/libs/govnoshevanie2-0.1.0.jar").read_bytes()).hexdigest(),
            "tested_pack_sha256": hashlib.sha256((S / "polymer/resource_pack.zip").read_bytes()).hexdigest(),
            "server_fixture": server_result,
            "private_client": client_result,
            "paired_native_sky_frames": images,
            "paired_frame_luma_comparison": comparison,
            "pairing_note": ("Diagnostic pairs copy mainRenderTarget at applyPostEffects HEAD (input) and RETURN "
                             "(output) in one render. Other screenshots are copied at RETURN after all end-of-frame passes."
                             if DIAGNOSE_SKY else
                             "Every screenshot is copied at applyPostEffects RETURN after the active post graph."),
        }
        REPORT.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
        print(json.dumps({"passed": report["passed"], "mode": report["mode"], "renderer": report["renderer"],
                          "screenshots": len(images), "report": str(REPORT)}))
        if DIAGNOSE_SKY and not visual_pass:
            raise SystemExit(2)
        raise SystemExit(0)

    raw = Image.open(client_game / "screenshots" / "phantom-data-row-before.png").convert("RGB")
    restored = Image.open(client_game / "screenshots" / "phantom-data-row-after.png").convert("RGB")
    bottom = raw.height - 1
    for slot in range(7):
        red, green, _ = raw.getpixel((slot, bottom))
        assert red == 231 and green == slot, f"control data missing at physical pixel {slot}"
    assert raw.getpixel((24, bottom)) == (237, 81, 153), "camera header missing from compact row"
    for slot in range(SKY_PACKET_BYTES):
        red, green, _ = raw.getpixel((25 + slot, bottom))
        assert red == 238 and green == slot, f"environment data missing at physical pixel {25 + slot}"

    assert raw.getpixel((25+82,bottom)) == (238,82,194), "extended environment sentinel missing"

    def packet_offsets(width):
        count=max(1,min(3,width//SKY_PACKET_PIXELS))
        return [0] if count==1 else [0,width-SKY_PACKET_PIXELS] if count==2 else [0,min(width//2,width-2*SKY_PACKET_PIXELS),width-SKY_PACKET_PIXELS]

    offsets=packet_offsets(raw.width)
    def in_packet_row(x,y,image):
        return y==image.height-1 and any(start<=x<start+SKY_PACKET_PIXELS for start in offsets)

    def private_data_pixels(image):
        return [(index % image.width, index // image.width) for index, (r, g, b) in enumerate(image.getdata())
                if (r in (231,240,244) and g<7) or (r in (238,243,247) and g<SKY_PACKET_BYTES)
                or (r in (237,242,246) and g==81 and b==153)]

    raw_data = private_data_pixels(raw)
    assert raw_data and all(in_packet_row(x,y,raw) for x,y in raw_data), "shader data spread outside bottom row"
    visible_data = private_data_pixels(restored)
    assert not visible_data, f"post processing left visible data pixels: {visible_data[:8]}"
    packet_layout = {"framebuffer_size": list(raw.size), "physical_rows": 1,
                     "reserved_pixels": SKY_PACKET_PIXELS*len(offsets), "packet_copies": len(offsets), "copy_offsets": offsets, "verified_control_pixels": 7,
                     "verified_environment_pixels": SKY_PACKET_BYTES, "outline_depth_pixels": 8, "visible_data_pixels_after_post": len(visible_data)}

    mining_input = Image.open(client_game / "screenshots" / "phantom-sun-mining-before.png").convert("RGB")
    mining_output = Image.open(client_game / "screenshots" / "phantom-sun-mining-after.png").convert("RGB")
    cx, cy = mining_input.width // 2, mining_input.height // 2
    checked_pixels = changed_pixels = 0
    for y in range(mining_input.height):
        for x in range(mining_input.width):
            if abs(x - cx) < 80 and abs(y - cy) < 80:
                continue
            if in_packet_row(x,y,mining_input):
                continue
            checked_pixels += 1
            changed_pixels += mining_input.getpixel((x, y)) != mining_output.getpixel((x, y))
    if changed_pixels:
        raise AssertionError(f"celestial post processing changed {changed_pixels} unrelated scene pixels")
    scene_preservation = {"checked_pixels": checked_pixels, "changed_pixels": changed_pixels}

    visibility = {}
    for body, threshold in (("sun", 225), ("moon", 20)):
        if body == "moon":
            reference = Image.open(client_game / "screenshots" / "phantom-moon-before.png").convert("RGB")
            cx, cy = reference.width // 2, reference.height // 2
            background = [min(reference.getpixel((x, y)))
                          for y in range(cy - 30, cy + 30) for x in range(cx - 30, cx + 30)
                          if abs(x - cx) > 20 or abs(y - cy) > 20]
            threshold = max(20, statistics.median(background) + 25)
        counts = []
        for moment in ("before", "after"):
            frame = Image.open(client_game / "screenshots" / f"phantom-{body}-{moment}.png").convert("RGB")
            cx, cy = frame.width // 2, frame.height // 2
            counts.append(sum(min(frame.getpixel((x, y))) > threshold
                              for y in range(cy - 30, cy + 30) for x in range(cx - 30, cx + 30)
                              if (abs(x - cx) > 5 or abs(y - cy) > 5)
                              and not (cy + 6 <= y <= cy + 18)))
        visibility[body] = {"before": counts[0], "after": counts[1], "threshold": threshold}
        if not TEST_RAIN and (counts[0] < 30 or counts[1] > max(20, counts[0] // 4)):
            raise AssertionError(f"{body} remains visible in framebuffer after mining: {counts}")

    moon_frames = {moment: Image.open(client_game / "screenshots" / f"phantom-moon-{moment}.png").convert("L")
                   for moment in ("before", "start", "during")}
    cx, cy = moon_frames["before"].width // 2, moon_frames["before"].height // 2
    moon_region = (cx - 15, cy - 15, cx + 15, cy + 15)
    moon_crops = {name: frame.crop(moon_region) for name, frame in moon_frames.items()}

    def moon_centroid(frame):
        lit = [(x, y, max(0, frame.getpixel((x, y)) - 40)) for y in range(30) for x in range(30)]
        weight = sum(p[2] for p in lit)
        if weight < 1000:
            raise AssertionError("orientation fixture needs a visible asymmetric Moon")
        return [sum(p[axis] * p[2] for p in lit) / weight for axis in (0, 1)]

    moon_centroids = {}
    moon_centroid_shift = 0.0
    dark_veins = 0
    if not TEST_RAIN:
        moon_centroids = {name: moon_centroid(moon_crops[name]) for name in ("before", "start")}
        moon_centroid_shift = max(abs(a - b) for a, b in zip(moon_centroids["before"], moon_centroids["start"]))
        if moon_centroid_shift > 2.0:
            raise AssertionError(f"Moon mirrors or moves when mining starts: {moon_centroids}")
        moon_mask = moon_crops["before"].point(lambda value: 255 if value > 80 else 0).filter(ImageFilter.MinFilter(3))
        dark_veins = sum(moon_mask.getpixel((x, y)) > 0 and moon_crops["during"].getpixel((x, y)) < 30
                         for y in range(30) for x in range(30))
        if dark_veins < 4:
            raise AssertionError(f"Moon cracks lack contrast: only {dark_veins} deep crack pixels")

    mining_frame = Image.open(client_game / "screenshots" / "phantom-sun-during.png").convert("RGB")
    cx, cy = mining_frame.width // 2, mining_frame.height // 2
    outline_pixels = sum(max(mining_frame.getpixel((x, y))) < 45
                         for x in range(cx - 45, cx - 18) for y in range(cy - 45, cy + 45))
    if outline_pixels and not TEST_RAIN:
        raise AssertionError(f"private mining-target outline remains beside the Sun: {outline_pixels} dark pixels")

    crack_white = []
    for moment in ("before", "during"):
        frame = Image.open(client_game / "screenshots" / f"phantom-sun-{moment}.png").convert("RGB")
        cx, cy = frame.width // 2, frame.height // 2
        crack_white.append(sum(min(frame.getpixel((x, y))) > 225
                               for y in range(cy - 12, cy + 12) for x in range(cx - 12, cx + 12)
                               if abs(x - cx) > 5 or abs(y - cy) > 5))
    if not TEST_RAIN and (crack_white[0] < 100 or crack_white[1] >= crack_white[0] * 0.9):
        raise AssertionError(f"mining cracks do not visibly darken the sun: {crack_white}")

    weather_artifacts = {}
    if TEST_RAIN:
        for body in ("sun", "moon"):
            counts = {}
            for moment in ("before", "during", "after"):
                frame = Image.open(client_game / "screenshots" / f"phantom-{body}-{moment}.png").convert("RGB")
                cx, cy = frame.width // 2, frame.height // 2
                counts[moment] = sum(min(frame.getpixel((x, y))) > 225
                                     for y in range(cy - 18, cy + 18) for x in range(cx - 18, cx + 18)
                                     if abs(x - cx) > 5 or abs(y - cy) > 5)
            # Full rain makes native celestial opacity zero. Mining must not
            # repaint an opaque body or a bright rectangle; snow noise is allowed.
            if counts["during"] > max(counts["before"], counts["after"]) + 32:
                raise AssertionError(f"weather-hidden {body} reappears during mining: {counts}")
            weather_artifacts[body] = counts

    REPORT.parent.mkdir(parents=True, exist_ok=True)
    report = {
        "passed": True,
        "renderer": RENDERER,
        "scenario": {"label": LABEL, "rain": TEST_RAIN, "night_vision": TEST_NIGHT_VISION},
        "tested_mod_sha256": hashlib.sha256((ROOT / "build/libs/govnoshevanie2-0.1.0.jar").read_bytes()).hexdigest(),
        "tested_pack_sha256": hashlib.sha256((S / "polymer/resource_pack.zip").read_bytes()).hexdigest(),
        "world_and_player_restored": server_result.get("world_and_player_restored"),
        "server_fixture": server_result,
        "vanilla_client": client_result,
        "framebuffer_screenshots": images,
        "celestial_framebuffer_visibility": visibility,
        "weather_hidden_body_white_pixels": weather_artifacts,
        "unrelated_scene_preservation": scene_preservation,
        "sun_crack_white_pixels_before_during": crack_white,
        "sun_private_outline_dark_pixels": outline_pixels,
        "moon_mining_orientation_centroids": moon_centroids,
        "moon_mining_orientation_shift_pixels": moon_centroid_shift,
        "moon_high_contrast_crack_pixels": dark_veins,
        "compact_shader_data": packet_layout,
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
