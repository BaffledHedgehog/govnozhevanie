"""Run the native LSS snapshot checks with the existing bounded server harness."""
from pathlib import Path
import re
import sys

root = Path(__file__).resolve().parents[1]
runner = root / 'scripts/check-content-edges.py'
source = runner.read_text(encoding='utf8')
source = source.replace("'nether-roof-portal'", "'lss-async'").replace('NetherRoofPortalProbe', 'LssAsyncProbe')
source = source.replace("disabled=['lss','skinrestorer']", "disabled=['skinrestorer']")
needle = "sources=[ROOT/'scripts/java'/(entry+'.java')]"
assert source.count(needle) == 1
source = source.replace(needle, "cp+=';'+str(ROOT/'.tools/compile-libs/lss-common-0.24.0.jar')+';'+str(ROOT/'.tools/compile-libs/lod-server-support-fabric-0.24.0+26.3.jar')\n" + needle + "\nsources.extend(ROOT/'scripts/java'/name for name in ('LssProbeServiceAccess.java','LssProbeQueueAccess.java'))")
source = source.replace("'nether-roof-sensor-probe.mixins.json' if mode=='nether-roof-sensor' else", "'lss-async-probe.mixins.json' if mode=='lss-async' else 'nether-roof-sensor-probe.mixins.json' if mode=='nether-roof-sensor' else")
sys.argv = [str(runner), 'lss-async', *sys.argv[1:]]
config = root / '.tools/scanner-beam-check/server/config/lss-server-config.yaml'
original = config.read_bytes()
private = re.sub(r'(?m)^([ \t]+backfill:\r?\n[ \t]+enabled:)[ \t]*true',
                 r'\1 false', original.decode('utf8'))
if re.search(r'(?m)^updates:',private):
    if re.search(r'(?m)^  dirty_broadcast_interval_ticks:',private):
        private=re.sub(r'(?m)^  dirty_broadcast_interval_ticks:[^\r\n]*','  dirty_broadcast_interval_ticks: 20',private)
    else:private=private.replace('updates:','updates:\n  dirty_broadcast_interval_ticks: 20',1)
else:private+='\nupdates:\n  dirty_broadcast_interval_ticks: 20\n'

try:
    config.write_text(private, encoding='utf8')
    exec(compile(source, str(runner), 'exec'), {'__file__': str(runner), '__name__': '__main__'})
finally:
    config.write_bytes(original)
