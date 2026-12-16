"""Remove only this task's fixed temporary fixtures after successful validation.

Default: print the bounded manifest. Pass --apply to clean it.
Project sources, user assets, normal server worlds and required tools are excluded.
"""
from pathlib import Path
import json,os,re,shutil,subprocess,sys

ROOT=Path(__file__).resolve().parents[1]
if not (ROOT/'src/main/java/dev/govnoshevanie2/NexusWorlds.java').is_file():
    raise RuntimeError('not the Nexus project')
reports=['content-edge-nexus.json','content-edge-nexus-runtime.json','content-edge-nexus-rings.json',
         'nexus-client-vanilla.json','nexus-client-sodium.json','nexus-persistence.json',
         'content-edge-nexus-terrain.json','nexus-terrain-client-sodium.json']
update_report=ROOT/'validation/nexus-update-checks.json'
if update_report.exists():
    update=json.loads(update_report.read_text(encoding='utf8'))
    if update.get('overall')!='IMPLEMENTED_CHANGES_VERIFIED':
        raise RuntimeError('current Nexus update validation is incomplete')
    reports.extend(('nexus-grim-registry-context.json','nexus-arrival-regression.json',
                    'content-edge-nexus-rewards.json','content-edge-sky-harvest.json',
                    'sky-block-client-sodium.json'))
for name in reports:
    result=json.loads((ROOT/'validation'/name).read_text(encoding='utf8'))
    if not result.get('passed',result.get('status')=='PASS') or not result.get('world_and_ledger_saved'):
        raise RuntimeError('validation/save incomplete: '+name)
paths=[ROOT/p for p in [
    '.tools/nexus-check',
    '.tools/nexus-rewards-build.log',
    '.tools/scanner-beam-check/server/nexus-visual-world',
    '.tools/scanner-beam-check/server/nexus-terrain-visual-world',
    '.tools/scanner-beam-check/server/world/dimensions/govnoshevanie2/nexus/4abk',
    '.tools/scanner-beam-check/server/world/dimensions/govnoshevanie2/nexus/4abl',
    '.tools/scanner-beam-check/server/world/dimensions/govnoshevanie2/nexus/4abm',
    '.tools/scanner-beam-check/server/crash-reports/crash-2026-12-15_12.33.49-server.txt',
    '.tmp/pe-review.jar',
    '.tmp/packetevents-api-2.14.1+addb80e-SNAPSHOT.jar',
    '.tmp/packetevents-fabric-common-2.14.1+addb80e-SNAPSHOT.jar',
    '.tmp/packetevents-fabric-official-2.14.1+addb80e-SNAPSHOT.jar']]
expansion=ROOT/'validation/nexus-expansion.json'
if expansion.exists():
    result=json.loads(expansion.read_text(encoding='utf8'))
    if result.get('status')!='PASS' or not result.get('world_and_ledger_saved'):
        raise RuntimeError('expanded Nexus validation/save incomplete')
    for check in result.get('checks',[]):
        report=json.loads((ROOT/check['report']).read_text(encoding='utf8'))
        if not report.get('passed',report.get('status')=='PASS') or not report.get('world_and_ledger_saved'):
            raise RuntimeError('expanded fixture validation/save incomplete: '+check['report'])
    paths.extend(ROOT/name for name in (
        '.tools/nexus-grim-registry-context',
        '.tools/nexus-artifact-build.log','.tools/nexus-expanded-build.log',
        '.tools/nexus-final-shaders.log','.tools/nexus-final-client-registry.log',
        '.tools/validation/nexus-portal-camera-review.json'))
uncapped=ROOT/'validation/nexus-uncapped-abilities.json'
if uncapped.exists():
    result=json.loads(uncapped.read_text(encoding='utf8'))
    if result.get('status')!='PASS' or not result.get('world_and_ledger_saved'):
        raise RuntimeError('uncapped ability validation/save incomplete')
    for check in result.get('checks',[]):
        report=json.loads((ROOT/check['report']).read_text(encoding='utf8'))
        if not report.get('passed',report.get('status')=='PASS') or not report.get('world_and_ledger_saved'):
            raise RuntimeError('uncapped ability fixture incomplete: '+check['report'])
    paths.extend(ROOT/name for name in (
        '.tools/nexus-uncapped-build.log', '.tools/nexus-uncapped-entities.log',
        '.tools/nexus-uncapped-client.log', '.tools/nexus-uncapped-rewards.log',
        '.tools/nexus-uncapped-atlas.log'))
