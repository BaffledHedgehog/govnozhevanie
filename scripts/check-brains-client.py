"""One bounded vanilla-protocol client on a private non-input desktop."""
from pathlib import Path
import argparse
import hashlib,json,shutil,socket,subprocess,sys,time,zipfile
parser=argparse.ArgumentParser(description='Run the bounded brain/head visual fixture.')
parser.add_argument('--helmet',choices=('none','diamond','advanced'),default='diamond')
options=parser.parse_args()
explicit_helmet=any(value=='--helmet' or value.startswith('--helmet=') for value in sys.argv[1:])
helmet=options.helmet
ROOT=Path(__file__).resolve().parents[1]
W=ROOT/'.tools/phantom-brains-check';S=ROOT/'.tools/scanner-beam-check/server'
T=ROOT/'.tools/scope-render-client';J=ROOT/'.tools/jdk-25.0.5+8/bin'
W.mkdir(parents=True,exist_ok=True)
helper={'__file__':str(ROOT/'.tools/ronin-check/run_scanner_map_render.py')}
exec(Path(helper['__file__']).read_text(encoding='utf-8').split('server_classpath =',1)[0],helper)
servercp=str(ROOT/'build/libs/govnoshevanie2-0.1.0.jar')+';'+(ROOT/'.tools/scanner-beam-check/factory-render-server.args').read_text().splitlines()[3].strip('"')
serverprobe=helper['compile_probe']('brains_visual_fixture',[ROOT/'scripts/java/BrainsVisualFixture.java',ROOT/'scripts/java/ProbeActors.java'],servercp,'dev.govnoshevanie2.BrainsVisualFixture','server')
api=W/'client-api';api.mkdir(exist_ok=True)
launcher=Path('C:/Users/yarik_temp/AppData/Roaming/FreesmLauncher')
with zipfile.ZipFile(next((launcher/'instances/26.3/minecraft/mods').glob('fabric-api-*.jar'))) as bundle:
    for entry in bundle.namelist():
        if entry.startswith(('META-INF/jars/fabric-api-base-','META-INF/jars/fabric-lifecycle-events-v1-')) and entry.endswith('.jar'):
            target=api/Path(entry).name
            if not target.exists():target.write_bytes(bundle.read(entry))
clientcp=(T/'classpath.txt').read_text().strip()+';'+';'.join(str(p) for p in api.glob('*.jar'))
classes=W/'client-classes';classes.mkdir(exist_ok=True)
sources=[ROOT/'scripts/java/BrainsVisualClient.java',ROOT/'scripts/java/probe/OrdinarySkyFrameCapture.java',ROOT/'scripts/java/probe/OrdinarySkyRenderCaptureMixin.java',ROOT/'scripts/java/probe/BrainsHudAccess.java',ROOT/'scripts/java/probe/BrainsGuiFrameCapture.java',ROOT/'scripts/java/probe/BrainsGuiFrameMixin.java']
args=W/'client-compile.args';args.write_text('-encoding\nUTF-8\n-cp\n"'+clientcp.replace('\\','/')+'"\n-d\n"'+classes.as_posix()+'"\n'+'\n'.join('"'+p.as_posix()+'"' for p in sources)+'\n')
subprocess.run([str(J/'javac.exe'),'-J-Xmx256m','@'+str(args)],check=True)
clientprobe=W/'brains_visual_client.jar'
with zipfile.ZipFile(clientprobe,'w',zipfile.ZIP_DEFLATED) as out:
    out.writestr('fabric.mod.json',json.dumps({'schemaVersion':1,'id':'brains_visual_client','version':'1','environment':'client','entrypoints':{'client':['dev.govnoshevanie2.brainsprobe.BrainsVisualClient']},'mixins':['brains-visual.mixins.json'],'depends':{'fabric-api':'*'}}))
    out.writestr('brains-visual.mixins.json',json.dumps({'required':True,'package':'dev.govnoshevanie2.probe.mixin','compatibilityLevel':'JAVA_25','client':['OrdinarySkyRenderCaptureMixin','BrainsHudAccess','BrainsGuiFrameMixin'],'injectors':{'defaultRequire':1}}))
    for p in classes.rglob('*.class'):out.write(p,p.relative_to(classes).as_posix())
launch=(T/'launch.py').read_text(encoding='utf-8')
launch=launch.replace('project = Path(__file__).resolve().parents[2]','project = Path('+repr(str(ROOT))+')',1)
launch=launch.replace('GV2RenderTest','GV2BrainVision').replace('127.0.0.1:25565','127.0.0.1:25577').replace("'-Xmx2G'","'-Xmx1200M'")
launch=launch.replace('mods = []','mods = ['+repr(str(clientprobe))+']',1)
launch=launch.replace('args = [',"import sys\nsys.path.insert(0,str(project/'scripts'))\nfrom client_process import run_client\nargs = [",1)
launch=launch.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2', "+repr('-Dgv2.brainsVisualWork='+str(W))+',',1)
launch=launch.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2', "+repr('-Dgv2.brainHelmet='+helmet)+',',1)
launch=launch.replace('subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)','run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT, timeout=220)')
launchpath=W/'launch.py';launchpath.write_text(launch,encoding='utf-8')
for n in ('ready.txt','result.json','server-result.json','client-stage.txt','server-stage.txt'):(W/n).unlink(missing_ok=True)
for p in (W/'game/screenshots').glob('brain*.png'):p.unlink()
with socket.socket() as test:
    if test.connect_ex(('127.0.0.1',25577))==0:raise RuntimeError('test port busy')
