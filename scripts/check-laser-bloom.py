"""Bounded real-client beam captures, using the existing isolated server and private desktop."""
from pathlib import Path
import json, os, shutil, socket, subprocess, sys, time, zipfile

ROOT=Path(__file__).resolve().parents[1]
WORK=ROOT/'.tools/laser-bloom-regression'
SERVER=ROOT/'.tools/scanner-beam-check/server'
CLIENT=ROOT/'.tools/scope-render-client'
JAVA=ROOT/'.tools/jdk-25.0.5+8/bin'
WORK.mkdir(exist_ok=True)
with socket.socket() as reserve:
    reserve.bind(('0.0.0.0',0 if os.environ.get('GV2_TEST_PORT','auto')=='auto' else int(os.environ['GV2_TEST_PORT'])))
    PORT=reserve.getsockname()[1]
label=sys.argv[1] if len(sys.argv)>1 else 'current'
crater='--crater' in sys.argv
resonator='--resonator' in sys.argv
trade='--trade' in sys.argv
crimson='--crimson' in sys.argv
new_materials='--new-materials' in sys.argv
sensor='--sensor' in sys.argv
roof_access='--roof-access' in sys.argv
block_resync='--block-resync' in sys.argv
squirtularity_item='--squirtularity-item' in sys.argv
railway_item='--railway-item' in sys.argv or squirtularity_item
recipe_catalog='--recipe-catalog' in sys.argv
hell_tower='--hell-tower' in sys.argv
roof_mobs='--roof-mobs' in sys.argv or hell_tower
link_perspective='--link-perspective' in sys.argv
assert label.replace('-','').isalnum()
cp=(ROOT/'.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf-8').splitlines()[3].strip('"')
cp=cp.replace('E:/servers_mew/govnozhevanie',ROOT.as_posix())

def compile_probe(side,entry,source,classpath):
    classes=WORK/('regression-'+side+'-classes');classes.mkdir(exist_ok=True)
    args=WORK/('regression-'+side+'.args')
    frame_probe=side=='client' and entry.endswith('LaserBloomRegressionClient')
    extra='"'+(ROOT/'scripts/java/LaserBloomFrameProbe.java').as_posix()+'"\n' if frame_probe else ''
    args.write_text('-encoding\nUTF-8\n-cp\n"'+classpath.replace('\\','/')+'"\n-d\n"'+classes.as_posix()+'"\n"'+source.as_posix()+'"\n'+extra,encoding='utf-8')
    subprocess.run([str(JAVA/'javac.exe'),'-J-Xmx256m','@'+str(args)],check=True)
    output=WORK/('regression-'+side+'.jar')
    with zipfile.ZipFile(output,'w',zipfile.ZIP_DEFLATED) as z:
        metadata={'schemaVersion':1,'id':'gv2_bloom_'+side,'version':'1','environment':side,'entrypoints':{'main' if side=='server' else 'client':[entry]},'depends':{'fabric-api':'*'}}
        if frame_probe:
            metadata['mixins']=['gv2-beam-frames.mixins.json']
            z.writestr('gv2-beam-frames.mixins.json',json.dumps({'required':True,'package':'dev.govnoshevanie2.beamprobe.mixin','compatibilityLevel':'JAVA_25','client':['LaserBloomFrameProbe'],'injectors':{'defaultRequire':1}}))
        z.writestr('fabric.mod.json',json.dumps(metadata))
        for path in classes.rglob('*.class'):z.write(path,path.relative_to(classes).as_posix())
        if side=='server':
            if '--hole-debug' in sys.argv:
                packet=(ROOT/'src/main/resources/assets/govnoshevanie2/shaders/post/darkst_packet.fsh').read_text(encoding='utf-8')
                packet=packet.replace('int index=holePacketIndex(pixel,size);','if(pixel.x<57&&pixel.y<18){fragColor=vec4(texelFetch(HoleDataSampler,pixel,0).rgb,1.0);return;}\n    int index=holePacketIndex(pixel,size);')
                z.writestr('assets/govnoshevanie2/shaders/post/darkst_packet.fsh',packet)
                z.writestr('assets/govnoshevanie2/shaders/post/darkst_black_hole.fsh',"#version 330\n#extension GL_ARB_separate_shader_objects : require\nuniform sampler2D SceneSampler;uniform sampler2D SceneDepthSampler;uniform sampler2D HoleDataSampler;layout(location=0)out vec4 fragColor;void main(){ivec2 p=ivec2(gl_FragCoord.xy);fragColor=texelFetch(SceneSampler,p,0);if(p.y<90&&p.x<570){ivec2 q=ivec2((p.x%285)/5,p.y/5);fragColor=vec4(p.x<285?texelFetch(SceneSampler,q,0).rgb:texelFetch(HoleDataSampler,q,0).rgb,1.0);}}\n")
            if '--diagnostic' in sys.argv:
                debug=(ROOT/'src/main/resources/assets/minecraft/shaders/core/item.fsh').read_text(encoding='utf-8')
                debug=debug.replace('bool encodedBeam =', '''#ifndef OIT_ALPHA_ONLY
    ivec4 debugTexel=ivec4(round(color*255.0));
    if(all(equal(debugTexel,ivec4(255,35,30,255)))||all(equal(debugTexel,ivec4(15,225,255,255)))||all(equal(debugTexel,ivec4(255,235,36,255)))){
        fragColor=vec4(vec3(laserParameters)/255.0,1.0);return;
    }
    #endif
    bool encodedBeam =''',1)
                if '--coordinates' in sys.argv:debug=debug.replace('vec4(vec3(laserParameters)/255.0,1.0)','vec4((laserPlaneCoord.y+1.0)*.5,laserPlaneCoord.x,0.0,1.0)')
                z.writestr('assets/minecraft/shaders/core/item.fsh',debug)
            blit=lambda a,b:{'vertex_shader':'minecraft:core/screenquad','fragment_shader':'minecraft:post/blit','inputs':[{'sampler_name':'In','target':a}],'output':b,'uniforms':{'BlitConfig':[{'name':'ColorModulate','type':'vec4','value':[1,1,1,1]}]}}
            z.writestr('assets/gv2_bloom_server/post_effect/off.json',json.dumps({'targets':{'copy':{}},'passes':[blit('minecraft:main','copy'),blit('copy','minecraft:main')]}))
            z.writestr('assets/gv2_bloom_server/post_effect/mask.json',json.dumps({'targets':{'mask':{'width':768,'height':432}},'passes':[
                {'vertex_shader':'minecraft:core/screenquad','fragment_shader':'govnoshevanie2:post/laser_bloom_extract','inputs':[{'sampler_name':'Scene','target':'minecraft:main'},{'sampler_name':'Depth','target':'minecraft:main','use_depth_buffer':True}],'output':'mask'},
                {'vertex_shader':'minecraft:core/screenquad','fragment_shader':'gv2_bloom_server:post/mask_view','inputs':[{'sampler_name':'Mask','target':'mask'}],'output':'minecraft:main'}]}))
            z.writestr('assets/gv2_bloom_server/shaders/post/mask_view.fsh','#version 330\n#extension GL_ARB_separate_shader_objects : require\nlayout(location=0) in vec2 texCoord; uniform sampler2D MaskSampler;layout(location=0) out vec4 fragColor;void main(){fragColor=vec4(texture(MaskSampler,texCoord).rgb,1.0);}\n')
    return output

