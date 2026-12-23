#!/usr/bin/env python3
"""Check the actual mod JAR without launching a server or retaining a temporary pack."""
from __future__ import annotations

import argparse
import importlib.util
import json
from pathlib import Path
import re
import struct
import zipfile
from io import BytesIO
from PIL import Image
import zlib
from recipe_catalog_rules import BOOK_DISCOVERIES, EXTRA_DISCOVERIES, DROPS, MATERIAL_DISCOVERIES, catalog_groups, parent_for

ROOT = Path(__file__).resolve().parent.parent


def validate_item_atlas(archive: zipfile.ZipFile, names: set[str], errors: list[str]) -> None:
    """Ensure custom textures referenced by item models are emitted by the item atlas."""
    cached_jar = Path.home() / ".gradle/caches/fabric-loom/26.3/minecraft-client.jar"
    atlas_textures: set[str] = set()
    block_atlas_textures: set[str] = set()
    for atlas_name in ("assets/minecraft/atlases/items.json", "assets/minecraft/atlases/blocks.json"):
        try:
            with zipfile.ZipFile(cached_jar) as vanilla:
                atlas = json.loads(vanilla.read(atlas_name))
            # Native atlas loaders combine source lists from every resource-pack layer.
            if atlas_name in names:
                atlas["sources"] += json.loads(archive.read(atlas_name)).get("sources", [])
        except (OSError, KeyError, zipfile.BadZipFile, json.JSONDecodeError) as exc:
            errors.append(f"Cannot read Minecraft 26.3 atlas {atlas_name} from {cached_jar}: {exc}")
            return
        for source in atlas.get("sources", []):
            if source.get("type", "").rsplit(":", 1)[-1] == "single":
                resource = source.get("resource", "")
                sprite = source.get("sprite", resource)
                if resource.startswith("govnoshevanie2:"):
                    texture_file = "assets/" + resource.replace(":", "/textures/", 1) + ".png"
                    if texture_file not in names:
                        errors.append(f"Atlas sprite references missing texture: {texture_file}")
                atlas_textures.add(sprite)
                if atlas_name.endswith("/blocks.json"):
                    block_atlas_textures.add(sprite)
                continue
            if source.get("type", "").rsplit(":", 1)[-1] != "directory":
                continue
            directory = source.get("source")
            if not isinstance(directory, str):
                continue
            asset_prefix = "assets/"
            texture_marker = "/textures/" + directory.strip("/") + "/"
            prefix = source.get("prefix", "")
            for texture_file in names:
                if texture_file.startswith(asset_prefix) and texture_marker in texture_file and texture_file.endswith(".png"):
                    namespace, relative = texture_file[len(asset_prefix):].split(texture_marker, 1)
                    atlas_textures.add(f"{namespace}:{prefix}{relative[:-4]}")
                    if atlas_name.endswith("/blocks.json"):
                        block_atlas_textures.add(f"{namespace}:{prefix}{relative[:-4]}")

    for name in sorted(n for n in names if n.startswith("assets/govnoshevanie2/models/item/") and n.endswith(".json")):
        model = json.loads(archive.read(name))
        textures = model.get("textures", {})
        for texture_value in textures.values():
            texture = texture_value.get("sprite") if isinstance(texture_value, dict) else texture_value
            if not isinstance(texture, str) or texture.startswith("#"):
                continue
            namespace, _, path = texture.partition(":")
            if not path:
                namespace, path = "minecraft", namespace
            texture_id = f"{namespace}:{path}"
            if namespace == "govnoshevanie2" and texture_id not in atlas_textures:
                errors.append(f"Item model texture is outside the item atlas: {name} -> {texture_id}")
    for name in sorted(n for n in names if n.startswith("assets/govnoshevanie2/models/block/") and n.endswith(".json")):
        for texture in json.loads(archive.read(name)).get("textures", {}).values():
            if isinstance(texture, dict):
                texture = texture.get("sprite")
            if isinstance(texture, str) and texture.startswith("govnoshevanie2:") and texture not in block_atlas_textures:
                errors.append(f"Block model texture is outside the block atlas: {name} -> {texture}")
    for model in ("packager_empty", "packager_full"):
        name = f"assets/govnoshevanie2/models/item/{model}.json"
        if name in names and "particle" not in json.loads(archive.read(name)).get("textures", {}):
            errors.append(f"Packager model lacks its native particle sprite: {name}")


def validate_current_sky_block(archive: zipfile.ZipFile, names: set[str], errors: list[str]) -> None:
    recipe_path = "data/govnoshevanie2/recipe/sky_block.json"
    unlock_path = "data/govnoshevanie2/advancement/recipes/sky_block.json"
    required = (
        "assets/govnoshevanie2/blockstates/sky_block.json",
        "assets/govnoshevanie2/models/block/sky_block.json",
        "assets/govnoshevanie2/items/sky_block.json",
        "assets/govnoshevanie2/models/item/sky_block.json",
        "assets/govnoshevanie2/textures/block/sky_block.png",
        "assets/govnoshevanie2/textures/item/sky_block.png",
        "data/govnoshevanie2/loot_table/blocks/sky_block.json",
    )
    for path in required + (recipe_path, unlock_path):
        if path not in names:
            errors.append(f"Missing current-sky block resource: {path}")
    if recipe_path in names:
        recipe = json.loads(archive.read(recipe_path))
        if (recipe.get("type") != "minecraft:crafting_shapeless"
                or recipe.get("ingredients") != ["govnoshevanie2:day_sky_block", "govnoshevanie2:night_sky_block"]
                or recipe.get("result") != {"id": "govnoshevanie2:sky_block", "count": 2}):
            errors.append("Current-sky recipe must shapelessly combine day/night blocks into two blocks")
    if unlock_path in names:
        unlock = json.loads(archive.read(unlock_path))
        if (unlock.get("criteria") != {"tick": {"trigger": "minecraft:tick"}}
                or unlock.get("rewards", {}).get("recipes") != ["govnoshevanie2:sky_block"]):
            errors.append("Current-sky recipe needs a tick reward so existing and new players unlock it")
    marker_path = "assets/govnoshevanie2/textures/block/sky_block.png"
    if marker_path in names:
        with Image.open(BytesIO(archive.read(marker_path))) as marker:
            colors = set(marker.convert("RGBA").getdata())
            if marker.size != (16, 16) or colors != {(227, 17, 193, 255)}:
                errors.append("Current-sky block texture must be a dedicated 16x16 terrain sentinel")
    for path in ("assets/minecraft/shaders/core/terrain.fsh",
                 "assets/sodium/shaders/blocks/block_layer_opaque.fsh",
                 "assets/nvidium/shaders/terrain/frag.frag"):
        if path not in names:
            errors.append(f"Missing current-sky terrain selector: {path}")
        elif "ivec3(227, 17, 193)" not in archive.read(path).decode("utf-8") or "227.0 / 255.0" not in archive.read(path).decode("utf-8"):
            errors.append(f"Terrain renderer does not route the current-sky sentinel: {path}")
    post = "assets/govnoshevanie2/shaders/post/phantom_sky.fsh"
    if post not in names:
        errors.append("Missing phantom-sky current-time selector")
    else:
        shader = archive.read(post).decode("utf-8")
        if "CURRENT_SKY_RED = 227" not in shader or "tag == CURRENT_SKY_RED" not in shader:
            errors.append("Phantom sky renderer does not select the current-time sky marker")


