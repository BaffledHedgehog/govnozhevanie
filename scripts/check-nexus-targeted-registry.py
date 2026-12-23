"""One server, two actual private Sodium clients: targeted Nexus registry catch-up."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import socket
import subprocess
import sys
import time
import zipfile

ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / '.tools/nexus-targeted-registry'
SERVER = ROOT / '.tools/scanner-beam-check/server'
TEMPLATE = ROOT / '.tools/scope-render-client'
TOOLS = ROOT / '.tools/ronin-check'
JAVA = ROOT / '.tools/jdk-25.0.5+8/bin/java.exe'
WORLD_NAME = 'nexus-targeted-registry-world'
WORLD = SERVER / WORLD_NAME
OWNER = WORK / 'owner.json'
MAIN = SERVER / 'mods/govnoshevanie2-0.1.0.jar'
REPORT = ROOT / 'validation/nexus-targeted-registry-two-clients.json'


def owned_world_cleanup():
    if WORLD.resolve().parent != SERVER.resolve() or WORLD.name != WORLD_NAME:
        raise RuntimeError('invalid fixture world target')
    if WORLD.exists():
        if not OWNER.exists() or json.loads(OWNER.read_text())['world'] != WORLD_NAME:
            raise RuntimeError('existing fixture world is not owned by this runner')
        shutil.rmtree(WORLD)


def mod_ids():
    result = []
    for path in (SERVER / 'mods').glob('*.jar'):
        try:
            with zipfile.ZipFile(path) as jar:
                result.append(json.loads(jar.read('fabric.mod.json'))['id'])
        except (KeyError, json.JSONDecodeError, zipfile.BadZipFile):
            pass
    return result


def launcher(role, name, jar, port, heap):
    folder = WORK / role
    folder.mkdir(exist_ok=True)
    source = (TEMPLATE / 'launch.py').read_text(encoding='utf8')
    source = source.replace('project = Path(__file__).resolve().parents[2]', 'project = Path(' + repr(str(ROOT)) + ')')
    source = source.replace('mods = []', 'mods = [' + repr(str(jar)) + ']', 1)
    source = source.replace('GV2RenderTest', name).replace('127.0.0.1:25565', '127.0.0.1:' + str(port))
    source = source.replace("'-Xmx2G'", repr('-Xmx' + str(heap) + 'M'))
    source = source.replace("'-XX:ActiveProcessorCount=2',", "'-XX:ActiveProcessorCount=2', "
                            + repr('-Dgv2.targetedWork=' + str(WORK)) + ', '
                            + repr('-Dgv2.targetedRole=' + role) + ',', 1)
    source = source.replace('renderDistance:4', 'renderDistance:2').replace('simulationDistance:5', 'simulationDistance:2').replace('maxFps:30', 'maxFps:15')
    source = source.replace("'960', '--height', '540'", "'640', '--height', '360'")
    source = source.replace('args = [', "import sys\nsys.path.insert(0,str(project/'scripts'))\nfrom client_process import run_client\nargs = [", 1)
    source = source.replace('subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)',
                            'run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT, timeout=900)')
    path = folder / 'launch.py'
    path.write_text(source, encoding='utf8')
    return path


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--jar', type=Path, default=ROOT / 'build/libs/govnoshevanie2-0.1.0.jar')
    parser.add_argument('--client-heap', type=int, default=1000)
    parser.add_argument('--compile-only', action='store_true')
    args = parser.parse_args()
    if not 768 <= args.client_heap <= 1200:
        raise ValueError('each private client heap must stay between768 and1200MB')
    source = args.jar.resolve()
    WORK.mkdir(parents=True, exist_ok=True)
    REPORT.parent.mkdir(exist_ok=True)
    helper = {'__file__': str(TOOLS / 'run_scanner_map_render.py')}
    exec((TOOLS / 'run_scanner_map_render.py').read_text(encoding='utf8').split('server_classpath =', 1)[0], helper)
    cp = str(source) + ';' + (ROOT / '.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf8').splitlines()[3].strip('"')
    cp = cp.replace('E:/servers_mew/govnozhevanie', ROOT.as_posix())
    server_probe = helper['compile_probe']('nexus_targeted_registry_fixture',
        [ROOT / 'scripts/java' / name for name in ('NexusTargetedRegistryFixture.java', 'NexusRuntimeProbeAccess.java', 'NexusTargetedRegistryAccess.java', 'NexusRegistryPacketChecks.java', 'AsyncMapLootPreservationChecks.java')],
        cp, 'dev.govnoshevanie2.NexusTargetedRegistryFixture', 'server', 'nexus-targeted-registry-server.mixins.json')
    api = WORK / 'api'
    api.mkdir(exist_ok=True)
    launcher_root = Path(os.environ.get('APPDATA', str(Path.home() / 'AppData/Roaming'))) / 'FreesmLauncher'
    with zipfile.ZipFile(next((launcher_root / 'instances/26.3/minecraft/mods').glob('fabric-api-*.jar'))) as bundle:
        for name in bundle.namelist():
            if name.startswith(('META-INF/jars/fabric-api-base-', 'META-INF/jars/fabric-lifecycle-events-v1-')) and name.endswith('.jar'):
                (api / Path(name).name).write_bytes(bundle.read(name))
    client_cp = (TEMPLATE / 'classpath.txt').read_text(encoding='utf8').strip() + ';' + ';'.join(str(path) for path in api.glob('*.jar'))
    client_cp = client_cp.replace('E:/servers_mew/govnozhevanie', ROOT.as_posix())
    client_probe = helper['compile_probe']('nexus_targeted_registry_client',
        [ROOT / 'scripts/java' / name for name in ('NexusTargetedRegistryClient.java', 'NexusTargetedRegistryPackets.java')],
        client_cp, 'dev.govnoshevanie2.registryprobe.NexusTargetedRegistryClient', 'client', 'nexus-targeted-registry-client.mixins.json')
    if args.compile_only:
        print('Two-client targeted registry fixtures compiled', flush=True)
        return
    for pattern in ('*-done', '*-online', '*-result.json', '*-fail.txt', 'phase.json', 'phase.tmp', 'abort.txt'):
        for path in WORK.glob(pattern):
            path.unlink()
    owned_world_cleanup()
    OWNER.write_text(json.dumps({'world': WORLD_NAME}), encoding='utf8')
    with socket.socket() as test:
        test.bind(('127.0.0.1', 0))
        port = test.getsockname()[1]
    launchers = [(role, launcher(role, name, client_probe, port, args.client_heap))
                 for role, name in (('bystander', 'GV2RegIdle'), ('entrant', 'GV2RegEnter'))]
    installed = mod_ids()
    grim = [name for name in installed if 'grim' in name.lower()]
    if not grim:
        raise RuntimeError('the reusable server template must include Grim for this real protocol regression')
    disabled = ['easyauth', 'lss', 'skinrestorer'] + [name for name in installed if 'fixture' in name or 'probe' in name]
    server = None
    clients = []
    old = MAIN.read_bytes()
    log = WORK / 'server.log'
    result = {'passed': False, 'tested_mod_sha256': hashlib.sha256(source.read_bytes()).hexdigest(),
              'real_clients': 2, 'renderer': 'sodium', 'heap_mb_each': args.client_heap, 'grim_mods': grim, 'world_and_ledger_saved': False}
    try:
        shutil.copyfile(source, MAIN)
        with log.open('w', encoding='utf8') as output:
            server = subprocess.Popen([str(JAVA), '-Xms256m', '-Xmx2G', '-XX:ActiveProcessorCount=2',
                '-Dgv2.targetedWork=' + str(WORK), '-Dfabric.addMods=' + str(server_probe),
                '-Dfabric.debug.disableModIds=' + ','.join(disabled), '-jar', 'fabric-server-launch.jar',
                '--world', WORLD_NAME, '--port', str(port), 'nogui'], cwd=SERVER, stdin=subprocess.PIPE,
                stdout=output, stderr=subprocess.STDOUT, creationflags=0x4000 if os.name == 'nt' else 0)
            for _ in range(300):
                if server.poll() is not None:
                    raise RuntimeError('targeted registry server exited during startup')
                if 'Done (' in log.read_text(encoding='utf8', errors='replace'):
                    break
                time.sleep(1)
            else:
                raise TimeoutError('targeted registry server startup timeout')
        # Sequential startup, simultaneous play: the first client is genuinely stale
        # when the second client causes the new publication and enters that world.
        for role, path in launchers:
            process = subprocess.Popen([sys.executable, str(path), '--no-nvidium'], cwd=path.parent)
            clients.append(process)
            deadline = time.monotonic() + 240
            while not (WORK / (role + '-online')).exists():
                if process.poll() is not None or (WORK / (role + '-fail.txt')).exists():
                    raise RuntimeError(role + ' failed before reaching native play state')
                if time.monotonic() > deadline:
                    raise TimeoutError(role + ' login/pack timeout')
                time.sleep(.5)
        deadline = time.monotonic() + 540
        while any(process.poll() is None for process in clients):
            if time.monotonic() > deadline:
                raise TimeoutError('targeted registry two-client phase timeout')
            for role, _ in launchers:
                failure = WORK / (role + '-fail.txt')
                if failure.exists():
                    raise AssertionError(failure.read_text(encoding='utf8'))
            time.sleep(.5)
        if any(process.returncode for process in clients):
            raise RuntimeError('private client launcher returned failure')
        native = json.loads((WORK / 'server-result.json').read_text(encoding='utf8'))
        reports = {role: json.loads((WORK / (role + '-result.json')).read_text(encoding='utf8')) for role, _ in launchers}
        text = log.read_text(encoding='utf8', errors='replace')
        encoding_errors = [line for line in text.splitlines() if 'Failed to encode ItemStack' in line or 'Failed to encode packet' in line or 'Failed to encode Polymer item stack' in line]
        result.update(server=native, clients=reports, encoding_errors=encoding_errors[:8])
        result['grim_loaded'] = any('- ' + name + ' ' in text for name in grim)
        result['passed'] = native['passed'] and all(report['passed'] for report in reports.values()) and not encoding_errors and result['grim_loaded']
        if not result['passed']:
            raise AssertionError('targeted registry native/client regression failed')
    except BaseException as failure:
        result['error'] = str(failure)
        raise
    finally:
        (WORK / 'abort.txt').write_text('runner finalizing', encoding='utf8')
        for process in clients:
            if process.poll() is None:
                process.wait(timeout=930)  # private-desktop helper owns its bounded child lifetime
        if server is not None and server.poll() is None:
            server.communicate(b'stop\n', timeout=180)
        if server is None or server.poll() is not None:
            MAIN.write_bytes(old)
        if server is not None:
            text = log.read_text(encoding='utf8', errors='replace')
            result['world_and_ledger_saved'] = server.returncode == 0 and 'Successfully drained database queue' in text
            result['passed'] = bool(result['passed'] and result['world_and_ledger_saved'])
        REPORT.write_text(json.dumps(result, indent=2, ensure_ascii=False) + '\n', encoding='utf8')
        if server is None or server.poll() is not None:
            owned_world_cleanup()
            OWNER.unlink(missing_ok=True)
    if not result['passed']:
        raise AssertionError(result)
    print(json.dumps({'passed': True, 'real_clients': 2, 'world_and_ledger_saved': True}), flush=True)


if __name__ == '__main__':
    main()
