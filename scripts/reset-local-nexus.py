"""Offline local Nexus reset; retain item registries, ordinary worlds and inventories."""
from pathlib import Path
import argparse,hashlib,json,os,re,shutil,subprocess
import nbtlib

ROOT=Path(__file__).resolve().parents[1]
parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--apply',action='store_true')
args=parser.parse_args()
world=(ROOT/'server/world').resolve()
state=world/'gv2_nexus/chains.json'
terrain=world/'dimensions/govnoshevanie2/nexus'
backup=ROOT/'server/backups/nexus-reset'
if not world.is_relative_to(ROOT.resolve()) or terrain.resolve().parent!=(world/'dimensions/govnoshevanie2').resolve() or terrain.is_symlink():
    raise RuntimeError('invalid local reset targets')
data=json.loads(state.read_text(encoding='utf8'))
active=[w for w in data['worlds'] if not w.get('registry_only',False)]
roots=[r for r in data['routes'] if not r['source']['dimension'].startswith('govnoshevanie2:nexus/')]
players=[]
spawn=nbtlib.load(world/'level.dat')['Data']['spawn']
spawn_pos=[float(v) for v in spawn['pos']]
for path in sorted((world/'players/data').glob('*.dat')):
    saved=nbtlib.load(path)
    if str(saved.get('Dimension','')).startswith('govnoshevanie2:nexus/'):
        players.append((path,saved))
plan={'active_nexuses':len(active),'remaining_terrain_directories':len(list(terrain.iterdir())) if terrain.exists() else 0,'root_portals':len(roots),'players_to_spawn':len(players),'first_new_quality_depth':1,'next_dimension_id':data['next_id'],'registry_definitions_preserved':True,'ordinary_dimensions_preserved':True}
if not args.apply:
    print(json.dumps(plan));raise SystemExit(0)
if os.name!='nt':raise RuntimeError('this reset targets the local Windows server only')
import msvcrt
lock=world/'session.lock'
with lock.open('r+b') as handle:
    handle.seek(0)
    try:msvcrt.locking(handle.fileno(),msvcrt.LK_NBLCK,1)
    except OSError as failure:raise RuntimeError('local world is still open; stop and save it first') from failure
    installed=ROOT/'server/mods/govnoshevanie2-0.1.0.jar'
    built=ROOT/'build/libs/govnoshevanie2-0.1.0.jar'
    if hashlib.sha256(installed.read_bytes()).digest()!=hashlib.sha256(built.read_bytes()).digest():raise RuntimeError('deploy the verified reset-aware local build first')
    import zipfile
    with zipfile.ZipFile(installed) as archive:
        if b'registry_only' not in archive.read('dev/govnoshevanie2/NexusWorlds.class'):raise RuntimeError('installed build cannot preserve retired item registries')
    if backup.exists():raise RuntimeError('one bounded reset backup already exists; preserve/review it before another reset')
    backup.mkdir(parents=True)
    shutil.copy2(state,backup/'chains.json')
    (backup/'players').mkdir()
    for path,saved in players:shutil.copy2(path,backup/'players'/path.name)
    before=[w['definitions'] for w in data['worlds']]
    for entry in data['worlds']:entry['registry_only']=True
    data['routes']=[{'source':r['source'],'target':0} for r in roots]
    assert before==[w['definitions'] for w in data['worlds']]
    for path,saved in players:
        changed={'Dimension','Pos','Motion','FallDistance','respawn','SpawnDimension','SpawnX','SpawnY','SpawnZ','SpawnForced','SpawnAngle'}
        unchanged={k:v.snbt() for k,v in saved.items() if k not in changed}
        saved['Dimension']=nbtlib.String(str(spawn.get('dimension','minecraft:overworld')))
        saved['Pos']=nbtlib.List[nbtlib.Double]([spawn_pos[0]+.5,spawn_pos[1]+1,spawn_pos[2]+.5])
        saved['Motion']=nbtlib.List[nbtlib.Double]([0,0,0]);saved['FallDistance']=nbtlib.Float(0)
        if 'respawn' in saved and 'govnoshevanie2:nexus/' in str(saved['respawn']):del saved['respawn']
        if str(saved.get('SpawnDimension','')).startswith('govnoshevanie2:nexus/'):
            for key in ('SpawnDimension','SpawnX','SpawnY','SpawnZ','SpawnForced','SpawnAngle'):saved.pop(key,None)
        temp=path.with_suffix('.reset.tmp');saved.save(temp);os.replace(temp,path)
        reread=nbtlib.load(path)
        assert all(reread[k].snbt()==v for k,v in unchanged.items()),'unrelated player data changed during reset'
    temp=state.with_suffix('.reset.tmp');temp.write_text(json.dumps(data,indent=2)+'\n',encoding='utf8');os.replace(temp,state)
    # This exact namespace subtree is the explicitly requested disposable Nexus terrain.
    target=terrain.resolve()
    if target!=(world/'dimensions/govnoshevanie2/nexus').resolve() or not target.is_relative_to(world):raise RuntimeError('reset escaped Nexus subtree')
    if target.exists():shutil.rmtree(target)
    plan['status']='PASS';plan['inventories_verified']=True
    (backup/'reset.json').write_text(json.dumps(plan,indent=2)+'\n',encoding='utf8')
    (ROOT/'validation/local-nexus-reset.json').write_text(json.dumps(plan,indent=2)+'\n',encoding='utf8')
    print(json.dumps(plan))
