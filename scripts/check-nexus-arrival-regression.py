"""Replay a saved Nexus arrival and far-portal entry in one isolated native fixture world."""
from pathlib import Path
import json, os, shutil, socket, subprocess, sys, time, zipfile

ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / ".tools/nexus-check/arrival-regression"
SERVER = ROOT / ".tools/scanner-beam-check/server"
JDK = ROOT / ".tools/jdk-25.0.5+8/bin"
MOD = SERVER / "mods/govnoshevanie2-0.1.0.jar"
SOURCE = Path(sys.argv[1]).resolve() if len(sys.argv)>1 else WORK / "source.json"
REPORT = WORK / "result.json"
LOG = WORK / "server.log"
THREADS = WORK / "thread-dump.txt"
FIXTURE_ID = "content_edge_nexus_arrival_regression_probe"

if not SOURCE.is_file():
    raise SystemExit(f"missing bounded saved-profile input: {SOURCE}")
saved = json.loads(SOURCE.read_text(encoding="utf-8"))
profile_id = saved["profile"]["id"]
def base36(value):
    out = ""
    while value: out = "0123456789abcdefghijklmnopqrstuvwxyz"[value % 36] + out; value //= 36
    return out or "0"

helper = ROOT / ".tools/ronin-check/run_scanner_map_render.py"
namespace = {"__file__": str(helper)}
exec(helper.read_text(encoding="utf-8").split("server_classpath =", 1)[0], namespace)
server_classpath = (ROOT / ".tools/scanner-beam-check/factory-render-server.args").read_text(
    encoding="utf-8").splitlines()[3].strip('"')
server_classpath = server_classpath.replace('E:/servers_mew/govnozhevanie', ROOT.as_posix())
classpath = str(ROOT / "build/libs/govnoshevanie2-0.1.0.jar") + ";" + server_classpath
fixture = namespace["compile_probe"](
    FIXTURE_ID,
    [ROOT / "scripts/java/NexusArrivalRegressionProbe.java", ROOT / "scripts/java/NexusRuntimeProbeAccess.java", ROOT / "scripts/java/NexusPortalEntryChecks.java", ROOT / "scripts/java/ProbeActors.java"],
    classpath,
    "dev.govnoshevanie2.NexusArrivalRegressionProbe",
    "server",
    "nexus-runtime-probe.mixins.json",
)

WORK.mkdir(parents=True, exist_ok=True)
WORLD = (SERVER / "world").resolve()
DIMENSIONS = (WORLD / "dimensions/govnoshevanie2/nexus").resolve()
FIXTURE_WORLD = (DIMENSIONS / base36(profile_id)).resolve()  # exact supplied fixture ID
if not DIMENSIONS.is_relative_to(WORLD) or not FIXTURE_WORLD.is_relative_to(DIMENSIONS):
    raise RuntimeError("fixture world path escaped the isolated test server")
CHAIN = WORLD / "gv2_nexus/chains.json"
old_chain = CHAIN.read_bytes() if CHAIN.exists() else None
if old_chain is not None:
    chain_json = json.loads(old_chain.decode("utf-8"))
    if any(w.get("profile", {}).get("id") == profile_id for w in chain_json.get("worlds", [])):
        raise RuntimeError(f"isolated test server already contains world ID {profile_id}")
if FIXTURE_WORLD.exists():
    shutil.rmtree(FIXTURE_WORLD)
old_mod = MOD.read_bytes()
for path in (REPORT, LOG, THREADS):
    path.unlink(missing_ok=True)

disabled = ["lss", "skinrestorer", "easyauth"]
for path in (SERVER / "mods").glob("*.jar"):
    try:
        with zipfile.ZipFile(path) as jar:
            mod_id = json.loads(jar.read("fabric.mod.json")).get("id", "")
        if "fixture" in mod_id or "probe" in mod_id:
            disabled.append(mod_id)
    except (KeyError, OSError, zipfile.BadZipFile, json.JSONDecodeError):
        pass

with socket.socket() as sock:
    sock.bind(("127.0.0.1", 0))
    port = sock.getsockname()[1]

server = None
try:
    shutil.copyfile(ROOT / "build/libs/govnoshevanie2-0.1.0.jar", MOD)
    with LOG.open("w", encoding="utf-8") as output:
        command = [
            str(JDK / "java.exe"), "-Xms256m", "-Xmx2G", "-XX:ActiveProcessorCount=2",
            "-Dgv2.arrivalEntry=true", "-Dgv2.edgeReport=" + str(REPORT), "-Dgv2.arrivalSource=" + str(SOURCE),
            "-Dfabric.addMods=" + str(fixture),
            "-Dfabric.debug.disableModIds=" + ",".join(disabled),
            "-jar", "fabric-server-launch.jar", "--port", str(port), "nogui",
        ]
        server = subprocess.Popen(command, cwd=SERVER, stdin=subprocess.PIPE, stdout=output,
                                  stderr=subprocess.STDOUT, creationflags=0x4000)
        startup_start = time.monotonic()
        while True:
            if server.poll() is not None:
                raise RuntimeError("isolated Nexus arrival server exited during startup; see " + str(LOG))
            text = LOG.read_text(encoding="utf-8", errors="replace")
            if "Done (" in text:
                break
            if time.monotonic() - startup_start > 300:
                raise TimeoutError("isolated Nexus arrival server startup exceeded 300 seconds")
            time.sleep(0.5)

        probe_start = time.monotonic()
        while time.monotonic() - probe_start < 60:
            if server.poll() is not None:
                raise RuntimeError("isolated server exited during Nexus arrival lookup")
            if REPORT.exists():
                result = json.loads(REPORT.read_text(encoding="utf-8"))
                if result.get("status") in ("PASS", "FAIL"):
                    break
            time.sleep(0.5)
        else:
            dump = subprocess.run([str(JDK / "jcmd.exe"), str(server.pid), "Thread.print", "-l"],
                                  capture_output=True, text=True, timeout=20)
            THREADS.write_text(dump.stdout + dump.stderr, encoding="utf-8")
            result = json.loads(REPORT.read_text(encoding="utf-8")) if REPORT.exists() else {
                "status": "FAIL", "error": "arrival probe produced no report within 60 seconds"}
            if result.get("status") == "RUNNING":
                result.update(status="FAIL", error="arrival future remained pending after 60 seconds; thread dump saved")
        if server.poll() is None:
            server.communicate(b"stop\n", timeout=120)
        if server.returncode != 0:
            raise RuntimeError("isolated server did not stop cleanly; see " + str(LOG))
        log_text = LOG.read_text(encoding="utf-8", errors="replace")
        if "Successfully drained database queue" not in log_text:
            raise RuntimeError("isolated server stopped without Ledger save confirmation")
        result["world_and_ledger_saved"] = True
        result["tested_mod_sha256"] = __import__("hashlib").file_digest(
            (ROOT / "build/libs/govnoshevanie2-0.1.0.jar").open("rb"), "sha256").hexdigest()
        (ROOT / "validation/nexus-arrival-regression.json").write_text(
            json.dumps(result, indent=2) + "\n", encoding="utf-8")
        print(json.dumps(result, ensure_ascii=False))
        if result.get("status") != "PASS":
            raise AssertionError(result.get("error", "arrival regression failed"))
finally:
    if server is not None and server.poll() is None:
        server.communicate(b"stop\n", timeout=120)
    MOD.write_bytes(old_mod)
    if old_chain is None:
        CHAIN.unlink(missing_ok=True)
    else:
        CHAIN.write_bytes(old_chain)
    if FIXTURE_WORLD.exists():
        shutil.rmtree(FIXTURE_WORLD)
