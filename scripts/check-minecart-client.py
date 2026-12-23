"""Real-client mounted minecart regression. Never uses the input desktop."""
from pathlib import Path
import argparse, hashlib, json, os, socket, subprocess, sys, time, zipfile, shutil
ROOT=Path(__file__).resolve().parents[1]
WORK=ROOT/'.tools/minecart-speed-check'
SERVER=ROOT/'.tools/scanner-beam-check/server'
JDK=ROOT/'.tools/jdk-25.0.5+8/bin'
parser=argparse.ArgumentParser()
parser.add_argument('--jar',type=Path,default=ROOT/'build/libs/govnoshevanie2-0.1.0.jar')
parser.add_argument('--high-speed',action='store_true')
parser.add_argument('--induce-freeze',action='store_true')
args=parser.parse_args()
if args.induce_freeze: args.high_speed=True
source=args.jar.resolve()
if not source.is_file():raise FileNotFoundError(source)
WORK.mkdir(parents=True,exist_ok=True)
def relocate(text):
    return text.replace('E:/servers_mew/govnozhevanie',ROOT.as_posix()).replace('E:\\servers_mew\\govnozhevanie',str(ROOT))
def compile_probe(side,names,entrypoint):
    template=ROOT/'.tools/scanner-beam-check'/('factory-render-'+side+'.args')
    cp=relocate(template.read_text(encoding='utf8').splitlines()[3].strip('"'))
    classes=WORK/(side+'-regression-classes');classes.mkdir(exist_ok=True)
    javac_args=WORK/(side+'-regression.args')
    lines=['-encoding','UTF-8','-cp','"'+cp+'"','-d','"'+classes.as_posix()+'"']
    lines += ['"'+(ROOT/'scripts/java'/name).as_posix()+'"' for name in names]
    javac_args.write_text('\n'.join(lines)+'\n',encoding='utf8')
    subprocess.run([str(JDK/'javac.exe'),'-J-Xmx256M','@'+str(javac_args)],check=True)
    fixture=WORK/('minecart-regression-'+side+'.jar')
    with zipfile.ZipFile(fixture,'w',zipfile.ZIP_DEFLATED) as z:
        meta={'schemaVersion':1,'id':'gv2_minecart_regression_'+side,'version':'1','environment':side,
              'entrypoints':{'main' if side=='server' else 'client':['dev.govnoshevanie2.'+entrypoint]}}
        if side=='client':
            meta['mixins']=['minecart-speed-client.mixins.json']
            z.write(ROOT/'scripts/java/minecart-speed-client.mixins.json','minecart-speed-client.mixins.json')
        z.writestr('fabric.mod.json',json.dumps(meta))
        for name in names:
            for path in classes.rglob(Path(name).stem+'*.class'):z.write(path,path.relative_to(classes).as_posix())
    return fixture
server_probe=compile_probe('server',['MinecartSpeedFixture.java'],'MinecartSpeedFixture')
client_probe=compile_probe('client',['MinecartSpeedClientProbe.java','MinecartSpeedClientMixin.java'],'MinecartSpeedClientProbe')
# Preserve the tested launcher library/asset setup, but all process control goes through client_process.
launcher_source=WORK/'launch.py'
if not launcher_source.is_file():raise FileNotFoundError('Prepared client launcher is required: '+str(launcher_source))
launch=relocate(launcher_source.read_text(encoding='utf8'))
launch=launch.replace("'sodium-fabric-0.9.2+mc26.3.jar'", "'sodium-fabric-*.jar'")
launch=launch.replace("for path in (game / 'mods').glob('*.jar'):","for path in (game / 'mods').glob('*.jar'):")
launch=launch.replace("subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)","run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT, timeout=300)")
if 'run_client(args,' not in launch:raise RuntimeError('Client launcher subprocess call changed')
launch="import sys\nsys.path.insert(0,"+repr(str(ROOT/'scripts'))+")\nfrom client_process import run_client\n"+launch
# This property applies to both launched JVMs; no user client is touched.
flags=['-Dgv2.minecartHigh='+str(args.high_speed).lower(),'-Dgv2.minecartInduce='+str(args.induce_freeze).lower()]
client_disabled=[]
for path in (WORK/'game/mods').glob('*.jar'):
    try:
        with zipfile.ZipFile(path) as z: mid=json.loads(z.read('fabric.mod.json'))['id']
        if 'probe' in mid or 'fixture' in mid or 'minecart' in mid:client_disabled.append(mid)
    except (KeyError,zipfile.BadZipFile):pass
