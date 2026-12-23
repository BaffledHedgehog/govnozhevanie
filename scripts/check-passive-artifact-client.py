"""One temporary server and a real Sodium client on a private Windows desktop."""
from pathlib import Path
import hashlib
import json
import os
import shutil
import socket
import subprocess
import sys
import time
import zipfile

ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / '.tools/passive-artifact-client'
SERVER = ROOT / '.tools/scanner-beam-check/server'
TEMPLATE = ROOT / '.tools/scope-render-client'
JAVA = ROOT / '.tools/jdk-25.0.5+8/bin'
WORLD = 'passive-artifact-visual-world'
MAIN = SERVER / 'mods/govnoshevanie2-0.1.0.jar'
BUILT = ROOT / 'build/libs/govnoshevanie2-0.1.0.jar'
WORK.mkdir(parents=True, exist_ok=True)
(ROOT / 'validation').mkdir(exist_ok=True)
for name in ('phase.json', 'phase.tmp', 'command.txt', 'fail.txt', 'abort.txt',
             'client-ready', 'server-result.json', 'client-result.json', 'scroll-selection.json'):
    (WORK / name).unlink(missing_ok=True)


def compile_probe(name, source, classpath, entry, environment):
    classes = WORK / (name + '-classes')
    if classes.exists():
        if classes.resolve().parent != WORK.resolve():
            raise RuntimeError('invalid fixture classes path')
        shutil.rmtree(classes)
    classes.mkdir()
    args = WORK / (name + '.args')
    args.write_text('-encoding\nUTF-8\n-cp\n"' + classpath.replace('\\', '/')
                    + '"\n-d\n"' + classes.as_posix() + '"\n"' + source.as_posix() + '"\n', encoding='utf8')
    subprocess.run([str(JAVA / 'javac.exe'), '-J-Xmx256m', '@' + str(args)], cwd=ROOT, check=True)
    target = WORK / (name + '.jar')
    with zipfile.ZipFile(target, 'w', zipfile.ZIP_DEFLATED) as jar:
        jar.writestr('fabric.mod.json', json.dumps({'schemaVersion': 1, 'id': name,
            'version': '1', 'environment': environment, 'entrypoints': {
                'main' if environment == 'server' else 'client': [entry]}, 'depends': {'fabric-api': '*'}}))
        for path in classes.rglob('*.class'):
            jar.write(path, path.relative_to(classes).as_posix())
    return target


server_cp = str(BUILT) + ';' + (ROOT / '.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf8').splitlines()[3].strip('"')
server_cp=server_cp.replace('E:/servers_mew/govnozhevanie',ROOT.as_posix())
fixture = compile_probe('passive_artifact_visual_fixture', ROOT / 'scripts/java/PassiveArtifactVisualFixture.java',
                        server_cp, 'dev.govnoshevanie2.PassiveArtifactVisualFixture', 'server')
api_dir = WORK / 'api'
api_dir.mkdir(exist_ok=True)
launcher = Path(os.environ.get('APPDATA', str(Path.home() / 'AppData/Roaming'))) / 'FreesmLauncher'
fabric_api = next((launcher / 'instances/26.3/minecraft/mods').glob('fabric-api-*.jar'))
with zipfile.ZipFile(fabric_api) as bundle:
    for name in bundle.namelist():
        if name.startswith(('META-INF/jars/fabric-api-base-', 'META-INF/jars/fabric-lifecycle-events-v1-')) and name.endswith('.jar'):
            (api_dir / Path(name).name).write_bytes(bundle.read(name))
client_cp = (TEMPLATE / 'classpath.txt').read_text(encoding='utf8').strip() + ';' + ';'.join(str(p) for p in api_dir.glob('*.jar'))
client_cp=client_cp.replace('E:/servers_mew/govnozhevanie',ROOT.as_posix())
probe = compile_probe('passive_artifact_visual_client', ROOT / 'scripts/java/PassiveArtifactClientProbe.java',
                      client_cp, 'PassiveArtifactClientProbe', 'client')
if '--compile-only' in sys.argv:
    print('Passive artifact client/server fixtures compiled', flush=True)
    raise SystemExit(0)

world = (SERVER / WORLD).resolve()
if world.parent != SERVER.resolve() or world.name != WORLD:
    raise RuntimeError('invalid dedicated fixture world path')
if world.exists():
    shutil.rmtree(world)
with socket.socket() as test:
    test.bind(('127.0.0.1', 0))
    port = test.getsockname()[1]
launch = (TEMPLATE / 'launch.py').read_text(encoding='utf8')
# Keep the launch template's project root correct with the equally deep reusable work directory.
launch = launch.replace('GV2RenderTest', 'GV2ArtClient').replace('127.0.0.1:25565', '127.0.0.1:' + str(port))
launch = launch.replace("'-Xmx2G'", "'-Xmx1200M'").replace('mods = []', 'mods = [' + repr(str(probe)) + ']', 1)
launch = launch.replace("'-XX:ActiveProcessorCount=2',", "'-XX:ActiveProcessorCount=2', " + repr('-Dgv2.artifactWork=' + str(WORK)) + ',', 1)
launch = launch.replace('args = [', "import sys\nsys.path.insert(0,str(project/'scripts'))\nfrom client_process import run_client\nargs = [", 1)
launch = launch.replace('subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)',
                         'run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT, timeout=300)')
