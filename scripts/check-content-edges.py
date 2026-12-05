"""Serial, bounded native regressions for newly introduced content interactions."""
from pathlib import Path
import json,shutil,socket,subprocess,time,zipfile,sys
ROOT=Path(__file__).resolve().parents[1];W=ROOT/'.tools/ronin-check';S=ROOT/'.tools/scanner-beam-check/server';J=ROOT/'.tools/jdk-25.0.5+8/bin'
mode=sys.argv[1];entry={'conveyor':'ConveyorQueueEdgeProbe','weak':'WeakPointEdgeProbe','armor':'AdvancedArmorProbe','piston':'PistonCargoEdgeProbe','sound':'SoundVibrationProbe','merge-perf':'ItemMergePerfProbe','merge':'ConveyorMergeProbe','crafter':'CopperCrafterProbe','tab':'TabDimensionProbe','shoes':'ShoeCoversProbe','idle-roof':'IdleRoofProbe','mob-enchants':'MobEnchantRebalanceProbe','anvil-enchants':'AnvilEnchantLevelProbe','discovery-ronin':'DiscoveryRoninProbe','knockback':'StrongKnockbackProbe'}[mode]
ns={'__file__':str(W/'run_scanner_map_render.py')}
exec((W/'run_scanner_map_render.py').read_text(encoding='utf-8').split('server_classpath =',1)[0],ns)
cp=str(ROOT/'build/libs/govnoshevanie2-0.1.0.jar')+';'+(ROOT/'.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf-8').splitlines()[3].strip(chr(34))
sources=[ROOT/'scripts/java'/(entry+'.java')]
if mode in ('weak','armor','shoes','idle-roof','mob-enchants','anvil-enchants','knockback'):sources.extend(ROOT/'scripts/java'/name for name in ('ProbeActors.java','ProbePackets.java'))
if mode=='armor':sources.append(ROOT/'scripts/java/VulnerableProbePlayer.java')
if mode in ('tab','discovery-ronin'):sources.append(ROOT/'scripts/java/ProbePackets.java')
if mode=='merge-perf':sources.append(ROOT/'scripts/java/ItemMergePerfAccess.java')
fixture=ns['compile_probe']('content_edge_'+mode+'_probe',sources,cp,'dev.govnoshevanie2.'+entry,'server','item-merge-perf-test.mixins.json' if mode=='merge-perf' else None)
with socket.socket() as test:
    if test.connect_ex(('127.0.0.1',25577))==0:raise RuntimeError('port busy')
main=S/'mods/govnoshevanie2-0.1.0.jar';old=main.read_bytes();log=W/('content-edge-'+mode+'-server.log');report=W/('content-edge-'+mode+'.json');started=time.time();disabled=['easyauth']
for path in (S/'mods').glob('*.jar'):
    try:
        with zipfile.ZipFile(path) as z:mid=json.loads(z.read('fabric.mod.json'))['id']
        if 'fixture' in mid or 'probe' in mid:disabled.append(mid)
    except (KeyError,zipfile.BadZipFile):pass
server=None
try:
    shutil.copyfile(ROOT/'build/libs/govnoshevanie2-0.1.0.jar',main)
    with log.open('w',encoding='utf-8') as output:
        server=subprocess.Popen([str(J/'java.exe'),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=2','-Dgv2.edgeReport='+str(report),'-Dgv2.beamWork='+str(W),'-Dgv2.armorReport='+str(report),'-Dgv2.copperCrafterResult='+str(report),'-Dfabric.addMods='+str(fixture),'-Dfabric.debug.disableModIds='+','.join(disabled),'-jar','fabric-server-launch.jar','nogui'],cwd=S,stdin=subprocess.PIPE,stdout=output,stderr=subprocess.STDOUT,creationflags=0x4000)
        for i in range(300):
            if server.poll() is not None:raise RuntimeError('server exited')
            if report.exists() and report.stat().st_mtime>=started and 'Done (' in log.read_text(encoding='utf-8',errors='replace'):break
            time.sleep(1)
        else:raise TimeoutError('no report/startup')
        result=json.loads(report.read_text());print(json.dumps({'mode':mode,'status':result['status'],'checks':len(result.get('checks',[])),'failures':result.get('failures',[]),'error':result.get('error','')}),flush=True)
        server.communicate(b'stop\n',timeout=300)
        assert server.returncode==0 and 'Successfully drained database queue' in log.read_text(encoding='utf-8',errors='replace')
        result['world_and_ledger_saved']=True
        name='content-edge-'+mode+('-baseline' if '--baseline' in sys.argv else '')+'.json'
        (ROOT/'validation'/name).write_text(json.dumps(result,indent=2)+'\n')
        if result['status']!='PASS' and '--baseline' not in sys.argv:raise AssertionError(result.get('failures',result.get('error')))
finally:
    try:
        if server is not None and server.poll() is None:server.communicate(b'stop\n',timeout=300)
    finally:
        if server is None or server.poll() is not None:main.write_bytes(old)
