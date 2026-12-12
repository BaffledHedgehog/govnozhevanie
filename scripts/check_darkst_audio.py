"""Bounded assertions for Darkst's native ghast sound replacement and generated clips."""
import json, pathlib, shutil, subprocess
ROOT=pathlib.Path(__file__).resolve().parents[1]
ASSETS=pathlib.Path.home()/'AppData/Roaming/.minecraft/assets'
INDEX=ASSETS/'indexes/26.json'
SOURCES={
'ambient1':'mob/ghast/moan1.ogg','ambient2':'mob/ghast/moan2.ogg','ambient3':'mob/ghast/moan3.ogg','ambient4':'mob/ghast/moan4.ogg','ambient5':'mob/ghast/moan5.ogg','ambient6':'mob/ghast/moan6.ogg','ambient7':'mob/ghast/moan7.ogg',
'death':'mob/ghast/death.ogg','hurt1':'mob/ghast/scream1.ogg','hurt2':'mob/ghast/scream2.ogg','hurt3':'mob/ghast/scream3.ogg','hurt4':'mob/ghast/scream4.ogg','hurt5':'mob/ghast/scream5.ogg','scream':'mob/ghast/affectionate_scream.ogg','shoot':'mob/ghast/fireball4.ogg','warn':'mob/ghast/charge.ogg'}
EVENTS={'ambient':[f'ambient{i}' for i in range(1,8)],'death':['death'],'hurt':[f'hurt{i}' for i in range(1,6)],'scream':['scream'],'shoot':['shoot'],'warn':['warn']}
def duration(ffprobe,path):
 return float(subprocess.check_output([ffprobe,'-v','error','-show_entries','format=duration','-of','default=noprint_wrappers=1:nokey=1',str(path)],text=True).strip())
def main():
 ffprobe=shutil.which('ffprobe')
 if not ffprobe: raise SystemExit('ffprobe is required')
 idx=json.loads(INDEX.read_text(encoding='utf-8'))['objects']
 sounds=json.loads((ROOT/'src/main/resources/assets/govnoshevanie2/sounds.json').read_text(encoding='utf-8'))
 for event,names in EVENTS.items():
  actual=sounds[f'entity.darkst.{event}']['sounds']
  expected=[f'govnoshevanie2:darkst/{name}' for name in names]
  assert actual==expected,(event,actual,expected)
 java=(ROOT/'src/main/java/dev/govnoshevanie2/DarkstSounds.java').read_text(encoding='utf-8')
 for native in ['GHAST_AMBIENT','GHAST_DEATH','GHAST_HURT','GHAST_SCREAM','GHAST_SHOOT','GHAST_WARN']:
  assert f'SoundEvents.{native}' in java, f'Missing native event replacement {native}'
 assert 'if (!Darkst.isDarkst(source)) return sound;' in java
 mixins=json.loads((ROOT/'src/main/resources/govnoshevanie2.mixins.json').read_text(encoding='utf-8'))
 assert 'DarkstSoundMixin' in mixins['mixins']
 for name,relative in SOURCES.items():
  digest=idx['minecraft/sounds/'+relative]['hash']
  source=ASSETS/'objects'/digest[:2]/digest
  output=ROOT/'src/main/resources/assets/govnoshevanie2/sounds/darkst'/f'{name}.ogg'
  assert output.is_file(),f'Missing generated clip {output}'
  ratio=duration(ffprobe,output)/duration(ffprobe,source)
  assert abs(ratio-2.0)<0.08,(name,ratio)
 print(f'PASS: six ghast event mappings, Darkst-only native hook, and {len(SOURCES)} clips at 2x duration')
if __name__=='__main__': main()
