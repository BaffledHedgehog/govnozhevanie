"""Real Voxy/LSS wire delivery of unsaved loaded terrain, on an isolated desktop."""
from pathlib import Path
import hashlib,json,re,shutil,socket,subprocess,sys,time,zipfile,math
from PIL import Image

ROOT=Path(__file__).resolve().parents[1]
W=ROOT/'.tools/ronin-check'
S=ROOT/'.tools/scanner-beam-check/server'
T=ROOT/'.tools/scope-render-client'
J=ROOT/'.tools/jdk-25.0.5+8/bin'
WORK=W/'lss-async-client'
GAME=W/'lss-async-client-game'
API=W/'lss-async-client-api'
INSTANCE=Path('C:/Users/yarik_temp/AppData/Roaming/FreesmLauncher/instances/26.3/minecraft')
WORK.mkdir(parents=True,exist_ok=True)
for path in WORK.iterdir():
    if path.is_file():path.unlink()
with socket.socket() as reservation:
    reservation.bind(('0.0.0.0',0));PORT=reservation.getsockname()[1]
helper={'__file__':str(W/'run_scanner_map_render.py')}
exec((W/'run_scanner_map_render.py').read_text(encoding='utf8').split('server_classpath =',1)[0],helper)
compile_probe=helper['compile_probe']
cp=str(ROOT/'build/libs/govnoshevanie2-0.1.0.jar')+';'+(ROOT/'.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf8').splitlines()[3].strip('"')
cp=cp.replace('E:/servers_mew/govnozhevanie',ROOT.as_posix())
cp+=';'+str(ROOT/'.tools/compile-libs/lod-server-support-fabric-0.24.0+26.3.jar')+';'+str(ROOT/'.tools/compile-libs/lss-common-0.24.0.jar')
fixture=compile_probe('lss_async_client_fixture',[ROOT/'scripts/java/LssAsyncVisualFixture.java'],cp,'dev.govnoshevanie2.LssAsyncVisualFixture','server')
API.mkdir(parents=True,exist_ok=True)
with zipfile.ZipFile(next((INSTANCE/'mods').glob('fabric-api-*.jar'))) as archive:
    for name in archive.namelist():
        if name.startswith(('META-INF/jars/fabric-api-base-','META-INF/jars/fabric-lifecycle-events-v1-')) and name.endswith('.jar'):
            target=API/Path(name).name
            if not target.exists():target.write_bytes(archive.read(name))
client_cp=(T/'classpath.txt').read_text(encoding='utf8').strip()+';'+';'.join(str(p) for p in API.glob('*.jar'))
probe=compile_probe('lss_async_client_probe',[ROOT/'scripts/java/LssAsyncClientProbe.java'],client_cp,'dev.govnoshevanie2.LssAsyncClientProbe','client')

def remove_owned(path):
    path=path.resolve()
    if path.parent!=W.resolve() or not path.name.startswith(('lss-async-client','lss_async_client')):
        raise RuntimeError('client cleanup escaped private work')
    if path.exists():shutil.rmtree(path) if path.is_dir() else path.unlink()

