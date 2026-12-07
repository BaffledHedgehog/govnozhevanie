#!/usr/bin/env python3
"""Agent-only bounded Ronin check using the existing isolated render fixture.

Requires the pinned tools, .tools/scanner-beam-check/server and scope-render-client.
Never starts the user gameplay server or deploys remotely.
"""
from pathlib import Path
import subprocess,os,json,zipfile,shutil,time,socket
ROOT=Path(__file__).resolve().parents[1];W=ROOT/'.tools/ronin-check';W.mkdir(parents=True,exist_ok=True)
S=ROOT/'.tools/scanner-beam-check/server';J=ROOT/'.tools/jdk-25.0.5+8/bin'
T=ROOT/'.tools/scope-render-client';PROBE='ronin-test-fixture.jar'
def run(args): subprocess.run(args,cwd=ROOT,check=True)
def compile_probe(name,source,cp,entry,kind):
 cp=cp.replace(chr(92),'/')
 c=W/(name+'-classes'); c.mkdir(exist_ok=True)
 extras=['RoninMeshCheck.java','VanillaEndermanMathChecks.java'] if kind=='client' else ['RecolorRecipeChecks.java','SteelShearsChecks.java','RoninAuthoredChecks.java']
 extra=''.join('"'+(ROOT/'scripts/java'/name).as_posix()+'"\n' for name in extras)
 if kind=='client':extra+='"'+(ROOT/'src/main/java/dev/govnoshevanie2/HumanoidPose.java').as_posix()+'"\n'
 a=W/(name+'.args'); a.write_text('-encoding\nUTF-8\n-cp\n"'+cp+'"\n-d\n"'+c.as_posix()+'"\n"'+source.as_posix()+'"\n'+extra,encoding='utf-8')
 run([str(J/'javac.exe'),'-J-Xmx256m','@'+str(a)])
 out=W/(name+'.jar')
 with zipfile.ZipFile(out,'w',zipfile.ZIP_DEFLATED) as z:
  metadata={'schemaVersion':1,'id':name,'version':'1','environment':kind,'entrypoints':{'main' if kind=='server' else 'client':[entry]},'depends':{'fabric-api':'*'}}
  z.writestr('fabric.mod.json',json.dumps(metadata))
  for p in c.rglob('*.class'):z.write(p,p.relative_to(c).as_posix())
 return out
cp=(ROOT/'.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf-8').splitlines()[3].strip('"')
serverprobe=compile_probe('ronin_fixture',ROOT/'scripts/java/RoninFixture.java',(ROOT/'build/classes/java/main').as_posix()+';'+cp,'dev.govnoshevanie2.RoninFixture','server')
api=W/'client-api';api.mkdir(exist_ok=True)
with zipfile.ZipFile(next(Path('C:/Users/yarik_temp/AppData/Roaming/FreesmLauncher/instances/26.3/minecraft/mods').glob('fabric-api-*.jar'))) as z:
 for n in z.namelist():
  if n.startswith(('META-INF/jars/fabric-api-base-','META-INF/jars/fabric-lifecycle-events-v1-')) and n.endswith('.jar'):(api/Path(n).name).write_bytes(z.read(n))
clientcp=(T/'classpath.txt').read_text().strip()+';'+ ';'.join(p.as_posix() for p in api.glob('*.jar'))
clientprobe=compile_probe('ronin_client_probe',ROOT/'scripts/java/RoninClientProbe.java',clientcp,'RoninClientProbe','client')
source=(T/'launch.py').read_text(encoding='utf-8').replace('127.0.0.1:25565','127.0.0.1:25577').replace('GV2RenderTest','GV2RoninTest').replace("'-Xmx2G'","'-Xmx1200M'").replace('fov:1.0','fov:0.0')
source=source.replace('args = [',"mods.append(str(work/'ronin_client_probe.jar'))\nargs = [",1)
source=source.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2', '-Dgv2.roninWork='+str(work),",1)
source=source.replace('args = [',"import sys\nsys.path.insert(0,str(project/'scripts'))\nfrom client_process import run_client\nargs = [",1)
source=source.replace('subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)','run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT,timeout=220)')
(W/'launch.py').write_text(source,encoding='utf-8')
for n in ['done.txt','scene.txt','heart-click.txt','server-result.json','client-result.json']:
 (W/n).unlink(missing_ok=True)
with socket.socket() as sock:
 assert sock.connect_ex(('127.0.0.1',25577))!=0,'Test port busy'
main=S/'mods/govnoshevanie2-0.1.0.jar'; old=main.read_bytes()
disabled=['skinrestorer','lss']
for p in (S/'mods').glob('*.jar'):
 try:
  with zipfile.ZipFile(p) as z:d=json.loads(z.read('fabric.mod.json'))
  if 'probe' in d.get('id','') or 'fixture' in d.get('id',''):
   disabled.append(d['id'])
 except KeyError:pass
