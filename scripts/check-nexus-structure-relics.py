"""Serial native structure abilities and saved tag restart; isolated owned fixture."""
from pathlib import Path
import hashlib,json,shutil,socket,subprocess,time,zipfile
ROOT=Path(__file__).resolve().parents[1]
W=ROOT/'.tools/ronin-check'; S=ROOT/'.tools/scanner-beam-check/server'; J=ROOT/'.tools/jdk-25.0.5+8/bin'
WORK=ROOT/'.tools/nexus-structure-relic-check'; WORK.mkdir(parents=True,exist_ok=True)
world=(S/'nexus-structure-relic-check-world').resolve()
assert world.parent==S.resolve() and world.name=='nexus-structure-relic-check-world'
if world.exists():shutil.rmtree(world)
ns={'__file__':str(W/'run_scanner_map_render.py')}
exec((W/'run_scanner_map_render.py').read_text(encoding='utf8').split('server_classpath =',1)[0],ns)
source=ROOT/'build/libs/govnoshevanie2-0.1.0.jar'
cp=str(source)+';'+(ROOT/'.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf8').splitlines()[3].strip(chr(34))
fixture=ns['compile_probe']('nexus_structure_relic_fixture',[ROOT/'scripts/java/NexusStructureAbilityProbe.java',ROOT/'scripts/java/NexusRuntimeProbeAccess.java',ROOT/'scripts/java/ProbeActors.java',ROOT/'scripts/java/ProbePackets.java',ROOT/'scripts/java/NexusStructureTagChecks.java'],cp,'dev.govnoshevanie2.NexusStructureAbilityProbe','server','nexus-runtime-probe.mixins.json')
disabled=['easyauth','lss','skinrestorer']
for path in (S/'mods').glob('*.jar'):
    try:
        with zipfile.ZipFile(path) as archive:mid=json.loads(archive.read('fabric.mod.json'))['id']
        if 'fixture' in mid or 'probe' in mid:disabled.append(mid)
    except (KeyError,zipfile.BadZipFile):pass
main=S/'mods/govnoshevanie2-0.1.0.jar'; old=main.read_bytes(); server=None
result={'status':'FAIL','tested_mod_sha256':hashlib.sha256(source.read_bytes()).hexdigest(),'phases':{},'world_and_ledger_saved':False}
try:
    shutil.copyfile(source,main)
    baseline=None
    for phase in ('prepare','restart'):
        report=WORK/(phase+'.json');report.unlink(missing_ok=True);log=WORK/(phase+'.log')
        with socket.socket() as test:test.bind(('0.0.0.0',0));port=test.getsockname()[1]
        command=[str(J/'java.exe'),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=2','-Dgv2.structureReport='+str(report),'-Dfabric.addMods='+str(fixture),'-Dfabric.debug.disableModIds='+','.join(disabled),'-jar','fabric-server-launch.jar','--world',world.name,'--port',str(port),'nogui']
        with log.open('w',encoding='utf8') as output:
            server=subprocess.Popen(command,cwd=S,stdin=subprocess.PIPE,stdout=output,stderr=subprocess.STDOUT,creationflags=0x4000)
            for _ in range(300):
                if server.poll() is not None:raise RuntimeError(phase+' server exited')
                if report.exists() and 'Done (' in log.read_text(encoding='utf8',errors='replace'):break
                time.sleep(1)
            else:raise TimeoutError(phase+' produced no report')
            data=json.loads(report.read_text(encoding='utf8'));result['phases'][phase]=data
            server.communicate(b'stop\n',timeout=180)
            saved=server.returncode==0 and 'Successfully drained database queue' in log.read_text(encoding='utf8',errors='replace')
            data['world_and_ledger_saved']=saved;server=None
            if data['status']!='PASS' or not saved:raise AssertionError(phase+': '+str(data))
        chain=json.loads((world/'gv2_nexus/chains.json').read_text(encoding='utf8'))
        snapshot={'routes':chain['routes'],'profiles':[w['profile'] for w in chain['worlds']]}
        if baseline is None:baseline=snapshot
        elif snapshot!=baseline:raise AssertionError('restart changed persisted branch identities')
    result['status']='PASS';result['world_and_ledger_saved']=True
    result['restart_identity']='Both route profiles unchanged; tags rebuilt from saved definitions'
finally:
    if server is not None and server.poll() is None:server.communicate(b'stop\n',timeout=180)
    if server is None or server.poll() is not None:main.write_bytes(old)
    (ROOT/'validation/nexus-structure-relics.json').write_text(json.dumps(result,indent=2)+'\n',encoding='utf8')
print(json.dumps(result),flush=True)