server_fixture='RecipeCatalogFixture' if recipe_catalog else 'RailwayItemFixture' if railway_item else 'BlockResyncFixture' if block_resync else 'NetherRoofMobsRenderFixture' if roof_mobs else 'NetherRoofTravelFixture' if roof_access else 'CrimsonArmorFixture' if crimson else 'EngineerTradeDisplayFixture' if trade else 'ResonatorRangeFixture' if resonator else 'MeteorCraterRenderFixture' if crater else 'LaserBloomRegressionFixture'
client_fixture='RecipeCatalogClient' if recipe_catalog else 'RailwayItemClient' if railway_item else 'BlockResyncClient' if block_resync else 'NetherRoofMobsRenderClient' if roof_mobs else 'NetherRoofTravelClient' if roof_access else 'CrimsonArmorClient' if crimson else 'EngineerTradeDisplayClient' if trade else 'ResonatorRangeClient' if resonator else 'MeteorCraterRenderClient' if crater else 'LaserBloomRegressionClient'
server_probe=compile_probe('server','dev.govnoshevanie2.'+server_fixture,ROOT/'scripts/java'/(server_fixture+'.java'),str(ROOT/'build/classes/java/main')+';'+cp)
api=WORK/'regression-api';api.mkdir(exist_ok=True)
with zipfile.ZipFile(next(Path('C:/Users/yarik_temp/AppData/Roaming/FreesmLauncher/instances/26.3/minecraft/mods').glob('fabric-api-*.jar'))) as z:
    for name in z.namelist():
        if name.startswith(('META-INF/jars/fabric-api-base-','META-INF/jars/fabric-lifecycle-events-v1-')) and name.endswith('.jar'):(api/Path(name).name).write_bytes(z.read(name))
