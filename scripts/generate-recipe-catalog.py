#!/usr/bin/env python3
"""Generate visible catalog advancements from GV2 recipe and machine data."""
import argparse
import json
import re
import sys
import zipfile
from pathlib import Path
from recipe_catalog_rules import BOOK_DISCOVERIES, EXTRA_DISCOVERIES, DROPS, MATERIAL_DISCOVERIES, catalog_groups, parent_for

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / "src/main/resources/data/govnoshevanie2"
RECIPES = DATA / "recipe"
ADV = DATA / "advancement"
OUT = ADV / "recipe_catalog"
NS = "govnoshevanie2"
VANILLA_CLIENT = Path.home() / ".gradle/caches/fabric-loom/26.3/minecraft-client.jar"
CUSTOM_LANG = ROOT / "src/main/resources/assets/govnoshevanie2/lang/en_us.json"


def load(path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


def encoded(value):
    return (json.dumps(value, ensure_ascii=False, indent=2) + "\n").encode("utf-8")


def block_ids():
    result = set()
    for path in (ROOT / "src/main/java/dev/govnoshevanie2").glob("*.java"):
        result.update(re.findall(r'\bblock\s*\(\s*"([a-z0-9_]+)"', path.read_text(encoding="utf-8")))
    return result


def language_data():
    with zipfile.ZipFile(VANILLA_CLIENT) as client:
        language = json.loads(client.read("assets/minecraft/lang/en_us.json"))
    custom = json.loads(CUSTOM_LANG.read_text(encoding="utf-8-sig"))
    return language, custom


def translation(identifier, blocks, vanilla_language, custom_language):
    if identifier == f"{NS}:brain_block":
        return "advancements.govnoshevanie2.recipe_catalog.brain_block.title"
    if identifier == "#minecraft:dyes":
        return "advancements.govnoshevanie2.recipe_catalog.any_dye"
    namespace, name = identifier.split(":", 1) if ":" in identifier else ("minecraft", identifier)
    if namespace == "minecraft":
        block_key = f"block.minecraft.{name}"
        item_key = f"item.minecraft.{name}"
        key = block_key if block_key in vanilla_language else item_key
        if key not in vanilla_language:
            raise KeyError(f"missing Minecraft 26.3 en_us key for {identifier}")
        return key
    else:
        block_key = f"block.{namespace}.{name}"
        item_key = f"item.{namespace}.{name}"
        if namespace == NS and name in blocks and block_key in custom_language:
            return block_key
        if item_key in custom_language:
            return item_key
        if block_key in custom_language:
            return block_key
        raise KeyError(f"missing custom en_us item/block key for {identifier}")


def result_id(recipe):
    if recipe.get("type") == "govnoshevanie2:nexus_artifact":
        return "govnoshevanie2:nexus_artifact"
    value = recipe.get("result")
    if isinstance(value, str):
        return value if ":" in value else f"minecraft:{value}"
    if isinstance(value, dict):
        value = value.get("id", value.get("item"))
        if value:
            return value if ":" in value else f"minecraft:{value}"
    value = recipe.get("output")
    if isinstance(value, dict):
        value = value.get("id", value.get("item"))
        if value:
            return value if ":" in value else f"minecraft:{value}"
    return None


def factory_products():
    products = {}
    for path in sorted((DATA / "factory_recipe").glob("*.json")):
        recipe = load(path)
        output = result_id(recipe)
        machine = recipe.get("machine")
        if output and machine and output.startswith(f"{NS}:"):
            products[output.split(":", 1)[1]] = machine
    return products


def items(value):
    if isinstance(value, str):
        return [value]
    if isinstance(value, list):
        return [x for part in value for x in items(part)]
    if isinstance(value, dict):
        for key in ("items", "item", "tag"):
            if isinstance(value.get(key), str):
                return [value[key]]
            if isinstance(value.get(key), list):
                return value[key]
    return []


def sources_for(ids):
    sources = {recipe: [] for recipe in ids}
    for path in ADV.rglob("*.json"):
        if OUT in path.parents:
            continue
        data = load(path)
        rewards = {x.split(":", 1)[-1] for x in data.get("rewards", {}).get("recipes", [])}
        criteria = data.get("criteria", {})
        for recipe in ids & rewards:
            sources[recipe].append((criteria, data.get("requirements", [[x] for x in criteria])))
    trades = {recipe: [] for recipe in ids}
    for path in (DATA / "villager_trade/lost_engineer").glob("level_*/*.json"):
        match = re.search(r"level_(\d+)", path.parent.name)
        if match:
            for recipe in load(path).get("gives", {}).get("components", {}).get("minecraft:recipes", []):
                name = recipe.split(":", 1)[-1]
                if name in trades:
                    trades[name].append(("engineer", match.group(1)))
    smith_books = ["mechanism_heart", "miner_core", "cartographic_scanner", "mechanical_conveyor",
                   "laser_exchanger", "steel_furnace", "circular_saw"]
    woods = ["oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry",
             "pale_oak", "bamboo", "crimson", "warped", "poplar"]
    smith_books.extend(f"{wood}_voltmeter" for wood in woods)
    for recipe in smith_books:
        if recipe in trades:
            trades[recipe].append(("smith", ""))
    return sources, trades


def trans(key, *values):
    result = {"translate": f"advancements.govnoshevanie2.recipe_catalog.unlock.{key}"}
    if values:
        result["with"] = list(values)
    return result


def fold(key, values):
    values = list(values)
    if not values:
        return None
    result = values[0]
    for value in values[1:]:
        result = trans(key, result, value)
    return result


def inventory_route(criteria, requirements, blocks, vanilla_language, custom_language):
    groups = []
    tick_seen = False
    for group in requirements:
        choices = []
        for criterion_name in group:
            criterion = criteria.get(criterion_name, {})
            trigger = criterion.get("trigger")
            if trigger == "minecraft:tick":
                tick_seen = True
                continue
            if trigger != "minecraft:inventory_changed":
                continue
            # Predicates and criteria in one requirements row are alternatives.
            for predicate in criterion.get("conditions", {}).get("items", []):
                choices.extend(items(predicate))
        choices = list(dict.fromkeys(choices))
        if choices:
            groups.append(fold("or", [{"translate": translation(value, blocks, vanilla_language, custom_language)} for value in choices]))
    if not groups and tick_seen:
        return trans("immediate")
    if not groups:
        return None
    return trans("obtain", fold("and", groups))


def fallback_ingredients(recipe, blocks, vanilla_language, custom_language):
    values = []
    if "key" in recipe:
        for value in recipe["key"].values():
            values.extend(items(value))
    for value in recipe.get("ingredients", []):
        values.extend(items(value))
    for field in ("input", "reagent"):
        if field in recipe:
            values.extend(items(recipe[field]))
    values = list(dict.fromkeys(values))
    if values:
        return trans("obtain", fold("and", [{"translate": translation(value, blocks, vanilla_language, custom_language)} for value in values]))
    return None


def description(recipe_id, recipe, sources, trades, blocks, vanilla_language, custom_language):
    if recipe_id in ("nexus_artifact", "artifact_bag"):
        return {"translate": f"advancement.govnoshevanie2.{recipe_id}.description"}
    alternatives = []
    for criteria, requirements in sources[recipe_id]:
        route = inventory_route(criteria, requirements, blocks, vanilla_language, custom_language)
        if route is not None and route not in alternatives:
            alternatives.append(route)
    for role, level in trades[recipe_id]:
        if role == "engineer":
            value = {"translate": "advancements.govnoshevanie2.recipe_catalog.unlock.buy_engineer",
                     "with": [{"text": level}]}
        else:
            value = {"translate": "advancements.govnoshevanie2.recipe_catalog.unlock.buy_smith"}
        if value not in alternatives:
            alternatives.append(value)
    if not alternatives:
        if recipe.get("type") == "minecraft:brewing":
            return trans("immediate")
        value = fallback_ingredients(recipe, blocks, vanilla_language, custom_language)
        return value
    if len(alternatives) == 1:
        return alternatives[0]
    return fold("or", alternatives)


def generate():
    ids = sorted(path.stem for path in RECIPES.glob("*.json"))
    blocks = block_ids()
    vanilla_language, custom_language = language_data()
    sources, trades = sources_for(set(ids))
    result = {}
    root = {
        "display": {"background": "minecraft:gui/advancements/backgrounds/stone",
                    "icon": {"id": "minecraft:crafting_table"},
                    "title": {"translate": "advancements.govnoshevanie2.recipe_catalog.root.title"},
                    "description": {"translate": "advancements.govnoshevanie2.recipe_catalog.root.description"},
                    "frame": "task", "show_toast": False, "announce_to_chat": False, "hidden": False},
        "criteria": {"tick": {"trigger": "minecraft:tick"}}, "requirements": [["tick"]]
    }
    result[OUT / "root.json"] = encoded(root)
    unknown = []
    groups = catalog_groups(ids)
    for entry_id, family in groups.items():
        recipe_id = "red_pencil" if entry_id == "pencil" else "oak_voltmeter" if entry_id == "voltmeter" else family[0]
        recipe = load(RECIPES / f"{recipe_id}.json")
        output = result_id(recipe)
        if not output:
            unknown.append(f"{recipe_id}: missing result item")
            continue
        hint = description(recipe_id, recipe, sources, trades, blocks, vanilla_language, custom_language)
        if hint is None:
            unknown.append(f"{recipe_id}: no inferable unlock route")
            hint = {"translate": "advancements.govnoshevanie2.recipe_catalog.unlock.immediate"}
        title = {"translate": translation(output, blocks, vanilla_language, custom_language)}
        if entry_id == "pencil":
            title = {"translate": "advancements.govnoshevanie2.recipe_catalog.pencil.title"}
            hint = trans("obtain", trans("or", {"translate": "advancements.govnoshevanie2.recipe_catalog.any_dye"},
                                       {"translate": "block.minecraft.calcite"}))
        elif entry_id == "voltmeter":
            title = {"translate": "item.govnoshevanie2.voltmeter"}
        elif entry_id == "nexus_key":
            hint = {"translate": "advancement.govnoshevanie2.nexus_key.description"}
        parent = parent_for(entry_id)
        value = {
            "parent": f"{NS}:recipe_catalog/{parent}",
            "display": {"icon": {"id": output}, "title": title,
                        "description": hint, "frame": "task", "show_toast": False,
                        "announce_to_chat": False, "hidden": False},
            "criteria": {"learned": {"trigger": "minecraft:tick" if recipe.get("type") == "minecraft:brewing"
                                       else "minecraft:recipe_unlocked",
                                       **({} if recipe.get("type") == "minecraft:brewing" else
                                          {"conditions": {"recipes": [f"{NS}:{name}" for name in family]}})}},
            "requirements": [["learned"]]
        }
        if entry_id == "nexus_key":
            value["display"].pop("frame")
        result[OUT / f"{entry_id}.json"] = encoded(value)
    # Keep one visible Serenotenous Orb discovery for all three native ways
    # to obtain it. The prior recipe node IDs remain as display-less aliases
    # so existing advancement progress is preserved across the regrouping.
    orb_recipes = [name for name in ("serenotenous_ore_blasting", "serenotenous_ore_smelting",
                                     "serenotenous_orb_from_shards") if name in ids]
    if orb_recipes:
        item = "serenotenous_orb"
        result[OUT / "living_serenotenous_crystal.json"] = encoded({
            "parent": f"{NS}:recipe_catalog/{parent_for('living_serenotenous_crystal')}",
            "display": {"icon": {"id": f"{NS}:{item}"},
                        "title": {"translate": translation(f"{NS}:{item}", blocks, vanilla_language, custom_language)},
                        "description": {"translate": "advancements.govnoshevanie2.recipe_catalog.unlock.obtain",
                                        "with": [{"translate": translation(f"{NS}:{item}", blocks, vanilla_language, custom_language)}]},
                        "frame": "task", "show_toast": False, "announce_to_chat": False, "hidden": False},
            "criteria": {
                "obtained": {"trigger": "minecraft:inventory_changed",
                             "conditions": {"items": [{"items": f"{NS}:{item}"}]}},
                "crafted": {"trigger": "minecraft:recipe_unlocked",
                            "conditions": {"recipes": [f"{NS}:{name}" for name in orb_recipes]}},
            },
            "requirements": [["obtained", "crafted"]],
        })
        for recipe in orb_recipes:
            result[OUT / f"{recipe}.json"] = encoded({
                "criteria": {"learned": {"trigger": "minecraft:recipe_unlocked",
                                           "conditions": {"recipes": [f"{NS}:{recipe}"]}}},
                "requirements": [["learned"]],
            })
    # Machine-produced materials have no recipe-book unlock; discovering the
    # actual product gives them a visible, backfillable inventory criterion.
    for item, parent in factory_products().items():
        item_id = f"{NS}:{item}"
        entry_id = "steel_ingot" if item == "steel_ingot" else f"processor_{item}"
        criteria = {"obtained": {"trigger": "minecraft:inventory_changed",
                                  "conditions": {"items": [{"items": item_id}]}}}
        requirements = [["obtained"]]
        if item == "steel_ingot" and "steel_ingot_from_block" in ids:
            criteria["crafted"] = {"trigger": "minecraft:recipe_unlocked",
                                    "conditions": {"recipes": [f"{NS}:steel_ingot_from_block"]}}
            requirements = [["obtained", "crafted"]]
            result[OUT / "steel_ingot_from_block.json"] = encoded({
                "criteria": {"learned": {"trigger": "minecraft:recipe_unlocked",
                                           "conditions": {"recipes": [f"{NS}:steel_ingot_from_block"]}}},
                "requirements": [["learned"]],
            })
        result[OUT / f"{entry_id}.json"] = encoded({
            "parent": f"{NS}:recipe_catalog/{parent}",
            "display": {"icon": {"id": item_id},
                        "title": {"translate": translation(item_id, blocks, vanilla_language, custom_language)},
                        "description": {"translate": "advancements.govnoshevanie2.recipe_catalog.unlock.obtain",
                                        "with": [{"translate": translation(item_id, blocks, vanilla_language, custom_language)}]},
                        "frame": "task", "show_toast": False, "announce_to_chat": False, "hidden": False},
            "criteria": criteria,
            "requirements": requirements,
        })
    for item, parent in MATERIAL_DISCOVERIES.items():
        item_id = f"{NS}:{item}"
        title = {"translate": translation(item_id, blocks, vanilla_language, custom_language)}
        result[OUT / f"material_{item}.json"] = encoded({
            "parent": f"{NS}:recipe_catalog/{parent}",
            "display": {"icon": {"id": item_id}, "title": title,
                        "description": {"translate": "advancements.govnoshevanie2.recipe_catalog.unlock.obtain",
                                        "with": [title]},
                        "frame": "task", "show_toast": False, "announce_to_chat": False, "hidden": False},
            "criteria": {"obtained": {"trigger": "minecraft:inventory_changed",
                                        "conditions": {"items": [{"items": item_id}]}}},
            "requirements": [["obtained"]],
        })
    for item, mob in DROPS.items():
        entry_id = "drop_" + item
        hint = ({"translate": "advancements.govnoshevanie2.recipe_catalog.drop.phantom_pearl"} if mob is None else
                {"translate": "advancements.govnoshevanie2.recipe_catalog.drop.source",
                 "with": [{"translate": f"entity.{NS}.{mob}"}]})
        result[OUT / f"{entry_id}.json"] = encoded({
            "parent": f"{NS}:recipe_catalog/{parent_for(entry_id)}",
            "display": {"icon": {"id": f"{NS}:{item}"},
                        "title": {"translate": translation(f"{NS}:{item}", blocks, vanilla_language, custom_language)},
                        "description": hint, "frame": "task", "show_toast": False,
                        "announce_to_chat": False, "hidden": False},
            "criteria": {"obtained": {"trigger": "minecraft:inventory_changed",
                                      "conditions": {"items": [{"items": f"{NS}:{item}"}]}}},
            "requirements": [["obtained"]],
        })
    result[OUT / "nexus_first_entry.json"] = encoded({
        "parent": f"{NS}:recipe_catalog/nexus_key",
        "display": {"icon": {"id": f"{NS}:nexus_key"},
                    "title": {"translate": "advancements.govnoshevanie2.recipe_catalog.nexus_first_entry.title"},
                    "description": {"translate": "advancements.govnoshevanie2.recipe_catalog.nexus_first_entry.description"},
                    "frame": "goal", "show_toast": False, "announce_to_chat": False, "hidden": False},
        "criteria": {"entered_nexus": {"trigger": "minecraft:impossible"}},
        "requirements": [["entered_nexus"]],
    })
    # Dyeing a Fimoz and looting one share a single visible discovery node.
    fimoz = result.get(OUT / "drop_fimoz.json")
    if fimoz:
        value = json.loads(fimoz)
        value["criteria"]["crafted"] = {"trigger": "minecraft:recipe_unlocked",
                                          "conditions": {"recipes": [f"{NS}:fimoz_dyed"]}}
        value["requirements"] = [["obtained", "crafted"]]
        result[OUT / "drop_fimoz.json"] = encoded(value)
        result[OUT / "fimoz_dyed.json"] = encoded({
            "criteria": {"learned": {"trigger": "minecraft:recipe_unlocked",
                                       "conditions": {"recipes": [f"{NS}:fimoz_dyed"]}}},
            "requirements": [["learned"]],
        })
    for item in [*BOOK_DISCOVERIES, *EXTRA_DISCOVERIES, "cartographer_bag"]:
        entry = ("book_" + item if item in BOOK_DISCOVERIES else
                 "discovery_" + item if item in EXTRA_DISCOVERIES else item)
        result[OUT / f"{entry}.json"] = encoded({
            "parent": f"{NS}:recipe_catalog/{parent_for(entry)}",
            "display": {"icon": {"id": f"{NS}:{item}"},
                        "title": {"translate": translation(f"{NS}:{item}", blocks, vanilla_language, custom_language)},
                        "description": {"translate": f"advancements.{NS}.recipe_catalog.find.{item}"},
                        "frame": "task", "show_toast": False, "announce_to_chat": False, "hidden": False},
            "criteria": {"obtained": {"trigger": "minecraft:inventory_changed",
                                      "conditions": {"items": [{"items": f"{NS}:{item}"}]}}},
            "requirements": [["obtained"]],
        })
    # Possessing a catalogue item is an alternative to knowing its recipe.
    # No recipe rewards: acquiring a trophy must not unlock an unrelated craft.
    for path, raw in list(result.items()):
        node = json.loads(raw)
        icon = node.get("display", {}).get("icon", {}).get("id", "")
        if path.stem == "nexus_first_entry" or not icon.startswith(f"{NS}:"):
            continue
        criterion = {"trigger": "minecraft:inventory_changed",
                     "conditions": {"items": [{"items": icon}]}}
        if criterion not in node["criteria"].values():
            node["criteria"]["inventory_item"] = criterion
            for group in node["requirements"]:
                group.append("inventory_item")
        result[path] = encoded(node)
    for path, raw in result.items():
        node = json.loads(raw)
        seen = {path.stem}
        while "parent" in node:
            parent = node["parent"].rsplit("/", 1)[-1]
            if parent in seen or OUT / f"{parent}.json" not in result:
                raise ValueError(f"Invalid catalogue parent chain at {path.stem}: {parent}")
            seen.add(parent)
            node = json.loads(result[OUT / f"{parent}.json"])
    return result, unknown, len(ids)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--check", action="store_true", help="compare output without writing")
    args = parser.parse_args()
    generated, unknown, count = generate()
    obsolete = sorted(set(OUT.glob("*.json")) - set(generated))
    if args.check and obsolete:
        print("obsolete catalog entries:\n" + "\n".join(str(p.relative_to(ROOT)) for p in obsolete), file=sys.stderr)
        return 1
    if not args.check:
        for path in obsolete:
            if path.parent != OUT or path.suffix != ".json":
                raise ValueError("Invalid generated catalogue cleanup path")
            path.unlink()
    if args.check and unknown:
        print("unresolved unlock metadata:\n" + "\n".join(unknown), file=sys.stderr)
        return 2
    stale = []
    for path, content in generated.items():
        if args.check:
            if not path.exists() or path.read_bytes() != content:
                stale.append(str(path.relative_to(ROOT)))
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(content)
    if stale:
        print("stale/missing generated files:\n" + "\n".join(stale), file=sys.stderr)
        return 1
    print(f"{'checked' if args.check else 'generated'} {len(generated)} catalog advancements from {count} recipes")
    if unknown:
        print("unresolved unlock metadata:\n" + "\n".join(unknown), file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
