"""Exercise the real pre-Done startup gate against one stored sandbox chunk."""
from pathlib import Path
import hashlib
import io
import json
import subprocess
import sys
import zlib
import nbtlib

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / '.tools/scanner-beam-check/server/world/dimensions/minecraft/the_nether/data/govnoshevanie2/nether_roof_startup_prewarm.dat'
LOG = ROOT / '.tools/ronin-check/content-edge-settings-server.log'
# The last slot of this existing sandbox region is a stored FULL chunk. Starting
# at its last slot tests a real resumable pass without upgrading the whole fixture.
original = DATA.read_bytes()
slot = 1021 if '--unprocessed' in sys.argv else 1023
region_path = DATA.parents[2] / 'region/r.-1.-1.mca'
region_original = region_path.read_bytes() if '--unprocessed' in sys.argv else None
with region_path.open('rb') as region:
    region.seek(slot * 4)
    location = int.from_bytes(region.read(4), 'big')
    assert location, 'sandbox fixture slot is empty'
    region.seek((location >> 8) * 4096)
    length = int.from_bytes(region.read(4), 'big')
    assert region.read(1) == b'\x02', 'unsupported sandbox chunk compression'
    chunk = nbtlib.File.parse(io.BytesIO(zlib.decompress(region.read(length - 1))))
    assert str(chunk.get('Status')) == 'minecraft:full', 'sandbox fixture chunk is not FULL'
try:
    if region_original is not None:
        # A local fixture must exercise actual filling, not just already processed
        # metadata. Append a native compressed record, then restore the file after
        # the test JVM has saved and stopped.
        chunk.get('fabric:attachments', {}).pop('govnoshevanie2:nether_roof_terrain_v4', None)
        raw = io.BytesIO()
        chunk.write(raw)
        compressed = zlib.compress(raw.getvalue())
        record = (len(compressed) + 1).to_bytes(4, 'big') + b'\x02' + compressed
        sectors = (len(record) + 4095) // 4096
        with region_path.open('r+b') as region:
            region.seek(0, 2)
            offset = (region.tell() + 4095) // 4096
            region.seek(offset * 4096)
            region.write(record + bytes(sectors * 4096 - len(record)))
            region.seek(slot * 4)
            region.write(((offset << 8) | sectors).to_bytes(4, 'big'))
    state = nbtlib.load(DATA)
    state['data'] = nbtlib.Compound({
        'version': nbtlib.Int(1), 'regions': nbtlib.List[nbtlib.String](['r.-1.-1.mca']),
        'region': nbtlib.Int(0), 'chunk': nbtlib.Int(slot), 'complete': nbtlib.Byte(0),
    })
    state.save(DATA)
    subprocess.run([sys.executable, str(ROOT / 'scripts/check-content-edges.py'), 'settings'], cwd=ROOT, check=True)
    log = LOG.read_text(encoding='utf-8', errors='replace')
    start = log.index('Nether roof startup prewarm:')
    complete = log.index('Nether roof startup prewarm complete')
    ready = log.index('Done (')
    assert start < complete < ready, 'startup readiness preceded durable roof completion'
    assert 'Native FULL load failed' not in log, 'released-window callback reported a false load failure'
    state = nbtlib.load(DATA)
    assert state['data']['complete'] == 1, 'completion marker was not saved'
    result = {
        'status': 'PASS',
        'checks': ['incomplete saved cursor resumes during real DedicatedServer initialization',
                   'roof pass completes before the native Done message',
                   'completion marker survives native world save'],
        'world_and_ledger_saved': True,
        'tested_mod_sha256': hashlib.sha256((ROOT / 'build/libs/govnoshevanie2-0.1.0.jar').read_bytes()).hexdigest(),
    }
    if region_original is not None:
        result['checks'].append('an unprocessed stored FULL chunk completes real roof filling before admission')
    name = 'nether-roof-startup-unprocessed.json' if region_original is not None else 'nether-roof-startup-gate.json'
    (ROOT / 'validation' / name).write_text(json.dumps(result, indent=2) + '\n')
    print('Nether roof pre-Done startup gate PASS')
finally:
    DATA.write_bytes(original)
    if region_original is not None:
        region_path.write_bytes(region_original)
