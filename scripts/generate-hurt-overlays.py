"""Generate red hurt textures and item-model dispatchers for mob display parts."""
import json
import sys
from pathlib import Path

from PIL import Image


ROOT = Path(sys.argv[1]) / "assets/govnoshevanie2"
TEXTURES = ROOT / "textures/item"
MODELS = ROOT / "models/item"
ITEMS = ROOT / "items"

RONIN = ["head", "body"] + [
    f"{side}_{segment}_{limb}"
    for side in ("left", "right")
    for limb in ("arm", "leg")
    for segment in ("upper", "lower")
]
CREEPER = ["head", "body", "left_front_leg", "right_front_leg",
           "left_hind_leg", "right_hind_leg"]


def make_overlay(source: Path, target: Path) -> None:
    with Image.open(source) as image:
        rgba = image.convert("RGBA")
    pixels = rgba.load()
    for y in range(rgba.height):
        for x in range(rgba.width):
            red, green, blue, alpha = pixels[x, y]
            # Mix red 30% with the source 70%; preserve every alpha byte.
            pixels[x, y] = (round(255 * .3 + red * .7), round(green * .7),
                            round(blue * .7), alpha)
    target.parent.mkdir(parents=True, exist_ok=True)
    rgba.save(target, format="PNG")


def write_json(path: Path, value: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, indent=2) + "\n", encoding="utf-8")


def generate(prefix: str, parts: list[str], tint: bool = False) -> None:
    skin = f"{prefix}_hurt"
    make_overlay(TEXTURES / f"{prefix}.png", TEXTURES / f"{skin}.png")
    for part in parts:
        name = f"{prefix}_{part}"
        write_json(MODELS / f"{name}_hurt.json", {
            "parent": f"govnoshevanie2:item/{name}",
            "textures": {"skin": f"govnoshevanie2:item/{skin}"},
        })
        # A parent overrides only the skin texture, retaining source geometry.
        item = {
            "model": {
                "type": "minecraft:condition",
                "property": "minecraft:custom_model_data",
                "index": 0,
                "on_false": {"type": "minecraft:model", "model": f"govnoshevanie2:item/{name}"},
                "on_true": {"type": "minecraft:model", "model": f"govnoshevanie2:item/{name}_hurt"},
            }
        }
        if tint:
            item["model"]["on_false"]["tints"] = [{"type": "minecraft:constant", "value": 4834274}]
            item["model"]["on_true"]["tints"] = [{"type": "minecraft:constant", "value": 4834274}]
        write_json(ITEMS / f"{name}.json", item)


generate("ronin_enderman", RONIN)
generate("resonant_creeper", CREEPER, tint=True)
