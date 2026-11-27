#!/usr/bin/env python3
"""Downsample an image to Minecraft 26.3's native map palette."""
from __future__ import annotations
import argparse
from pathlib import Path
from PIL import Image

# (packed map color ID, RGB) extracted from 26.3 MapColor.getColorFromPackedId.
PALETTE = [
    (4, 0x597D27),
    (5, 0x6D9930),
    (6, 0x7FB238),
    (7, 0x435E1D),
    (8, 0xAEA473),
    (9, 0xD5C98C),
    (10, 0xF7E9A3),
    (11, 0x827B56),
    (12, 0x8C8C8C),
    (13, 0xABABAB),
    (14, 0xC7C7C7),
    (15, 0x696969),
    (16, 0xB40000),
    (17, 0xDC0000),
    (18, 0xFF0000),
    (19, 0x870000),
    (20, 0x7070B4),
    (21, 0x8A8ADC),
    (22, 0xA0A0FF),
    (23, 0x545487),
    (24, 0x757575),
    (25, 0x909090),
    (26, 0xA7A7A7),
    (27, 0x585858),
    (28, 0x005700),
    (29, 0x006A00),
    (30, 0x007C00),
    (31, 0x004100),
    (32, 0xB4B4B4),
    (33, 0xDCDCDC),
    (34, 0xFFFFFF),
    (35, 0x878787),
    (36, 0x737681),
    (37, 0x8D909E),
    (38, 0xA4A8B8),
    (39, 0x565861),
    (40, 0x6A4C36),
    (41, 0x825E42),
    (42, 0x976D4D),
    (43, 0x4F3928),
    (44, 0x4F4F4F),
    (45, 0x606060),
    (46, 0x707070),
    (47, 0x3B3B3B),
    (48, 0x2D2DB4),
    (49, 0x3737DC),
    (50, 0x4040FF),
    (51, 0x212187),
    (52, 0x645432),
    (53, 0x7B663E),
    (54, 0x8F7748),
    (55, 0x4B3F26),
    (56, 0xB4B1AC),
    (57, 0xDCD9D3),
    (58, 0xFFFCF5),
    (59, 0x878581),
    (60, 0x985924),
    (61, 0xBA6D2C),
    (62, 0xD87F33),
    (63, 0x72431B),
    (64, 0x7D3598),
    (65, 0x9941BA),
    (66, 0xB24CD8),
    (67, 0x5E2872),
    (68, 0x486C98),
    (69, 0x5884BA),
    (70, 0x6699D8),
    (71, 0x365172),
    (72, 0xA1A124),
    (73, 0xC5C52C),
    (74, 0xE5E533),
    (75, 0x79791B),
    (76, 0x599011),
    (77, 0x6DB015),
    (78, 0x7FCC19),
    (79, 0x436C0D),
    (80, 0xAA5974),
    (81, 0xD06D8E),
    (82, 0xF27FA5),
    (83, 0x804357),
    (84, 0x353535),
    (85, 0x414141),
    (86, 0x4C4C4C),
    (87, 0x282828),
    (88, 0x6C6C6C),
    (89, 0x848484),
    (90, 0x999999),
    (91, 0x515151),
    (92, 0x35596C),
    (93, 0x416D84),
    (94, 0x4C7F99),
    (95, 0x284351),
    (96, 0x592C7D),
    (97, 0x6D3699),
    (98, 0x7F3FB2),
    (99, 0x43215E),
    (100, 0x24357D),
    (101, 0x2C4199),
    (102, 0x334CB2),
    (103, 0x1B285E),
    (104, 0x483524),
    (105, 0x58412C),
    (106, 0x664C33),
    (107, 0x36281B),
    (108, 0x485924),
    (109, 0x586D2C),
    (110, 0x667F33),
    (111, 0x36431B),
    (112, 0x6C2424),
    (113, 0x842C2C),
    (114, 0x993333),
    (115, 0x511B1B),
    (116, 0x111111),
    (117, 0x151515),
    (118, 0x191919),
    (119, 0x0D0D0D),
    (120, 0xB0A836),
    (121, 0xD7CD42),
    (122, 0xFAEE4D),
    (123, 0x847E28),
    (124, 0x409A96),
    (125, 0x4FBCB7),
    (126, 0x5CDBD5),
    (127, 0x307370),
    (128, 0x345AB4),
    (129, 0x3F6EDC),
    (130, 0x4A80FF),
    (131, 0x274387),
    (132, 0x009928),
    (133, 0x00BB32),
    (134, 0x00D93A),
    (135, 0x00721E),
    (136, 0x5B3C22),
    (137, 0x6F4A2A),
    (138, 0x815631),
    (139, 0x442D19),
    (140, 0x4F0100),
    (141, 0x600100),
    (142, 0x700200),
    (143, 0x3B0100),
    (144, 0x937C71),
    (145, 0xB4988A),
    (146, 0xD1B1A1),
    (147, 0x6E5D55),
    (148, 0x703919),
    (149, 0x89461F),
    (150, 0x9F5224),
    (151, 0x542B13),
    (152, 0x693D4C),
    (153, 0x804B5D),
    (154, 0x95576C),
    (155, 0x4E2E39),
    (156, 0x4F4C61),
    (157, 0x605D77),
    (158, 0x706C8A),
    (159, 0x3B3949),
    (160, 0x835D19),
    (161, 0xA0721F),
    (162, 0xBA8524),
    (163, 0x624613),
    (164, 0x485225),
    (165, 0x58642D),
    (166, 0x677535),
    (167, 0x363D1C),
    (168, 0x703637),
    (169, 0x8A4243),
    (170, 0xA04D4E),
    (171, 0x542829),
    (172, 0x281C18),
    (173, 0x31231E),
    (174, 0x392923),
    (175, 0x1E1512),
    (176, 0x5F4B45),
    (177, 0x745C54),
    (178, 0x876B62),
    (179, 0x473833),
    (180, 0x3D4040),
    (181, 0x4B4F4F),
    (182, 0x575C5C),
    (183, 0x2E3030),
    (184, 0x56333E),
    (185, 0x693E4B),
    (186, 0x7A4958),
    (187, 0x40262E),
    (188, 0x352B40),
    (189, 0x41354F),
    (190, 0x4C3E5C),
    (191, 0x282030),
    (192, 0x352318),
    (193, 0x412B1E),
    (194, 0x4C3223),
    (195, 0x281A12),
    (196, 0x35391D),
    (197, 0x414624),
    (198, 0x4C522A),
    (199, 0x282B16),
    (200, 0x642A20),
    (201, 0x7A3327),
    (202, 0x8E3C2E),
    (203, 0x4B1F18),
    (204, 0x1A0F0B),
    (205, 0x1F120D),
    (206, 0x251610),
    (207, 0x130B08),
    (208, 0x852122),
    (209, 0xA3292A),
    (210, 0xBD3031),
    (211, 0x641919),
    (212, 0x682C44),
    (213, 0x7F3653),
    (214, 0x943F61),
    (215, 0x4E2133),
    (216, 0x401114),
    (217, 0x4F1519),
    (218, 0x5C191D),
    (219, 0x300D0F),
    (220, 0x0F585E),
    (221, 0x126C73),
    (222, 0x167E86),
    (223, 0x0B4246),
    (224, 0x286462),
    (225, 0x327A78),
    (226, 0x3A8E8C),
    (227, 0x1E4B4A),
    (228, 0x3C1F2B),
    (229, 0x4A2535),
    (230, 0x562C3E),
    (231, 0x2D1720),
    (232, 0x0E7F5D),
    (233, 0x119B72),
    (234, 0x14B485),
    (235, 0x0A5F46),
    (236, 0x464646),
    (237, 0x565656),
    (238, 0x646464),
    (239, 0x343434),
    (240, 0x987B67),
    (241, 0xBA967E),
    (242, 0xD8AF93),
    (243, 0x725C4D),
    (244, 0x597569),
    (245, 0x6D9081),
    (246, 0x7FA796),
    (247, 0x43584F),
 ]
