"""Create Darkst's ring-modulated ghast recordings from the local 26.3 asset cache."""
import json, math, pathlib, shutil, struct, subprocess
ROOT = pathlib.Path(__file__).resolve().parents[1]
ASSETS = pathlib.Path.home() / 'AppData/Roaming/.minecraft/assets'
INDEX = ASSETS / 'indexes/26.json'
OUT = ROOT / 'src/main/resources/assets/govnoshevanie2/sounds/darkst'
SOURCES = {
    'ambient1': 'mob/ghast/moan1.ogg', 'ambient2': 'mob/ghast/moan2.ogg',
    'ambient3': 'mob/ghast/moan3.ogg', 'ambient4': 'mob/ghast/moan4.ogg',
    'ambient5': 'mob/ghast/moan5.ogg', 'ambient6': 'mob/ghast/moan6.ogg',
    'ambient7': 'mob/ghast/moan7.ogg', 'death': 'mob/ghast/death.ogg',
    'hurt1': 'mob/ghast/scream1.ogg', 'hurt2': 'mob/ghast/scream2.ogg',
    'hurt3': 'mob/ghast/scream3.ogg', 'hurt4': 'mob/ghast/scream4.ogg',
    'hurt5': 'mob/ghast/scream5.ogg', 'scream': 'mob/ghast/affectionate_scream.ogg',
    'shoot': 'mob/ghast/fireball4.ogg', 'warn': 'mob/ghast/charge.ogg',
}
RATE = 48000
CARRIER_HZ = 37.0

def run(args, **kw): return subprocess.run(args, check=True, **kw)

def main():
    if not INDEX.is_file(): raise SystemExit(f'Missing local Minecraft asset index: {INDEX}')
    index = json.loads(INDEX.read_text(encoding='utf-8'))['objects']
    ffmpeg = shutil.which('ffmpeg')
    if not ffmpeg: raise SystemExit('ffmpeg was not found in PATH')
    OUT.mkdir(parents=True, exist_ok=True)
    for name, relative in SOURCES.items():
        digest = index['minecraft/sounds/' + relative]['hash']
        source = ASSETS / 'objects' / digest[:2] / digest
        decoded = run([ffmpeg,'-v','error','-i',str(source),'-f','f32le','-acodec','pcm_f32le','-ar',str(RATE),'-ac','1','pipe:1'],stdout=subprocess.PIPE).stdout
        samples = list(struct.unpack('<%df' % (len(decoded)//4), decoded))
        if len(samples) < RATE//20: raise SystemExit(f'Source too short: {relative}')
        # Half-rate resampling doubles time and lowers pitch one octave.
        stretched = [0.0] * (len(samples)*2)
        for i, value in enumerate(samples):
            stretched[2*i] = value
            stretched[2*i+1] = (value + samples[min(i+1,len(samples)-1)]) * .5
        # Multiply by a 37 Hz sinusoidal carrier (ring modulation).
        for i in range(len(stretched)):
            stretched[i] *= 1.65 * math.sin(2*math.pi*CARRIER_HZ*i/RATE)
        raw = struct.pack('<%df' % len(stretched), *stretched)
        output = OUT / (name+'.ogg')
        run([ffmpeg,'-y','-v','error','-f','f32le','-ar',str(RATE),'-ac','1','-i','pipe:0','-c:a','libvorbis','-q:a','4',str(output)],input=raw)
        print(f'{name}: {len(samples)/RATE:.3f}s -> {len(stretched)/RATE:.3f}s, {relative}')
    print(f'Generated {len(SOURCES)} clips in {OUT}')

if __name__ == '__main__': main()
