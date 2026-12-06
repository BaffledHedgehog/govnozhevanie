"""Run a bounded native knockback check with a vanilla client on a private desktop."""
from pathlib import Path
import json, shutil, socket, subprocess, sys, time, zipfile

ROOT=Path(__file__).resolve().parents[1]; WORK=ROOT/".tools/ronin-check/katana-client"
SERVER=ROOT/".tools/scanner-beam-check/server"; CLIENT=ROOT/".tools/scope-render-client"
JDK=ROOT/".tools/jdk-25.0.5+8/bin"; PORT=25577; MOD_ID="gv2_katana_client_probe"
def run(args,**kw):
    kw.setdefault("cwd",ROOT)
    subprocess.run(args,check=True,**kw)
def compile_sources(name,sources,cp,classes):
    args=WORK/(name+".args"); args.write_text("-encoding\nUTF-8\n-cp\n\""+cp.replace("\\","/")+"\"\n-d\n\""+classes.as_posix()+"\"\n"+"\n".join('"'+p.as_posix()+'"' for p in sources)+"\n",encoding="utf-8")
    run([str(JDK/"javac.exe"),"-J-Xmx256m","@"+str(args)])
WORK.mkdir(parents=True,exist_ok=True); classes=WORK/"classes"; classes.mkdir(exist_ok=True)
server_cp=(ROOT/".tools/scanner-beam-check/factory-render-server.args").read_text(encoding="utf-8").splitlines()[3].strip('"')
compile_sources("katana-client-server",[ROOT/"scripts/java/KatanaClientFixture.java"],(ROOT/"build/classes/java/main").as_posix()+";"+server_cp,classes)
api=WORK/"client-api";api.mkdir(exist_ok=True);run([sys.executable,str(CLIENT/"launch.py"),"--prepare"])
fabric_api=next(Path("C:/Users/yarik_temp/AppData/Roaming/FreesmLauncher/instances/26.3/minecraft/mods").glob("fabric-api-*.jar"))
with zipfile.ZipFile(fabric_api) as z:
    for n in z.namelist():
        if n.startswith(("META-INF/jars/fabric-api-base-","META-INF/jars/fabric-lifecycle-events-v1-")) and n.endswith(".jar"):(api/Path(n).name).write_bytes(z.read(n))
cp=(CLIENT/"classpath.txt").read_text(encoding="utf-8").strip()+";"+";".join(p.as_posix() for p in api.glob("*.jar"))
compile_sources("katana-client-client",[ROOT/"scripts/java/KatanaClientProbe.java",ROOT/"scripts/java/katanaprobe/mixin/KatanaClientMixin.java",ROOT/"scripts/java/katanaprobe/mixin/KatanaUseInvoker.java"],cp,classes)
jar=WORK/(MOD_ID+".jar")
with zipfile.ZipFile(jar,"w",zipfile.ZIP_DEFLATED) as z:
    z.writestr("fabric.mod.json",json.dumps(json.loads((ROOT/"scripts/java/katana-client.mod.json").read_text(encoding="utf-8"))))
    z.write(ROOT/"scripts/java/katana-client.mixins.json","katana-client.mixins.json")
    for p in classes.rglob("*.class"):z.write(p,p.relative_to(classes).as_posix())
launcher=(CLIENT/"launch.py").read_text(encoding="utf-8").replace("project = Path(__file__).resolve().parents[2]","project = Path(r'"+str(ROOT)+"')").replace("127.0.0.1:25565",f"127.0.0.1:{PORT}").replace("GV2RenderTest","GV2KatanaTest2").replace("'-Xmx2G'","'-Xmx1200M'").replace("game = work / 'game'", "game = Path(r'"+str(CLIENT/'game')+"')")
launcher=launcher.replace("args = [","mods.append(str(work/'"+MOD_ID+".jar'))\nargs = [",1).replace("args = [","import sys\nsys.path.insert(0,str(project/'scripts'))\nfrom client_process import run_client\nargs = [",1).replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2', '-Dgv2.katanaWork='+str(work),").replace("subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)","run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT,timeout=180)")
client_launcher=WORK/"launch_katana_client.py";client_launcher.write_text(launcher,encoding="utf-8")
for n in ("server-ready.json","arm.json","go.json","armed.json","observed.json","captured-0.json","captured-1.json","client-result.json","server-result.json"):(WORK/n).unlink(missing_ok=True)
with socket.socket() as sock:
    if sock.connect_ex(("127.0.0.1",PORT))==0:raise RuntimeError(f"port {PORT} already in use")
main=SERVER/"mods/govnoshevanie2-0.1.0.jar";backup=main.read_bytes();server=None;log=None;disabled=[];report=None
for mod in (SERVER/"mods").glob("*.jar"):
    try:
        with zipfile.ZipFile(mod) as z: meta=json.loads(z.read("fabric.mod.json"))
        if "probe" in meta.get("id","") or "fixture" in meta.get("id",""):disabled.append(meta["id"])
    except (KeyError,zipfile.BadZipFile):pass
try:
    shutil.copyfile(ROOT/"build/libs/govnoshevanie2-0.1.0.jar",main);log=(WORK/"server.log").open("w",encoding="utf-8")
    server=subprocess.Popen([str(JDK/"java.exe"),"-Xms256m","-Xmx2G","-XX:ActiveProcessorCount=2","-Dgv2.katanaWork="+str(WORK),"-Dfabric.addMods="+str(jar),"-Dfabric.debug.disableModIds="+",".join(["easyauth",*disabled]),"-jar","fabric-server-launch.jar","nogui"],cwd=SERVER,stdin=subprocess.PIPE,stdout=log,stderr=subprocess.STDOUT,creationflags=0x4000)
    for _ in range(120):
        if server.poll() is not None:raise RuntimeError("probe server exited; inspect server.log")
        if "Done (" in (WORK/"server.log").read_text(encoding="utf-8",errors="replace"):break
        time.sleep(1)
    else:raise RuntimeError("server startup timed out")
    run([sys.executable,str(client_launcher),"--vanilla-renderer"],cwd=WORK,timeout=220)
    for _ in range(30):
        if (WORK/"server-result.json").exists():break
        time.sleep(1)
    client_report=json.loads((WORK/"client-result.json").read_text(encoding="utf-8"));server_report=json.loads((WORK/"server-result.json").read_text(encoding="utf-8"))
    report={"client":client_report,"server":server_report};(ROOT/"validation/katana-client.json").write_text(json.dumps(report,indent=2),encoding="utf-8");print(json.dumps({"client":client_report.get("status"),"server":server_report.get("status"),"error":server_report.get("error")},indent=2))
    if client_report.get("status")!="PASS" or server_report.get("status")!="PASS":raise AssertionError("high knockback client/server regression criteria failed")
finally:
    if server is not None and server.poll() is None:server.communicate(b"stop\n",timeout=300)
    if log is not None:log.close()
    if server is None or server.poll() is not None: main.write_bytes(backup)
    if server is not None:
        assert server.returncode == 0 and 'Successfully drained database queue' in (WORK/'server.log').read_text(encoding='utf-8',errors='replace')
        if report is not None:
            report['world_and_ledger_saved']=True
            (ROOT/'validation/katana-client.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8')
