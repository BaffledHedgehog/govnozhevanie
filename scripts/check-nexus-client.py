"""One server + a real vanilla/Sodium client on a non-input Windows desktop."""
from pathlib import Path
import hashlib,json,os,shutil,socket,subprocess,sys,time,zipfile
ROOT=Path(__file__).resolve().parents[1];W=ROOT/'.tools/ronin-check';S=ROOT/'.tools/scanner-beam-check/server';T=ROOT/'.tools/scope-render-client';J=ROOT/'.tools/jdk-25.0.5+8/bin'
gallery='--terrain-gallery' in sys.argv
atlas_gallery='--atlas-gallery' in sys.argv
portal_diagnostic='--portal-diagnostic' in sys.argv
if portal_diagnostic and (gallery or atlas_gallery):raise ValueError('portal diagnostic is independent of galleries')
visual_gallery=gallery or atlas_gallery
WORLD='nexus-portal-diagnostic-world' if portal_diagnostic else 'nexus-atlas-visual-world' if atlas_gallery else 'nexus-terrain-visual-world' if gallery else 'nexus-visual-world'
WORK=ROOT/('.tools/nexus-check/portal-diagnostic' if portal_diagnostic else '.tools/nexus-check/atlas-visual' if atlas_gallery else '.tools/nexus-check/terrain-visual' if gallery else '.tools/nexus-check/visual');WORK.mkdir(parents=True,exist_ok=True)
report_prefix='nexus-portal-diagnostic-' if portal_diagnostic else 'nexus-atlas-client-' if atlas_gallery else 'nexus-terrain-client-' if gallery else 'nexus-client-'
report_path=ROOT/'validation'/(report_prefix+('sodium' if '--sodium' in sys.argv else 'vanilla')+'.json')
result={'passed':False,'tested_mod_sha256':None,'renderer':'sodium' if '--sodium' in sys.argv else 'vanilla',
        'portal_diagnostic':portal_diagnostic,'world_and_ledger_saved':False,'error':'Verification has not completed'}
def write_report():
 report_path.parent.mkdir(parents=True,exist_ok=True)
 temporary=report_path.with_name(report_path.name+'.tmp')
 temporary.write_text(json.dumps(result,indent=2)+'\n',encoding='utf8');temporary.replace(report_path)
def uncaught_failure(kind,error,traceback):
 result.update(passed=False,error=kind.__name__+': '+str(error),world_and_ledger_saved=False)
 try:write_report()
 except Exception as reporting_error:print('Could not persist failed Nexus validation: '+str(reporting_error),file=sys.stderr)
 sys.__excepthook__(kind,error,traceback)
if '--compile-only' not in sys.argv:
 sys.excepthook=uncaught_failure
 # Invalidate an earlier PASS before fixture compilation or any process launch.
 write_report()
 result['tested_mod_sha256']=hashlib.sha256((ROOT/'build/libs/govnoshevanie2-0.1.0.jar').read_bytes()).hexdigest()
 write_report()
for name in ('phase.json','phase.tmp','command.txt','fail.txt','abort.txt','server-result.json','client-result.json'):(WORK/name).unlink(missing_ok=True)
if portal_diagnostic:
 # Override only this fixture's generated pack. Start from the tested JAR, not
 # potentially newer source assets, so the diagnostic identifies its real path.
 with zipfile.ZipFile(ROOT/'build/libs/govnoshevanie2-0.1.0.jar') as jar:
  shader=jar.read('assets/minecraft/shaders/core/item.fsh').decode('utf8')
  include=jar.read('assets/govnoshevanie2/shaders/include/nexus_portal.glsl')
 diagnostic='''
        // PRIVATE FIXTURE OVERRIDE. Screen quadrants use the same actual UV.
        vec2 diagnosticScreen=gl_FragCoord.xy/ScreenSize;
        bool diagnosticRight=diagnosticScreen.x>=.5;
        bool diagnosticTop=diagnosticScreen.y>=.5;
        if(anchorQuarter>=4){
            if(diagnosticTop&&!diagnosticRight)portalColor=vec4(vec3(clamp(.5+cameraYaw*1000.,0.,1.)),1.);
            else if(diagnosticTop)portalColor=vec4(vec3(fract(length(center)*128.)),1.);
            else if(!diagnosticRight)portalColor=vec4(cameraOrientation*.5+.5,1.);
            else portalColor=vec4(nexusPortalUv,clamp(abs(determinant)*10000.,0.,1.),1.);
        }else{
            // TL actual inputs/live time; TR fixed camera/live time;
            // BL fixed camera/time100; BR fixed camera/time100/screen UV.
            if(diagnosticTop&&diagnosticRight)
                portalColor=nexus_portal(nexusPortalUv,vec3(0.,.707106781187,.707106781187),4.031128875,0.,1.,0,GameTime*1200.,Sampler0,nexusCacheOrigin);
            else if(!diagnosticTop&&!diagnosticRight)
                portalColor=nexus_portal(nexusPortalUv,vec3(0.,.707106781187,.707106781187),4.031128875,0.,1.,0,100.,Sampler0,nexusCacheOrigin);
            else if(!diagnosticTop)
                portalColor=nexus_portal(fract(diagnosticScreen*2.),vec3(0.,.707106781187,.707106781187),4.031128875,0.,1.,0,100.,Sampler0,nexusCacheOrigin);
        }
        if(abs(diagnosticScreen.x-.5)<.002||abs(diagnosticScreen.y-.5)<.003)portalColor=vec4(1,0,0,1);
        // Bottom stripe identifies the bounded phase-field cache path.
        if(diagnosticScreen.y<.025){
            portalColor=vec4(0,1,1,1);
        }
'''
 marker='        portalColor = apply_fog(portalColor,'
 if shader.count(marker)!=1:raise RuntimeError('Diagnostic shader insertion marker changed')
 (WORK/'portal-diagnostic-item.fsh').write_text(shader.replace(marker,diagnostic+marker),encoding='utf8')
 (WORK/'portal-diagnostic-include.glsl').write_bytes(include)
 (WORK/'portal-diagnostic-source.json').write_text(json.dumps({'item_shader_sha256':hashlib.sha256(shader.encode()).hexdigest(),'include_sha256':hashlib.sha256(include).hexdigest(),'quadrants':{'top_left':'actual camera / actual UV / live time','top_right':'fixed camera / actual UV / live time','bottom_left':'fixed camera / actual UV / time100','bottom_right':'fixed camera / screen quadrant UV / time100'},'raw_after_anchor4':{'top_left':'clamp(.5+yaw*1000)','top_right':'fract(distance*128)','bottom_left':'orientation*.5+.5','bottom_right':'UV.xy / abs(determinant)*10000'},'precision_stripe':'cyan: bounded phase-field cache'},indent=2)+'\n',encoding='utf8')