COLORS = [(rgb >> 16, (rgb >> 8) & 255, rgb & 255) for _, rgb in PALETTE]

def nearest(pixel):
    r, g, b = pixel
    return min(range(len(COLORS)), key=lambda i: (COLORS[i][0]-r)**2 + (COLORS[i][1]-g)**2 + (COLORS[i][2]-b)**2)

def convert(image, method):
    image = image.convert("RGBA")
    if image.getchannel("A").getextrema() != (255, 255):
        base = Image.new("RGBA", image.size, (0, 0, 0, 255))
        image = Image.alpha_composite(base, image)
    image = image.convert("RGB").resize((128, 128), Image.Resampling.LANCZOS)
    pixels = [list(p) for p in image.get_flattened_data()]
    out = []
    if method == "none":
        out = [COLORS[nearest(p)] for p in pixels]
    elif method in ("fs", "adaptive"):
        # Error diffusion is kept local; adaptive mode fades it at sharp image edges.
        work = [p[:] for p in pixels]
        for y in range(128):
            for x in range(128):
                i = y * 128 + x
                old = work[i]
                new = COLORS[nearest(old)]
                out.append(new)
                strength = 0.62
                if method == "adaptive":
                    center = pixels[i]
                    contrast = 0
                    for xx, yy in ((x-1,y),(x+1,y),(x,y-1),(x,y+1)):
                        if 0 <= xx < 128 and 0 <= yy < 128:
                            neighbor = pixels[yy * 128 + xx]
                            contrast = max(contrast, *(abs(center[c]-neighbor[c]) for c in range(3)))
                    strength *= max(0.18, 1.0 - contrast / 110.0)
                err = [(old[c] - new[c]) * strength for c in range(3)]
                for dx, dy, weight in ((1,0,7/16),(-1,1,3/16),(0,1,5/16),(1,1,1/16)):
                    xx, yy = x + dx, y + dy
                    if 0 <= xx < 128 and yy < 128:
                        target = work[yy * 128 + xx]
                        for c in range(3): target[c] = max(0, min(255, target[c] + err[c] * weight))
    else:
        raise ValueError(method)
    result = Image.new("RGB", (128, 128))
    result.putdata([tuple(round(c) for c in p) for p in out])
    return result

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--dither", choices=("none", "fs", "adaptive"), default="adaptive")
    args = parser.parse_args()
    result = convert(Image.open(args.input), args.dither)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    result.save(args.output, optimize=True)
    print(f"Wrote {args.output} (128x128, {args.dither} dithering, native colors)")

if __name__ == "__main__":
    main()
