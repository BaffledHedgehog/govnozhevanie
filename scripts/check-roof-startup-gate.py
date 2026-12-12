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
with (DATA.parents[2] / 'region/r.-1.-1.mca').open('rb') as region:
    region.seek(1023 * 4)
    location = int.from_bytes(region.read(4), 'big')
    assert location, 'sandbox fixture slot is empty'
    region.seek((location >> 8) * 4096)
    length = int.from_bytes(region.read(4), 'big')
    assert region.read(1) == b'\x02', 'unsupported sandbox chunk compression'
    chunk = nbtlib.File.parse(io.BytesIO(zlib.decompress(region.read(length - 1))))
    assert str(chunk.get('Status')) == 'minecraft:full', 'sandbox fixture chunk is not FULL'
try:
    state = nbtlib.load(DATA)
    state['data'] = nbtlib.Compound({
        'version': nbtlib.Int(1), 'regions': nbtlib.List[nbtlib.String](['r.-1.-1.mca']),
        'region': nbtlib.Int(0), 'chunk': nbtlib.Int(1023), 'complete': nbtlib.Byte(0),
    })
    state.save(DATA)
    subprocess.run([sys.executable, str(ROOT / 'scripts/check-content-edges.py'), 'settings'], cwd=ROOT, check=True)
    log = LOG.read_text(encoding='utf-8', errors='replace')
    start = log.index('Nether roof startup prewarm progress:')
    complete = log.index('Nether roof startup prewarm complete')
    ready = log.index('Done (')
    assert start < complete < ready, 'startup readiness preceded durable roof completion'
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
    (ROOT / 'validation/nether-roof-startup-gate.json').write_text(json.dumps(result, indent=2) + '\n')
    print('Nether roof pre-Done startup gate PASS')
finally:
    DATA.write_bytes(original)