client_cp=(CLIENT/'classpath.txt').read_text().strip()+';'+';'.join(p.as_posix() for p in api.glob('*.jar'))
client_cp=client_cp.replace('E:/servers_mew/govnozhevanie',ROOT.as_posix())
client_entry=('dev.govnoshevanie2.' if resonator or trade or crimson or roof_mobs or block_resync or railway_item or recipe_catalog else '')+client_fixture
if client_fixture=='LaserBloomRegressionClient':client_entry='dev.govnoshevanie2.beamprobe.'+client_fixture
client_probe=compile_probe('client',client_entry,ROOT/'scripts/java'/(client_fixture+'.java'),client_cp)
source=(CLIENT/'launch.py').read_text(encoding='utf-8').replace('127.0.0.1:25565',f'127.0.0.1:{PORT}').replace('GV2RenderTest','GV2BloomCheck').replace("'-Xmx2G'","'-Xmx1200M'").replace('fov:1.0','fov:0.0')
source=source.replace('args = [',"mods.append(str(work/'regression-client.jar'))\nimport sys\nsys.path.insert(0,str(project/'scripts'))\nfrom client_process import run_client\nargs = [",1)
source=source.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2','-Dgv2.bloomWork='+str(work),'-Dgv2.bloomLabel="+label+"',",1)
if squirtularity_item:source=source.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2','-Dgv2.squirtularityItem=true',",1)
if sensor:
    source=source.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2','-Dgv2.sensorBeamMaterial=true','-Dgv2.bloomScenes=sensor-near,sensor-oblique,sensor-far,sensor-glass,sensor-covered,sensor-motion,negative',",1)
if new_materials:
    source=source.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2','-Dgv2.newBeamMaterials=true','-Dgv2.bloomScenes=material-near,material-oblique,material-far',",1)
if link_perspective:
    scenes=','.join(f'perspective-{color}-{distance}' for color in ('red','yellow','green') for distance in (4,16,64,128))
    source=source.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2','-Dgv2.bloomScenes="+scenes+"',",1)
if '--diagnostic' in sys.argv and not new_materials:source=source.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2','-Dgv2.bloomScenes=natural,near,seam',",1)
if hell_tower:source=source.replace("'-XX:ActiveProcessorCount=2',","'-XX:ActiveProcessorCount=2','-Dgv2.hellTowerRender=true',",1)
client_disabled=[]
for path in (WORK/'game/mods').glob('*.jar'):
    with zipfile.ZipFile(path) as z: client_disabled.append(json.loads(z.read('fabric.mod.json'))['id'])
source=source.replace("'-Dfabric.addMods='",repr('-Dfabric.debug.disableModIds='+','.join(client_disabled))+",'-Dfabric.addMods='",1)
source=source.replace('subprocess.call(args, cwd=game, stdout=output, stderr=subprocess.STDOUT)','run_client(args, cwd=game, stdout=output, stderr=subprocess.STDOUT,timeout=240)')
if crater:source=source.replace('renderDistance:4','renderDistance:10').replace('timeout=240','timeout=600')
source=source.replace("'--width', '960', '--height', '540'", "'--width', '"+os.environ.get('GV2_BLOOM_WIDTH','960')+"', '--height', '"+os.environ.get('GV2_BLOOM_HEIGHT','540')+"'")
(WORK/'regression-launch.py').write_text(source,encoding='utf-8')
for name in ('catalog-client-ready','catalog-state.json','catalog-learn','catalog-server-checks.json','railway-item-ready','block-resync-ready','resync-case.json','resync-action.txt','server-result.json','render-client-done','render-cleaned','roof-mobs-client-ready','scene-ready.txt','stage-active.json','roof-access-ready','roof-access-state.json','request.txt','ready.txt','client-result.json','crater-ready.txt','crater-captured.txt','crater-restored.txt','resonator-range-request.txt','resonator-range-active.txt','resonator-range-scene-ready.txt','resonator-range-client-result.json'):(WORK/name).unlink(missing_ok=True)
if link_perspective:
    screenshot_dir=WORK/'game/screenshots'
    if screenshot_dir.exists():
        for color in ('red','yellow','green'):
            for distance in (4,16,64,128):
                scene=f'perspective-{color}-{distance}'
                for suffix in ('.png','-raw.png'):
                    (screenshot_dir/(label+'-'+scene+suffix)).unlink(missing_ok=True)
with socket.socket() as sock:sock.bind(('0.0.0.0',PORT))
main=SERVER/'mods/govnoshevanie2-0.1.0.jar';previous=main.read_bytes()
disabled=['skinrestorer','lss']
for path in (SERVER/'mods').glob('*.jar'):
    try:
        with zipfile.ZipFile(path) as z:mod=json.loads(z.read('fabric.mod.json')).get('id','')
        if 'probe' in mod or 'fixture' in mod:disabled.append(mod)
    except KeyError:pass
