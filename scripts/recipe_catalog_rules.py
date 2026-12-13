"""Shared recipe families and progression parents for the discovery catalogue."""

DROPS = {
    "transforming_lens": "phaseleon_zombie",
    "crimson_heart": "crimson_wither_skeleton",
    "drilling_suspension": "resonant_creeper",
    "phantom_ender_pearl": None,
    "fimoz": "ronin",
    "ronin_katana": "ronin",
    "bedrock_chocolate": "bedrock_zombified_piglin",
    "distorted_eye": "inverman",
    "squirtularity": "darkst",
    "eternal_source": "hell_tower",
}

PARENTS = {
    "mechanical_conveyor": "mechanism_heart",
    "conveyor_crossing": "mechanical_conveyor",
    "conveyor_router": "mechanical_conveyor",
    "miner_core": "mechanism_heart",
    "living_drill": "miner_core",
    "phantom_miner_core": "miner_core",
    "cartographic_scanner": "mechanism_heart",
    "voltmeter": "mechanism_heart",
    "laser_exchanger": "mechanism_heart",
    "linked_barrel": "laser_exchanger",
    "steel_furnace": "mechanism_heart",
    "steel_block_from_ingots": "steel_furnace",
    "steel_ingot_from_block": "steel_block_from_ingots",
    "circular_saw": "steel_furnace",
    "silicon_smelter": "steel_furnace",
    "smart_mechanisms": "silicon_smelter",
    "microprocessor_factory": "smart_mechanisms",
    "electric_lamp": "microprocessor_factory",
    "tracking_bug": "microprocessor_factory",
    "surveillance_camera": "tracking_bug",
    "life_factor_masker": "microprocessor_factory",
    "armor_configurator": "microprocessor_factory",
    "dimensional_vulnerability_sensor": "microprocessor_factory",
    "advanced_helmet": "steel_helmet",
    "advanced_chestplate": "steel_chestplate",
    "advanced_leggings": "steel_leggings",
    "advanced_boots": "steel_boots",
    "unloading_frame": "hopper_enhancer",
    "blood_wand": "drop_crimson_heart",
    "resonator": "drop_crimson_heart",
    "reacting_spyglass": "drop_transforming_lens",
    "goodwill_scepter": "drop_transforming_lens",
    "obscene_ball": "drop_drilling_suspension",
    "phantom_pickaxe": "drop_phantom_ender_pearl",
    "fimoz_dyed": "drop_fimoz",
    **{"drop_" + item: "dimensional_vulnerability_sensor" for item in
       ("bedrock_chocolate", "distorted_eye", "squirtularity", "eternal_source")},
}


def catalog_groups(recipes):
    groups = {}
    for recipe in sorted(recipes):
        family = ("pencil" if "_pencil" in recipe else
                  "voltmeter" if recipe.endswith("_voltmeter") else recipe)
        groups.setdefault(family, []).append(recipe)
    return groups


def parent_for(entry):
    if entry in PARENTS:
        return PARENTS[entry]
    if entry.startswith("steel_"):
        return "steel_furnace"
    return "root"
