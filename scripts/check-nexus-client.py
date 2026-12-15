"""One server + a real vanilla/Sodium client on a non-input Windows desktop."""
from pathlib import Path
import hashlib,json,os,shutil,socket,subprocess,sys,time,zipfile
ROOT=Path(__file__).resolve().parents[1];W=ROOT/'.tools/ronin-check';S=ROOT/'.tools/scanner-beam-check/server';T=ROOT/'.tools/scope-render-client';J=ROOT/'.tools/jdk-25.0.5+8/bin'
gallery='--terrain-gallery' in sys.argv
atlas_gallery='--atlas-gallery' in sys.argv
visual_gallery=gallery or atlas_gallery
WORLD='nexus-atlas-visual-world' if atlas_gallery else 'nexus-terrain-visual-world' if gallery else 'nexus-visual-world'
WORK=ROOT/('.tools/nexus-check/atlas-visual' if atlas_gallery else '.tools/nexus-check/terrain-visual' if gallery else '.tools/nexus-check/visual');WORK.mkdir(parents=True,exist_ok=True)
for name in ('phase.json','phase.tmp','command.txt','fail.txt','abort.txt','server-result.json','client-result.json'):(WORK/name).unlink(missing_ok=True)
# This dedicated fixture world is never a normal gameplay world.
fixture_world=(S/WORLD).resolve()
if not fixture_world.is_relative_to(S.resolve()) or fixture_world.name!=WORLD:raise RuntimeError('invalid fixture path')
if fixture_world.exists():shutil.rmtree(fixture_world)
ns={'__file__':str(W/'run_scanner_map_render.py')}
exec((W/'run_scanner_map_render.py').read_text(encoding='utf8').split('server_classpath =',1)[0],ns)
cp=str(ROOT/'build/libs/govnoshevanie2-0.1.0.jar')+';'+(ROOT/'.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf8').splitlines()[3].strip(chr(34))
fixture_class='NexusAtlasVisualFixture' if atlas_gallery else 'NexusTerrainVisualFixture' if gallery else 'NexusVisualFixture'
client_class='NexusAtlasClientProbe' if atlas_gallery else 'NexusTerrainClientProbe' if gallery else 'NexusClientProbe'
fixture=ns['compile_probe']('nexus_visual_fixture',[ROOT/'scripts/java'/(fixture_class+'.java')]+([ROOT/'scripts/java/NexusRuntimeProbeAccess.java'] if visual_gallery else []),cp,'dev.govnoshevanie2.'+fixture_class,'server','nexus-runtime-probe.mixins.json' if visual_gallery else None)
clientcp=(T/'classpath.txt').read_text(encoding='utf8').strip()+';'+';'.join(str(p) for p in (W/'scanner-map-client-api').glob('*.jar'))
probe=ns['compile_probe']('nexus_visual_client',[ROOT/'scripts/java'/(client_class+'.java')],clientcp,client_class,'client')
if '--compile-only' in sys.argv:
 print('Nexus client/server fixtures compiled',flush=True)
 raise SystemExit(0)
with socket.socket() as test:test.bind(('0.0.0.0',0));port=test.getsockname()[1]
launch=(T/'launch.py').read_text(encoding='utf8').replace('GV2RenderTest','GV2NexusClient').replace('127.0.0.1:25565','127.0.0.1:'+str(port)).replace("'-Xmx2G'","'-Xmx1200M'")
if gallery and not atlas_gallery:launch=launch.replace('renderDistance:4','renderDistance:14')
launch=launch.replace('mods = []','mods = ['+repr(str(probe))+']',1)
launch=launch.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2', "+repr('-Dgv2.nexusWork='+str(WORK))+',',1)
launch=launch.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2', "+repr('-Dgv2.nexusRenderer='+('sodium' if '--sodium' in sys.argv else 'vanilla'))+',',1)
launch=launch.replace('args = [',"import sys\nsys.path.insert(0,str(project/'scripts'))\nfrom client_process import run_client\nargs = [",1)
launch=launch.replace("'client-console.log'","'nexus-visual-client.log'").replace('subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)','run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT, timeout=360)')
launchpath=W/'launch_nexus_visual.py';launchpath.write_text(launch,encoding='utf8')
main=S/'mods/govnoshevanie2-0.1.0.jar';old=main.read_bytes();server=None;log=W/'nexus-visual-server.log';tested=hashlib.sha256((ROOT/'build/libs/govnoshevanie2-0.1.0.jar').read_bytes()).hexdigest()
disabled=['easyauth','lss','skinrestorer']
for p in (S/'mods').glob('*.jar'):
 try:
  with zipfile.ZipFile(p) as z:mid=json.loads(z.read('fabric.mod.json'))['id']
  if 'fixture' in mid or 'probe' in mid:disabled.append(mid)
 except (KeyError,zipfile.BadZipFile):pass