corrections=ROOT/'validation/nexus-corrections.json'
if corrections.exists():
    result=json.loads(corrections.read_text(encoding='utf8'))
    if result.get('status')!='PASS' or not result.get('world_and_ledger_saved'):
        raise RuntimeError('Nexus correction checks incomplete')
    paths.extend(ROOT/name for name in (
        '.tools/nexus-corrections-build.log','.tools/nexus-corrections-camera.log',
        '.tools/nexus-corrections-basis.log','.tools/nexus-corrections-shaders.log',
        '.tools/nexus-corrections-rewards.log','.tools/nexus-corrections-diagnostic.log',
        '.tools/nexus-corrections-client.log','.tools/nexus-corrections-grim.log',
        '.tools/nexus-corrections-persistence.log',
        '.tools/scanner-beam-check/server/nexus-portal-diagnostic-world',
        '.tools/ronin-check/game/debug/disconnect-2026-12-16_17.13.32-client.txt'))

def base36(value):
    result=''
    while value:result='0123456789abcdefghijklmnopqrstuvwxyz'[value%36]+result;value//=36
    return result or '0'
paths.extend(ROOT/'.tools/scanner-beam-check/server/world/dimensions/govnoshevanie2/nexus'/base36(value) for value in range(300000,300008))
work=ROOT/'.tools/ronin-check'
paths.extend(p for p in work.iterdir() if re.match(r'^(content.edge.nexus|nexus.visual|nexus.persistence|launch_nexus_visual)',p.name))
paths.extend((work/'game/screenshots').glob('nexus-*.png'))
atlas_report=ROOT/'validation/nexus-atlas-patch.json'
if atlas_report.exists():
    result=json.loads(atlas_report.read_text(encoding='utf8'))
    if result.get('status')!='PASS' or not result.get('world_and_ledger_saved'):
        raise RuntimeError('atlas validation/save incomplete')
    for name in ('content-edge-nexus-atlas.json','nexus-atlas-client-sodium.json'):
        result=json.loads((ROOT/'validation'/name).read_text(encoding='utf8'))
        if not result.get('passed',result.get('status')=='PASS') or not result.get('world_and_ledger_saved'):
            raise RuntimeError('atlas fixture validation/save incomplete: '+name)
    paths.append(ROOT/'.tools/scanner-beam-check/server/nexus-atlas-visual-world')
    paths.append(work/'game/crash-reports/crash-2026-12-15_18.33.08-client.txt')
portal_report=ROOT/'validation/nexus-portal-patch.json'
if portal_report.exists():
    result=json.loads(portal_report.read_text(encoding='utf8'))
    if result.get('status')!='PASS' or not result.get('world_and_ledger_saved'):
        raise RuntimeError('portal validation/save incomplete')
    paths.append(work/'game/downloads/20453fa5-9056-43b3-bd03-b5dbe7df0487')
    laser=ROOT/'.tools/laser-bloom-regression'
    paths.extend(laser/name for name in (
        'regression-client-classes','regression-server-classes',
        'regression-client.jar','regression-server.jar',
        'regression-client.args','regression-server.args','regression-launch.py',
        'regression-server.log','client-console.log','ready.txt','request.txt','client-result.json'))
    paths.extend((laser/'game/screenshots').glob('nexus-portal-final-*.png'))
