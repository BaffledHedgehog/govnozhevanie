"""Two sequential fresh-cache real clients on one reversible Nether fluid fixture."""
from __future__ import annotations
import hashlib
import json
import shutil
import socket
import subprocess
import sys
import time
import zipfile
from pathlib import Path
from PIL import Image

ROOT=Path(__file__).resolve().parents[1]
W=ROOT/'.tools/ronin-check'
S=ROOT/'.tools/scanner-beam-check/server'
T=ROOT/'.tools/scope-render-client'
J=ROOT/'.tools/jdk-25.0.5+8/bin'
WORK=W/'voxy-fluid-edge'
INSTANCE=Path('C:/Users/yarik_temp/AppData/Roaming/FreesmLauncher/instances/26.3/minecraft')
VOXY=INSTANCE/'mods/voxy-0.2.20-beta.jar'
LEGACY='--legacy-artifacts' in sys.argv
SOURCE=ROOT/('server/mods/govnoshevanie2-0.1.0.jar' if LEGACY else 'build/libs/govnoshevanie2-0.1.0.jar')
COMPAT=INSTANCE/'mods/govnoshevanie2-voxy-compat-0.1.0.jar' if LEGACY else ROOT/'voxy-compat/build/libs/govnoshevanie2-voxy-compat-0.1.1.jar'
MAIN=S/'mods/govnoshevanie2-0.1.0.jar'
PREFIX='legacy-' if LEGACY else ''
REPORT=ROOT/('validation/voxy-fluid-edge'+('-legacy' if LEGACY else '')+'.json')
USE_NVIDIUM='--nvidium' in sys.argv
if LEGACY:
    for path,expected in ((SOURCE,'f44d1459e00393e9032b4c310aadb5869d3770dcf2cf2ed3539c522b24bfb7ad'),
                          (COMPAT,'fc2472f68cad82b3ae38332e65aedbfaee7c31b2789c8491fa21dd1ddbd74cc4')):
        if hashlib.sha256(path.read_bytes()).hexdigest()!=expected:raise AssertionError('shipped artifact mismatch: '+str(path))
WORK.mkdir(parents=True,exist_ok=True)
with socket.socket() as reservation:
    reservation.bind(('0.0.0.0',0)); PORT=reservation.getsockname()[1]
helper={'__file__':str(W/'run_scanner_map_render.py')}
exec((W/'run_scanner_map_render.py').read_text(encoding='utf8').split('server_classpath =',1)[0],helper)
compile_probe=helper['compile_probe']
server_classpath=str(SOURCE)+';'+(ROOT/'.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf8').splitlines()[3].strip('"')
fixture=compile_probe('voxy_fluid_edge_fixture',[ROOT/'scripts/java/VoxyFluidEdgeFixture.java'],server_classpath,'dev.govnoshevanie2.VoxyFluidEdgeFixture','server')
api=W/'voxy-fluid-client-api'
api.mkdir(parents=True,exist_ok=True)
with zipfile.ZipFile(next((INSTANCE/'mods').glob('fabric-api-*.jar'))) as bundle:
    for name in bundle.namelist():
        if name.startswith(('META-INF/jars/fabric-api-base-','META-INF/jars/fabric-lifecycle-events-v1-')) and name.endswith('.jar'):
            target=api/Path(name).name
            if not target.exists():target.write_bytes(bundle.read(name))
client_classpath=(T/'classpath.txt').read_text(encoding='utf8').strip()+';'+';'.join(str(p) for p in api.glob('*.jar'))
probe=compile_probe('voxy_fluid_edge_probe',[ROOT/'scripts/java/VoxyFluidEdgeClientProbe.java',ROOT/'scripts/java/probe/OrdinarySkyFrameCapture.java',ROOT/'scripts/java/probe/OrdinarySkyRenderCaptureMixin.java'],client_classpath,'dev.govnoshevanie2.VoxyFluidEdgeClientProbe','client','voxy-fluid-edge.mixins.json')
for path in WORK.iterdir():
    if path.is_file():path.unlink()