# This dedicated fixture world is never a normal gameplay world.
fixture_world=(S/WORLD).resolve()
if not fixture_world.is_relative_to(S.resolve()) or fixture_world.name!=WORLD:raise RuntimeError('invalid fixture path')
if fixture_world.exists():shutil.rmtree(fixture_world)
ns={'__file__':str(W/'run_scanner_map_render.py')}
exec((W/'run_scanner_map_render.py').read_text(encoding='utf8').split('server_classpath =',1)[0],ns)
cp=str(ROOT/'build/libs/govnoshevanie2-0.1.0.jar')+';'+(ROOT/'.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf8').splitlines()[3].strip(chr(34))
cp=cp.replace('E:/servers_mew/govnozhevanie',ROOT.as_posix())
fixture_class='NexusAtlasVisualFixture' if atlas_gallery else 'NexusTerrainVisualFixture' if gallery else 'NexusVisualFixture'
client_class='NexusAtlasClientProbe' if atlas_gallery else 'NexusTerrainClientProbe' if gallery else 'NexusClientProbe'
fixture=ns['compile_probe']('nexus_visual_fixture',[ROOT/'scripts/java'/(fixture_class+'.java')]+([ROOT/'scripts/java/NexusRuntimeProbeAccess.java'] if visual_gallery else [ROOT/'scripts/java/NexusGatewayChecks.java',ROOT/'scripts/java/NexusRewardsLootChecks.java',ROOT/'scripts/java/NexusEnchantmentDiscoveryChecks.java',ROOT/'scripts/java/NexusEnchantmentMenuProbeAccess.java']),cp,'dev.govnoshevanie2.'+fixture_class,'server','nexus-runtime-probe.mixins.json' if visual_gallery else 'nexus-discovery-probe.mixins.json')
clientcp=(T/'classpath.txt').read_text(encoding='utf8').strip()+';'+';'.join(str(p) for p in (W/'scanner-map-client-api').glob('*.jar'))
clientcp=clientcp.replace('E:/servers_mew/govnozhevanie',ROOT.as_posix())
probe=ns['compile_probe']('nexus_visual_client',[ROOT/'scripts/java'/(client_class+'.java')],clientcp,client_class,'client')
if '--compile-only' in sys.argv:
 print('Nexus client/server fixtures compiled',flush=True)
 raise SystemExit(0)
with socket.socket() as test:test.bind(('0.0.0.0',0));port=test.getsockname()[1]
launch=(T/'launch.py').read_text(encoding='utf8').replace('GV2RenderTest','GV2NexusClient').replace('127.0.0.1:25565','127.0.0.1:'+str(port)).replace("'-Xmx2G'","'-Xmx1200M'")
if gallery and not atlas_gallery:launch=launch.replace('renderDistance:4','renderDistance:14')
launch=launch.replace('mods = []','mods = ['+repr(str(probe))+']',1)
launch=launch.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2', "+repr('-Dgv2.nexusWork='+str(WORK))+',',1)
if portal_diagnostic:launch=launch.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2', '-Dgv2.portalDiagnostic=true',",1)
launch=launch.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2', "+repr('-Dgv2.nexusRenderer='+('sodium' if '--sodium' in sys.argv else 'vanilla'))+',',1)
launch=launch.replace('args = [',"import sys\nsys.path.insert(0,str(project/'scripts'))\nfrom client_process import run_client\nargs = [",1)
launch=launch.replace("'client-console.log'","'nexus-visual-client.log'").replace('subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)','run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT, timeout=540)')
if portal_diagnostic:launch=launch.replace('timeout=540','timeout=90')
launchpath=W/'launch_nexus_visual.py';launchpath.write_text(launch,encoding='utf8')
main=S/'mods/govnoshevanie2-0.1.0.jar';old=main.read_bytes();server=None;client_runner=None;log=W/'nexus-visual-server.log';tested=hashlib.sha256((ROOT/'build/libs/govnoshevanie2-0.1.0.jar').read_bytes()).hexdigest()
backup=W/'nexus-visual-original-mod.jar'
disabled=['easyauth','lss','skinrestorer']
for p in (S/'mods').glob('*.jar'):
 try:
  with zipfile.ZipFile(p) as z:mid=json.loads(z.read('fabric.mod.json'))['id']
  if 'fixture' in mid or 'probe' in mid:disabled.append(mid)
 except (KeyError,zipfile.BadZipFile):pass