def validate_recipe_catalog(archive: zipfile.ZipFile, names: set[str], errors: list[str]) -> None:
    prefix = "data/govnoshevanie2/advancement/recipe_catalog/"
    recipes = {name.removeprefix("data/govnoshevanie2/recipe/").removesuffix(".json")
               for name in names if re.fullmatch(r"data/govnoshevanie2/recipe/[^/]+\.json", name)}
    catalog = {name.removeprefix(prefix).removesuffix(".json") for name in names
               if name.startswith(prefix) and name.endswith(".json")}
    groups = catalog_groups(recipes)
    products = set()
    for name in names:
        if not name.startswith("data/govnoshevanie2/factory_recipe/") or not name.endswith(".json"):
            continue
        recipe = json.loads(archive.read(name))
        output = recipe.get("result", {})
        item = output.get("item", output.get("id")) if isinstance(output, dict) else None
        if item and item.startswith("govnoshevanie2:"):
            item = item.split(":", 1)[1]
            products.add("steel_ingot" if item == "steel_ingot" else "processor_" + item)
    special = {"living_serenotenous_crystal", "steel_ingot"}
    aliases = {"fimoz_dyed", "steel_ingot_from_block", "serenotenous_ore_blasting",
               "serenotenous_ore_smelting", "serenotenous_orb_from_shards"}
    milestones = {"nexus_first_entry": ("nexus_key", "entered_nexus")}
    expected = (set(groups) | {"drop_" + item for item in DROPS} | products |
                {"material_" + item for item in MATERIAL_DISCOVERIES} | special | aliases | set(milestones) | {"root", "cartographer_bag"} | {"book_" + item for item in BOOK_DISCOVERIES} | {"discovery_" + item for item in EXTRA_DISCOVERIES})
    if catalog != expected:
        errors.append("Catalogue must cover recipe families, machine products, materials and drops exactly once")
        return
    root = json.loads(archive.read(prefix + "root.json"))
    if "parent" in root or not root.get("display", {}).get("background"):
        errors.append("Recipe catalogue requires an independent displayed root")
    for entry in catalog - {"root"}:
        data = json.loads(archive.read(prefix + entry + ".json"))
        if entry in milestones:
            parent, criterion_name = milestones[entry]
            display = data.get("display", {})
            if (data.get("parent") != "govnoshevanie2:recipe_catalog/" + parent
                    or data.get("criteria") != {criterion_name: {"trigger": "minecraft:impossible"}}
                    or data.get("requirements") != [[criterion_name]] or data.get("rewards")
                    or display.get("show_toast") is not False or display.get("announce_to_chat") is not False
                    or display.get("hidden") is not False or not display.get("title", {}).get("translate")
                    or not display.get("description", {}).get("translate")):
                errors.append("Invalid Nexus entry milestone: " + entry)
            continue
        icon = data.get("display", {}).get("icon", {}).get("id", "")
        if icon.startswith("govnoshevanie2:"):
            inventory = {"trigger": "minecraft:inventory_changed",
                         "conditions": {"items": [{"items": icon}]}}
            criteria = data.get("criteria", {})
            matching = {name for name, value in criteria.items() if value == inventory}
            if not matching or any(not matching.intersection(group) for group in data.get("requirements", [])):
                errors.append("Catalogue item lacks inventory-acquisition alternative: " + entry)
        if entry == "cartographer_bag" or entry in {"book_" + item for item in BOOK_DISCOVERIES} | {"discovery_" + item for item in EXTRA_DISCOVERIES}:
            if data.get("parent") != "govnoshevanie2:recipe_catalog/" + parent_for(entry):
                errors.append("Invalid book or cartographer bag parent: " + entry)
            continue
        if entry in aliases | products | special | {"material_" + item for item in MATERIAL_DISCOVERIES} | {"drop_fimoz"}:
            if entry in aliases and ("display" in data or data.get("criteria") != {"learned": {
                    "trigger": "minecraft:recipe_unlocked",
                    "conditions": {"recipes": ["govnoshevanie2:" + entry]}}}):
                errors.append("Invalid display-less advancement compatibility alias: " + entry)
            continue
        criterion_name = "learned"
        if entry.startswith("drop_"):
            criterion_name = "obtained"
            criterion = {"trigger": "minecraft:inventory_changed",
                         "conditions": {"items": [{"items": "govnoshevanie2:" + entry.removeprefix("drop_")}]}}
        else:
            criterion = {"trigger": "minecraft:recipe_unlocked", "conditions": {"recipes": ["govnoshevanie2:" + recipe for recipe in groups[entry]]}}
            if entry == "obscene_ball":
                criterion = {"trigger": "minecraft:tick"}
        display = data.get("display", {})
        expected_criteria = {criterion_name: criterion}
        expected_requirement = [criterion_name]
        if "inventory_item" in data.get("criteria", {}):
            expected_criteria["inventory_item"] = inventory
            expected_requirement.append("inventory_item")
        if (data.get("criteria") != expected_criteria or data.get("requirements") != [expected_requirement]
                or data.get("rewards") or data.get("parent") != "govnoshevanie2:recipe_catalog/" + parent_for(entry)
                or display.get("show_toast") is not False or display.get("announce_to_chat") is not False
                or display.get("hidden") is not False or not display.get("title", {}).get("translate")
                or not display.get("description", {}).get("translate")):
            errors.append("Invalid discovery catalogue entry: " + entry)
        visited = {entry}
        ancestor = parent_for(entry)
        while ancestor != "root":
            if ancestor not in catalog or ancestor in visited:
                errors.append("Missing/cyclic discovery catalogue parent: " + entry)
                break
            visited.add(ancestor)
            ancestor = parent_for(ancestor)


def validate_telescope_content(archive: zipfile.ZipFile, names: set[str], errors: list[str]) -> None:
    """Check the lens, spyglass recipe, and generated marker textures in the packaged JAR."""
    expected_models = {
        "transforming_lens": "govnoshevanie2:item/shade_oculus",
        "reacting_spyglass": "govnoshevanie2:item/shade_spyglass",
        "scope_control": "govnoshevanie2:item/scope_control",
    }
    for item, texture in expected_models.items():
        item_path = f"assets/govnoshevanie2/items/{item}.json"
        model_path = f"assets/govnoshevanie2/models/item/{item}.json"
        if item_path not in names or model_path not in names:
            errors.append(f"Missing packaged item definition/model for {item}")
            continue
        definition = json.loads(archive.read(item_path))
        model_data = definition.get("model")
        model_id = model_data.get("model") if isinstance(model_data, dict) else None
        if model_id != f"govnoshevanie2:item/{item}":
            errors.append(f"Unexpected item model id: {item_path} -> {model_id}")
        model = json.loads(archive.read(model_path))
        if model.get("parent") != "minecraft:item/generated" or model.get("textures", {}).get("layer0") != texture:
            errors.append(f"Unexpected item texture model: {model_path}")

    recipe_path = "data/govnoshevanie2/recipe/reacting_spyglass.json"
    if recipe_path not in names:
        errors.append(f"Missing packaged recipe: {recipe_path}")
    else:
        recipe = json.loads(archive.read(recipe_path))
        if (recipe.get("type") != "minecraft:crafting_shapeless"
                or recipe.get("category") != "equipment"
                or recipe.get("ingredients") != [
                    "govnoshevanie2:transforming_lens", "minecraft:spyglass"]
                or recipe.get("result", {}).get("id") != "govnoshevanie2:reacting_spyglass"):
            errors.append(f"Unexpected reacting spyglass recipe contract: {recipe_path}")

    for machine in ("mechanism_heart", "miner_core", "living_drill"):
        path = f"data/govnoshevanie2/recipe/{machine}.json"
        if path in names and json.loads(archive.read(path)).get("category") != "redstone":
            errors.append(f"Machine recipe must be in the redstone category: {path}")

    sodium_vertex = "assets/sodium/shaders/blocks/block_layer_opaque.vsh"
    sodium_fragment = "assets/sodium/shaders/blocks/block_layer_opaque.fsh"
    for path in (sodium_vertex, sodium_fragment):
        if path not in names:
            errors.append(f"Missing Sodium terrain adapter: {path}")
    if sodium_vertex in names and sodium_fragment in names:
        vertex = archive.read(sodium_vertex).decode("utf-8")
        fragment = archive.read(sodium_fragment).decode("utf-8")
        if "#ifndef USE_VERTEX_COMPRESSION" not in vertex or "position -= u_CameraOffset" not in vertex:
            errors.append("Sodium adapter lost the old/new camera-offset branch")
        if "reactingOre" in fragment or "scope_spiral" in fragment:
            errors.append("Sodium terrain must not apply the private scope effect to ordinary alpha pixels")

    ore_metadata = "assets/govnoshevanie2/textures/block/serenotenous_ore.png.mcmeta"
    reacting_metadata = "assets/govnoshevanie2/textures/block/serenotenous_ore_reacting.png.mcmeta"
    reacting_texture = "assets/govnoshevanie2/textures/block/serenotenous_ore_reacting.png"
    reacting_model = "assets/govnoshevanie2/models/block/serenotenous_ore_reacting.json"
    for path in (reacting_metadata, reacting_texture, reacting_model,
                 "assets/govnoshevanie2/textures/item/scope_control.png"):
        if path not in names:
            errors.append(f"Missing packaged generated asset: {path}")
    if reacting_model in names:
        model = json.loads(archive.read(reacting_model))
        textures = model.get("textures", {})
        if (model.get("parent") != "minecraft:block/cube_all"
                or textures.get("all") != "govnoshevanie2:block/serenotenous_ore_reacting"
                or textures.get("particle") != "govnoshevanie2:block/serenotenous_ore_reacting"):
            errors.append(f"Unexpected reacting ore block model contract: {reacting_model}")
    if ore_metadata in names and reacting_metadata in names:
        if archive.read(ore_metadata) != archive.read(reacting_metadata):
            errors.append("Reacting ore animation metadata differs from the source ore metadata")


