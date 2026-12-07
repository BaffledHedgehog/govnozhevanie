from pathlib import Path
import json, zipfile
from io import BytesIO
from PIL import Image, ImageChops

ROOT = Path(__file__).resolve().parents[1]
CLIENT = Path(r'C:\Users\yarik_temp\.gradle\caches\fabric-loom\26.3\minecraft-client.jar')
FONT_JSON = ROOT / 'src/main/resources/assets/govnoshevanie2/font/armor_configurator.json'
FONT_TEXTURES = ROOT / 'src/main/resources/assets/govnoshevanie2/textures/font'
SOURCES = {
    'night_vision': ('vanilla', 'assets/minecraft/textures/mob_effect/night_vision.png'),
    'reacting_spyglass': ('file', 'src/main/resources/assets/govnoshevanie2/textures/item/shade_spyglass.png'),
    'dragon_chestplate': ('file', 'src/main/resources/assets/govnoshevanie2/textures/item/dragon_chestplate.png'),
    'elytra': ('vanilla', 'assets/minecraft/textures/item/elytra.png'),
    'totem': ('vanilla', 'assets/minecraft/textures/item/totem_of_undying.png'),
    'unreachable_gem': ('file', 'src/main/resources/assets/govnoshevanie2/textures/item/unreachable_gem.png'),
}
BORDERS = {'on': (48, 220, 90, 255), 'off': (242, 54, 54, 255)}

def source_image(kind, path, jar):
    data = jar.read(path) if kind == 'vanilla' else (ROOT / path).read_bytes()
    return Image.open(BytesIO(data)).convert('RGBA')

with zipfile.ZipFile(CLIENT) as jar:
    providers = json.loads(FONT_JSON.read_text(encoding='utf-8'))['providers']
    by_char = {row['chars'][0]: row for row in providers}
    assert len(providers) == 12 and len(by_char) == 12, 'font must have exactly six icon pairs'
    for i, (name, (kind, path)) in enumerate(SOURCES.items()):
        src = source_image(kind, path, jar)
        for suffix, code in (('on', 0xE220+i), ('off', 0xE230+i)):
            glyph = chr(code)
            row = by_char[glyph]
            filename = row['file'].split(':', 1)[1]
            target = Image.open(FONT_TEXTURES / Path(filename).name).convert('RGBA')
            assert target.size == (src.width+2, src.height+2), f'{filename}: expected one-pixel padding'
            assert ImageChops.difference(target.crop((1,1,1+src.width,1+src.height)), src).getbbox() is None, f'{filename}: inner pixels changed'
            color = BORDERS[suffix]
            border = [target.getpixel((x,0)) for x in range(target.width)] + [target.getpixel((x,target.height-1)) for x in range(target.width)]
            border += [target.getpixel((0,y)) for y in range(1,target.height-1)] + [target.getpixel((target.width-1,y)) for y in range(1,target.height-1)]
            assert all(pixel == color for pixel in border), f'{filename}: bad {suffix} border'
            assert row['height'] == src.height+2, f'{filename}: font provider scales source'
            assert 7-row['ascent']+row['height']/2 == 4, f'{filename}: icon is not centered on the text line'
    camera_font = json.loads((ROOT / 'src/main/resources/assets/govnoshevanie2/font/surveillance_camera.json').read_text(encoding='utf-8'))['providers']
    assert len(camera_font) == 2, 'surveillance font must contain eye and access-card glyphs'
    camera_by_glyph = {row['chars'][0]: row for row in camera_font}
    assert set(camera_by_glyph) == {'\ue240','\ue241'}, 'surveillance glyph mapping changed'
    camera_textures = ROOT / 'src/main/resources/assets/govnoshevanie2/textures/font'
    card_source = ROOT / 'src/main/resources/assets/govnoshevanie2/textures/item/entity_tracking_card.png'
    card_icon = camera_textures / 'surveillance_camera_card.png'
    assert card_source.read_bytes() == card_icon.read_bytes(), 'surveillance card icon must be an exact source copy'
    eye = Image.open(camera_textures / 'surveillance_camera_eye.png').convert('RGBA')
    card = Image.open(card_icon).convert('RGBA')
    assert eye.size == (16,16) and card.size == (16,16), 'surveillance icons must remain 16x16'
    for glyph,row in camera_by_glyph.items():
        filename = Path(row['file'].split(':',1)[1]).name
        assert row['height'] == 16 and (camera_textures / filename).is_file(), 'surveillance glyph source missing or scaled'
        assert 7-row['ascent']+row['height']/2 == 4, 'surveillance icon is not centered on the text line'
    print('PASS: six source sprites each have exact unchanged inner pixels, +2 dimensions, and red/green one-pixel borders')
    print('PASS: surveillance eye/card glyphs are 16x16; card PNG is an exact byte copy')