result={'passed':False,'tested_mod_sha256':tested,'renderer':'sodium' if '--sodium' in sys.argv else 'vanilla'}
try:
 shutil.copyfile(ROOT/'build/libs/govnoshevanie2-0.1.0.jar',main)
 with log.open('w',encoding='utf8') as output:
  server=subprocess.Popen([str(J/'java.exe'),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=2','-Dgv2.nexusWork='+str(WORK),'-Dfabric.addMods='+str(fixture),'-Dfabric.debug.disableModIds='+','.join(disabled),'-jar','fabric-server-launch.jar','--world',WORLD,'--port',str(port),'nogui'],cwd=S,stdin=subprocess.PIPE,stdout=output,stderr=subprocess.STDOUT,creationflags=0x4000)
  for i in range(150):
   if server.poll() is not None:raise RuntimeError('visual server exited')
   text=log.read_text(encoding='utf8',errors='replace')
   if 'Done (' in text and 'Resource pack created successfully' in text:break
   time.sleep(1)
  else:raise TimeoutError('visual server startup/pack timeout')
 renderer=['--no-nvidium'] if '--sodium' in sys.argv else ['--vanilla-renderer']
 client_runner=subprocess.Popen([sys.executable,str(launchpath),*renderer],cwd=W)
 deadline=time.monotonic()+370
 while client_runner.poll() is None:
  if time.monotonic()>deadline:raise TimeoutError('visual client deadline')
  current_log=log.read_text(encoding='utf8',errors='replace')
  if 'SEVERE: Nexus activation failed' in current_log:(WORK/'abort.txt').write_text('server rejected dimension compilation; inspect server log')
  if (WORK/'server-result.json').exists():
   try:
    failure=json.loads((WORK/'server-result.json').read_text(encoding='utf8'))
    if not failure.get('passed'):(WORK/'abort.txt').write_text('server fixture failed: '+failure.get('error','unknown error'))
   except (json.JSONDecodeError,FileNotFoundError):pass
  time.sleep(.5)
 if client_runner.returncode:raise subprocess.CalledProcessError(client_runner.returncode,[str(launchpath)])
 for i in range(100):
  if (WORK/'server-result.json').exists():break
  if server.poll() is not None:raise RuntimeError('visual server exited')
  time.sleep(.1)
 client=json.loads((WORK/'client-result.json').read_text(encoding='utf8'));native=json.loads((WORK/'server-result.json').read_text(encoding='utf8'))
 result.update({'client':client,'server':native,'passed':client.get('passed') and native.get('passed')})
 for name in client.get('captures',[]):
  source=W/'game/screenshots'/name
  if source.exists():shutil.copyfile(source,ROOT/'validation'/name)
 if visual_gallery:
  from PIL import Image,ImageStat
  for name in client.get('captures',[]):
   with Image.open(ROOT/'validation'/name) as picture:
    if max(ImageStat.Stat(picture.convert('RGB')).stddev)<12:
     result['passed']=False;result['render_error']='terrain capture contains no visible geometry: '+name
     raise AssertionError(result['render_error'])
 if not result['passed']:raise AssertionError(result)
finally:
 if server is not None and server.poll() is None:server.communicate(b'stop\n',timeout=180)
 if server is not None and server.poll() is not None:
  main.write_bytes(old)
  result['world_and_ledger_saved']=server.returncode==0 and 'Successfully drained database queue' in log.read_text(encoding='utf8',errors='replace')
  if 'Serialization errors:' in log.read_text(encoding='utf8',errors='replace'):
   result['passed']=False;result['storage_error']='native player/entity serialization reported an error'
 report='nexus-atlas-client-' if atlas_gallery else 'nexus-terrain-client-' if gallery else 'nexus-client-'
 (ROOT/'validation'/(report+result['renderer']+'.json')).write_text(json.dumps(result,indent=2)+'\n',encoding='utf8')
if not result['passed']:raise AssertionError(result)
print(json.dumps({'passed':result['passed'],'checks':len(result.get('server',{}).get('checks',[])),'renderer':result['renderer']}),flush=True)