server=None;check_started=time.time()
server_properties=['-Dgv2.roninWork='+str(W),'-Dfabric.addMods='+str(serverprobe),'-Dfabric.debug.disableModIds='+','.join(disabled)]
if any(flag in os.sys.argv for flag in ('--visual-only','--pose-tour','--belt-tour')):server_properties.append('-Dgv2.roninVisualOnly=true')
if '--pose-tour' in os.sys.argv or '--belt-tour' in os.sys.argv:server_properties.append('-Dgv2.roninPoseTour=true')
if '--belt-tour' in os.sys.argv:server_properties.append('-Dgv2.roninBeltTour=true')
if '--interactions-only' in os.sys.argv:server_properties.append('-Dgv2.roninInteractionsOnly=true')
if '--chase-check' in os.sys.argv:server_properties.append('-Dgv2.roninChaseCheck=true')
try:
 shutil.copyfile(ROOT/'build/libs/govnoshevanie2-0.1.0.jar',main)
 log=(W/'server.log').open('w',encoding='utf-8')
 server=subprocess.Popen([str(J/'java.exe'),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=2',*server_properties,'-jar','fabric-server-launch.jar','nogui'],cwd=S,stdin=subprocess.PIPE,stdout=log,stderr=subprocess.STDOUT,creationflags=0x00004000)
 for i in range(120):
  if server.poll() is not None:raise RuntimeError('Server exited, see server.log')
  if 'Done (' in (W/'server.log').read_text(encoding='utf-8',errors='replace'):break
  time.sleep(1)
 else:raise RuntimeError('Server startup timeout')
 subprocess.run([os.sys.executable,str(W/'launch.py'),*(['--vanilla-renderer'] if '--vanilla-renderer' in os.sys.argv else [])],cwd=W,timeout=240,check=True)
 print((W/'client-result.json').read_text(encoding='utf-8'))
 print((W/'server-result.json').read_text(encoding='utf-8'))
 assert json.loads((W/'server-result.json').read_text())['status']=='PASS'
 assert json.loads((W/'client-result.json').read_text())['error'] is None
finally:
 if server is not None and server.poll() is None:
  server.communicate(b'stop\n',timeout=300)
  assert server.returncode==0 and 'Successfully drained database queue' in (W/'server.log').read_text(encoding='utf-8',errors='replace')
 main.write_bytes(old)
if '--chase-check' in os.sys.argv:
 from PIL import Image
 frame=W/'game/screenshots/ronin-armor-configurator-12.png'
 assert frame.exists() and frame.stat().st_mtime>=check_started,'missing current configurator frame'
 image=Image.open(frame).convert('RGB');pixels=image.load()
 borders={}
 for color,size,label,expected in (((48,220,90),20,'night_vision',1),((242,54,54),18,'other_icons',5)):
  found=0
  for y in range(image.height-size+1):
   for x in range(image.width-size+1):
    if pixels[x,y]!=color or pixels[x+size-1,y]!=color:continue
    if all(pixels[x+offset,y]==color and pixels[x+offset,y+size-1]==color
           and pixels[x,y+offset]==color and pixels[x+size-1,y+offset]==color for offset in range(size)):
     found+=1
  assert found==expected,f'clipped {label} icon borders: {found}/{expected}'
  borders[label]=found
 report={'server':json.loads((W/'server-result.json').read_text()),'client':json.loads((W/'client-result.json').read_text()),'world_and_ledger_saved':True}
 report['client']['complete_icon_borders']=borders
 (ROOT/'validation/ronin-native-chase.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8')
 for name in ('native-chase','raised-circle','raised-rectangle','armor-configurator'):
  shot=W/('game/screenshots/ronin-'+name+'-12.png')
  if shot.exists():shutil.copyfile(shot,ROOT/('validation/ronin-'+name+'.png'))
 shot=W/'game/screenshots/armor-configurator-enabled.png'
 if shot.exists():shutil.copyfile(shot,ROOT/'validation/armor-configurator-enabled.png')
elif '--belt-tour' in os.sys.argv:
 report={'server':json.loads((W/'server-result.json').read_text()),'client':json.loads((W/'client-result.json').read_text()),'world_and_ledger_saved':True}
 (ROOT/'validation/ronin-belt.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8')
 for view,name in ((0,'front'),(2,'side'),(4,'back')):
  shot=W/('game/screenshots/ronin-pose-idle-'+str(view)+'-12.png')
  if shot.exists():shutil.copyfile(shot,ROOT/('validation/ronin-belt-'+name+'.png'))
elif not any(flag in os.sys.argv for flag in ('--visual-only','--pose-tour','--interactions-only')):
 report={'server':json.loads((W/'server-result.json').read_text()),'client':json.loads((W/'client-result.json').read_text()),'world_and_ledger_saved':True}
 (ROOT/'validation/ronin-aggro-and-death.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8')
 shot=W/'game/screenshots/ronin-death-12.png'
 if shot.exists():shutil.copyfile(shot,ROOT/'validation/ronin-death.png')
 shot=W/'game/screenshots/ronin-hurt.png'
 if shot.exists():shutil.copyfile(shot,ROOT/'validation/ronin-hurt.png')