server=None
try:
    shutil.copyfile(Path(os.environ.get('GV2_BLOOM_SOURCE_JAR',str(ROOT/'build/libs/govnoshevanie2-0.1.0.jar'))),main)
    with (WORK/'regression-server.log').open('w',encoding='utf-8') as log:
        server_properties=['-Dgv2.newBeamMaterials=true'] if new_materials else ['-Dgv2.sensorBeamMaterial=true'] if sensor else ['-Dgv2.linkPerspective=true'] if link_perspective else []
        if hell_tower:server_properties.append('-Dgv2.hellTowerRender=true')
        if squirtularity_item:server_properties.append('-Dgv2.squirtularityItem=true')
        server=subprocess.Popen([str(JAVA/'java.exe'),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=2',*server_properties,'-Dgv2.bloomWork='+str(WORK),'-Dfabric.addMods='+str(server_probe),'-Dfabric.debug.disableModIds='+','.join(disabled),'-jar','fabric-server-launch.jar','--port',str(PORT),'nogui'],cwd=SERVER,stdin=subprocess.PIPE,stdout=log,stderr=subprocess.STDOUT,creationflags=0x00004000)
        for _ in range(120):
            if server.poll() is not None:raise RuntimeError('Test server exited')
            if 'Done (' in (WORK/'regression-server.log').read_text(encoding='utf-8',errors='replace'):break
            time.sleep(1)
        else:raise TimeoutError('Server startup')
        flags=['--vanilla-renderer'] if '--vanilla-renderer' in sys.argv else [] if '--nvidium' in sys.argv else ['--no-nvidium']
        subprocess.run([sys.executable,str(WORK/'regression-launch.py'),*flags],cwd=WORK,timeout=620 if crater else 260,check=True)
        result=json.loads((WORK/('resonator-range-client-result.json' if resonator else 'client-result.json')).read_text())
        print(json.dumps(result,indent=2));assert result.get('error') is None
finally:
    if server is not None and server.poll() is None:
        server.communicate(b'stop\n',timeout=300)
        assert server.returncode==0 and 'Successfully drained database queue' in (WORK/'regression-server.log').read_text(encoding='utf-8',errors='replace')
    main.write_bytes(previous)
print('World and Ledger saved; no test server remains.')
if link_perspective:
    from PIL import Image
    distances=(4,16,64,128)
    expected_scenes={f'perspective-{color}-{distance}' for color in ('red','yellow','green') for distance in distances}
    if not expected_scenes.issubset(result):raise AssertionError(f'missing link perspective client scenes: {expected_scenes-set(result)}')
    scene_widths={}
    material_mismatches={}
    peaks={}
    sample_columns={}
    halo_deltas={}
    shots=WORK/'game/screenshots'
    scale=None
    for color,code in (('red',1),('yellow',3),('green',44)):
        for distance in distances:
            scene=f'perspective-{color}-{distance}'
            image=Image.open(shots/(label+'-'+scene+'-raw.png')).convert('RGB')
            composite=Image.open(shots/(label+'-'+scene+'.png')).convert('RGB')
            if composite.size!=image.size:raise AssertionError(f'raw/composite size mismatch in {scene}')
            if scale is None:scale=image.height/540
            width,height=image.size
            center_x,center_y=width//2,height//2
            y0=max(0,center_y-round(48*scale));y1=min(height,center_y+round(48*scale)+1)
            excluded=round(12*scale)
            samples=0;energy=0.0;peak=0;wrong=0
            halo_pixels=0;halo_luma_delta=0
            # Native GUI vignette is applied after end-of-frame composition.
            # Measure the central 360 columns (at 960px), where the raw marker
            # bytes remain intact; peripheral screenshot colors are vignetted.
            half_span=round(180*scale)
            for x in range(max(0,center_x-half_span),min(width,center_x+half_span)):
                if abs(x-center_x)<=excluded:continue
                samples+=1
                for y in range(y0,y1):
                    r,g,b=image.getpixel((x,y))
                    cr,cg,cb=composite.getpixel((x,y))
                    if r in (253,254) and g in (1,3,44):
                        if g!=code:wrong+=1
                        else:
                            energy+=b/255.0
                            peak=max(peak,b)
                        continue
                    raw_luma=(54*r+183*g+19*b)//256
                    composite_luma=(54*cr+183*cg+19*cb)//256
                    delta=max(0,composite_luma-raw_luma)
                    if delta>2:
                        halo_pixels+=1
                        halo_luma_delta+=delta
            if samples<300:raise AssertionError(f'not enough profile columns in {scene}: {samples}')
            scene_widths[scene]=energy/samples
            material_mismatches[scene]=wrong
            peaks[scene]=peak
            sample_columns[scene]=samples
            halo_deltas[scene]={'pixels':halo_pixels,'positive_luma_delta':halo_luma_delta}
            if scene_widths[scene]<=0:raise AssertionError(f'no encoded {color} core at {distance}: {scene_widths[scene]}')
            if wrong:raise AssertionError(f'wrong beam material signature in {scene}: {wrong} pixels')
            if halo_pixels==0:raise AssertionError(f'no composite halo above raw core in {scene}')
    ratios={}
    for color in ('red','yellow','green'):
        for near,far,minimum in ((4,16,2.0),(16,64,2.0),(64,128,1.2)):
            key=f'{color}_{near}_over_{far}'
            ratios[key]=scene_widths[f'perspective-{color}-{near}']/scene_widths[f'perspective-{color}-{far}']
            if ratios[key]<=minimum:raise AssertionError(f'{color} core does not fall off perspectively: {key}={ratios[key]}')
    parity={str(distance):abs(scene_widths[f'perspective-red-{distance}']-scene_widths[f'perspective-green-{distance}']) for distance in distances}
    if max(parity.values())>0.005:raise AssertionError(f'barrel/exchanger physical profile mismatch: {parity}')
    frames=[]
    for scene in ('perspective-red-4','perspective-green-4','perspective-yellow-128','perspective-green-128'):
        name=label+'-'+scene+'.png'
        destination=ROOT/'validation'/('laser-bloom-'+label+'-'+scene+'.png')
        shutil.copyfile(shots/name,destination);frames.append(destination.relative_to(ROOT).as_posix())
    import hashlib
    report={'status':'PASS','mode':'link_perspective','renderer':'vanilla' if '--vanilla-renderer' in sys.argv else 'Sodium + Nvidium' if '--nvidium' in sys.argv else 'Sodium 0.9.2',
            'core_width_mean_energy_pixels':scene_widths,'distance_ratios':ratios,'red_green_profile_absolute_error':parity,'peak_blue_intensity':peaks,
            'sample_columns':sample_columns,'composite_halo_vs_raw':halo_deltas,
            'material_mismatch_pixels':material_mismatches,'frames':frames,'client':result,'world_and_ledger_saved':True,
            'tested_mod_sha256':hashlib.sha256((ROOT/'build/libs/govnoshevanie2-0.1.0.jar').read_bytes()).hexdigest()}
    (ROOT/'validation'/('laser-bloom-'+label+'.json')).write_text(json.dumps(report,indent=2)+'\n')
    print(json.dumps({key:report[key] for key in ('status','core_width_mean_energy_pixels','distance_ratios','material_mismatch_pixels','frames')}))
elif recipe_catalog:
    import hashlib
    assert (WORK/'render-cleaned').exists() and not (WORK/'server-result.json').exists()
    saved=[]
    for frame in ('recipe-catalog-root.png','recipe-catalog-scrolled.png'):
        shutil.copyfile(WORK/'game/screenshots'/frame,ROOT/'validation'/frame);saved.append(frame)
    report={'status':'PASS','client':result,'server_checks':json.loads((WORK/'catalog-server-checks.json').read_text()),'frames':saved,'world_and_ledger_saved':True,'tested_mod_sha256':hashlib.sha256((ROOT/'build/libs/govnoshevanie2-0.1.0.jar').read_bytes()).hexdigest()}
    (ROOT/'validation/recipe-catalog-client.json').write_text(json.dumps(report,indent=2)+'\n')
    print('Recipe catalogue visible/unlocked client/server checks PASS')
elif railway_item:
    import hashlib
    from PIL import Image
    saved=[]
    item_prefix='squirtularity' if squirtularity_item else 'railway_charger'
    for frame in (item_prefix+'-item-inventory.png',item_prefix+'-item-held.png'):
        source_frame=WORK/'game/screenshots'/frame
        picture=Image.open(source_frame).convert('RGB')
        missing=sum(r>180 and b>180 and g<70 for r,g,b in picture.getdata())
        assert squirtularity_item or missing==0, f'Missing texture pixels in {frame}: {missing}'
        target=ROOT/'validation'/frame;shutil.copyfile(source_frame,target);saved.append(target.name)
    assert len(result['checks'])==7 and (WORK/'render-cleaned').exists()
    assert not (WORK/'server-result.json').exists()
    report={'status':'PASS','client':result,'frames':saved,'world_and_ledger_saved':True,'tested_mod_sha256':hashlib.sha256((ROOT/'build/libs/govnoshevanie2-0.1.0.jar').read_bytes()).hexdigest()}
    (ROOT/'validation'/('squirtularity-item-client.json' if squirtularity_item else 'railway-item-client.json')).write_text(json.dumps(report,indent=2)+'\n')
    print('Railway item inventory/held render PASS')
elif block_resync:
    import hashlib
    assert len(result.get('checks',[]))==42 and (WORK/'render-cleaned').exists()
    assert not (WORK/'server-result.json').exists()
    report={'status':'PASS','client':result,'world_and_ledger_saved':True,'tested_mod_sha256':hashlib.sha256((ROOT/'build/libs/govnoshevanie2-0.1.0.jar').read_bytes()).hexdigest()}
    (ROOT/'validation'/('block-resync-'+label+'.json')).write_text(json.dumps(report,indent=2)+'\n')
    print('Block resync PASS: 42 real-client cases')
elif hell_tower:
    import hashlib
    assert len(result.get('captures',[]))==8 and (WORK/'render-cleaned').exists()
    assert not (WORK/'server-result.json').exists(), 'tower fixture reported an error'
    from PIL import Image
    material=Image.open(WORK/'game/screenshots/hell-tower-materials.png').convert('RGB')
    missing=sum(r>180 and b>180 and g<50 for x in range(398,435) for y in range(328,348) for r,g,b in (material.getpixel((x,y)),))
    assert missing==0, 'materials show a missing texture'
    assert result['captures'][4]['fireballs']>=1, 'fireball warning was captured after impact'
    assert result['captures'][2].get('red_laser_segments',0)>0, 'segmented red ribbon warning is absent'
    fire=Image.open(WORK/'game/screenshots/hell-tower-fireball.png').convert('RGB')
    orange=sum(r>180 and r>b+40 and g>b+20 and g>r*.3 for x in range(430,560) for y in range(295,327) for r,g,b in (fire.getpixel((x,y)),))
    assert orange>=15, 'impact warning is absent or not orange'
    shots=WORK/'game/screenshots';saved=[]
    suffix='-vanilla' if '--vanilla-renderer' in sys.argv else ''
    keep={'hell-tower-comparison.png','hell-tower-warning.png','hell-tower-ribbon.png','hell-tower-fireball.png'} if suffix else {'hell-tower-comparison.png','hell-tower-close.png','hell-tower-warning.png','hell-tower-ribbon.png','hell-tower-fireball.png','hell-tower-materials.png','hell-tower-chocolate-use.png'}
    for frame in result['captures']:
        name=frame['frame']
        if name in keep:
            destination=ROOT/'validation'/(Path(name).stem+suffix+'.png');shutil.copyfile(shots/name,destination);saved.append(destination.relative_to(ROOT).as_posix())
    report={'status':'PASS','renderer':'vanilla' if suffix else 'Sodium','client':result,'frames':saved,'fixture_restored':True,'world_and_ledger_saved':True,'tested_mod_sha256':hashlib.sha256((ROOT/'build/libs/govnoshevanie2-0.1.0.jar').read_bytes()).hexdigest()}
    (ROOT/'validation'/('hell-tower-render'+suffix+'.json')).write_text(json.dumps(report,indent=2)+'\n')
    print(json.dumps({'status':'PASS','renderer':report['renderer']}))
elif roof_mobs:
    import hashlib
    from PIL import Image
    assert len(result.get('captures',[]))==8
    assert (WORK/'render-cleaned').exists(), 'render fixture not restored before disconnect'
    assert not (WORK/'server-result.json').exists(), 'server render fixture reported an error'
    shots=WORK/'game/screenshots'
    hole=Image.open(shots/'roof-mobs-black-hole.png').convert('RGB')
    core=sum(max(hole.getpixel((x,y)))<=4 for x in range(440,520) for y in range(230,310))
    assert core>100, 'black-hole event horizon absent from real framebuffer'
    gui=Image.open(shots/'roof-mobs-squirtularity-gui.png').convert('RGB')
    gui_core=sum(max(gui.getpixel((x,y)))<=4 for x in range(398,417) for y in range(328,348))
    assert gui_core>=5, 'GUI material has no black-hole core'
    eyes=Image.open(shots/'roof-mobs-enderman-comparison.png').convert('RGB')
    green=sum(g>r+20 and g>b+20 for x in range(395,450) for y in range(215,265) for r,g,b in (eyes.getpixel((x,y)),))
    assert green>=2, 'Inverman eyes do not face with the native model or lack inverted emission'
    saved=[]
    suffix='-vanilla' if '--vanilla-renderer' in sys.argv else ''
    keep={'roof-mobs-ghast-comparison.png','roof-mobs-enderman-comparison.png','roof-mobs-black-hole.png','roof-mobs-squirtularity-gui.png',
          'roof-mobs-ghast-charging.png','roof-mobs-bedrock-piglin.png','roof-mobs-inverman-side.png'}
    for frame in result['captures']:
        name=frame['frame']
        if name not in keep:continue
        destination=ROOT/'validation'/(Path(name).stem+suffix+'.png')
        shutil.copyfile(shots/name,destination);saved.append(destination.relative_to(ROOT).as_posix())
    report={'status':'PASS','renderer':'vanilla' if suffix else 'Sodium','client':result,'frames':saved,
            'world_horizon_pixels':core,'gui_horizon_pixels':gui_core,'inverted_eye_pixels':green,
            'world_and_ledger_saved':True,'fixture_restored':True,
            'tested_mod_sha256':hashlib.sha256((ROOT/'build/libs/govnoshevanie2-0.1.0.jar').read_bytes()).hexdigest()}
    (ROOT/'validation'/('nether-roof-mobs-render'+suffix+'.json')).write_text(json.dumps(report,indent=2)+'\n')
    print(json.dumps({key:report[key] for key in ('status','renderer','world_horizon_pixels','gui_horizon_pixels','inverted_eye_pixels')}))
elif new_materials:
    import hashlib
    from PIL import Image
    shots=WORK/'game/screenshots'
    picture=Image.open(shots/(label+'-material-oblique.png')).convert('RGB')
    sx,sy=picture.width/1920,picture.height/1080
    white=[]
    for x in range(round(850*sx),round(1110*sx)):
        white.append(max((min(r,b) for y in range(round(535*sy),round(566*sy))
                          for r,g,b in (picture.getpixel((x,y)),) if g>220),default=0))
    assert white and min(white)>=180, 'narrow green beam still has oblique core gaps'
    red_leaks=sum(r>g+30 and r>b+30 for y in range(round(490*sy),round(535*sy))
                  for x in range(round(800*sx),round(1160*sx)) for r,g,b in (picture.getpixel((x,y)),))
    assert red_leaks==0, 'faint phantom beam exposes packed red marker dots'
    saved=[]
    for scene in ('near','oblique','far'):
        path=ROOT/'validation'/('industrial-beams-'+label+'-'+scene+'.png')
        shutil.copyfile(shots/(label+'-material-'+scene+'.png'),path);saved.append(path.relative_to(ROOT).as_posix())
    report={'status':'PASS','renderer':'Sodium + Nvidium' if '--nvidium' in sys.argv else 'vanilla' if '--vanilla-renderer' in sys.argv else 'Sodium',
            'client':result,'green_continuous_columns':len(white),'green_minimum_core_brightness':min(white),
            'phantom_red_marker_pixels':red_leaks,'frames':saved,'world_and_ledger_saved':True,
            'tested_mod_sha256':hashlib.sha256((ROOT/'build/libs/govnoshevanie2-0.1.0.jar').read_bytes()).hexdigest()}
    (ROOT/'validation'/('industrial-beams-'+label+'.json')).write_text(json.dumps(report,indent=2)+'\n')
    print(json.dumps({key:report[key] for key in ('status','renderer','green_continuous_columns','green_minimum_core_brightness','phantom_red_marker_pixels')}))
elif roof_access:
    import hashlib
    assert result.get('phase')=='done' and len(result.get('checks',[]))>=6
    report={'status':'PASS','client':result,'world_and_ledger_saved':True,
            'tested_mod_sha256':hashlib.sha256((ROOT/'build/libs/govnoshevanie2-0.1.0.jar').read_bytes()).hexdigest()}
    (ROOT/'validation/roof-access-client.json').write_text(json.dumps(report,indent=2)+'\n')
    print(json.dumps({'status':'PASS','checks':len(result['checks'])}))
elif sensor:
    import hashlib
    from PIL import Image
    shots=WORK/'game/screenshots';frames=[]
    for scene in ('sensor-near','sensor-oblique','sensor-far','sensor-glass','sensor-covered','negative'):
        name=label+'-'+scene+'.png'
        if scene=='sensor-near':
            shutil.copyfile(shots/name,ROOT/'validation'/name);frames.append(name)
    near=Image.open(shots/(label+'-sensor-near.png')).convert('RGB');scale=near.width/960
    cores=[];halos=[]
    for x in range(round(380*scale),round(581*scale)):
        cores.append(min(max(near.getpixel((x,y))) for y in range(round(250*scale),round(256*scale))))
        halos.append(max(min(near.getpixel((x,y))) for y in range(round(245*scale),round(264*scale))))
    assert max(cores)<=25, 'sensor core is not black and continuous'
    assert min(halos)>=230, 'sensor halo is not bright white'
    covered=Image.open(shots/(label+'-sensor-covered.png')).convert('RGB')
    leaks=sum(min(covered.getpixel((x,y)))>=230 for x in range(round(380*scale),round(581*scale)) for y in range(round(245*scale),round(264*scale)))
    assert leaks==0, 'sensor halo leaked through an opaque wall'
    negative=Image.open(shots/(label+'-negative.png')).convert('RGB')
    false=sum(max(negative.getpixel((x,y)))>4 for y in range(round(220*scale),round(450*scale)) for x in range(round(20*scale),round(940*scale)) if abs(x-480*scale)>10*scale or abs(y-270*scale)>10*scale)
    assert false==0, 'ordinary scene pixels entered bloom'
    motion=result.get('sensor-motion',{})
    assert motion.get('samples',0)>=200 and len(motion.get('anchors',[]))>=4, 'sensor motion coverage missing'
    assert motion.get('max_world_error',1)<=.003, 'sensor beam shifted while its proxy crossed sections'
    assert motion.get('render_frames',0)>=300, 'sensor render-frame coverage missing'
    assert motion.get('max_frame_error',1)<=.003, 'sensor beam shifted between entity ticks'
    name=label+'-sensor-motion.png'
    shutil.copyfile(shots/name,ROOT/'validation'/name);frames.append(name)
    report={'status':'PASS','renderer':'vanilla' if '--vanilla-renderer' in sys.argv else 'Sodium',
            'client':result,'frames':frames,'black_core_columns':len(cores),'maximum_core_brightness':max(cores),
            'minimum_white_halo_brightness':min(halos),'white_beam_pixels_through_wall':leaks,'unrelated_bloom_pixels':false,
            'world_and_ledger_saved':True,
            'tested_mod_sha256':hashlib.sha256((ROOT/'build/libs/govnoshevanie2-0.1.0.jar').read_bytes()).hexdigest()}
    (ROOT/'validation'/('dimensional-sensor-render-'+label+'.json')).write_text(json.dumps(report,indent=2)+'\n')
    print(json.dumps({key:report[key] for key in ('status','black_core_columns','maximum_core_brightness','minimum_white_halo_brightness','unrelated_bloom_pixels')}))
elif crater:
    assert result.get('restored'),'crater fixture did not restore its footprint'
    shutil.copyfile(WORK/'game/screenshots/meteor-crater-side.png',ROOT/'validation/meteor-crater.png')
    (ROOT/'validation/meteor-crater-render.json').write_text(json.dumps({'client':result,'world_and_ledger_saved':True},indent=2)+'\n')
elif label.startswith('final'):
    from PIL import Image
    import hashlib
    shots=WORK/'game/screenshots'
    image=Image.open(shots/(label+'-oblique.png')).convert('RGB')
    scale=image.width/960
    def rectangle(box):return tuple(round(value*scale) for value in box)
    x0,y0,x1,y1=rectangle((710,150,940,200))
    core=[];luma_contrast=[]
    def luma(x,y):
        r,g,b=image.getpixel((x,y))
        return (54*r+183*g+19*b)/256
    margin=round(12*scale)
    for x in range(x0,x1):
        core.append(max((r-max(g,b) for r,g,b in (image.getpixel((x,y)) for y in range(y0,y1))),default=0))
        luma_contrast.append(max(luma(x,y)-(luma(x,y-margin)+luma(x,y+margin))/2 for y in range(y0,y1)))
    # Measure emitted light against its local underlay, not red saturation.
    # A saturated red ribbon passed the old hue check even when its luminance
    # broke into hot points. A white antialiased core can have little red
    # contrast over blue sky while still producing a bright continuous line.
    assert min(luma_contrast)>=20,'distant core loses light between hot points'
    assert max(luma_contrast)/min(luma_contrast)<=2.5,'distant core has isolated hot peaks'
    near=Image.open(shots/(label+'-near.png')).convert('RGB')
    nx0,ny0,nx1,ny1=rectangle((250,263,710,279))
    near_core=[]
    for x in range(nx0,nx1):
        if abs(x-round(479*scale))<=12*scale:continue # Native crosshair covers the beam.
        near_core.append(max((min(g,b) for r,g,b in (near.getpixel((x,y)) for y in range(ny0,ny1)) if r>240),default=0))
    assert near_core and all(value>=190 for value in near_core),'resolved near core lost its white center'
    negative=Image.open(shots/(label+'-negative.png')).convert('RGB')
    x0,y0,x1,y1=rectangle((20,160,940,450)); cx,cy=round(480*scale),round(270*scale)
    false_sources=sum(max(negative.getpixel((x,y)))>4 for y in range(y0,y1) for x in range(x0,x1) if abs(x-cx)>9*scale or abs(y-cy)>9*scale)
    assert false_sources==0,'ordinary blocks/sky entered bloom mask'
    covered=Image.open(shots/(label+'-covered.png')).convert('RGB')
    blocked_red=sum(r>200 and r>g+70 and r>b+70 for r,g,b in covered.crop(rectangle((340,170,570,340))).get_flattened_data())
    assert blocked_red==0,'opaque wall failed to hide beam'
    report={'status':'PASS','renderer':'vanilla' if '--vanilla-renderer' in sys.argv else 'Sodium + Nvidium' if '--nvidium' in sys.argv else 'Sodium 0.9.2','resolution':list(image.size),'core_columns':len(core),'continuous_core_columns':sum(value>=20 for value in luma_contrast),'minimum_distant_luma_contrast':min(luma_contrast),'distant_core_peak_ratio':max(luma_contrast)/min(luma_contrast),'minimum_distant_red_contrast':min(core),'near_white_core_columns':len(near_core),'minimum_near_core_brightness':min(near_core),'unrelated_bloom_pixels':false_sources,'beam_pixels_through_opaque_wall':blocked_red,'client':result,'world_and_ledger_saved':True}
    report['tested_mod_sha256']=hashlib.sha256((ROOT/'build/libs/govnoshevanie2-0.1.0.jar').read_bytes()).hexdigest()
    (ROOT/'validation'/('laser-bloom-'+label+'.json')).write_text(json.dumps(report,indent=2)+'\n')
    for scene in ('oblique','near','glass'):
        shutil.copyfile(shots/(label+'-'+scene+'.png'),ROOT/'validation'/('laser-bloom-'+label+'-'+scene+'.png'))
    print(json.dumps({key:report[key] for key in ('status','resolution','continuous_core_columns','unrelated_bloom_pixels','beam_pixels_through_opaque_wall')}))
