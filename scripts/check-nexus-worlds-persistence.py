"""Two serial native JVMs: exercise actual NexusWorlds save/read and automatic registry restoration."""
from pathlib import Path
import argparse
import hashlib
import json
import os
import shutil
import socket
import subprocess
import time
import zipfile

ROOT = Path(__file__).resolve().parents[1]
S = ROOT / '.tools/scanner-beam-check/server'
J = ROOT / '.tools/jdk-25.0.5+8/bin'
WORK = ROOT / '.tools/nexus-worlds-persistence'
WORLD_NAME = 'nexus-worlds-persistence-world'
FIXTURE_ID = 'nexus_worlds_persistence_fixture'
REPORT = ROOT / 'validation/nexus-worlds-stream-persistence.json'


def sha256(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def log_text(path):
    return path.read_text(encoding='utf-8', errors='replace') if path.exists() else ''


def stop(server, log):
    forced = False
    if server.poll() is None:
        try:
            server.communicate(b'stop\n', timeout=180)
        except subprocess.TimeoutExpired:
            # Only this runner's isolated fixture world can reach this failure path.
            # Preserve its files/log; do not leave a hung test JVM behind.
            forced = True
            server.kill()
            server.communicate(timeout=20)
    text = log_text(log)
    saved = not forced and server.returncode == 0 and all(marker in text for marker in (
        'Saving worlds', 'Saving chunks for level', 'Successfully drained database queue'))
    return {'world_and_ledger_saved': saved, 'exit_code': server.returncode, 'forced_termination': forced}


def main():
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument('--jar', type=Path, default=ROOT / 'build/libs/govnoshevanie2-0.1.0.jar')
    args.add_argument('--timeout', type=int, default=300, help='maximum seconds to wait for each native probe report')
    options = args.parse_args()
    if not 30 <= options.timeout <= 900:
        args.error('--timeout must be between 30 and 900 seconds')
    source = options.jar.resolve()
    if not source.is_file():
        raise FileNotFoundError(source)
    if WORK.resolve().parent != (ROOT / '.tools').resolve():
        raise RuntimeError('invalid owned persistence work directory')
    world = (S / WORLD_NAME).resolve()
    if world.parent != S.resolve() or world.name != WORLD_NAME:
        raise RuntimeError('invalid isolated persistence fixture world')
    # Reuse the existing server installation and keep its common world untouched.
    # This name is exclusively owned by this probe; a clean prepare phase is required.
    WORK.mkdir(parents=True, exist_ok=True)
    REPORT.parent.mkdir(parents=True, exist_ok=True)
    lock = WORK / 'runtime.lock'
    lock_fd = os.open(lock, os.O_CREAT | os.O_EXCL | os.O_WRONLY)
    os.write(lock_fd, str(os.getpid()).encode('ascii'))
    os.close(lock_fd)
    main_mod = S / 'mods/govnoshevanie2-0.1.0.jar'
    previous_mod = None
    server = None
    current_log = None
    current_phase = None
    result = {'status': 'FAIL', 'tested_mod_sha256': sha256(source), 'phases': {},
              'world_and_ledger_saved': False, 'fixture_world': WORLD_NAME,
              'work_directory': str(WORK.relative_to(ROOT)), 'error': ''}
    try:
        if world.exists():
            shutil.rmtree(world)
        helper = ROOT / '.tools/ronin-check/run_scanner_map_render.py'
        ns = {'__file__': str(helper)}
        exec(helper.read_text(encoding='utf-8').split('server_classpath =', 1)[0], ns)
        # The existing compiler helper writes only into this fixture's owned directory.
        ns['W'] = WORK
        cp = str(source) + ';' + (ROOT / '.tools/scanner-beam-check/factory-render-server.args').read_text(
            encoding='utf-8').splitlines()[3].strip(chr(34))
        cp = cp.replace('E:/servers_mew/govnozhevanie', ROOT.as_posix())
        fixture = ns['compile_probe'](FIXTURE_ID, [ROOT / 'scripts/java' / name for name in (
            'NexusWorldsPersistenceProbe.java', 'NexusRuntimeProbeAccess.java', 'NexusWorldsPersistenceAccess.java')],
            cp, 'dev.govnoshevanie2.NexusWorldsPersistenceProbe', 'server', 'nexus-worlds-persistence.mixins.json')
        result['fixture_sha256'] = sha256(fixture)
        disabled = ['easyauth', 'lss', 'skinrestorer']
        for path in (S / 'mods').glob('*.jar'):
            try:
                with zipfile.ZipFile(path) as archive:
                    mid = json.loads(archive.read('fabric.mod.json'))['id']
                if 'fixture' in mid or 'probe' in mid:
                    disabled.append(mid)
            except (KeyError, zipfile.BadZipFile):
                pass
        previous_mod = main_mod.read_bytes()
        shutil.copyfile(source, main_mod)
        prepare_pid = None
        snapshot_hash = None
        for phase in ('prepare', 'verify'):
            current_phase = phase
            report = WORK / (phase + '.json')
            current_log = WORK / (phase + '.log')
            report.unlink(missing_ok=True)
            with socket.socket() as test:
                test.bind(('0.0.0.0', 0))
                port = test.getsockname()[1]
            command = [str(J / 'java.exe'), '-Xms256m', '-Xmx2G', '-XX:ActiveProcessorCount=2',
                       '-Dgv2.worldsPersistencePhase=' + phase,
                       '-Dgv2.worldsPersistenceWork=' + str(WORK),
                       '-Dgv2.worldsPersistenceReport=' + str(report),
                       '-Dfabric.addMods=' + str(fixture),
                       '-Dfabric.debug.disableModIds=' + ','.join(sorted(set(disabled))),
                       '-jar', 'fabric-server-launch.jar', '--world', WORLD_NAME, '--port', str(port), 'nogui']
            with current_log.open('w', encoding='utf-8') as output:
                server = subprocess.Popen(command, cwd=S, stdin=subprocess.PIPE, stdout=output,
                                          stderr=subprocess.STDOUT,
                                          creationflags=0x08004000 if os.name == 'nt' else 0)
                deadline = time.monotonic() + options.timeout
                while time.monotonic() < deadline:
                    if server.poll() is not None:
                        raise RuntimeError(phase + ' native server exited before the probe report')
                    if report.exists() and 'Done (' in log_text(current_log):
                        break
                    time.sleep(1)
                else:
                    raise TimeoutError(phase + ' native NexusWorlds persistence report timeout')
                data = json.loads(report.read_text(encoding='utf-8'))
                result['phases'][phase] = data
                if data.get('process_id') != server.pid:
                    raise AssertionError(phase + ' report came from another JVM')
                if phase == 'prepare':
                    prepare_pid = server.pid
                elif server.pid == prepare_pid:
                    raise AssertionError('verification must run in a distinct native JVM')
                data.update(stop(server, current_log))
                server = None
                if data.get('status') != 'PASS' or not data['world_and_ledger_saved']:
                    raise AssertionError(phase + ': ' + data.get('error', '') + '; saved=' + str(data['world_and_ledger_saved']))
            snapshot = WORK / 'expected.json'
            current_hash = sha256(snapshot)
            if phase == 'prepare':
                snapshot_hash = current_hash
                result['expected_metadata_sha256'] = current_hash
                result['expected_metadata_bytes'] = snapshot.stat().st_size
            elif current_hash != snapshot_hash:
                raise AssertionError('verification changed the expected metadata sidecar')
        chains = world / 'gv2_nexus/chains.json'
        result['production_chains_bytes'] = chains.stat().st_size
        result['production_chains_sha256'] = sha256(chains)
        result['status'] = 'PASS'
        result['world_and_ledger_saved'] = True
    except BaseException as error:
        result['error'] = repr(error)
        raise
    finally:
        try:
            if server is not None:
                shutdown = stop(server, current_log)
                phase_result = result['phases'].setdefault(current_phase, {'status': 'FAIL'})
                phase_result.update(shutdown)
                server = None
        finally:
            if previous_mod is not None and (server is None or server.poll() is not None):
                main_mod.write_bytes(previous_mod)
                result['main_mod_restored'] = sha256(main_mod) == hashlib.sha256(previous_mod).hexdigest()
            REPORT.write_text(json.dumps(result, indent=2) + '\n', encoding='utf-8')
            lock.unlink(missing_ok=True)
            if result['status'] == 'PASS' and result.get('main_mod_restored'):
                # Preserve compact reports/logs; remove only our verified private world and fixture outputs.
                if world.parent != S.resolve() or world.name != WORLD_NAME:
                    raise RuntimeError('invalid cleanup target')
                shutil.rmtree(world)
                for name in (FIXTURE_ID + '.jar', FIXTURE_ID + '.args'):
                    (WORK / name).unlink(missing_ok=True)
                classes = WORK / (FIXTURE_ID + '-classes')
                if classes.exists():
                    shutil.rmtree(classes)
    print(json.dumps({'status': result['status'], 'tested_mod_sha256': result['tested_mod_sha256'],
                      'phases': {phase: {'status': data.get('status'), 'checks': len(data.get('checks', [])),
                                          'world_and_ledger_saved': data.get('world_and_ledger_saved')}
                                 for phase, data in result['phases'].items()},
                      'world_and_ledger_saved': result['world_and_ledger_saved']}), flush=True)


if __name__ == '__main__':
    main()
