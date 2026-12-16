"""Decode saved inventories against retired Nexus registries; no player login."""
from pathlib import Path
import hashlib,json,socket,subprocess,time

ROOT=Path(__file__).resolve().parents[1]
W=ROOT/'.tools/ronin-check';WORK=ROOT/'.tools/local-reset-check'
WORK.mkdir(parents=True,exist_ok=True)
ns={'__file__':str(W/'run_scanner_map_render.py')}
exec((W/'run_scanner_map_render.py').read_text(encoding='utf8').split('server_classpath =',1)[0],ns)
source=ROOT/'build/libs/govnoshevanie2-0.1.0.jar'
installed=ROOT/'server/mods/govnoshevanie2-0.1.0.jar'
digest=hashlib.sha256(source.read_bytes()).hexdigest()
assert digest==hashlib.sha256(installed.read_bytes()).hexdigest()
cp=str(source)+';'+(ROOT/'.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf8').splitlines()[3].strip(chr(34))
fixture=ns['compile_probe']('local_nexus_reset_fixture',[ROOT/'scripts/java/NexusLocalResetProbe.java'],cp,'dev.govnoshevanie2.NexusLocalResetProbe','server')
report=WORK/'result.json';report.unlink(missing_ok=True);log=WORK/'server.log'
with socket.socket() as test:test.bind(('0.0.0.0',0));port=test.getsockname()[1]
command=[str(ROOT/'.tools/jdk-25.0.5+8/bin/java.exe'),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=2','-Dfabric.addMods='+str(fixture),'-Dgv2.localResetReport='+str(report),'-jar','fabric-server-launch.jar','--port',str(port),'nogui']
result={'status':'FAIL','tested_mod_sha256':digest,'world_and_ledger_saved':False}
server=None
try:
    with log.open('w',encoding='utf8') as output:
        server=subprocess.Popen(command,cwd=ROOT/'server',stdin=subprocess.PIPE,stdout=output,stderr=subprocess.STDOUT,creationflags=0x08004000)
        for _ in range(240):
            if server.poll() is not None:raise RuntimeError('local server exited before validation')
            if report.exists() and 'Done (' in log.read_text(encoding='utf8',errors='replace'):break
            time.sleep(1)
        else:raise TimeoutError('local post-reset report unavailable')
        result.update(json.loads(report.read_text(encoding='utf8')))
        server.communicate(b'stop\n',timeout=180)
        result['world_and_ledger_saved']=server.returncode==0 and 'Successfully drained database queue' in log.read_text(encoding='utf8',errors='replace')
        if not result['world_and_ledger_saved']:result['status']='FAIL'
finally:
    if server is not None and server.poll() is None:server.communicate(b'stop\n',timeout=180)
    (ROOT/'validation/local-nexus-reset-load.json').write_text(json.dumps(result,indent=2)+'\n',encoding='utf8')
print(json.dumps(result),flush=True)
assert result['status']=='PASS'
