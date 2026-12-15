"""Read only bounded saved chunks around a reported generator over existing SFTP access."""
from pathlib import Path
import gzip,importlib.util,io,json,struct,time,zlib
import nbtlib

ROOT=Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location('gv2remote',ROOT/'scripts/remote-deploy.py')
transport=importlib.util.module_from_spec(spec);spec.loader.exec_module(transport)
X,Y,Z=-592,65,1420
RADIUS=16
TARGETS={'govnoshevanie2:obscene_ball','govnoshevanie2:drilling_suspension'}

def item(tag):
    value=str(tag.get('id',''))
    return {'id':value,'count':int(tag.get('count',tag.get('Count',0)))}

def chunks(sftp,path):
    files={};result={}
    try:
        for cz in range((Z-RADIUS)//16,(Z+RADIUS)//16+1):
            for cx in range((X-RADIUS)//16,(X+RADIUS)//16+1):
                region=(cx//32,cz//32)
                if region not in files:
                    try:
                        handle=sftp.open(f'{path}/r.{region[0]}.{region[1]}.mca','rb');header=handle.read(4096)
                        files[region]=(handle,header)
                    except OSError:files[region]=None
                if files[region] is None:continue
                handle,header=files[region];at=((cx&31)+(cz&31)*32)*4
                location=int.from_bytes(header[at:at+4],'big');offset=location>>8
                if not offset:continue
                raw=None;parsed=None
                for attempt in range(3):
                    handle.seek(at);offset=int.from_bytes(handle.read(4),'big')>>8
                    if not offset:break
                    handle.seek(offset*4096);size=int.from_bytes(handle.read(4),'big');kind=handle.read(1)[0]
                    if not 1<size<2*1024*1024 or kind&128:break
                    try:
                        raw=handle.read(size-1)
                        if kind==2:raw=zlib.decompress(raw)
                        elif kind==1:raw=gzip.decompress(raw)
                        elif kind!=3:raw=None
                        if raw is not None:
                            parsed=nbtlib.File.parse(io.BytesIO(raw))
                            actual=tuple(int(v) for v in parsed.get('Position',[])) if 'Position' in parsed else (int(parsed.get('xPos',cx)),int(parsed.get('zPos',cz)))
                            if actual!=(cx,cz):raw=None;parsed=None;continue
                        break
                    except (zlib.error,EOFError):raw=None
                if raw is None:continue
                if len(raw)>8*1024*1024:raise RuntimeError('oversized chunk snapshot')
                result[cx,cz]=parsed
    finally:
        for value in files.values():
            if value:value[0].close()
    return result

def block(terrain,x,y,z):
    tag=terrain.get((x//16,z//16))
    if tag is None:return 'unavailable'
    tag=tag.get('Level',tag)
    for section in tag.get('sections',[]):
        if int(section.get('Y',999))!=y//16:continue
        states=section.get('block_states',{});palette=states.get('palette',[])
        if not palette:return 'minecraft:air'
        index=0
        if len(palette)>1:
            bits=max(4,(len(palette)-1).bit_length());per_long=64//bits
            cell=(y&15)*256+(z&15)*16+(x&15)
            data=states.get('data',[])
            index=(int(data[cell//per_long])&0xffffffffffffffff)>>((cell%per_long)*bits)&((1<<bits)-1)
        value=palette[index]
        if isinstance(value,str):return str(value)
        return str(value.get('id',value.get('Name',value.get('','unknown'))))
    return 'minecraft:air'

report={'read_only':True,'saved_snapshot_only':True,'center':[X,Y,Z],'radius':RADIUS,'dimensions':{}}
client=transport.connect()
try:
    sftp=client.open_sftp()
    with sftp.open('server.properties','rb') as f:props=f.read().decode('utf8','replace')
    report['pause_when_empty_seconds']=int(next((line.split('=',1)[1] for line in props.splitlines() if line.startswith('pause-when-empty-seconds=')),'60'))
    world=next((x.split('=',1)[1] for x in props.splitlines() if x.startswith('level-name=')),'world')
    for dimension in ('overworld',):
        base=f'{world}/dimensions/minecraft/{dimension}'
        terrain=chunks(sftp,base+'/region');entities=chunks(sftp,base+'/entities')
        found=[];containers=[]
        for tag in entities.values():
            for entity in tag.get('Entities',tag.get('entities',[])):
                position=[float(x) for x in entity.get('Pos',[])]
                stack=item(entity.get('Item',entity.get('item',{})))
                if len(position)!=3 or stack['id'] not in TARGETS:continue
                if abs(position[0]-X)>RADIUS or abs(position[2]-Z)>RADIUS or abs(position[1]-Y)>48:continue
                found.append({'position':position,'item':stack,**{key:int(entity[key]) for key in ('Age','PickupDelay','Health','Fire','Invulnerable') if key in entity}})
        for tag in terrain.values():
            tag=tag.get('Level',tag)
            for entity in tag.get('block_entities',tag.get('TileEntities',[])):
                pos=[int(entity.get(k,0)) for k in ('x','y','z')]
                if abs(pos[0]-X)>RADIUS or abs(pos[2]-Z)>RADIUS or abs(pos[1]-Y)>24:continue
                kind=str(entity.get('id',''))
                if kind not in ('minecraft:hopper','minecraft:dispenser','minecraft:dropper'):continue
                inventory=[item(stack) for stack in entity.get('Items',entity.get('items',[]))]
                if not any(stack['id'] in TARGETS for stack in inventory) and not (abs(pos[0]+591)<=16 and abs(pos[2]-1423)<=16):continue
                x,y,z=pos
                near={f'{dx},{dy},{dz}':block(terrain,x+dx,y+dy,z+dz) for dy in (-1,0,1,2) for dz in (-1,0,1) for dx in (-1,0,1)}
                containers.append({'position':pos,'type':kind,'items':inventory,'nearby_blocks':near})
        if found or containers:report['dimensions'][dimension]={'balls_or_suspension':found,'containers':containers}
        if dimension=='overworld':
            scratch=ROOT/'.tools/orb-recycle-fixture';scratch.mkdir(exist_ok=True)
            for (cx,cz),tag in terrain.items():
                if abs(cx-(-591//16))<=1 and abs(cz-(1423//16))<=1:
                    tag.save(scratch/f'chunk.{cx}.{cz}.nbt',gzipped=False)
    sftp.close()
finally:client.close()
report['observed_at_epoch']=time.time()
(ROOT/'validation/orb-generator-remote.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf8')
print(json.dumps({key:{'entities':len(value['balls_or_suspension']),'containers':[{k:v for k,v in c.items() if k!='nearby_blocks'} for c in value['containers']]} for key,value in report['dimensions'].items()},indent=2))