result['tested_mod_sha256']=tested
try:
 backup.write_bytes(old)
 shutil.copyfile(ROOT/'build/libs/govnoshevanie2-0.1.0.jar',main)
 with log.open('w',encoding='utf8') as output:
  server=subprocess.Popen([str(J/'java.exe'),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=2','-Dgv2.nexusWork='+str(WORK)]+(['-Dgv2.portalDiagnostic=true'] if portal_diagnostic else [])+['-Dfabric.addMods='+str(fixture),'-Dfabric.debug.disableModIds='+','.join(disabled),'-jar','fabric-server-launch.jar','--world',WORLD,'--port',str(port),'nogui'],cwd=S,stdin=subprocess.PIPE,stdout=output,stderr=subprocess.STDOUT,creationflags=0x4000)
  for i in range(150):
   if server.poll() is not None:raise RuntimeError('visual server exited')
   text=log.read_text(encoding='utf8',errors='replace')
   if 'Done (' in text and 'Resource pack created successfully' in text:break
   time.sleep(1)
  else:raise TimeoutError('visual server startup/pack timeout')
 renderer=['--no-nvidium'] if '--sodium' in sys.argv else ['--vanilla-renderer']
 client_runner=subprocess.Popen([sys.executable,str(launchpath),*renderer],cwd=W)
 deadline=time.monotonic()+550
 while client_runner.poll() is None:
  if server.poll() is not None:raise RuntimeError('visual server exited during client verification: '+str(server.returncode))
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
 if result['passed']:result.pop('error',None)
 if portal_diagnostic:result['diagnostic']=json.loads((WORK/'portal-diagnostic-source.json').read_text(encoding='utf8'))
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
 if not result['passed']:raise AssertionError('Nexus verification failed: '+str(client.get('error',native.get('error','inspect validation report'))))
except BaseException as failure:
 result.update(passed=False,error=type(failure).__name__+': '+str(failure),world_and_ledger_saved=False)
 raise
finally:
 try:
  if client_runner is not None and client_runner.poll() is None:
   try:
    (WORK/'abort.txt').write_text('Nexus verification aborted; stop the private fixture client',encoding='utf8')
    client_runner.wait(timeout=45)
   except BaseException as client_cleanup:
    result.update(passed=False,world_and_ledger_saved=False,
                  client_cleanup_error=type(client_cleanup).__name__+': '+str(client_cleanup))
    result.setdefault('error',result['client_cleanup_error'])
  if server is not None and server.poll() is None:
   try:server.communicate(b'stop\n',timeout=180)
   except (subprocess.TimeoutExpired,BrokenPipeError,OSError) as stopping:
    result.update(passed=False,error=result.get('error',type(stopping).__name__+': '+str(stopping)),
                  shutdown_error=type(stopping).__name__+': '+str(stopping),world_and_ledger_saved=False,
                  server_pid=server.pid,original_mod_backup=str(backup))
  if server is None or server.poll() is not None:
   main.write_bytes(old);backup.unlink(missing_ok=True);result['original_mod_restored']=True
  if server is not None and server.poll() is not None:
   saved_log=log.read_text(encoding='utf8',errors='replace')
   result['clean_shutdown_observed']=server.returncode==0 and 'Successfully drained database queue' in saved_log
   result['world_and_ledger_saved']=bool(result['passed'] and result['clean_shutdown_observed'])
   if not result['clean_shutdown_observed']:result.update(passed=False,error=result.get('error','Server did not stop cleanly and drain Ledger'))
   if 'Serialization errors:' in saved_log:
    result.update(passed=False,world_and_ledger_saved=False,storage_error='native player/entity serialization reported an error')
 except BaseException as cleanup:
  result.update(passed=False,world_and_ledger_saved=False,cleanup_error=type(cleanup).__name__+': '+str(cleanup))
  result.setdefault('error',result['cleanup_error'])
 finally:write_report()
if not result['passed']:raise AssertionError('Nexus verification failed; inspect '+str(report_path))
print(json.dumps({'passed':result['passed'],'checks':len(result.get('server',{}).get('checks',[])),'renderer':result['renderer']}),flush=True)
