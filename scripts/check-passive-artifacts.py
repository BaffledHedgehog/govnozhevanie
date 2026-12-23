"""Serial native artifact recipes, menus, passives, valuation and save/restart checks."""
from pathlib import Path
import hashlib,json,shutil,socket,subprocess,time,zipfile

ROOT=Path(__file__).resolve().parents[1]
W=ROOT/'.tools/ronin-check';S=ROOT/'.tools/scanner-beam-check/server';J=ROOT/'.tools/jdk-25.0.5+8/bin'
WORK=ROOT/'.tools/passive-artifact-check';WORK.mkdir(parents=True,exist_ok=True)
world=S/'passive-artifact-check-world'
if world.resolve().parent!=S.resolve() or world.name!='passive-artifact-check-world':raise RuntimeError('invalid fixture world')
if world.exists():shutil.rmtree(world)
ns={'__file__':str(W/'run_scanner_map_render.py')}
exec((W/'run_scanner_map_render.py').read_text(encoding='utf8').split('server_classpath =',1)[0],ns)
source=ROOT/'build/libs/govnoshevanie2-0.1.0.jar'
cp=str(source)+';'+(ROOT/'.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf8').splitlines()[3].strip(chr(34))
cp=cp.replace('E:/servers_mew/govnozhevanie',ROOT.as_posix())
fixture=ns['compile_probe']('passive_artifact_fixture',[ROOT/'scripts/java'/name for name in ('PassiveArtifactProbe.java','ProbeActors.java','ProbePackets.java','ArtifactMobilityChecks.java','ArtifactEnchantingChecks.java','ArtifactUtilityChecks.java','ArtifactCombatChecks.java','ArtifactExpandedChecks.java','ArtifactSurvivalChecks.java','ArtifactLevelAccess.java','ArtifactVisibilityAccess.java','ArtifactProjectileAccess.java','ArtifactRarityChecks.java','ArtifactHighValueChecks.java')],cp,'dev.govnoshevanie2.PassiveArtifactProbe','server')
disabled=['easyauth','lss','skinrestorer']
with zipfile.ZipFile(fixture) as archive: fixture_files={name:archive.read(name) for name in archive.namelist()}
metadata=json.loads(fixture_files['fabric.mod.json']);metadata['mixins']=['passive_artifact_fixture.mixins.json']
fixture_files['fabric.mod.json']=json.dumps(metadata).encode('utf8')
fixture_files['passive_artifact_fixture.mixins.json']=json.dumps({'required':True,'package':'dev.govnoshevanie2.fixture','compatibilityLevel':'JAVA_25','mixins':['ArtifactLevelAccess','ArtifactVisibilityAccess','ArtifactProjectileAccess']}).encode('utf8')
fixture_files['data/gv2_test/loot_table/artifact_chest.json']=json.dumps({'type':'minecraft:chest','pools':[{'rolls':1,'entries':[{'type':'minecraft:item','name':'minecraft:dirt'}]}]}).encode('utf8')
with zipfile.ZipFile(fixture,'w',zipfile.ZIP_DEFLATED) as archive:
    for name,value in fixture_files.items():archive.writestr(name,value)
del fixture_files
for path in (S/'mods').glob('*.jar'):
    try:
        with zipfile.ZipFile(path) as archive:mid=json.loads(archive.read('fabric.mod.json'))['id']
        if 'fixture' in mid or 'probe' in mid:disabled.append(mid)
    except (KeyError,zipfile.BadZipFile):pass
main=S/'mods/govnoshevanie2-0.1.0.jar';old=main.read_bytes();server=None
result={'status':'FAIL','tested_mod_sha256':hashlib.sha256(source.read_bytes()).hexdigest(),'phases':{},'world_and_ledger_saved':False}
try:
    shutil.copyfile(source,main)
    for phase in ('write','verify'):
        report=WORK/(phase+'.json');report.unlink(missing_ok=True);log=WORK/(phase+'.log')
        with socket.socket() as test:test.bind(('0.0.0.0',0));port=test.getsockname()[1]
        command=[str(J/'java.exe'),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=2','-Dgv2.passiveArtifactPhase='+phase,'-Dgv2.passiveArtifactReport='+str(report),'-Dfabric.addMods='+str(fixture),'-Dfabric.debug.disableModIds='+','.join(disabled),'-jar','fabric-server-launch.jar','--world',world.name,'--port',str(port),'nogui']
        with log.open('w',encoding='utf8') as output:
            server=subprocess.Popen(command,cwd=S,stdin=subprocess.PIPE,stdout=output,stderr=subprocess.STDOUT,creationflags=0x08004000)
            for _ in range(240):
                if server.poll() is not None:raise RuntimeError(phase+' server exited')
                if report.exists() and 'Done (' in log.read_text(encoding='utf8',errors='replace'):break
                time.sleep(1)
            else:raise TimeoutError(phase+' artifact report timeout')
            data=json.loads(report.read_text(encoding='utf8'))
            all_checks=data.get('checks',[])
            data['check_count']=len(all_checks)
            filtered_checks=[check for check in all_checks if not check.startswith((
                'catalog stat ', 'catalog modifier removed:', 'server-only attribute is hidden'))]
            data['catalogue_assertion_count']=len(all_checks)-len(filtered_checks)
            data['checks']=list(dict.fromkeys(filtered_checks))
            data['repeated_assertion_count']=len(filtered_checks)-len(data['checks'])
            result['phases'][phase]=data
            server.communicate(b'stop\n',timeout=180)
            saved=server.returncode==0 and 'Successfully drained database queue' in log.read_text(encoding='utf8',errors='replace')
            data['world_and_ledger_saved']=saved
            if data['status']!='PASS' or not saved:raise AssertionError(phase+': '+data.get('error','')+'; saved='+str(saved))
    result['status']='PASS';result['world_and_ledger_saved']=True
finally:
    if server is not None and server.poll() is None:server.communicate(b'stop\n',timeout=180)
    if server is None or server.poll() is not None:main.write_bytes(old)
    (ROOT/'validation/passive-artifacts.json').write_text(json.dumps(result,indent=2)+'\n',encoding='utf8')
print(json.dumps({'status':result['status'],'phases':{
    phase:{'status':data['status'],'checks':data.get('check_count',len(data.get('checks',[]))),'metrics':data.get('metrics',{})}
    for phase,data in result['phases'].items()},'world_and_ledger_saved':result['world_and_ledger_saved']}),flush=True)
