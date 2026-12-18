"""Two serial native server JVMs verify untouched chest compass movement persistence."""
from pathlib import Path
import hashlib
import json
import shutil
import socket
import subprocess
import time
import zipfile

ROOT = Path(__file__).resolve().parents[1]
W = ROOT / '.tools/ronin-check'
S = ROOT / '.tools/scanner-beam-check/server'
J = ROOT / '.tools/jdk-25.0.5+8/bin'
MARKER = W / 'piston-compass-recovery.json'
source = ROOT / 'build/libs/govnoshevanie2-0.1.0.jar'
ns = {'__file__': str(W / 'run_scanner_map_render.py')}
exec((W / 'run_scanner_map_render.py').read_text(encoding='utf-8').split('server_classpath =', 1)[0], ns)
cp = str(source) + ';' + (ROOT / '.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf-8').splitlines()[3].strip(chr(34))
fixture = ns['compile_probe']('piston_compass_restart_probe',
    [ROOT / 'scripts/java' / name for name in ('PistonCompassRestartProbe.java', 'ProbeActors.java')],
    cp, 'dev.govnoshevanie2.PistonCompassRestartProbe', 'server')
with socket.socket() as test:
    test.bind(('0.0.0.0', 0))
    port = test.getsockname()[1]
disabled = ['lss', 'skinrestorer', 'easyauth']
for path in (S / 'mods').glob('*.jar'):
    try:
        with zipfile.ZipFile(path) as archive:
            mid = json.loads(archive.read('fabric.mod.json'))['id']
        if 'fixture' in mid or 'probe' in mid:
            disabled.append(mid)
    except (KeyError, zipfile.BadZipFile):
        pass
main = S / 'mods/govnoshevanie2-0.1.0.jar'
original = main.read_bytes()
server = None
phases = []
completed = False


def run(phase):
    global server
    report = W / ('piston-compass-' + phase + '.json')
    log = W / ('piston-compass-' + phase + '-server.log')
    report.unlink(missing_ok=True)
    args = [str(J / 'java.exe'), '-Xms256m', '-Xmx2G', '-XX:ActiveProcessorCount=2',
            '-Dgv2.compassWork=' + str(W), '-Dgv2.compassPhase=' + phase,
            '-Dgv2.compassReport=' + str(report), '-Dfabric.addMods=' + str(fixture),
            '-Dfabric.debug.disableModIds=' + ','.join(disabled), '-jar', 'fabric-server-launch.jar',
            '--port', str(port), 'nogui']
    with log.open('w', encoding='utf-8') as output:
        server = subprocess.Popen(args, cwd=S, stdin=subprocess.PIPE, stdout=output,
                                  stderr=subprocess.STDOUT, creationflags=0x4000)
        try:
            deadline = time.monotonic() + 300
            while time.monotonic() < deadline:
                if server.poll() is not None:
                    raise RuntimeError(phase + ': server exited before probe completion')
                if report.exists() and 'Done (' in log.read_text(encoding='utf-8', errors='replace'):
                    break
                time.sleep(1)
            else:
                raise TimeoutError(phase + ': no report/startup')
        finally:
            if server.poll() is None:
                server.communicate(b'stop\n', timeout=300)
        result = json.loads(report.read_text(encoding='utf-8'))
        if server.returncode != 0 or 'Successfully drained database queue' not in log.read_text(encoding='utf-8', errors='replace'):
            raise RuntimeError(phase + ': clean world/Ledger shutdown was not observed')
        server = None
        result['world_and_ledger_saved'] = True
        phases.append(result)
        print(json.dumps({'phase': phase, 'status': result['status'], 'checks': len(result.get('checks', [])),
                          'error': result.get('error', '')}), flush=True)
        if result['status'] != 'PASS':
            raise AssertionError(result)
        return result


try:
    shutil.copyfile(source, main)
    if MARKER.exists():
        run('recover')
    prepared = run('prepare')
    verified = run('verify')
    if prepared['pid'] == verified['pid']:
        raise AssertionError('restart verification must use a fresh server JVM')
    completed = True
finally:
    try:
        if server is not None and server.poll() is None:
            server.communicate(b'stop\n', timeout=300)
        if (server is None or server.poll() is not None) and MARKER.exists():
            run('recover')
    finally:
        stopped = server is None or server.poll() is not None
        if stopped:
            main.write_bytes(original)
        result = {'status': 'PASS' if completed and stopped and not MARKER.exists() else 'FAIL',
                  'phases': phases, 'fixture_restored': not MARKER.exists() and stopped,
                  'tested_mod_sha256': hashlib.sha256(source.read_bytes()).hexdigest()}
        (ROOT / 'validation/piston-compass-restart.json').write_text(json.dumps(result, indent=2) + '\n', encoding='utf-8')
        # Keep recovery data and its fixture code if recovery itself failed.
        if stopped and not MARKER.exists():
            scratch = [fixture, W / 'piston_compass_restart_probe.args', W / 'piston_compass_restart_probe-classes']
            if result['status'] == 'PASS':
                scratch += [W / ('piston-compass-' + phase + suffix)
                            for phase in ('prepare', 'verify', 'recover') for suffix in ('.json', '-server.log')]
            for path in scratch:
                if not path.resolve().is_relative_to(W.resolve()):
                    raise RuntimeError('probe cleanup outside bounded fixture directory')
                if path.is_dir():
                    shutil.rmtree(path)
                else:
                    path.unlink(missing_ok=True)