launch_path = WORK / 'launch.py'
launch_path.write_text(launch, encoding='utf8')
disabled = ['easyauth', 'lss', 'skinrestorer']
for path in (SERVER / 'mods').glob('*.jar'):
    try:
        with zipfile.ZipFile(path) as jar:
            mod_id = json.loads(jar.read('fabric.mod.json'))['id']
        if 'fixture' in mod_id or 'probe' in mod_id:
            disabled.append(mod_id)
    except (KeyError, json.JSONDecodeError, zipfile.BadZipFile):
        pass
old = MAIN.read_bytes()
server = client_runner = None
log = WORK / 'server-console.log'
result = {'passed': False, 'renderer': 'sodium', 'tested_mod_sha256': hashlib.sha256(BUILT.read_bytes()).hexdigest(),
          'world_and_ledger_saved': False}
try:
    shutil.copyfile(BUILT, MAIN)
    with log.open('w', encoding='utf8') as output:
        server = subprocess.Popen([str(JAVA / 'java.exe'), '-Xms256m', '-Xmx2G', '-XX:ActiveProcessorCount=2',
            '-Dgv2.artifactWork=' + str(WORK), '-Dfabric.addMods=' + str(fixture),
            '-Dfabric.debug.disableModIds=' + ','.join(disabled), '-jar', 'fabric-server-launch.jar',
            '--world', WORLD, '--port', str(port), 'nogui'], cwd=SERVER, stdin=subprocess.PIPE,
            stdout=output, stderr=subprocess.STDOUT, creationflags=0x4000 if os.name == 'nt' else 0)
        for _ in range(150):
            if server.poll() is not None:
                raise RuntimeError('visual server exited before startup')
            text = log.read_text(encoding='utf8', errors='replace')
            if 'Done (' in text and 'Resource pack created successfully' in text:
                break
            time.sleep(1)
        else:
            raise TimeoutError('server startup/pack timeout')
    client_runner = subprocess.Popen([sys.executable, str(launch_path), '--no-nvidium'], cwd=WORK)
    deadline = time.monotonic() + 315
    while client_runner.poll() is None:
        if time.monotonic() > deadline:
            raise TimeoutError('client deadline')
        if (WORK / 'server-result.json').exists():
            native = json.loads((WORK / 'server-result.json').read_text(encoding='utf8'))
            if not native.get('passed'):
                (WORK / 'abort.txt').write_text(native.get('error', 'server failed'), encoding='utf8')
        time.sleep(.5)
    if client_runner.returncode:
        raise RuntimeError('visual client runner exited: ' + str(client_runner.returncode))
    client = json.loads((WORK / 'client-result.json').read_text(encoding='utf8'))
    native = json.loads((WORK / 'server-result.json').read_text(encoding='utf8'))
    result.update({'client': client, 'server': native, 'passed': bool(client.get('passed') and native.get('passed'))})
    for name in client.get('captures', []):
        if Path(name).name != name:
            raise RuntimeError('invalid capture name')
        shutil.copyfile(WORK / 'game/screenshots' / name, ROOT / 'validation' / name)
    # Pair actual native tooltip frames with the real client's decoded text spans.
    # This catches a stale/missing capture as well as a server-only style assertion.
    from PIL import Image
    colors = {}
    for phase in ('tooltip_artifact_zero', 'tooltip_artifact_twenty'):
        frame = 'readable-' + phase + '-sodium.png'
        if frame not in client.get('captures', []):
            raise AssertionError('missing native artifact hover capture: ' + phase)
        snapshot = client.get('artifact_style_snapshots', {}).get(phase)
        if not snapshot:
            raise AssertionError('missing real-client artifact color snapshot: ' + phase)
        rgb = int(snapshot['bonus_rgb'])
        bonus_color = ((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255)
        with Image.open(ROOT / 'validation' / frame) as screenshot:
            pixels = list(screenshot.convert('RGB').getdata())
        white_pixels = sum(pixel == (255, 255, 255) for pixel in pixels)
        bonus_pixels = sum(pixel == bonus_color for pixel in pixels)
        if white_pixels < 10 or bonus_pixels < 3:
            raise AssertionError('artifact tooltip colors absent from native framebuffer: ' + phase)
        colors[phase] = {'white_pixels': white_pixels, 'main_bonus_rgb': rgb,
                         'main_bonus_pixels': bonus_pixels}
    result['artifact_color_pixels'] = colors
    if not result['passed']:
        raise AssertionError('artifact client/server checks failed')
except BaseException as failure:
    result['passed'] = False
    result['error'] = str(failure)
    raise
finally:
    if client_runner is not None and client_runner.poll() is None:
        (WORK / 'abort.txt').write_text('runner finalizing', encoding='utf8')
        try:
            client_runner.wait(timeout=20)
        except subprocess.TimeoutExpired:
            # The private-desktop helper also owns and terminates its child at its bounded timeout.
            client_runner.wait(timeout=310)
    if server is not None and server.poll() is None:
        server.communicate(b'stop\n', timeout=180)
    if server is None or server.poll() is not None:
        MAIN.write_bytes(old)
    if server is not None:
        text = log.read_text(encoding='utf8', errors='replace')
        result['world_and_ledger_saved'] = server.returncode == 0 and 'Successfully drained database queue' in text
        if 'Serialization errors:' in text or not result['world_and_ledger_saved']:
            result['passed'] = False
            result['storage_error'] = 'native serialization or clean world/Ledger shutdown failed'
    (ROOT / 'validation/passive-artifact-client-sodium.json').write_text(json.dumps(result, indent=2) + '\n', encoding='utf8')
if not result['passed']:
    raise AssertionError(result)
print(json.dumps({'passed': True, 'checks': len(result['server']['checks']), 'renderer': 'sodium'}), flush=True)