remove_owned(GAME)
(GAME/'config').mkdir(parents=True)
config=json.loads((INSTANCE/'config/voxy-config.json').read_text(encoding='utf8'))
config.update(enabled=True,enable_rendering=True,ingest_enabled=True,section_render_distance=32.0,service_threads=1,fog_mode='off')
(GAME/'config/voxy-config.json').write_text(json.dumps(config),encoding='utf8')
launch=(T/'launch.py').read_text(encoding='utf8').replace('GV2RenderTest','GV2LssAsync').replace('127.0.0.1:25565',f'127.0.0.1:{PORT}')
launch=launch.replace("game = work / 'game'",'game = Path('+repr(str(GAME))+')').replace("'-Xmx2G'","'-Xmx1200M'")
mods=[str(INSTANCE/'mods/voxy-0.2.20-beta.jar'),str(INSTANCE/'mods/lod-server-support-fabric-0.24.0+26.3.jar'),str(ROOT/'voxy-compat/build/libs/govnoshevanie2-voxy-compat-0.1.2.jar'),str(probe)]
launch=launch.replace('mods = []','mods = '+repr(mods),1)
launch=launch.replace('args = [',"import sys\nsys.path.insert(0,str(project/'scripts'))\nfrom client_process import run_client\nargs = [",1)
launch=launch.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2', "+repr('-Dgv2.lssClientWork='+str(WORK))+',',1)
launch=launch.replace("'client-console.log'","'lss-async-client-console.log'")
launch=launch.replace('subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)','run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT, timeout=300)')
launcher=W/'lss-async-client-launch.py';launcher.write_text(launch,encoding='utf8')
MAIN=S/'mods/govnoshevanie2-0.1.0.jar';old_main=MAIN.read_bytes()
CONFIG=S/'config/lss-server-config.yaml';old_config=CONFIG.read_bytes()
private=old_config.decode('utf8')
private=re.sub(r'(?m)^([ \t]+backfill:\r?\n[ \t]+enabled:)[ \t]*true',r'\1 false',private)
private=re.sub(r'(?m)^([ \t]+default_chunks:)[^\r\n]*',r'\1 32',private)
private=re.sub(r'(?m)^([ \t]+"minecraft:(?:overworld|the_nether|the_end)":)[^\r\n]*',r'\1 32',private)
if re.search(r'(?m)^updates:',private):
    if re.search(r'(?m)^  dirty_broadcast_interval_ticks:',private):
        private=re.sub(r'(?m)^  dirty_broadcast_interval_ticks:[^\r\n]*','  dirty_broadcast_interval_ticks: 20',private)
    else:private=private.replace('updates:','updates:\n  dirty_broadcast_interval_ticks: 20',1)
else:private+='\nupdates:\n  dirty_broadcast_interval_ticks: 20\n'

report={'status':'FAIL','tested_mod_sha256':hashlib.sha256((ROOT/'build/libs/govnoshevanie2-0.1.0.jar').read_bytes()).hexdigest(),'client_ingestion_enabled':True,'fresh_voxy_cache':True,'wire_source_proof':'target chunks remain absent from native client throughout; no prior Voxy cache'}
server=None
def wait_for(predicate,timeout,message):
    deadline=time.monotonic()+timeout
    while time.monotonic()<deadline:
        if predicate():return
        if server is not None and server.poll() is not None:raise RuntimeError('LSS client test server exited')
        time.sleep(.25)
    raise TimeoutError(message)
