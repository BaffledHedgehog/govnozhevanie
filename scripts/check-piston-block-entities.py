"""Bounded native piston/block-entity regression, using the existing disposable server."""
from pathlib import Path
import json,shutil,socket,subprocess,time,zipfile,sys
ROOT=Path(__file__).resolve().parents[1];W=ROOT/'.tools/ronin-check';S=ROOT/'.tools/scanner-beam-check/server';J=ROOT/'.tools/jdk-25.0.5+8/bin'
ns={'__file__':str(W/'run_scanner_map_render.py')}
exec((W/'run_scanner_map_render.py').read_text(encoding='utf-8').split('server_classpath =',1)[0],ns)
cp=str(ROOT/'build/libs/govnoshevanie2-0.1.0.jar')+';'+(ROOT/'.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf-8').splitlines()[3].strip(chr(34))
cp=cp.replace('E:/servers_mew/govnozhevanie',ROOT.as_posix())
cp+=';'+str(next((S/'mods').glob('*carpet*.jar')))
mode=sys.argv[1] if len(sys.argv)>1 else 'matrix'
entry={'matrix':'PistonBlockEntityProbe','matrix-carpet':'PistonBlockEntityProbe','race':'PistonDropperRaceProbe','prepare':'PistonCargoRestartProbe','resume':'PistonCargoRestartProbe'}[mode]
sources=[ROOT/'scripts/java'/(entry+'.java')]
if mode in ('matrix','matrix-carpet'):sources.append(ROOT/'scripts/java/PistonShulkerChecks.java')
if mode=='race':sources.extend(ROOT/'scripts/java'/name for name in ('ProbeActors.java','ProbePackets.java'))
fixture=ns['compile_probe']('piston_be_'+mode+'_probe',sources,cp,'dev.govnoshevanie2.'+entry,'server')
with socket.socket() as test:
    if test.connect_ex(('127.0.0.1',25577))==0:raise RuntimeError('port busy')
main=S/'mods/govnoshevanie2-0.1.0.jar';old=main.read_bytes();log=W/('piston-be-'+mode+'-server.log');report=W/({'matrix':'piston-be-report.json','matrix-carpet':'piston-be-carpet-report.json','race':'piston-race-report.json','prepare':'piston-restart-prepared.json','resume':'piston-restart-result.json'}[mode]);started=time.time();disabled=['easyauth']
for path in (S/'mods').glob('*.jar'):
    try:
        with zipfile.ZipFile(path) as z:mid=json.loads(z.read('fabric.mod.json'))['id']
        if 'fixture' in mid or 'probe' in mid:disabled.append(mid)
    except (KeyError,zipfile.BadZipFile):pass
server=None
try:
    shutil.copyfile(ROOT/'build/libs/govnoshevanie2-0.1.0.jar',main)
    with log.open('w',encoding='utf-8') as output:
        server=subprocess.Popen([str(J/'java.exe'),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=2','-Dgv2.pistonCarpet='+str(mode=='matrix-carpet').lower(),'-Dgv2.pistonBeReport='+str(report),'-Dgv2.pistonRaceReport='+str(report),'-Dgv2.pistonWork='+str(W),'-Dgv2.pistonPhase='+mode,'-Dfabric.addMods='+str(fixture),'-Dfabric.debug.disableModIds='+','.join(disabled),'-jar','fabric-server-launch.jar','nogui'],cwd=S,stdin=subprocess.PIPE,stdout=output,stderr=subprocess.STDOUT,creationflags=0x4000)
        for i in range(120):
            if server.poll() is not None:raise RuntimeError('server exited')
            if report.exists() and report.stat().st_mtime>=started and 'Done (' in log.read_text(encoding='utf-8',errors='replace'):break
            time.sleep(1)
        else:raise TimeoutError('no report/startup')
        result=json.loads(report.read_text());print(json.dumps({'mode':mode,'status':result['status'],'checks':len(result.get('checks',[])),'failures':result.get('failures',[]),'error':result.get('error','')}),flush=True)
        server.communicate(b'stop\n',timeout=100)
        assert server.returncode==0 and 'Successfully drained database queue' in log.read_text(encoding='utf-8',errors='replace')
        assert result['status']=='PASS',result
        result['world_and_ledger_saved']=True
        (ROOT/'validation'/('piston-block-entities-'+mode+'.json')).write_text(json.dumps(result,indent=2)+'\n')
finally:
    if server is not None and server.poll() is None:server.communicate(b'stop\n',timeout=100)
    main.write_bytes(old)
