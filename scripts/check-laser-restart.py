from pathlib import Path
import json, shutil, socket, subprocess, sys, time, zipfile, hashlib

root = Path(__file__).resolve().parents[1]
work = root / ".tools/ronin-check"
server_dir = root / ".tools/scanner-beam-check/server"
jdk = root / ".tools/jdk-25.0.5+8/bin"
server_args = (root / ".tools/scanner-beam-check/factory-render-server.args").read_text(encoding="utf8").splitlines()
classpath = server_args[3].strip('"').replace('E:/servers_mew/', 'D:/servers_mew/').replace('E:\\servers_mew\\', 'D:\\servers_mew\\') + ";" + next((server_dir / "mods").glob("*antixray*.jar")).as_posix()
classes = work / "laser-link-classes"
args = work / "laser-link.args"
probe = work / "laser-link-probe.jar"
ready = work / "laser-link-ready.json"
result = work / "laser-link-result.json"
log = work / "laser-link.log"
main = server_dir / "mods/govnoshevanie2-0.1.0.jar"
disabled = []
lost_index = "--lost-index" in sys.argv
jar = Path(sys.argv[sys.argv.index("--jar")+1]).resolve() if "--jar" in sys.argv else root / "build/libs/govnoshevanie2-0.1.0.jar"
resume_phase2 = "--resume-phase2" in sys.argv
cleanup_existing = "--cleanup-existing" in sys.argv

classes.mkdir(exist_ok=True)
args.write_text(
    "-encoding\nUTF-8\n-cp\n\"" + (root / "build/classes/java/main").as_posix() + ";" + classpath.replace("\\", "/")
    + "\"\n-d\n\"" + classes.as_posix() + "\"\n\"" + (root / "scripts/java/LaserLinkProbe.java").as_posix() + "\"\n\"" + (root / "scripts/java/ProbeActors.java").as_posix() + "\"\n",
    encoding="utf8",
)
subprocess.run([str(jdk / "javac.exe"), "-J-Xmx256m", "@" + str(args)], check=True)
with zipfile.ZipFile(probe, "w", zipfile.ZIP_DEFLATED) as archive:
    archive.writestr("fabric.mod.json", json.dumps({
        "schemaVersion": 1,
        "id": "gv2_laser_link_fixture",
        "version": "1",
        "environment": "server",
        "entrypoints": {"main": ["dev.govnoshevanie2.LaserLinkProbe"]},
    }))
    for path in classes.rglob("*.class"):
        archive.write(path, path.relative_to(classes).as_posix())
for path in (server_dir / "mods").glob("*.jar"):
    try:
        with zipfile.ZipFile(path) as archive:
            metadata = json.loads(archive.read("fabric.mod.json"))
        if "probe" in metadata["id"] or "fixture" in metadata["id"]:
            disabled.append(metadata["id"])
    except KeyError:
        pass
with socket.socket() as sock:
    assert sock.connect_ex(("127.0.0.1", 25577)) != 0, "isolated server port busy"
for path in (result, work / "stop.flag"):
    path.unlink(missing_ok=True)
if not resume_phase2:
    ready.unlink(missing_ok=True)
old_main = main.read_bytes()
server = None

def start_server(phase, output):
    return subprocess.Popen([
        str(jdk / "java.exe"), "-Xms256m", "-Xmx2G", "-XX:ActiveProcessorCount=2",
        "-Dfabric.debug.disableModIds=" + ",".join(disabled),
        "-Dfabric.addMods=" + str(probe),
        "-Dgv2.laserLinkWork=" + str(work),
        "-Dgv2.laserLinkPhase=" + str(phase),
        "-jar", "fabric-server-launch.jar", "nogui",
    ], cwd=server_dir, stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT, creationflags=0x4000)

def wait_for(path, process, timeout=180):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise RuntimeError("isolated server exited before " + path.name)
        if path.exists():
            return json.loads(path.read_text(encoding="utf8")) if path.suffix == ".json" else path.read_text(encoding="utf8")
        time.sleep(1)
    raise TimeoutError("timed out waiting for " + path.name)

def wait_create_stage(process, timeout=180):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise RuntimeError("isolated server exited before laser link fixture was ready")
        if ready.exists():
            return ready.read_text(encoding="utf8")
        if result.exists():
            raise RuntimeError("laser link create stage failed: " + result.read_text(encoding="utf8"))
        time.sleep(1)
    raise TimeoutError("timed out waiting for laser-link-ready.json")

def stop_server(process):
    if process is not None and process.poll() is None:
        process.communicate(b"stop\n", timeout=120)
    log_text = log.read_text(encoding="utf8") if log.exists() else ""
    assert "Successfully drained database queue" in log_text, "server did not finish Ledger/database saves"

try:
    main.write_bytes(jar.read_bytes())
    if cleanup_existing:
        with log.open("w", encoding="utf8") as output:
            server = start_server(3, output)
            report = wait_for(result, server)
            print(json.dumps(report, indent=2))
            assert report.get("status") == "CLEANUP", report
        stop_server(server)
        server = None
    elif resume_phase2:
        with log.open("w", encoding="utf8") as output:
            server = start_server(4 if lost_index else 2, output)
            report = wait_for(result, server)
            print(json.dumps(report, indent=2))
            assert report.get("status") == "PASS", report
        stop_server(server)
        server = None
    else:
        with log.open("w", encoding="utf8") as output:
            server = start_server(1, output)
            ready_status = wait_create_stage(server)
            assert ready_status == "READY", ready_status
        stop_server(server)
        server = None
        if lost_index:
            import nbtlib
            index=server_dir / "world/dimensions/minecraft/overworld/data/govnoshevanie2/laser_links.dat"
            saved=nbtlib.load(index)
            links=saved["data"].get("links",[])
            assert len(links)==1, "refusing to remove an index containing unrelated test links"
            index.unlink()
        with log.open("a", encoding="utf8") as output:
            server = start_server(4 if lost_index else 2, output)
            report = wait_for(result, server)
            print(json.dumps(report, indent=2))
            assert report.get("status") == "PASS", report
        stop_server(server)
        server = None
        if lost_index:
            result.unlink(missing_ok=True)
            with log.open("a",encoding="utf8") as output:
                server=start_server(6,output)
                cleared=wait_for(result,server)
                assert cleared.get("status")=="CLEANUP",cleared
                report["destroyed_and_replaced_links"]=cleared
            stop_server(server)
            server=None
        report["tested_sha256"]=hashlib.sha256(jar.read_bytes()).hexdigest()
        report["primary_index_removed_before_restart"]=lost_index
        report["load_publication"]=json.loads((work/"laser-load-publication.json").read_text())
        if (work/"laser-create-checks.json").exists():
            report["create_stage_checks"]=json.loads((work/"laser-create-checks.json").read_text())
        report["clean_world_and_ledger_saves"]=True
        target=root / ("validation/laser-endpoint-backup-recovery.json" if lost_index else "validation/laser-restart-native.json")
        target.write_text(json.dumps(report,indent=2)+"\n",encoding="utf8")
finally:
    if server is not None:
        try:
            stop_server(server)
        except Exception:
            if server.poll() is None:
                server.communicate(b"stop\n", timeout=120)
    main.write_bytes(old_main)
    for path in (args, probe):
        path.unlink(missing_ok=True)
    shutil.rmtree(classes, ignore_errors=True)
    (work / "stop.flag").unlink(missing_ok=True)