try:
    CONFIG.write_text(private,encoding='utf8');shutil.copyfile(ROOT/'build/libs/govnoshevanie2-0.1.0.jar',MAIN)
    disabled=['easyauth','skinrestorer']
    for path in (S/'mods').glob('*.jar'):
        try:
            with zipfile.ZipFile(path) as archive:mod_id=json.loads(archive.read('fabric.mod.json'))['id']
            if 'fixture' in mod_id or 'probe' in mod_id:disabled.append(mod_id)
        except (OSError,KeyError,zipfile.BadZipFile,json.JSONDecodeError):pass
    log=WORK/'server.log'
    with log.open('w',encoding='utf8') as output:
        server=subprocess.Popen([str(J/'java.exe'),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=2','-Dgv2.lssClientWork='+str(WORK),'-Dfabric.addMods='+str(fixture),'-Dfabric.debug.disableModIds='+','.join(disabled),'-jar','fabric-server-launch.jar','--port',str(PORT),'nogui'],cwd=S,stdin=subprocess.PIPE,stdout=output,stderr=subprocess.STDOUT,creationflags=0x4000)
    wait_for(lambda:'Done (' in log.read_text(encoding='utf8',errors='replace'),180,'LSS server startup')
    subprocess.run([sys.executable,str(launcher),'--no-nvidium'],cwd=W,timeout=320,check=True)
    wait_for(lambda:(WORK/'server-result.json').exists(),60,'LSS fixture restoration')
    client=json.loads((WORK/'client-result.json').read_text(encoding='utf8'))
    fixture_report=json.loads((WORK/'server-result.json').read_text(encoding='utf8'))
    report.update(client=client,server=fixture_report)
    assert client['passed'] and fixture_report['passed'],report
    assert client['target_chunks_native_full_false'],client
    image=Image.open(GAME/'screenshots/lss-async-wire.png').convert('RGB')
    camera=client['camera'];distance=252-camera['z']
    assert distance>100 and abs(camera['y']-304.62)<.03,camera
    scale=image.height/(2*math.tan(math.radians(camera['fov']/2)))
    box=(max(0,int(image.width/2+(-16-camera['x'])*scale/distance)),max(0,int(image.height/2-(313-camera['y'])*scale/distance)),min(image.width,int(image.width/2+(32-camera['x'])*scale/distance)),min(image.height,int(image.height/2-(300-camera['y'])*scale/distance)))
    assert box[0]<box[2] and box[1]<box[3],box
    pixels=list(image.crop(box).get_flattened_data())
    red=sum(r>60 and r>g*1.6 and r>b*1.5 for r,g,b in pixels)
    white=sum(min(r,g,b)>110 and max(r,g,b)-min(r,g,b)<35 for r,g,b in pixels)
    report['wall_framebuffer']={'crop':box,'red_pixels':red,'white_pixels':white,'pixels':len(pixels)}
    shutil.copyfile(GAME/'screenshots/lss-async-wire.png',ROOT/'validation/lss-async-wire.png')
    assert red>len(pixels)*.08 and white>len(pixels)*.08,{'red':red,'white':white,'pixels':len(pixels)}
    updated=Image.open(GAME/'screenshots/lss-async-wire-updated.png').convert('RGB')
    changed=list(updated.crop(box).get_flattened_data())
    blue=sum(b>45 and b>r*1.35 and b>g*1.15 for r,g,b in changed)
    yellow=sum(r>65 and g>55 and b<min(r,g)*.65 for r,g,b in changed)
    report['updated_wall_framebuffer']={'crop':box,'blue_pixels':blue,'yellow_pixels':yellow,'pixels':len(changed)}
    shutil.copyfile(GAME/'screenshots/lss-async-wire-updated.png',ROOT/'validation/lss-async-wire-updated.png')
    assert client['same_cache_repaint_requested'] and fixture_report['repainted_existing_columns'],report
    assert fixture_report['dirty_broadcast_interval_ticks']==20,fixture_report
    assert blue>len(changed)*.08 and yellow>len(changed)*.08,report['updated_wall_framebuffer']

    server.communicate(b'stop\n',timeout=120)
    assert server.returncode==0 and 'Successfully drained database queue' in log.read_text(encoding='utf8',errors='replace')
    report['world_and_ledger_saved']=True;report['status']='PASS'
finally:
    if server is not None and server.poll() is None:
        (WORK/'finish').write_text('finish',encoding='utf8')
        wait_for(lambda:(WORK/'server-result.json').exists(),60,'LSS failure restoration')
        server.communicate(b'stop\n',timeout=120)
    if server is None or server.poll() is not None:MAIN.write_bytes(old_main);CONFIG.write_bytes(old_config)
    (ROOT/'validation/lss-async-client.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf8')
    remove_owned(GAME);remove_owned(API);remove_owned(launcher)
    for stem in ('lss_async_client_fixture','lss_async_client_probe'):
        for suffix in ('-classes','.args','.jar'):remove_owned(W/(stem+suffix))
print(json.dumps({'status':report['status'],'report':'validation/lss-async-client.json'}),flush=True)