disabled=['easyauth','lss','skinrestorer']
for p in (S/'mods').glob('*.jar'):
    try:
        with zipfile.ZipFile(p) as z:mid=json.loads(z.read('fabric.mod.json')).get('id','')
        if 'fixture' in mid or 'probe' in mid:disabled.append(mid)
    except (KeyError,zipfile.BadZipFile):pass
main=S/'mods/govnoshevanie2-0.1.0.jar';old=main.read_bytes();server=None
source=ROOT/'build/libs/govnoshevanie2-0.1.0.jar'
try:
    shutil.copyfile(source,main)
    with (W/'server.log').open('w',encoding='utf-8') as output:
        server=subprocess.Popen([str(J/'java.exe'),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=2','-Dgv2.brainsVisualWork='+str(W),'-Dgv2.brainHelmet='+helmet,'-Dfabric.addMods='+str(serverprobe),'-Dfabric.debug.disableModIds='+','.join(disabled),'-jar','fabric-server-launch.jar','nogui'],cwd=S,stdin=subprocess.PIPE,stdout=output,stderr=subprocess.STDOUT,creationflags=0x4000)
        for _ in range(120):
            if server.poll() is not None:raise RuntimeError('fixture server exited')
            if 'Done (' in (W/'server.log').read_text(encoding='utf-8',errors='replace'):break
            time.sleep(1)
        else:raise TimeoutError('server startup')
        subprocess.run([sys.executable,str(launchpath),'--no-nvidium'],cwd=W,timeout=260,check=True)
        for _ in range(100):
            if (W/'server-result.json').exists():break
            time.sleep(.1)
        server.communicate(b'stop\n',timeout=300)
        assert server.returncode==0 and 'Successfully drained database queue' in (W/'server.log').read_text(encoding='utf-8',errors='replace')
finally:
    if server is not None and server.poll() is None:server.communicate(b'stop\n',timeout=300)
    if server is None or server.poll() is not None:main.write_bytes(old)
result={'client':json.loads((W/'result.json').read_text(encoding='utf-8')),'server':json.loads((W/'server-result.json').read_text(encoding='utf-8')),'world_and_ledger_saved':True,'tested_mod_sha256':hashlib.sha256(source.read_bytes()).hexdigest()}
if not result['client'].get('error'):
    from PIL import Image
    before=Image.open(W/'game/screenshots/brain-head-cracks-before.png').convert('RGB')
    after=Image.open(W/'game/screenshots/brain-head-cracks-after.png').convert('RGB');width,height=before.size
    corners=[]
    for i in range(8):
        r,g,b=before.getpixel((7+i,height-1));corners.append((((r<<4)|(g>>4))/4095*width,height-(((g&15)<<8)|b)/4095*height))
    observed=removed=0
    for i in range(8):
        j=i^2
        if j<i or abs(corners[i][0]-corners[j][0])>2:continue
        x=round(corners[i][0])
        for fraction in (.15,.25,.35,.45,.55,.65,.75,.85):
            y=round(corners[i][1]*(1-fraction)+corners[j][1]*fraction)
            if not (6<x<width-6 and 6<y<height-6):continue
            left,right=before.getpixel((x-5,y)),before.getpixel((x+5,y))
            if max(abs(a-b) for a,b in zip(left,right))>12:continue
            expected=tuple((a+b)/2 for a,b in zip(left,right))
            for dx in (-1,0,1):
                original=before.getpixel((x+dx,y));shown=after.getpixel((x+dx,y))
                if sum(original)>=sum(expected)*.8:continue
                observed+=1
                if sum(shown)>sum(original)*1.25 and max(abs(a-b) for a,b in zip(shown,expected))<24:removed+=1
    result['native_outline_samples']={'observed':observed,'removed':removed}
    result['native_outline_removed']=observed>=8 and removed>=observed*.9
    reference=Image.open(W/'game/screenshots/brain-head-idle.png').convert('RGB')
    head_pixels=sum(max(abs(a-b) for a,b in zip(reference.getpixel((x,y)),after.getpixel((x,y))))>20
                    for y in range(height//2-21,height//2+14) for x in range(width//2-19,width//2+19))
    result['head_crack_pixels_changed']=head_pixels
    darkened=sum(max(reference.getpixel((x,y)))-max(after.getpixel((x,y)))>20 and max(after.getpixel((x,y)))<32
                 for y in range(height//2-21,height//2+14) for x in range(width//2-19,width//2+19))
    result['head_crack_darkened_pixels']=darkened
label='brains-client-'+helmet if explicit_helmet else 'brains-client'
dest=ROOT/'validation'/label;dest.mkdir(exist_ok=True)
for p in (W/'game/screenshots').glob('brain*.png'):shutil.copyfile(p,dest/p.name)
(ROOT/'validation'/(label+'.json')).write_text(json.dumps(result,indent=2)+'\n')
print(json.dumps(result))
assert not result['client'].get('error') and result['server'].get('passed') is True and result['server'].get('own_harvest_flag_cleared_after_eating') is True and result.get('native_outline_removed') is True and result.get('head_crack_pixels_changed',0)>=40 and result.get('head_crack_darkened_pixels',0)>=40