def validate_echo_models(archive: zipfile.ZipFile, names: set[str], errors: list[str]) -> None:
    """Ensure the six echo item models share the generated skin and tint contract."""
    skin = "govnoshevanie2:item/phaseleon_echo"
    if "assets/govnoshevanie2/textures/item/phaseleon_echo.png" not in names:
        errors.append("Missing generated phaseleon echo skin")
    bounds = {"head": ([4, 8, 4], [12, 16, 12]), "body": ([4, -4, 6], [12, 8, 10]),
              "right_arm": ([7, -2, 6], [11, 10, 10]), "left_arm": ([5, -2, 6], [9, 10, 10]),
              "right_leg": ([6, -4, 6], [10, 8, 10]), "left_leg": ([6, -4, 6], [10, 8, 10])}
    for part in ("head", "body", "right_arm", "left_arm", "right_leg", "left_leg"):
        item_path = f"assets/govnoshevanie2/items/phaseleon_echo_{part}.json"
        model_path = f"assets/govnoshevanie2/models/item/phaseleon_echo_{part}.json"
        if item_path not in names or model_path not in names:
            errors.append(f"Missing phaseleon echo {part} item definition/model")
            continue
        definition = json.loads(archive.read(item_path))
        model_data = definition.get("model", {})
        if (model_data.get("model") != f"govnoshevanie2:item/phaseleon_echo_{part}"
                or model_data.get("tints") != [{"type": "minecraft:custom_model_data", "index": 0, "default": 13975295}]):
            errors.append(f"Unexpected phaseleon echo item definition: {item_path}")
        model = json.loads(archive.read(model_path))
        if (model.get("textures", {}).get("skin") != skin
                or model.get("textures", {}).get("particle") != skin
                or len(model.get("elements", [])) != 1
                or any(face.get("tintindex") != 0 for face in model["elements"][0].get("faces", {}).values())):
            errors.append(f"Unexpected phaseleon echo part model: {model_path}")
        elif ((model["elements"][0].get("from"), model["elements"][0].get("to")) != bounds[part]
              or set(model["elements"][0].get("faces", {})) != {"north", "south", "east", "west", "up", "down"}):
            errors.append(f"Echo bone geometry/pivot differs from the native avatar: {model_path}")


def validate_mob_hurt_assets(archive: zipfile.ZipFile, names: set[str], errors: list[str]) -> None:
    """Check generated hurt textures, inherited geometry, and item dispatch contracts."""
    groups = {
        "ronin_enderman": ["head", "body"] + [
            f"{side}_{segment}_{limb}"
            for side in ("left", "right")
            for limb in ("arm", "leg")
            for segment in ("upper", "lower")
        ],
        "resonant_creeper": ["head", "body", "left_front_leg", "right_front_leg",
                             "left_hind_leg", "right_hind_leg"],
    }
    for mob, parts in groups.items():
        source_path = f"assets/govnoshevanie2/textures/item/{mob}.png"
        hurt_path = f"assets/govnoshevanie2/textures/item/{mob}_hurt.png"
        if source_path not in names or hurt_path not in names:
            errors.append(f"Missing {mob} base/hurt texture")
        else:
            try:
                with Image.open(BytesIO(archive.read(source_path))) as source_image:
                    source = source_image.convert("RGBA")
                with Image.open(BytesIO(archive.read(hurt_path))) as hurt_image:
                    hurt = hurt_image.convert("RGBA")
                if source.size != hurt.size:
                    errors.append(f"{mob} hurt texture dimensions differ from its source")
                else:
                    source_pixels,hurt_pixels=source.load(),hurt.load()
                    for y,x in ((y,x) for y in range(source.height) for x in range(source.width)):
                        red,green,blue,alpha=source_pixels[x,y]
                        hr,hg,hb,ha=hurt_pixels[x,y]
                        if (hr, hg, hb, ha) != (round(255 * .3 + red * .7), round(green * .7),
                                                round(blue * .7), alpha):
                            errors.append(f"{mob} hurt texture differs from required red mix/alpha")
                            break
            except Exception as exc:
                errors.append(f"Cannot decode {mob} base/hurt texture: {exc}")

        for part in parts:
            name = f"{mob}_{part}"
            item_path = f"assets/govnoshevanie2/items/{name}.json"
            child_path = f"assets/govnoshevanie2/models/item/{name}_hurt.json"
            base_id = f"govnoshevanie2:item/{name}"
            hurt_id = f"govnoshevanie2:item/{name}_hurt"
            if item_path not in names or child_path not in names:
                errors.append(f"Missing hurt model dispatcher/child for {name}")
                continue
            model = json.loads(archive.read(item_path)).get("model", {})
            expected_tint = [{"type": "minecraft:constant", "value": 4834274}]
            valid = (model.get("type") == "minecraft:condition"
                     and model.get("property") == "minecraft:custom_model_data"
                     and model.get("index") == 0)
            branches = ((model.get("on_false", {}), base_id), (model.get("on_true", {}), hurt_id))
            for branch, expected_id in branches:
                valid = valid and branch.get("type") == "minecraft:model" and branch.get("model") == expected_id
                if mob == "resonant_creeper":
                    valid = valid and branch.get("tints") == expected_tint
            if not valid:
                errors.append(f"Unexpected hurt model condition/tint for {name}")
            child = json.loads(archive.read(child_path))
            if (child.get("parent") != base_id
                    or child.get("textures", {}).get("skin") != f"govnoshevanie2:item/{mob}_hurt"):
                errors.append(f"Unexpected hurt child parent/skin for {name}")


