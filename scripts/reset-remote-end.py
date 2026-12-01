"""Internal, offline-only reset of the hosting server's End dimension."""
import argparse
import hashlib
import importlib.util
import json
import posixpath
import sqlite3
import stat
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
END = '/world/dimensions/minecraft/the_end'
END_NAME = 'minecraft:the_end'
STORE = '/world/lss-lod/store.db'
WORK = ROOT / '.tools/end-reset'


def tree(sftp, path):
    """List regular files/directories in postorder, without following symlinks."""
    entries = []
    info = sftp.lstat(path)
    if not stat.S_ISDIR(info.st_mode):
        raise RuntimeError('Expected an ordinary directory: ' + path)
    for item in sorted(sftp.listdir_attr(path), key=lambda x: x.filename):
        if item.filename in ('.', '..') or '/' in item.filename:
            raise RuntimeError('Invalid remote entry name')
        child = posixpath.join(path, item.filename)
        if stat.S_ISDIR(item.st_mode):
            entries.extend(tree(sftp, child))
        elif stat.S_ISREG(item.st_mode):
            entries.append((child, False, item.st_size, item.st_mtime))
        else:
            raise RuntimeError('Refusing to follow an unexpected link or special file: ' + child)
    entries.append((path, True, 0, info.st_mtime))
    return entries


def manifest(sftp, path):
    return hashlib.sha256(json.dumps(tree(sftp, path), separators=(',', ':')).encode()).hexdigest()


def protected_lod_hash(db, end_id):
    queries = [
        ('meta', 'SELECT * FROM meta ORDER BY k', ()),
        ('dims', 'SELECT * FROM dims ORDER BY id', ()),
        ('regions', 'SELECT * FROM regions WHERE dim != ? ORDER BY dim,rpos', (end_id,)),
        ('backfill', 'SELECT * FROM backfill WHERE dim != ? ORDER BY dim,rx,rz', (END_NAME,)),
    ]
    for (dim_id,) in db.execute('SELECT id FROM dims WHERE id != ? ORDER BY id', (end_id,)):
        if not isinstance(dim_id, int) or dim_id < 1:
            raise RuntimeError('Invalid LOD dimension id')
        table = f'lods_{dim_id}'
        queries.append((table, f'SELECT * FROM {table} ORDER BY pos', ()))
    digest = hashlib.sha256()
    for table, query, parameters in queries:
        digest.update(table.encode() + b'\0')
        for row in db.execute(query, parameters):
            for value in row:
                data = value if isinstance(value, bytes) else json.dumps(value, ensure_ascii=False).encode()
                digest.update(b'b' if isinstance(value, bytes) else b'j')
                digest.update(struct.pack('>Q', len(data)))
                digest.update(data)
    return digest.hexdigest()