launch=launch.replace('mods = []', 'mods = ['+repr(str(client_probe))+']',1)
launch=launch.replace('console_log =', 'args[1:1] = '+repr(flags+['-Dfabric.debug.disableModIds='+','.join(client_disabled)])+'\nconsole_log =',1)
with socket.socket() as test:test.bind(('127.0.0.1',0));port=test.getsockname()[1]
launch=launch.replace('25577',str(port))
launcher=WORK/'regression-launch.py';launcher.write_text(launch,encoding='utf8')
props=SERVER/'server.properties';original_props=props.read_bytes();main=SERVER/'mods/govnoshevanie2-0.1.0.jar';old=main.read_bytes()
settings={k:v for line in original_props.decode('utf8').splitlines() if '=' in line for k,v in [line.split('=',1)]}
settings.update({'level-name':'minecart-client-world','view-distance':'6','simulation-distance':'5'})
packs=settings.get('initial-enabled-packs','vanilla').split(',')
if 'minecart_improvements' not in packs:packs.append('minecart_improvements')
settings['initial-enabled-packs']=','.join(packs)
disabled=['lss','skinrestorer','easyauth']
for path in (SERVER/'mods').glob('*.jar'):
    try:
        with zipfile.ZipFile(path) as z:mid=json.loads(z.read('fabric.mod.json'))['id']
        if 'probe' in mid or 'fixture' in mid:disabled.append(mid)
    except (KeyError,zipfile.BadZipFile):pass
log=WORK/'regression-server.log';server=None
started=time.time();result=None
try:
    props.write_text('\n'.join(k+'='+v for k,v in settings.items())+'\n',encoding='utf8');shutil.copyfile(source,main)
    for name in ('client.json','client-ready','server-ready','client-finished','freeze-induced','server-live.json','client-brake'):(WORK/name).unlink(missing_ok=True)
    command=[str(JDK/'java.exe'),'-Xms256M','-Xmx2G','-XX:ActiveProcessorCount=2',*flags,'-Dgv2.minecartWork='+str(WORK),'-Dfabric.addMods='+str(server_probe),'-Dfabric.debug.disableModIds='+','.join(disabled),'-jar','fabric-server-launch.jar','--port',str(port),'nogui']
    with log.open('w',encoding='utf8') as output:
        server=subprocess.Popen(command,cwd=SERVER,stdin=subprocess.PIPE,stdout=output,stderr=subprocess.STDOUT,creationflags=0x4000 if os.name=='nt' else 0)
        until=time.monotonic()+180
        while time.monotonic()<until:
            text=log.read_text(encoding='utf8',errors='replace')
            if 'Done (' in text and 'Resource pack created successfully' in text:break
            if server.poll() is not None:raise RuntimeError('Minecart server exited: '+text[-1800:])
            time.sleep(.5)
        else:raise TimeoutError('Minecart server startup')
        subprocess.run([sys.executable,str(launcher),'--no-nvidium','--minecart-speed'],check=True,timeout=330)
        report=WORK/'client.json'
        if not report.exists() or report.stat().st_mtime<started:raise RuntimeError('No fresh minecart client result')
        result=json.loads(report.read_text(encoding='utf8'))
finally:
    if server is not None and server.poll() is None:
        server.communicate(b'stop\n',timeout=120)
    if server is None or server.poll() is not None:
        props.write_bytes(original_props);main.write_bytes(old)
    else:raise RuntimeError('Server still running; mod and properties not restored')
if server.returncode!=0 or 'Successfully drained database queue' not in log.read_text(encoding='utf8',errors='replace'):raise RuntimeError('Incomplete server/world/Ledger shutdown')
result['world_and_ledger_saved']=True
result['tested_mod_sha256']=hashlib.sha256(source.read_bytes()).hexdigest()
name='minecart-mounted-freeze' if args.induce_freeze else 'minecart-mounted-high-speed' if args.high_speed else 'minecart-client-regression'
(ROOT/'validation'/ (name+'.json')).write_text(json.dumps(result,indent=2)+'\n',encoding='utf8')
print(json.dumps({'status':result['status'],'case':name,'distance':result.get('distance'),'recovered_good_ticks':result.get('recovered_good_ticks')}))
if result['status']!='PASS':raise AssertionError(result.get('reason'))
