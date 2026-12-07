"""Bounded native combat and private-desktop vanilla-renderer regression."""
from pathlib import Path
import json,shutil,socket,subprocess,sys,time,zipfile
from PIL import Image
ROOT=Path(__file__).resolve().parents[1]
W=ROOT/'.tools/ronin-check'; S=ROOT/'.tools/scanner-beam-check/server'; T=ROOT/'.tools/scope-render-client'; J=ROOT/'.tools/jdk-25.0.5+8/bin'
ns={'__file__':str(W/'run_scanner_map_render.py')}
exec((W/'run_scanner_map_render.py').read_text(encoding='utf-8').split('server_classpath =',1)[0],ns)
cp=str(ROOT/'build/libs/govnoshevanie2-0.1.0.jar')+';'+(ROOT/'.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf-8').splitlines()[3].strip(chr(34))
fixture=ns['compile_probe']('weak_point_probe',[ROOT/'scripts/java'/n for n in ('WeakPointProbe.java','ProbeActors.java','ProbePackets.java')],cp,'dev.govnoshevanie2.WeakPointProbe','server')
client_cp=(T/'classpath.txt').read_text(encoding='utf-8').strip()+';'+';'.join(p.as_posix() for p in (W/'scanner-map-client-api').glob('*.jar'))
client_probe=ns['compile_probe']('weak_point_client',[ROOT/'scripts/java/WeakPointClientProbe.java'],client_cp,'dev.govnoshevanie2.WeakPointClientProbe','client')
launch=(T/'launch.py').read_text(encoding='utf-8').replace('127.0.0.1:25565','127.0.0.1:25577').replace("'-Xmx2G'","'-Xmx1200M'")
launch=launch.replace('mods = []','mods = ['+repr(str(client_probe))+']',1).replace("'client-console.log'","'weak-client.log'")
launch=launch.replace('args = [',"import sys\nsys.path.insert(0,str(project/'scripts'))\nfrom client_process import run_client\nargs = [",1)
launch=launch.replace('subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)','run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT,timeout=140)')
launch_path=W/'launch_weak_point.py';launch_path.write_text(launch,encoding='utf-8')
with socket.socket() as test:
    if test.connect_ex(('127.0.0.1',25577))==0:raise RuntimeError('port busy')
main=S/'mods/govnoshevanie2-0.1.0.jar';old=main.read_bytes();log=W/'weak-server.log';report=W/'weak-server-result.json';started=time.time();disabled=['easyauth','lss','skinrestorer']
for path in (S/'mods').glob('*.jar'):
    try:
        with zipfile.ZipFile(path) as z:mid=json.loads(z.read('fabric.mod.json'))['id']
        if 'fixture' in mid or 'probe' in mid:disabled.append(mid)
    except (KeyError,zipfile.BadZipFile):pass
server=None
try:
    shutil.copyfile(ROOT/'build/libs/govnoshevanie2-0.1.0.jar',main)
    with log.open('w',encoding='utf-8') as output:
        server=subprocess.Popen([str(J/'java.exe'),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=2','-Dgv2.weakWork='+str(W),'-Dfabric.addMods='+str(fixture),'-Dfabric.debug.disableModIds='+','.join(disabled),'-jar','fabric-server-launch.jar','nogui'],cwd=S,stdin=subprocess.PIPE,stdout=output,stderr=subprocess.STDOUT,creationflags=0x4000)
        for i in range(120):
            if server.poll() is not None:raise RuntimeError('server exited')
            if report.exists() and report.stat().st_mtime>=started:raise AssertionError(report.read_text())
            ready=W/'weak-native-ready'
            if ready.exists() and ready.stat().st_mtime>=started and 'Done (' in log.read_text(encoding='utf-8',errors='replace'):break
            time.sleep(1)
        else:raise TimeoutError('no startup')
        subprocess.run([sys.executable,str(launch_path),'--vanilla-renderer'],cwd=W,timeout=160,check=True)
        for i in range(100):
            if report.exists() and report.stat().st_mtime>=started:break
            if server.poll() is not None:raise RuntimeError('server exited')
            time.sleep(1)
        else:raise TimeoutError('no native report')
        result=json.loads(report.read_text());print(json.dumps(result,indent=2),flush=True)
        server.communicate(b'stop\n',timeout=100)
        assert server.returncode==0 and 'Successfully drained database queue' in log.read_text(encoding='utf-8',errors='replace')
        assert result['status']=='PASS',result
        client_report=W/'game/weak-client-result.json';assert client_report.stat().st_mtime>=started
        client=json.loads(client_report.read_text());assert client['passed'],client
        for name in ('weak-point.png','weak-point-flash.png'):
            image=W/'game/screenshots'/name;assert image.stat().st_mtime>=started
            shutil.copyfile(image,ROOT/'validation'/name)
        mark=Image.open(ROOT/'validation/weak-point.png').convert('RGB')
        flash=Image.open(ROOT/'validation/weak-point-flash.png').convert('RGB')
        region=(mark.width//2-60,mark.height//2-60,mark.width//2+60,mark.height//2+60)
        client['cyan_mark_pixels']=sum(r<100 and g>120 and b>g+8 for r,g,b in mark.crop(region).getdata())
        client['white_flash_pixels']=sum(min(r,g,b)>235 for r,g,b in flash.crop(region).getdata())
        assert client['cyan_mark_pixels']>=25 and client['white_flash_pixels']>=20,client
        result['client']=client;result['world_and_ledger_saved']=True
        (ROOT/'validation/weak-points.json').write_text(json.dumps(result,indent=2)+'\n')
finally:
    if server is not None and server.poll() is None:server.communicate(b'stop\n',timeout=100)
    main.write_bytes(old)