def reset(sftp, transport, apply):
    transport.confirm_stopped(sftp)
    if sftp.normalize(END) != END:
        raise RuntimeError('End path does not resolve to the exact approved target')
    for path in ('/world', '/world/dimensions', '/world/dimensions/minecraft', END):
        if not stat.S_ISDIR(sftp.lstat(path).st_mode):
            raise RuntimeError('Unexpected world path or symlink: ' + path)
    nodes = tree(sftp, END)
    if any(path != END and not path.startswith(END + '/') for path, *_ in nodes):
        raise RuntimeError('End deletion manifest escaped its directory')
    protected = {path: manifest(sftp, path) for path in (
        '/world/dimensions/minecraft/overworld', '/world/dimensions/minecraft/the_nether')}
    with sftp.open('/world/level.dat', 'rb') as file:
        level_before = transport.digest(file)

    WORK.mkdir(exist_ok=True)
    cache_entries = {item.filename for item in sftp.listdir_attr('/world/lss-lod')}
    if any('store.db' + suffix in cache_entries for suffix in ('-wal', '-shm')):
        raise RuntimeError('LOD SQLite sidecars still exist; wait for its connection to close')
    local_store = WORK / 'lss-store.db'
    sftp.get(STORE, str(local_store))
    db = sqlite3.connect(local_store)
    try:
        end = db.execute('SELECT id FROM dims WHERE name = ?', (END_NAME,)).fetchone()
        if end is None:
            raise RuntimeError('Expected existing End LOD dimension metadata')
        end_id = end[0]
        if not isinstance(end_id, int) or end_id < 1:
            raise RuntimeError('Invalid End LOD id')
        table = f'lods_{end_id}'
        columns = db.execute(f'SELECT count(*) FROM {table}').fetchone()[0]
        lod_before = protected_lod_hash(db, end_id)
        report = {'target': END, 'deleted_files': sum(not item[1] for item in nodes),
                  'deleted_bytes': sum(item[2] for item in nodes), 'end_lod_id': end_id,
                  'end_lod_columns_removed': columns, 'other_dimensions_before': protected,
                  'root_level_sha256_before': level_before}
        print(json.dumps(report, indent=2), flush=True)
        if not apply:
            return
        with db:
            db.execute(f'DELETE FROM {table}')
            db.execute('DELETE FROM regions WHERE dim = ?', (end_id,))
            db.execute('DELETE FROM backfill WHERE dim = ?', (END_NAME,))
        if protected_lod_hash(db, end_id) != lod_before:
            raise RuntimeError('Protected LOD records changed; refusing remote mutation')
        if db.execute('PRAGMA integrity_check').fetchone()[0] != 'ok':
            raise RuntimeError('LOD SQLite integrity check failed')
        db.execute('PRAGMA wal_checkpoint(TRUNCATE)')
    finally:
        db.close()
        if not apply:
            local_store.unlink()

    pending = STORE + '.end-reset-upload.tmp'
    previous = STORE + '.end-reset-previous.tmp'
    existing = {item.filename for item in sftp.listdir_attr('/world/lss-lod')}
    if Path(pending).name in existing or Path(previous).name in existing:
        raise RuntimeError('Unfinished cache replacement already exists')
    sftp.put(str(local_store), pending)
    with local_store.open('rb') as file:
        expected = transport.digest(file)
    with sftp.open(pending, 'rb') as file:
        file.prefetch(sftp.stat(pending).st_size, max_concurrent_requests=16)
        if transport.digest(file) != expected:
            raise RuntimeError('Uploaded End-cache replacement failed checksum verification')
    sftp.rename(STORE, previous)
    try:
        sftp.rename(pending, STORE)
    except Exception:
        sftp.rename(previous, STORE)
        raise
    for path, directory, *_ in nodes:
        if path != END and not path.startswith(END + '/'):
            raise RuntimeError('Deletion escaped the End')
        if directory:
            sftp.rmdir(path)
        else:
            sftp.remove(path)
    after = {path: manifest(sftp, path) for path in protected}
    with sftp.open('/world/level.dat', 'rb') as file:
        level_after = transport.digest(file)
    if after != protected or level_after != level_before:
        raise RuntimeError('Protected world metadata changed while server was stopped')
    sftp.remove(previous)
    report.update(other_dimensions_unchanged=True, root_level_unchanged=True,
                  other_lod_records_unchanged=True, end_directory_removed=True,
                  dragon_fight_state_removed=True, lss_store_sha256=expected)
    (ROOT / 'validation/remote-end-reset.json').write_text(json.dumps(report, indent=2) + '\n')
    local_store.unlink()
    print('Only the End and its LOD records reset; Overworld and Nether manifests unchanged.')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    args = parser.parse_args()
    spec = importlib.util.spec_from_file_location('remote_deploy', ROOT / 'scripts/remote-deploy.py')
    transport = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(transport)
    client = transport.connect()
    try:
        with client.open_sftp() as sftp:
            reset(sftp, transport, args.apply)
    finally:
        client.close()
