"""Real vanilla-renderer verification of native furnace push/pull interpolation."""
from pathlib import Path
import json,shutil,socket,subprocess,sys,time,zipfile
ROOT=Path(__file__).resolve().parents[1];W=ROOT/'.tools/ronin-check';S=ROOT/'.tools/scanner-beam-check/server';T=ROOT/'.tools/scope-render-client';J=ROOT/'.tools/jdk-25.0.5+8/bin'
ns={'__file__':str(W/'run_scanner_map_render.py')}
exec((W/'run_scanner_map_render.py').read_text(encoding='utf-8').split('server_classpath =',1)[0],ns)
cp=str(ROOT/'build/libs/govnoshevanie2-0.1.0.jar')+';'+(ROOT/'.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf-8').splitlines()[3].strip(chr(34))
fixture=ns['compile_probe']('piston_be_render_fixture',[ROOT/'scripts/java/PistonMotionFixture.java'],cp,'dev.govnoshevanie2.PistonMotionFixture','server')
client_cp=(T/'classpath.txt').read_text(encoding='utf-8').strip()+';'+';'.join(p.as_posix() for p in (W/'scanner-map-client-api').glob('*.jar'))
probe=ns['compile_probe']('piston_be_render_client',[ROOT/'scripts/java/PistonMotionClientProbe.java'],client_cp,'PistonMotionClientProbe','client')
launch=(T/'launch.py').read_text(encoding='utf-8').replace('127.0.0.1:25565','127.0.0.1:25577').replace("'-Xmx2G'","'-Xmx1200M'")
launch=launch.replace('mods = []','mods = ['+repr(str(probe))+']',1).replace("'client-console.log'","'piston-be-render-client.log'")
launch=launch.replace('args = [',"import sys\nsys.path.insert(0,str(project/'scripts'))\nfrom client_process import run_client\nargs = [",1)
launch=launch.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2', '-Dgv2.pistonBlockEntity=true',",1)
launch=launch.replace('subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)','run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT,timeout=140)')
launch_path=W/'launch_piston_be_render.py';launch_path.write_text(launch,encoding='utf-8')
with socket.socket() as test:
    if test.connect_ex(('127.0.0.1',25577))==0:raise RuntimeError('port busy')
main=S/'mods/govnoshevanie2-0.1.0.jar';old=main.read_bytes();log=W/'piston-be-render-server.log';started=time.time();disabled=['easyauth']
for path in (S/'mods').glob('*.jar'):
    try:
        with zipfile.ZipFile(path) as z:mid=json.loads(z.read('fabric.mod.json'))['id']
        if 'fixture' in mid or 'probe' in mid:disabled.append(mid)
    except (KeyError,zipfile.BadZipFile):pass
server=None
try:
    shutil.copyfile(ROOT/'build/libs/govnoshevanie2-0.1.0.jar',main)
    with log.open('w',encoding='utf-8') as output:
        server=subprocess.Popen([str(J/'java.exe'),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=2','-Dgv2.pistonBlockEntity=true','-Dfabric.addMods='+str(fixture),'-Dfabric.debug.disableModIds='+','.join(disabled),'-jar','fabric-server-launch.jar','nogui'],cwd=S,stdin=subprocess.PIPE,stdout=output,stderr=subprocess.STDOUT,creationflags=0x4000)
        for i in range(120):
            if server.poll() is not None:raise RuntimeError('server exited')
            if 'Done (' in log.read_text(encoding='utf-8',errors='replace'):break
            time.sleep(1)
        else:raise TimeoutError('no startup')
        subprocess.run([sys.executable,str(launch_path),'--vanilla-renderer'],cwd=W,timeout=160,check=True)
        server.communicate(b'stop\n',timeout=100)
        assert server.returncode==0 and 'Successfully drained database queue' in log.read_text(encoding='utf-8',errors='replace')
        report=W/'game/piston-motion-client-result.json'
        if not report.exists():report=W/'game/piston-motion-client.json'
        assert report.stat().st_mtime>=started
        result=json.loads(report.read_text());assert result['passed'],result
        result.pop('screenshot_result',None)
        result['world_and_ledger_saved']=True
        (ROOT/'validation/piston-block-entity-render.json').write_text(json.dumps(result,indent=2)+'\n')
        for name in ('piston-motion-active.png','piston-motion.png'):
            picture=W/'game/screenshots'/name
            if picture.exists() and picture.stat().st_mtime>=started:shutil.copyfile(picture,ROOT/'validation'/('piston-be-'+name))
        print(json.dumps({key:result[key] for key in ('passed','saw_extension','saw_sticky_retraction','world_and_ledger_saved')}))
finally:
    if server is not None and server.poll() is None:server.communicate(b'stop\n',timeout=100)
    main.write_bytes(old)