original=MAIN.read_bytes()
server=None
games=[]
result={'status':'FAIL','variants':{},'legacy_artifacts':LEGACY,'test_only_fog_mode':'off','test_requested_fov_degrees':30,'tested_mod_sha256':hashlib.sha256(SOURCE.read_bytes()).hexdigest(),'voxy_sha256':hashlib.sha256(VOXY.read_bytes()).hexdigest(),'compat_sha256':hashlib.sha256(COMPAT.read_bytes()).hexdigest(),'scope':'Reproduction fixture. A passing capture without magenta does not establish that the reported live scene is fixed.'}
def wait_for(predicate,seconds,message):
    until=time.monotonic()+seconds
    while time.monotonic()<until:
        if predicate():return
        if server is not None and server.poll() is not None:raise RuntimeError('fluid server exited')
        time.sleep(.25)
    raise TimeoutError(message)
def remove_private(path):
    resolved=path.resolve()
    if resolved.parent!=W.resolve() or not resolved.name.startswith('voxy-fluid-'):
        raise RuntimeError('fluid cleanup escaped bounded directory')
    if resolved.exists():shutil.rmtree(resolved) if resolved.is_dir() else resolved.unlink()
try:
    shutil.copyfile(SOURCE,MAIN)
    disabled=['easyauth','lss','skinrestorer']
    for path in (S/'mods').glob('*.jar'):
        try:
            with zipfile.ZipFile(path) as archive:mod_id=json.loads(archive.read('fabric.mod.json'))['id']
            if 'fixture' in mod_id or 'probe' in mod_id:disabled.append(mod_id)
        except (KeyError,OSError,zipfile.BadZipFile,json.JSONDecodeError):pass
    server_log=WORK/'server.log'
    with server_log.open('w',encoding='utf8') as output:
        server=subprocess.Popen([str(J/'java.exe'),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=2','-Dgv2.voxyFluidWork='+str(WORK),'-Dfabric.addMods='+str(fixture),'-Dfabric.debug.disableModIds='+','.join(disabled),'-jar','fabric-server-launch.jar','--port',str(PORT),'nogui'],cwd=S,stdin=subprocess.PIPE,stdout=output,stderr=subprocess.STDOUT,creationflags=0x4000)
        wait_for(lambda:'Done (' in server_log.read_text(encoding='utf8',errors='replace'),180,'fluid server startup')
    for mode in ('stock','compat'):
        game=W/('voxy-fluid-'+mode+'-game');games.append(game);remove_private(game)
        (game/'config').mkdir(parents=True)
        config=json.loads((INSTANCE/'config/voxy-config.json').read_text(encoding='utf8'))
        config.update(enabled=True,enable_rendering=True,ingest_enabled=True,section_render_distance=64.0,service_threads=1,fog_mode='off')
        (game/'config/voxy-config.json').write_text(json.dumps(config),encoding='utf8')
        (WORK/'mode.txt').write_text(mode,encoding='utf8')
        launch=(T/'launch.py').read_text(encoding='utf8').replace('GV2RenderTest','GV2VoxyFluid').replace('127.0.0.1:25565',f'127.0.0.1:{PORT}')
        launch=launch.replace("game = work / 'game'",'game = Path('+repr(str(game))+')').replace("'-Xmx2G'","'-Xmx1200M'").replace('fov:1.0','fov:0.0')
        launch=launch.replace("'--width', '960', '--height', '540'","'--width', '1920', '--height', '1080'")
        mods=[str(VOXY),str(probe)]+([str(COMPAT)] if mode=='compat' else [])
        launch=launch.replace('mods = []','mods = '+repr(mods),1)
        launch=launch.replace('args = [',"import sys\nsys.path.insert(0,str(project/'scripts'))\nfrom client_process import run_client\nargs = [",1)
        launch=launch.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2', "+repr('-Dgv2.voxyFluidWork='+str(WORK))+','+repr('-Dgv2.voxyFluidMode='+mode)+',',1)
        log_name='voxy-fluid-'+mode+'-console.log'
        launch=launch.replace("'client-console.log'",repr(log_name))
        launch=launch.replace('subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)','run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT, timeout=420)')
        launcher=W/('voxy-fluid-'+mode+'-launch.py');launcher.write_text(launch,encoding='utf8')
        subprocess.run([sys.executable,str(launcher),* ([] if USE_NVIDIUM else ['--no-nvidium'])],cwd=W,timeout=440,check=True)
        client=json.loads((WORK/(mode+'-client-result.json')).read_text(encoding='utf8'))
        if not client.get('passed'):raise AssertionError(client)
        log=(W/log_name).read_text(encoding='utf8',errors='replace')
        shutil.copyfile(W/log_name,ROOT/'validation'/(PREFIX+log_name))
        if 'Failed to apply post effect' in log:raise AssertionError('fluid client post effect disabled')
        captures={}
        for phase in ('near','far'):
            for when in ('before','after'):
                name=f'fluid-{mode}-{phase}-{when}.png'
                source=game/'screenshots'/name
                image=Image.open(source).convert('RGB')
                # Exclude bottom packet/HUD rows; scan only projected fixture wall.
                x,y,z=client['evidence'][phase]['x'],client['evidence'][phase]['y'],client['evidence'][phase]['z']
                import math
                scale=image.height/(2*math.tan(math.radians(client['evidence'][phase]['fov']/2)))
                distance=256-z
                if not all(math.isfinite(v) for v in (x,y,z,scale,distance)) or distance<=0 or abs(y-161.62)>.02:
                    raise AssertionError('fluid camera projection is invalid: '+str(client['evidence'][phase]))
                box=(max(0,int(image.width/2+(-25-x)*scale/distance)),max(0,int(image.height/2-(166-y)*scale/distance)),min(image.width,int(image.width/2+(25-x)*scale/distance)+1),min(image.height,int(image.height/2-(157-y)*scale/distance)+1))
                if not (0<=box[0]<box[2]<=image.width and 0<=box[1]<box[3]<=image.height):
                    raise AssertionError('fluid wall crop is invalid: '+str(box))
                crop=image.crop(box);pixels=list(crop.getdata())
                magenta=sum(r>240 and b>240 and g<16 for r,g,b in pixels)
                captures[phase+'_'+when]={'capture':PREFIX+name,'wall_crop':box,'pixels':len(pixels),'bright_magenta':magenta,'distinct_wall_colors':len(set(pixels)),'max_red':max(p[0] for p in pixels),'max_blue':max(p[2] for p in pixels)}
                shutil.copyfile(source,ROOT/'validation'/(PREFIX+name))
        result['variants'][mode]={'client':client,'captures':captures,'fresh_cache':True}
        if captures['far_after']['distinct_wall_colors']<8:
            raise AssertionError('fluid LOD wall is visually empty or fully fogged: '+mode)
        remove_private(game)
    (WORK/'finish').write_text('finish',encoding='utf8')
    wait_for(lambda:(WORK/'server-result.json').exists(),60,'fluid restoration')
    result['server']=json.loads((WORK/'server-result.json').read_text(encoding='utf8'))
    server.communicate(b'stop\n',timeout=120)
    result['clean_shutdown']=server.returncode==0 and 'Successfully drained database queue' in server_log.read_text(encoding='utf8',errors='replace')
    if not result['server'].get('passed') or not result['clean_shutdown']:raise AssertionError('fluid fixture cleanup failed')
    result['status']='PASS' if all(v['captures']['far_after']['bright_magenta']==0 for v in result['variants'].values()) else 'REPRODUCED'
    result['reported_artifact_reproduced']=result['status']=='REPRODUCED'
finally:
    if server is not None and server.poll() is None:
        (WORK/'finish').write_text('finish',encoding='utf8')
        try:
            wait_for(lambda:(WORK/'server-result.json').exists(),60,'fluid failure restoration')
            server.communicate(b'stop\n',timeout=120)
        except Exception:
            server.kill();server.wait(timeout=20)
    if server is None or server.poll() is not None:MAIN.write_bytes(original)
    REPORT.write_text(json.dumps(result,indent=2)+'\n',encoding='utf8')
    for path in games:remove_private(path)
    for stem in ('voxy_fluid_edge_fixture','voxy_fluid_edge_probe'):
        for suffix in ('-classes','.args','.jar'):
            path=W/(stem+suffix)
            if path.exists():
                resolved=path.resolve()
                if resolved.parent!=W.resolve():raise RuntimeError('probe cleanup escaped work directory')
                shutil.rmtree(resolved) if resolved.is_dir() else resolved.unlink()
    for mode in ('stock','compat'):
        for suffix in ('-launch.py','-console.log'):remove_private(W/('voxy-fluid-'+mode+suffix))
    remove_private(api)
print(json.dumps({'status':result['status'],'report':str(REPORT)}),flush=True)