branches=ROOT/'validation/nexus-branches-geology.json'
if branches.exists():
    result=json.loads(branches.read_text(encoding='utf8'))
    if result.get('status')!='PASS' or not result.get('world_and_ledger_saved'):
        raise RuntimeError('branch/reset verification incomplete')
    for name in ('nexus-branching.json','local-nexus-reset-load.json','nexus-atlas-client-sodium.json'):
        check=json.loads((ROOT/'validation'/name).read_text(encoding='utf8'))
        if not check.get('passed',check.get('status')=='PASS') or not check.get('world_and_ledger_saved'):
            raise RuntimeError('branch/reset fixture incomplete: '+name)
    paths.extend(ROOT/name for name in (
        '.tools/nexus-branching-check','.tools/local-reset-check','.tools/geology-check',
        '.tools/nexus-branches-build.log','.tools/local-nexus-save-check.log',
        '.tools/scanner-beam-check/server/nexus-branching-world',
        '.tools/scanner-beam-check/server/nexus-branching-fresh-world'))
    for stem in ('nexus_branching_fixture','local_nexus_reset_fixture'):
        paths.extend(work/(stem+suffix) for suffix in ('-classes','.jar','.args'))
passive_report=ROOT/'validation/passive-artifact-patch.json'
if passive_report.exists():
    result=json.loads(passive_report.read_text(encoding='utf8'))
    if result.get('status')!='PASS' or not result.get('world_and_ledger_saved'):
        raise RuntimeError('passive artifact verification incomplete')
    for name in ('passive-artifacts.json','passive-artifact-client-sodium.json'):
        check=json.loads((ROOT/'validation'/name).read_text(encoding='utf8'))
        if not check.get('passed',check.get('status')=='PASS') or not check.get('world_and_ledger_saved'):
            raise RuntimeError('passive artifact fixture incomplete: '+name)
    paths.extend(ROOT/name for name in (
        '.tools/passive-artifact-check','.tools/passive-artifact-client',
        '.tools/passive-artifact-build.log','.tools/passive-artifact-build-result.json',
        '.tools/scanner-beam-check/server/passive-artifact-check-world',
        '.tools/scanner-beam-check/server/passive-artifact-visual-world',
        '.tmp/artifact-texts.json','.tmp/artifact-stat-texts.json',
        '.tmp/run-artifact-patch.py',
        '.tmp/EnchantmentHelper.api.txt','.tmp/EnchantmentHelper.bytecode.txt',
        '.tmp/Enchantment.api.txt','.tmp/ItemEnchantments.api.txt','.tmp/ItemCooldowns.api.txt',
        '.tmp/artifact-enchanting-texts.json','.tmp/artifact-mobility-texts.json',
        '.tmp/artifact-survival-texts.json','.tmp/artifact-utility-texts.json',
        '.tmp/artifact-root-texts.json'))
    paths.extend(work/('passive_artifact_fixture'+suffix) for suffix in ('-classes','.jar','.args'))
    paths.extend((ROOT/'.tools/scanner-beam-check/server/.fabric/processedMods').glob('passive_artifact_*.jar'))
for path in paths:
    resolved=path.resolve()
    if not any(resolved.is_relative_to(ROOT/name) and resolved!=ROOT/name for name in ('.tools','.tmp')):
        raise RuntimeError('cleanup escaped temporary roots: '+str(path))
if '--apply' not in sys.argv:
    print('\n'.join(str(p.relative_to(ROOT)) for p in paths if p.exists()))
else:
    if os.name=='nt':
        query=r"@(Get-CimInstance Win32_Process | Where-Object { $_.Name -in @('java.exe','javaw.exe','python.exe') -and $_.CommandLine -match 'check-nexus-(client|persistence)\.py|check-content-edges\.py.*nexus|nexus_visual_|content_edge_nexus|-Dgv2\.nexusWork=|nexus_persistence_fixture|check-laser-bloom\.py|-Dgv2\.bloomWork=|regression-launch\.py|check-passive-artifacts?(-client)?\.py|passive-artifact-client|passive_artifact_fixture|-Dgv2\.passiveArtifactPhase=' }).Count"
        count=subprocess.run(['powershell','-NoProfile','-Command',query],check=True,capture_output=True,text=True).stdout.strip()
        if count!='0':raise RuntimeError('a Nexus check is still running; cleanup refused')
    count=0
    for path in paths:
        if path.is_dir():shutil.rmtree(path);count+=1
        elif path.exists():path.unlink();count+=1
    print('Cleaned',count,'owned Nexus temporary paths')
