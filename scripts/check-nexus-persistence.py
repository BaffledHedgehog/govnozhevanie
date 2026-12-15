"""Restart/reload regression in the dedicated world left by check-nexus-client.py."""
from pathlib import Path
import hashlib,json,shutil,socket,subprocess,time,zipfile,sys
ROOT=Path(__file__).resolve().parents[1];W=ROOT/'.tools/ronin-check';S=ROOT/'.tools/scanner-beam-check/server';J=ROOT/'.tools/jdk-25.0.5+8/bin'
locate='--locate' in sys.argv
WORK=ROOT/'.tools/nexus-check/visual';report=WORK/('locate.json' if locate else 'persistence.json');report.unlink(missing_ok=True)
if not (S/'nexus-visual-world/gv2_nexus/chains.json').exists():raise RuntimeError('run successful visual check first')
ns={'__file__':str(W/'run_scanner_map_render.py')}
exec((W/'run_scanner_map_render.py').read_text(encoding='utf8').split('server_classpath =',1)[0],ns)
source=ROOT/'build/libs/govnoshevanie2-0.1.0.jar'
cp=str(source)+';'+(ROOT/'.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf8').splitlines()[3].strip(chr(34))
entry='NexusLocateProbe' if locate else 'NexusPersistenceProbe'
fixture=ns['compile_probe']('nexus_persistence_fixture',[ROOT/'scripts/java'/(entry+'.java')],cp,'dev.govnoshevanie2.'+entry,'server')
disabled=['easyauth','lss','skinrestorer']
for p in (S/'mods').glob('*.jar'):
 try:
  with zipfile.ZipFile(p) as z:mid=json.loads(z.read('fabric.mod.json'))['id']
  if 'fixture' in mid or 'probe' in mid:disabled.append(mid)
 except (KeyError,zipfile.BadZipFile):pass
with socket.socket() as test:test.bind(('0.0.0.0',0));port=test.getsockname()[1]
main=S/'mods/govnoshevanie2-0.1.0.jar';old=main.read_bytes();server=None;log=W/'nexus-persistence-server.log';result={'passed':False,'tested_mod_sha256':hashlib.sha256(source.read_bytes()).hexdigest()}
try:
 shutil.copyfile(source,main)
 with log.open('w',encoding='utf8') as output:
  server=subprocess.Popen([str(J/'java.exe'),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=2','-Dgv2.nexusReport='+str(report),'-Dfabric.addMods='+str(fixture),'-Dfabric.debug.disableModIds='+','.join(disabled),'-jar','fabric-server-launch.jar','--world','nexus-visual-world','--port',str(port),'nogui'],cwd=S,stdin=subprocess.PIPE,stdout=output,stderr=subprocess.STDOUT,creationflags=0x4000)
  for i in range(300):
   if server.poll() is not None:raise RuntimeError('persistence server exited')
   if report.exists() and 'Done (' in log.read_text(encoding='utf8',errors='replace'):break
   time.sleep(1)
  else:raise TimeoutError('no persistence report')
  result.update(json.loads(report.read_text(encoding='utf8')))
 if not result['passed']:raise AssertionError(result)
finally:
 if server is not None and server.poll() is None:server.communicate(b'stop\n',timeout=180)
 if server is not None and server.poll() is not None:
  main.write_bytes(old);result['world_and_ledger_saved']=server.returncode==0 and 'Successfully drained database queue' in log.read_text(encoding='utf8',errors='replace')
 (ROOT/'validation'/('nexus-locate.json' if locate else 'nexus-persistence.json')).write_text(json.dumps(result,indent=2)+'\n')
print(json.dumps(result),flush=True)