def validate_creeper_drill_models(archive: zipfile.ZipFile, names: set[str], errors: list[str]) -> None:
    """Check the native creeper skin parts and the living drill's cropped bore geometry."""
    skin_path = "assets/govnoshevanie2/textures/item/resonant_creeper.png"
    skin_id = "govnoshevanie2:item/resonant_creeper"
    if skin_path not in names:
        errors.append(f"Missing native resonant creeper skin: {skin_path}")
    else:
        data = archive.read(skin_path)
        if len(data) < 24 or data[:8] != b"\x89PNG\r\n\x1a\n" or struct.unpack(">II", data[16:24]) != (64, 32):
            errors.append(f"Resonant creeper skin must be a 64x32 PNG: {skin_path}")

    part_bounds = {
        "head": ([4, 8, 4], [12, 16, 12]),
        "body": ([4, -4, 6], [12, 8, 10]),
        "right_hind_leg": ([6, 2, 6], [10, 8, 10]),
        "left_hind_leg": ([6, 2, 6], [10, 8, 10]),
        "right_front_leg": ([6, 2, 6], [10, 8, 10]),
        "left_front_leg": ([6, 2, 6], [10, 8, 10]),
    }

    def expected_skin_uvs(u: int, v: int, sx: int, sy: int, sz: int) -> dict[str, list[float]]:
        # Native 64x32 skin pixel coordinates are normalized to the item model's 16x16 sprite.
        rects = {
            "north": (u + sz, v + sz, u + sz + sx, v + sz + sy),
            "south": (u + sz + sx + sz, v + sz, u + sz + sx + sz + sx, v + sz + sy),
            "west": (u, v + sz, u + sz, v + sz + sy),
            "east": (u + sz + sx, v + sz, u + sz + sx + sz, v + sz + sy),
            "up": (u + sz, v, u + sz + sx, v + sz),
            "down": (u + sz + sx, v, u + sz + sx + sx, v + sz),
        }
        return {side: [x2 / 4, y1 / 2, x1 / 4, y2 / 2]
                for side, (x1, y1, x2, y2) in rects.items()}

    for part, bounds in part_bounds.items():
        item_path = f"assets/govnoshevanie2/items/resonant_creeper_{part}.json"
        model_path = f"assets/govnoshevanie2/models/item/resonant_creeper_{part}.json"
        if item_path not in names or model_path not in names:
            errors.append(f"Missing resonant creeper {part} item/model")
            continue
        model = json.loads(archive.read(model_path))
        textures = model.get("textures", {})
        elements = model.get("elements", [])
        if (textures.get("skin") != skin_id or textures.get("particle") != skin_id
                or len(elements) != 1):
            errors.append(f"Unexpected resonant creeper skin/model structure: {model_path}")
            continue
        element = elements[0]
        low, high = element.get("from"), element.get("to")
        valid_bounds = (isinstance(low, list) and isinstance(high, list)
                        and len(low) == 3 and len(high) == 3
                        and all(isinstance(low[i], (int, float)) and isinstance(high[i], (int, float))
                                and low[i] < high[i] for i in range(3)))
        if (low, high) != bounds or not valid_bounds:
            errors.append(f"Resonant creeper {part} bounds differ from the native pivot: {model_path}")
            continue
        sx, sy, sz = high[0] - low[0], high[1] - low[1], high[2] - low[2]
        u, v = (0, 0) if part == "head" else ((16, 16) if part == "body" else (0, 16))
        expected_uvs = expected_skin_uvs(u, v, sx, sy, sz)
        faces = element.get("faces", {})
        if set(faces) != set(expected_uvs):
            errors.append(f"Resonant creeper {part} has incomplete skin faces: {model_path}")
            continue
        for side, face in faces.items():
            if face.get("tintindex") != 0:
                errors.append(f"Resonant creeper {part} {side} does not apply its lighting tint: {model_path}")
            if face.get("texture") != "#skin" or face.get("uv") != expected_uvs[side]:
                errors.append(f"Resonant creeper {part} {side} face has incorrect native skin UVs: {model_path}")

    drill_path = "assets/govnoshevanie2/models/block/living_drill.json"
    if drill_path not in names:
        errors.append(f"Missing living drill model: {drill_path}")
        return
    drill = json.loads(archive.read(drill_path))
    if drill.get("textures", {}).get("front") != "govnoshevanie2:block/living_drill_front" or drill.get("textures", {}).get("side") != "govnoshevanie2:block/living_drill":
        errors.append(f"Unexpected living drill texture references: {drill_path}")
        return
    elements = drill.get("elements", [])
    if not elements:
        errors.append(f"Living drill model has no elements: {drill_path}")
        return

    # Read the 16x16 indexed front texture so the bore follows its actual dark-gray center.
    front_texture_path = "assets/govnoshevanie2/textures/block/living_drill_front.png"
    if front_texture_path not in names:
        errors.append(f"Missing living drill front texture: {front_texture_path}")
        return
    png = archive.read(front_texture_path)
    if len(png) < 33 or png[:8] != b"\x89PNG\r\n\x1a\n":
        errors.append(f"Living drill front texture is not a valid PNG: {front_texture_path}")
        return
    width, height, bit_depth, color_type, compression, filtering, interlace = struct.unpack(">IIBBBBB", png[16:29])
    if (width, height, bit_depth, color_type, compression, filtering, interlace) != (16, 16, 4, 3, 0, 0, 0):
        errors.append(f"Living drill front texture must be a 16x16 indexed PNG: {front_texture_path}")
        return
    palette: bytes | None = None
    compressed = bytearray()
    offset = 8
    while offset + 12 <= len(png):
        length = struct.unpack_from(">I", png, offset)[0]
        kind = png[offset + 4:offset + 8]
        payload = png[offset + 8:offset + 8 + length]
        if kind == b"PLTE":
            palette = payload
        elif kind == b"IDAT":
            compressed.extend(payload)
        elif kind == b"IEND":
            break
        offset += length + 12
    if palette is None or len(palette) % 3 or len(palette) < 3:
        errors.append(f"Living drill front texture has no valid palette: {front_texture_path}")
        return
    try:
        scanlines = zlib.decompress(compressed)
    except zlib.error:
        errors.append(f"Living drill front texture has invalid image data: {front_texture_path}")
        return
    stride = width // 2
    decoded: list[list[int]] = []
    previous = bytearray(stride)
    read_offset = 0
    for _ in range(height):
        filter_type = scanlines[read_offset]
        read_offset += 1
        row = bytearray(scanlines[read_offset:read_offset + stride])
        read_offset += stride
        for index in range(stride):
            left = row[index - 1] if index else 0
            above = previous[index]
            upper_left = previous[index - 1] if index else 0
            if filter_type == 1:
                row[index] = (row[index] + left) & 255
            elif filter_type == 2:
                row[index] = (row[index] + above) & 255
            elif filter_type == 3:
                row[index] = (row[index] + ((left + above) // 2)) & 255
            elif filter_type == 4:
                estimate = left + above - upper_left
                distances = (abs(estimate - left), abs(estimate - above), abs(estimate - upper_left))
                predictor = left if distances[0] <= distances[1] and distances[0] <= distances[2] else (
                    above if distances[1] <= distances[2] else upper_left)
                row[index] = (row[index] + predictor) & 255
            elif filter_type != 0:
                errors.append(f"Living drill front texture uses an unsupported PNG filter: {front_texture_path}")
                return
        decoded.append([channel for byte in row for channel in (byte >> 4, byte & 15)])
        previous = row
    colors = [tuple(palette[index:index + 3]) for index in range(0, len(palette), 3)]
    pixel_rgb = {(x, y): colors[decoded[y][x]] for y in range(height) for x in range(width)}
    aperture_texture = {
        (x, texture_y) for texture_y in range(4, 12) for x in range(4, 12)
        if max(pixel_rgb[x, texture_y]) - min(pixel_rgb[x, texture_y]) <= 8
        and max(pixel_rgb[x, texture_y]) < 200
    }
    expected_aperture_texture = {(x, y) for x in range(6, 10) for y in range(6, 10)}
    if aperture_texture != expected_aperture_texture:
        errors.append(f"Living drill front texture's inner gray aperture changed: {front_texture_path}")
    aperture = {(x, 15 - texture_y) for x, texture_y in aperture_texture}
    aperture_wall_uv = [7, 7, 8, 8]

    front_coverage: dict[tuple[int, int], int] = {}
    for element in elements:
        low, high = element.get("from", []), element.get("to", [])
        for side, face in element.get("faces", {}).items():
            if side != "north" or face.get("texture") != "#front":
                continue
            if len(low) != 3 or len(high) != 3:
                errors.append(f"Living drill front piece is not a flat pixel-mapped face: {drill_path}")
                continue
            if low[2] == 2 and high[2] == 2:
                continue
            if (low[2] != 0 or high[2] != 0 or low[0] >= high[0] or low[1] >= high[1]):
                errors.append(f"Living drill front piece is not a flat pixel-mapped face: {drill_path}")
                continue
            x0, y0, _ = low
            x1, y1, _ = high
            if face.get("uv") != [x0, 16 - y1, x1, 16 - y0]:
                errors.append(f"Living drill front UV is stretched or shifted: {drill_path}")
            for x in range(int(x0), int(x1)):
                for y in range(int(y0), int(y1)):
                    key = (x, 15 - y)
                    front_coverage[key] = front_coverage.get(key, 0) + 1
    expected_front = {(x, y) for x in range(16) for y in range(16)} - aperture_texture
    if front_coverage != {pixel: 1 for pixel in expected_front}:
        errors.append(f"Living drill front does not preserve every face pixel outside its gray aperture: {drill_path}")

    # Every exposed aperture edge must have exactly one inward-facing face sampled from gray front pixels.
    expected_edges: dict[tuple[str, tuple[float, ...], tuple[float, ...]], int] = {}
    for x, y in aperture:
        if (x - 1, y) not in aperture:
            expected_edges[("east", (x, y, 0), (x, y + 1, 2))] = 1
        if (x + 1, y) not in aperture:
            expected_edges[("west", (x + 1, y, 0), (x + 1, y + 1, 2))] = 1
        if (x, y - 1) not in aperture:
            expected_edges[("up", (x, y, 0), (x + 1, y, 2))] = 1
        if (x, y + 1) not in aperture:
            expected_edges[("down", (x, y + 1, 0), (x + 1, y + 1, 2))] = 1
    actual_edges: dict[tuple[str, tuple[float, ...], tuple[float, ...]], int] = {}
    back_planes = 0
    min_x, max_x = min(x for x, _ in aperture), max(x for x, _ in aperture) + 1
    min_y, max_y = min(y for _, y in aperture), max(y for _, y in aperture) + 1
    min_texture_y, max_texture_y = min(y for _, y in aperture_texture), max(y for _, y in aperture_texture) + 1
    for element in elements:
        low, high = element.get("from", []), element.get("to", [])
        for side, face in element.get("faces", {}).items():
            if side in {"east", "west", "up", "down"}:
                key = (side, tuple(low), tuple(high))
                if key in expected_edges:
                    if face.get("texture") == "#front" and face.get("uv") == aperture_wall_uv:
                        actual_edges[key] = actual_edges.get(key, 0) + 1
            if side == "north" and face.get("texture") == "#front":
                if (low == [min_x, min_y, 2] and high == [max_x, max_y, 2]
                        and face.get("uv") == [min_x, min_texture_y, max_x, max_texture_y]):
                    back_planes += 1
    if actual_edges != expected_edges:
        errors.append(f"Living drill bore walls must match the gray front contour and palette: {drill_path}")
    if back_planes != 1:
        errors.append(f"Living drill bore back must show the front texture's gray center: {drill_path}")


def validate_recolor_recipes(archive: zipfile.ZipFile, names: set[str], errors: list[str]) -> set[str]:
    """Keep every batch size native, unambiguous and discoverable by its ingredients."""
    prefix = "data/govnoshevanie2/advancement/recolor/"
    grouped = set()
    colors = "white orange magenta light_blue yellow lime pink gray light_gray cyan purple blue brown green red black".split()
    gates = sorted(name for name in names if name.startswith(prefix) and name.endswith(".json"))
    if len(gates) != 13:
        errors.append("Recolor recipes must cover thirteen ordinary colored-block families")
    for path in gates:
        family = path[len(prefix):-5]
        tag = "#govnoshevanie2:all_" + family
        gate = json.loads(archive.read(path))
        criteria = gate.get("criteria", {})
        for key, ingredient in (("has_family", tag), ("has_dye", "#minecraft:dyes")):
            if criteria.get(key) != {"trigger": "minecraft:inventory_changed", "conditions": {"items": [{"items": ingredient}]}}:
                errors.append(f"Recolor discovery must follow family blocks or dyes: {path}/{key}")
        if set(criteria) != {"has_family", "has_dye"} or gate.get("requirements") != [["has_family", "has_dye"]]:
            errors.append(f"Unexpected recolor discovery conditions: {path}")
        tag_path = "data/govnoshevanie2/tags/item/all_" + family + ".json"
        members = set(json.loads(archive.read(tag_path))["values"])
        seen, rewards = set(), set(gate.get("rewards", {}).get("recipes", []))
        for recipe_id in rewards:
            namespace, recipe_path = recipe_id.split(":", 1)
            name = f"data/{namespace}/recipe/{recipe_path}.json"
            if name not in names:
                errors.append(f"Recolor advancement references missing recipe: {recipe_id}")
                continue
            recipe = json.loads(archive.read(name))
            ingredients = recipe.get("ingredients", [])
            count = ingredients.count(tag)
            dyes = [value for value in ingredients if value != tag]
            result = recipe.get("result", {})
            color = next((color for color in colors if dyes == [f"minecraft:{color}_dye"]), None)
            if (recipe.get("type") != "minecraft:crafting_shapeless" or not 1 <= count <= 8
                    or len(ingredients) != count + 1 or color is None or result.get("count", 1) != count
                    or result.get("id") not in members or not result.get("id", "").startswith(f"minecraft:{color}_")):
                errors.append(f"Invalid native batch recolor recipe: {name}")
            if (color, count) in seen:
                errors.append(f"Ambiguous recolor recipes for {family}/{color}/{count}")
            seen.add((color, count))
        if seen != {(color, count) for color in colors for count in range(1, 9)} or len(rewards) != 128:
            errors.append(f"Incomplete 1..8 recolor recipe family: {family}")
        grouped |= rewards
    actual = {"govnoshevanie2:" + name[len("data/govnoshevanie2/recipe/"):-5] for name in names
              if name.startswith("data/govnoshevanie2/recipe/recolor/") and name.endswith(".json")}
    if not actual.issubset(grouped):
        errors.append("Some recolor recipes are missing ingredient-discovery rewards")
    return grouped


def validate_recipe_book(archive: zipfile.ZipFile, names: set[str], errors: list[str]) -> None:
    path = "data/govnoshevanie2/advancement/recipes/unlock_custom_recipes.json"
    if path not in names:
        errors.append("Missing recipe-book unlock advancement")
        return
    advancement = json.loads(archive.read(path))
    expected = set()
    prefix = "data/govnoshevanie2/recipe/"
    for name in names:
        if name.startswith(prefix) and name.endswith(".json"):
            recipe = json.loads(archive.read(name))
            if recipe.get("type") == "minecraft:crafting_shaped":
                rows = recipe.get("pattern", [])
                if (not rows or len(rows) > 3 or not 1 <= len(rows[0]) <= 3
                        or any(len(row) != len(rows[0]) for row in rows)):
                    errors.append(f"Invalid shaped recipe dimensions: {name}")
            if recipe.get("type", "").startswith("minecraft:crafting_"):
                expected.add("govnoshevanie2:" + name[len(prefix):-5])
    expected -= validate_recolor_recipes(archive, names, errors)
    book_gated = {"govnoshevanie2:" + name for name in ("mechanism_heart", "miner_core", "cartographic_scanner", "mechanical_conveyor", "laser_exchanger", "steel_furnace", "circular_saw", "silicon_smelter", "microprocessor_factory", "smart_mechanisms", "tracking_bug", "surveillance_camera", "life_factor_masker", "electric_lamp", "dimensional_vulnerability_sensor")}
    book_gated |= {name for name in expected if name.endswith("_voltmeter")}
    vanilla_gates = set()
    def ingredient_ids(value):
        if isinstance(value, str):
            yield value if ":" in value else "minecraft:" + value
        elif isinstance(value, list):
            for child in value:
                yield from ingredient_ids(child)
    for name in sorted(names):
        if (not name.startswith(prefix) or not name.endswith(".json")
                or not (name.startswith(prefix + "vanilla/") or name.endswith(("_pencil.json", "_pencil_dyed.json")))):
            continue
        recipe_id = "govnoshevanie2:" + name[len(prefix):-5]
        vanilla_gates.add(recipe_id)
        recipe = json.loads(archive.read(name))
        inputs = (recipe.get("target") if name.endswith("_pencil_dyed.json") else
                  recipe.get("ingredients", recipe.get("ingredient", list(recipe.get("key", {}).values()))))
        expected_inputs = set(ingredient_ids(inputs))
        gate_path = "data/govnoshevanie2/advancement/recipes/" + name[len(prefix):]
        if gate_path not in names:
            errors.append(f"Missing ingredient discovery advancement: {gate_path}")
            continue
        gate = json.loads(archive.read(gate_path))
        criteria = gate.get("criteria", {})
        found_inputs = set()
        for criterion in criteria.values():
            if criterion.get("trigger") != "minecraft:inventory_changed":
                errors.append(f"Recipe discovery must use native inventory events: {gate_path}")
            predicates = criterion.get("conditions", {}).get("items", [])
            for predicate in predicates:
                found_inputs.update(ingredient_ids(predicate.get("items", [])))
        if not expected_inputs or expected_inputs != found_inputs:
            errors.append(f"Recipe discovery ingredient mismatch: {gate_path}")
        if gate.get("requirements") != [list(criteria)]:
            errors.append(f"Any one ingredient must unlock recipe (one OR group): {gate_path}")
        if gate.get("rewards", {}).get("recipes") != [recipe_id]:
            errors.append(f"Recipe discovery reward mismatch: {gate_path}")
    discovery_gates = {
        "reacting_spyglass": ("transforming_lens", "obtained_transforming_lens"),
        "serenotenous_orb_from_shards": ("serenotenous_shard", "obtained_serenotenous_shard"),
        "living_drill": ("serenotenous_orb", "obtained_serenotenous_orb"),
    }
    if not book_gated <= expected:
        errors.append("Knowledge-book-gated recipes are missing from the custom crafting recipe set")
    expected -= book_gated
    expected -= vanilla_gates
    expected -= {f"govnoshevanie2:{name}" for name in discovery_gates}
    steel_gate_path = "data/govnoshevanie2/advancement/recipes/steel_equipment.json"
    steel_gate = json.loads(archive.read(steel_gate_path)) if steel_gate_path in names else {}
    steel_rewards = set(steel_gate.get("rewards", {}).get("recipes", []))
    steel_expected = {recipe for recipe in expected if recipe.startswith("govnoshevanie2:steel_")}
    if (steel_rewards != steel_expected or steel_gate.get("criteria") != {
            "has_steel_ingot": {"trigger": "minecraft:inventory_changed", "conditions": {
                "items": [{"items": "govnoshevanie2:steel_ingot"}]}},
            "steel_shears_refresh": {"trigger": "minecraft:tick"},
            "steel_igniter_refresh": {"trigger": "minecraft:tick"}}
            or steel_gate.get("requirements") != [["has_steel_ingot"], ["steel_shears_refresh"], ["steel_igniter_refresh"]]):
        errors.append("Steel recipes must unlock only on obtaining steel")
    expected -= steel_rewards
    for recipe in ("blood_wand", "goodwill_scepter", "resonator", "packager", "hopper_enhancer", "shoe_covers", "fimoz_dyed", "nexus_key"):
        gate_path = f"data/govnoshevanie2/advancement/recipes/{recipe}.json"
        gate = json.loads(archive.read(gate_path)) if gate_path in names else {}
        criteria = gate.get("criteria", {})
        if (not criteria or any(c.get("trigger") != "minecraft:inventory_changed" for c in criteria.values())
                or gate.get("requirements") != [list(criteria)]
                or gate.get("rewards", {}).get("recipes") != [f"govnoshevanie2:{recipe}"]):
            errors.append(f"Invalid native ingredient discovery gate: {recipe}")
        expected.discard(f"govnoshevanie2:{recipe}")
    frame_gate = json.loads(archive.read("data/govnoshevanie2/advancement/recipes/unloading_frame.json"))
    frame_recipes = {"govnoshevanie2:unloading_frame", "govnoshevanie2:slow_unloading_frame"}
    if (frame_gate.get("criteria") != {
            "has_frame_material": {"trigger": "minecraft:inventory_changed", "conditions": {
                "items": [{"items": ["minecraft:leather", "minecraft:hopper"]}]}},
            "refresh_slow_frame": {"trigger": "minecraft:tick"}}
            or frame_gate.get("requirements") != [["has_frame_material"], ["refresh_slow_frame"]]
            or set(frame_gate.get("rewards", {}).get("recipes", [])) != frame_recipes):
        errors.append("Both unloading frames must unlock from leather/hopper, with a new tick refresh for existing players")
    expected -= frame_recipes
    advanced_path = "data/govnoshevanie2/advancement/recipes/advanced_armor.json"
    advanced_gate = json.loads(archive.read(advanced_path)) if advanced_path in names else {}
    advanced_recipes = {"govnoshevanie2:" + name for name in ("advanced_helmet", "advanced_chestplate", "advanced_leggings", "advanced_boots", "armor_configurator")}
    if (set(advanced_gate.get("rewards", {}).get("recipes", [])) != advanced_recipes
            or advanced_gate.get("criteria") != {
                "has_excellent_microcircuit": {"trigger": "minecraft:inventory_changed", "conditions": {"items": [{"items": "govnoshevanie2:excellent_microcircuit"}]}},
                "advanced_armor_refresh": {"trigger": "minecraft:tick"}}
            or advanced_gate.get("requirements") != [["has_excellent_microcircuit"], ["advanced_armor_refresh"]]):
        errors.append("Advanced equipment must unlock on obtaining an excellent microcircuit")
    expected -= advanced_recipes
    wireless_path = "data/govnoshevanie2/advancement/recipes/wireless_redstone.json"
    wireless_gate = json.loads(archive.read(wireless_path)) if wireless_path in names else {}
    wireless_recipes = {"govnoshevanie2:redstone_receiver", "govnoshevanie2:redstone_transmitter"}
    if (not wireless_recipes <= expected
            or set(wireless_gate.get("rewards", {}).get("recipes", [])) != wireless_recipes
            or wireless_gate.get("criteria") != {"obtained_redstone": {
                "trigger": "minecraft:inventory_changed", "conditions": {"items": [{"items": "minecraft:redstone"}]}}}
            or wireless_gate.get("requirements") != [["obtained_redstone"]]):
        errors.append("Wireless redstone recipes must unlock together on obtaining redstone dust")
    expected -= wireless_recipes
    for recipe, material in (("phantom_miner_core", "govnoshevanie2:miner_core"),
                             ("linked_barrel", "govnoshevanie2:laser_exchanger")):
        gate = json.loads(archive.read(f"data/govnoshevanie2/advancement/recipes/{recipe}.json"))
        criteria = gate.get("criteria", {})
        inventory = [key for key, value in criteria.items() if value.get("trigger") == "minecraft:inventory_changed"
                     and value.get("conditions", {}).get("items") == [{"items": material}]]
        ticks = [key for key, value in criteria.items() if value.get("trigger") == "minecraft:tick"]
        if (len(inventory) != 1 or len(ticks) != 1
                or set(gate.get("rewards", {}).get("recipes", [])) != {"govnoshevanie2:" + recipe}
                or gate.get("requirements") != [[inventory[0]], [ticks[0]]]):
            errors.append(f"{recipe} must unlock from its material with a tick refresh")
        expected.discard("govnoshevanie2:" + recipe)
    barrel_loot = json.loads(archive.read("data/govnoshevanie2/loot_table/blocks/linked_barrel.json"))
    barrel_pool = barrel_loot["pools"][0]
    barrel_entry = barrel_pool["entries"][0]
    if (barrel_pool.get("condition") != {"type": "minecraft:survives_explosion"}
            or barrel_entry.get("modifier") != {"type": "minecraft:copy_components", "source": "block_entity", "include": ["minecraft:custom_name"]}
            or "conditions" in barrel_pool or "functions" in barrel_entry):
        errors.append("Linked barrel loot must preserve names using native 26.3 condition/modifier fields")
    phantom = json.loads(archive.read("data/govnoshevanie2/advancement/recipes/phantom_pickaxe.json"))
    if (phantom.get("rewards", {}).get("recipes") != ["govnoshevanie2:phantom_pickaxe"]
            or phantom.get("requirements") != [["has_phantom_pearl", "has_breeze_rod"], ["refresh"]]
            or phantom.get("criteria", {}).get("refresh", {}).get("trigger") != "minecraft:tick"):
        errors.append("Phantom pickaxe must unlock from either crafting material with a tick refresh")
    expected.discard("govnoshevanie2:phantom_pickaxe")
    routing_path = "data/govnoshevanie2/advancement/recipes/conveyor_variants.json"
    routing = json.loads(archive.read(routing_path)) if routing_path in names else {}
    routing_recipes = {"govnoshevanie2:" + name for name in ("conveyor_crossing", "conveyor_router",
                       "conveyor_sorter", "conveyor_sorter_from_inverted", "inverted_conveyor_sorter")}
    if (set(routing.get("rewards", {}).get("recipes", [])) != routing_recipes
            or routing.get("criteria") != {
                "has_mechanical_conveyor": {"trigger": "minecraft:inventory_changed", "conditions": {
                    "items": [{"items": ["govnoshevanie2:mechanical_conveyor", "govnoshevanie2:conveyor_sorter",
                                         "govnoshevanie2:inverted_conveyor_sorter"]}]}},
                "refresh": {"trigger": "minecraft:tick"},
                "refresh_sorters": {"trigger": "minecraft:tick"}}
            or routing.get("requirements") != [["has_mechanical_conveyor"], ["refresh"], ["refresh_sorters"]]):
        errors.append("Conveyor variants must unlock from obtaining a conveyor, with a tick refresh")
    expected -= routing_recipes
    charger = json.loads(archive.read("data/govnoshevanie2/advancement/recipes/railway_charger.json"))
    if (charger.get("rewards", {}).get("recipes") != ["govnoshevanie2:railway_charger"]
            or charger.get("criteria") != {"railway_charger_refresh": {"trigger": "minecraft:tick"}}
            or charger.get("requirements") != [["railway_charger_refresh"]]):
        errors.append("Railway charger must unlock immediately for new and existing players")
    expected.discard("govnoshevanie2:railway_charger")
    # Its independent tick unlock is checked by validate_current_sky_block.
    expected.discard("govnoshevanie2:sky_block")
    for artifact_recipe in ("nexus_artifact", "artifact_bag"):
        gate_path = f"data/govnoshevanie2/advancement/recipes/{artifact_recipe}.json"
        gate = json.loads(archive.read(gate_path)) if gate_path in names else {}
        if (gate.get("rewards", {}).get("recipes") != [f"govnoshevanie2:{artifact_recipe}"]
                or not any(c.get("trigger") == "minecraft:tick" for c in gate.get("criteria", {}).values())):
            errors.append("Artifact recipes need a native unlock and existing-player tick criterion: " + artifact_recipe)
        expected.discard("govnoshevanie2:" + artifact_recipe)
    sensor_path = "data/govnoshevanie2/advancement/recipes/dimensional_vulnerability_sensor.json"
    sensor = json.loads(archive.read(sensor_path)) if sensor_path in names else {}
    sensor_id = "govnoshevanie2:dimensional_vulnerability_sensor"
    if (sensor.get("rewards", {}).get("recipes")
            or sensor.get("requirements") != [["learned_from_book"]]
            or sensor.get("criteria") != {"learned_from_book": {
                "trigger": "minecraft:recipe_unlocked", "conditions": {"recipes": [sensor_id]}}}):
        errors.append("Dimensional sensor must be learned from its purchased recipe book")
    expected.discard(sensor_id)
    awarded = set(advancement.get("rewards", {}).get("recipes", []))
    if awarded != expected:
        errors.append("Recipe book does not unlock every custom crafting recipe")
    if awarded & book_gated:
        errors.append("Knowledge-book-gated recipes are still automatically unlocked")
    for old_unlock in (path, "data/govnoshevanie2/advancement/recipes/unlock_blasting_recipes.json"):
        if old_unlock in names and vanilla_gates.intersection(json.loads(archive.read(old_unlock)).get("rewards", {}).get("recipes", [])):
            errors.append("Ingredient-gated vanilla recipes are still granted automatically")
    if advancement.get("criteria", {}).get("joined_world", {}).get("trigger") != "minecraft:tick":
        errors.append("Recipe-book unlocks are not available to new and existing players on tick")
    for recipe, (item, criterion) in discovery_gates.items():
        path = f"data/govnoshevanie2/advancement/recipes/{recipe}.json"
        if path not in names:
            errors.append(f"Missing inventory discovery advancement: {path}")
            continue
        gate = json.loads(archive.read(path))
        if set(gate.get("rewards", {}).get("recipes", [])) != {f"govnoshevanie2:{recipe}"}:
            errors.append(f"Discovery advancement must unlock only its matching recipe: {path}")
        criteria = gate.get("criteria", {})
        if set(criteria) != {criterion}:
            errors.append(f"Discovery advancement has unexpected criteria: {path}")
            continue
        trigger = criteria[criterion]
        found_items = trigger.get("conditions", {}).get("items", [])
        if (trigger.get("trigger") != "minecraft:inventory_changed"
                or found_items != [{"items": f"govnoshevanie2:{item}"}]):
            errors.append(f"Discovery advancement must be gated by obtaining govnoshevanie2:{item}: {path}")


def class_members(data: bytes) -> tuple[set[tuple[str, str]], set[tuple[str, str]]]:
    """Inspect field/method descriptors without loading Minecraft or using reflection."""
    offset = 8
    def u2() -> int:
        nonlocal offset
        value = struct.unpack_from(">H", data, offset)[0]
        offset += 2
        return value
    pool = [None] * u2()
    index = 1
    while index < len(pool):
        tag = data[offset]
        offset += 1
        if tag == 1:
            size = u2()
            pool[index] = data[offset:offset + size].decode("utf-8", errors="replace")
            offset += size
        else:
            offset += {3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 9: 4, 10: 4, 11: 4,
                       12: 4, 15: 3, 16: 2, 17: 4, 18: 4, 19: 2, 20: 2}[tag]
        index += 2 if tag in (5, 6) else 1
    offset += 6
    interface_count = u2()
    offset += interface_count * 2
    def member() -> tuple[str, str]:
        nonlocal offset
        u2()
        name, descriptor = pool[u2()], pool[u2()]
        for _ in range(u2()):
            u2()
            size = struct.unpack_from(">I", data, offset)[0]
            offset += 4 + size
        return name, descriptor
    fields = {member() for _ in range(u2())}
    return fields, {member() for _ in range(u2())}


def validate_mixins(archive: zipfile.ZipFile, names: set[str], errors: list[str]) -> None:
    manifest = json.loads(archive.read("fabric.mod.json"))
    for config_name in manifest.get("mixins", []):
        config = json.loads(archive.read(config_name))
        for mixin in config.get("mixins", []):
            path = (config["package"] + "." + mixin).replace(".", "/") + ".class"
            if path not in names:
                errors.append(f"Missing compiled mixin {path}")
    damage = "(Lnet/minecraft/world/damagesource/DamageSource;)Lnet/minecraft/sounds/SoundEvent;"
    sound = "()Lnet/minecraft/sounds/SoundEvent;"
    targets = {
        "world/entity/monster/zombie/Zombie": {(name, sound) for name in
                    ("getAmbientSound", "getDeathSound", "getStepSound")}
                    | {("getHurtSound", damage), ("convertsInWater", "()Z")},
        "world/entity/player/Player": {("getHurtSound", damage)},
        "world/entity/Entity": {("getTypeName", "()Lnet/minecraft/network/chat/Component;")},
        "world/entity/decoration/Mannequin": {("setHideDescription", "(Z)V")},
        "resources/Identifier": {(name, "(Ljava/lang/String;)Lnet/minecraft/resources/Identifier;")
                                 for name in ("parse", "tryParse")},
        "server/level/ServerLevel$EntityCallbacks": {
            ("onTrackingStart", "(Lnet/minecraft/world/entity/Entity;)V")},
        "world/level/chunk/LevelChunk": {("setBlockState",
            "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Lnet/minecraft/world/level/block/state/BlockState;")},
        "server/network/ServerCommonPacketListenerImpl": {("send",
            "(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V")},
        "network/protocol/game/ClientboundLevelEventPacket": {
            ("write", "(Lnet/minecraft/network/FriendlyByteBuf;)V")},
        "server/level/ServerPlayerGameMode": {("useItemOn",
            "(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/Level;"
            "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;"
            "Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;")},
    }
    def mc(path: str) -> str:
        return f"Lnet/minecraft/{path};"

    def signature(arguments: list[str], result: str = "V") -> str:
        return "(" + "".join(arguments) + ")" + result

    level, server_level = mc("world/level/Level"), mc("server/level/ServerLevel")
    pos, state = mc("core/BlockPos"), mc("world/level/block/state/BlockState")
    stack, holder = mc("world/item/ItemStack"), mc("world/item/crafting/RecipeHolder")
    furnace = mc("world/level/block/entity/AbstractFurnaceBlockEntity")
    brewing = mc("world/level/block/entity/BrewingStandBlockEntity")
    campfire = mc("world/level/block/entity/CampfireBlockEntity")
    moving = mc("world/level/block/piston/PistonMovingBlockEntity")
    targets.update({
        "world/item/EnderpearlItem": {("use", signature([level, mc("world/entity/player/Player"),
                                                       mc("world/InteractionHand")], mc("world/InteractionResult")))},
        "server/level/ServerPlayer": {("drop", "(Z)V")},
        "server/network/ServerGamePacketListenerImpl": {("handlePlayerAction", signature([
            mc("network/protocol/game/ServerboundPlayerActionPacket")]))},
        "world/level/block/piston/PistonBaseBlock": {("moveBlocks", signature([level, pos, mc("core/Direction"), "Z"], "Z"))},
        "world/level/block/piston/PistonMovingBlockEntity": {("setLevel", signature([level])),
            ("finalTick", "()V"), ("tick", signature([level, pos, state, moving]))},
        "world/level/block/entity/BlockEntity": {("setBlockState", signature([state]))},
        "world/level/block/entity/BaseContainerBlockEntity": {("getItem", "(I)" + stack),
            ("removeItem", "(II)" + stack), ("removeItemNoUpdate", "(I)" + stack),
            ("setItem", "(I" + stack + ")V"), ("clearContent", "()V")},
        "world/level/block/entity/AbstractFurnaceBlockEntity": {
            ("serverTick", signature([server_level, pos, state, furnace])),
            ("consumeFuel", signature([server_level, pos, mc("core/NonNullList"), stack])),
            ("canBurn", signature([mc("core/NonNullList"), "I", stack], "Z")),
            ("burn", signature([mc("core/NonNullList"), stack, stack])),
            ("getTotalCookTime", signature([holder, furnace], "I")),
            ("getTotalCookTime", signature([server_level, furnace], "I")),
            ("getBurnDuration", signature([server_level, stack], "I")),
            ("getSpeedMultiplier", signature([server_level, stack], "F")),
            ("setRecipeUsed", signature([holder])), ("setItem", "(I" + stack + ")V")},
        "world/level/block/entity/BrewingStandBlockEntity": {
            ("serverTick", signature([server_level, pos, state, brewing])),
            ("isBrewable", signature([server_level, brewing], "Z")),
            ("doBrew", signature([server_level, pos, brewing])),
            ("getUses", signature([server_level, mc("world/item/component/BrewingFuel")], "I")),
            ("getSpeedMultiplier", signature([server_level, mc("world/item/component/BrewingFuel")], "F"))},
        "world/level/block/entity/CampfireBlockEntity": {
            ("cookTick", signature([server_level, pos, state, campfire, mc("world/item/crafting/RecipeManager$CachedCheck")])),
            ("cooldownTick", signature([level, pos, state, campfire])), ("clearContent", "()V"),
            ("placeFood", signature([server_level, mc("world/entity/LivingEntity"), stack], "Z"))},
    })
    for target in ("AbstractFurnaceBlockEntity", "BrewingStandBlockEntity", "CampfireBlockEntity"):
        targets["world/level/block/entity/" + target].update({
            ("loadAdditional", signature([mc("world/level/storage/ValueInput")])),
            ("saveAdditional", signature([mc("world/level/storage/ValueOutput")]))})
    with zipfile.ZipFile(Path.home() / ".gradle/caches/fabric-loom/26.3/minecraft-merged.jar") as vanilla:
        fields, _ = class_members(vanilla.read("net/minecraft/world/entity/Entity.class"))
        if ("DATA_SHARED_FLAGS_ID", "Lnet/minecraft/network/syncher/EntityDataAccessor;") not in fields:
            errors.append("Entity shared flags accessor target absent")
        for target, required in targets.items():
            _, methods = class_members(vanilla.read(f"net/minecraft/{target}.class"))
            missing = required - methods
            for method in missing:
                errors.append(f"Mixin target absent in Minecraft 26.3: {target}.{method}")

    # These startup-only accessors intentionally use the installed Polymer allocator.
    # Fail the build on an incompatible dependency, before an accessor can fail on the server.
    with zipfile.ZipFile(ROOT / ".tools/compile-libs/polymer-blocks-0.18.5+26.3.jar") as polymer:
        for target, field in (
            ("PolymerBlockResourceUtils", ("CREATOR", "Leu/pb4/polymer/blocks/api/BlockResourceCreator;")),
            ("BlockResourceCreator", ("states", "Ljava/util/Map;")),
        ):
            fields, _ = class_members(polymer.read(f"eu/pb4/polymer/blocks/api/{target}.class"))
            if field not in fields:
                errors.append(f"Polymer palette accessor target absent: {target}.{field}")


def validate_post_graphs(archive: zipfile.ZipFile, names: set[str], errors: list[str]) -> None:
    """Check the real target contracts: player effects get main, outline gets main + outline."""
    vanilla_path = Path.home() / ".gradle/caches/fabric-loom/26.3/minecraft-client.jar"
    with zipfile.ZipFile(vanilla_path) as vanilla:
        def shader(identifier: str, stage: str) -> str:
            namespace, path = identifier.split(":", 1)
            name = f"assets/{namespace}/shaders/{path}.{stage}"
            source = archive if name in names else vanilla
            return source.read(name).decode("utf-8")

        # RenderPearl checks interpolation more strictly than the OpenGL driver.
        # Reuse the same CPU check in every build, without creating a GL context.
        spec = importlib.util.spec_from_file_location("shader_checks", ROOT / "scripts/check-shaders.py")
        shader_checks = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(shader_checks)
        shader_checks.check_interpolation_regression()
        for program in ("entity", "item", "rendertype_outline"):
            identifier = f"minecraft:core/{program}"
            try:
                shader_checks.validate_interpolation_interface(identifier,
                        shader(identifier, "vsh"), shader(identifier, "fsh"))
            except shader_checks.ShaderCheckError as exc:
                errors.append(str(exc))

        for name in sorted(n for n in names if "/post_effect/" in n and n.endswith(".json")):
            graph = json.loads(archive.read(name))
            external = {"minecraft:main"}
            if name == "assets/minecraft/post_effect/entity_outline.json":
                external.add("minecraft:entity_outline")
            allowed = set(graph.get("targets", {})) | external
            for index, effect_pass in enumerate(graph["passes"]):
                label = f"{name} pass {index}"
                output = effect_pass["output"]
                if output not in allowed:
                    errors.append(f"{label}: unavailable output {output}")
                try:
                    shader(effect_pass["vertex_shader"], "vsh")
                    fragment = shader(effect_pass["fragment_shader"], "fsh")
                except KeyError as exc:
                    errors.append(f"{label}: missing shader {exc}")
                    continue
                for sampler in effect_pass.get("inputs", []):
                    target = sampler.get("target")
                    if "location" in sampler:
                        namespace, texture_path = sampler["location"].split(":", 1)
                        texture_name = f"assets/{namespace}/textures/effect/{texture_path}.png"
                        if texture_name not in names and texture_name not in vanilla.namelist():
                            errors.append(f"{label}: unavailable texture {texture_name}")
                        if sampler.get("width", 0) <= 0 or sampler.get("height", 0) <= 0:
                            errors.append(f"{label}: invalid texture size")
                    elif target not in allowed:
                        errors.append(f"{label}: unavailable input {target}")
                    if target == output and not sampler.get("use_depth_buffer", False):
                        errors.append(f"{label}: texture read/write feedback on {output}")
                    uniform = sampler["sampler_name"] + "Sampler"
                    if not re.search(r"uniform\s+sampler\w+\s+" + re.escape(uniform) + r"\s*;", fragment):
                        errors.append(f"{label}: missing sampler uniform {uniform}")
                for block, uniforms in effect_pass.get("uniforms", {}).items():
                    declaration = re.search(r"uniform\s+" + re.escape(block) + r"\s*\{([^}]+)\}", fragment)
                    if not declaration:
                        errors.append(f"{label}: missing uniform block {block}")
                        continue
                    for uniform in uniforms:
                        field = re.escape(uniform["type"]) + r"\s+" + re.escape(uniform["name"]) + r"\s*;"
                        if not re.search(field, declaration[1]):
                            errors.append(f"{label}: invalid uniform {block}.{uniform['name']}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", type=Path, required=True)
    args = parser.parse_args()
    spec = importlib.util.spec_from_file_location("server_checks", ROOT / "scripts/check-server.py")
    checks = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(checks)
    errors = []
    with zipfile.ZipFile(args.jar) as archive:
        assets = checks.validate_assets(archive)
        for key in ("missing_assets", "invalid_json", "missing_references"):
            errors.extend(assets[key])
        names = set(archive.namelist())
        validate_item_atlas(archive, names, errors)
        validate_current_sky_block(archive, names, errors)
        validate_telescope_content(archive, names, errors)
        validate_echo_models(archive, names, errors)
        validate_mob_hurt_assets(archive, names, errors)
        validate_creeper_drill_models(archive, names, errors)
        validate_recipe_book(archive, names, errors)
        validate_recipe_catalog(archive, names, errors)
        for name in sorted(names):
            if name.endswith(".json"):
                try:
                    document = json.loads(archive.read(name))
                    if name.startswith("assets/") and "/font/" in name:
                        for provider in document.get("providers", []):
                            file = provider.get("file", "")
                            if provider.get("type", "").removeprefix("minecraft:") == "bitmap" and file.startswith("govnoshevanie2:"):
                                texture = "assets/" + file.replace(":", "/textures/", 1)
                                if texture not in names:
                                    errors.append(f"Font bitmap references missing texture: {name} -> {texture}")
                except (ValueError, UnicodeDecodeError) as exc:
                    errors.append(f"{name}: {exc}")
            if name.endswith(".vsh") and re.search(r"\bgl_VertexID\b", archive.read(name).decode("utf-8")):
                errors.append(f"26.3 shaders require gl_VertexIndex: {name}")
            parts = name.split("/")
            if (len(parts) > 2 and parts[0] == "data" and parts[2] in
                    ("recipes", "loot_tables", "configured_feature", "block_tags", "advancements")):
                errors.append(f"Obsolete data directory: {name}")
        languages = {lang: json.loads(archive.read(f"assets/govnoshevanie2/lang/{lang}.json"))
                     for lang in ("en_us", "ru_ru")}
        if languages["en_us"].keys() != languages["ru_ru"].keys():
            errors.append("Translation key sets differ between en_us and ru_ru")
        for language, entries in languages.items():
            for key, value in entries.items():
                if isinstance(value, str) and "???" in value:
                    errors.append(f"Corrupted translation in {language}: {key}")
        for source in (ROOT / "src/main/java").rglob("*.java"):
            text = source.read_text(encoding="utf-8")
            if source.name == "Content.java":
                for block_item in re.findall(r'\bblockItem\("([^"]+)"', text):
                    definition = f"assets/govnoshevanie2/items/{block_item}.json"
                    if definition not in names:
                        errors.append(f"Registered block item lacks an inventory model definition: {block_item}")
            if re.search(r"java\.lang\.reflect|Class\.forName\s*\(|getDeclared(?:Field|Method)", text):
                errors.append(f"Forbidden reflection: {source.relative_to(ROOT)}")
            for match in re.finditer(r'Component\.translatable\("([^"]+)"(\s*\+)?', text):
                key = match.group(1)
                if match.group(2) and key.endswith('.') and any(name.startswith(key) for name in languages['en_us']):
                    continue
                if key.startswith(("govnoshevanie2.", "entity.govnoshevanie2.", "item.govnoshevanie2.", "block.govnoshevanie2.")) and key not in languages["en_us"]:
                    errors.append(f"Missing translation: {key}")
        hosts_path = "data/govnoshevanie2/tags/block/serenotenous_ore_hosts.json"
        hosts = json.loads(archive.read(hosts_path))["values"]
        expected = {"minecraft:" + block for block in
                    ("stone", "deepslate", "granite", "diorite", "andesite", "tuff")}
        if not expected.issubset(hosts):
            errors.append("Ore host tag omits an existing generation substrate")
        if any(name.startswith(("assets/serenoteny/", "data/serenoteny/", "dev/serenoteny/")) for name in names):
            errors.append("Old namespace content remains packaged")
        validate_post_graphs(archive, names, errors)
        validate_mixins(archive, names, errors)
        for name in sorted(n for n in names if n.startswith("assets/govnoshevanie2/models/") and n.endswith(".json")):
            for element in json.loads(archive.read(name)).get("elements", []):
                for face in element.get("faces", {}).values():
                    if any(not 0 <= coordinate <= 16 for coordinate in face.get("uv", [])):
                        errors.append(f"Model UV escapes its atlas sprite: {name}")
        for event, config in json.loads(archive.read("assets/govnoshevanie2/sounds.json")).items():
            if config.get("subtitle") not in languages["en_us"]:
                errors.append(f"Missing sound subtitle: {event}")
            for sound in config["sounds"]:
                sound = {"name": sound} if isinstance(sound, str) else sound
                if sound.get("type", "file") == "file":
                    namespace, path = sound["name"].split(":", 1)
                    name = f"assets/{namespace}/sounds/{path}.ogg"
                    if name not in names or not archive.read(name).startswith(b"OggS"):
                        errors.append(f"Missing or invalid Ogg sound: {name}")
    if errors:
        for error in errors:
            print(f"FAIL: {error}")
        return 1
    print("ContentRulesTest PASS: JSON, models/UVs, textures, animations, sounds, translations, post targets/uniforms, 26.3 mixin descriptors, namespace, host tag, no reflection.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
