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

# Obtainable custom ingredients without a native recipe-book entry of their
# own. These are discovery goals; internal carriers and debug items stay out.
MATERIAL_DISCOVERIES = {
    "serenotenous_shard": "reacting_spyglass",
    "unreachable_gem": "reacting_spyglass",
    **{item: "phantom_pickaxe" for item in ("sun_block", "moon_block", "air_block",
        "day_sky_block", "night_sky_block", "end_sky_block", "brain_block")},
}

PARENTS = {
    "nexus_key": "drop_eternal_source",
    "nexus_artifact": "nexus_first_entry",
    "artifact_bag": "nexus_artifact",
    "mechanical_conveyor": "mechanism_heart",
    "packager": "root",
    "conveyor_crossing": "mechanical_conveyor",
    "conveyor_router": "mechanical_conveyor",
    "conveyor_sorter": "mechanical_conveyor",
    "inverted_conveyor_sorter": "conveyor_sorter",
    "miner_core": "mechanism_heart",
    "living_drill": "living_serenotenous_crystal",
    "phantom_miner_core": "miner_core",
    "sky_block": "material_day_sky_block",
    "cartographic_scanner": "mechanism_heart",
    "voltmeter": "mechanism_heart",
    "laser_exchanger": "mechanism_heart",
    "linked_barrel": "laser_exchanger",
    "steel_furnace": "mechanism_heart",
    "steel_ingot": "steel_furnace",
    "steel_block_from_ingots": "steel_ingot",
    "steel_ingot_from_block": "steel_block_from_ingots",
    "circular_saw": "steel_block_from_ingots",
    "silicon_smelter": "book_lost_engineer_journal",
    "smart_mechanisms": "silicon_smelter",
    "microprocessor_factory": "smart_mechanisms",
    "processor_simple_chip": "microprocessor_factory",
    "processor_medium_board": "microprocessor_factory",
    "processor_excellent_microcircuit": "microprocessor_factory",
    "processor_instant_mainframe": "microprocessor_factory",
    "processor_silicon_ball": "silicon_smelter",
    "electric_lamp": "processor_simple_chip",
    "dimensional_vulnerability_sensor": "processor_instant_mainframe",
    "tracking_bug": "processor_simple_chip",
    "surveillance_camera": "processor_medium_board",
    "life_factor_masker": "processor_excellent_microcircuit",
    "armor_configurator": "processor_excellent_microcircuit",
    "advanced_helmet": "processor_excellent_microcircuit",
    "advanced_chestplate": "processor_excellent_microcircuit",
    "advanced_leggings": "processor_excellent_microcircuit",
    "advanced_boots": "processor_excellent_microcircuit",
    "unloading_frame": "hopper_enhancer",
    "redstone_receiver": "redstone_transmitter",
    "slow_unloading_frame": "root",
    "blood_wand": "drop_crimson_heart",
    "resonator": "drop_crimson_heart",
    "reacting_spyglass": "drop_transforming_lens",
    "goodwill_scepter": "living_serenotenous_crystal",
    "obscene_ball": "drop_drilling_suspension",
    "phantom_pickaxe": "drop_phantom_ender_pearl",
    "drop_fimoz": "drop_ronin_katana",
    "drop_phantom_ender_pearl": "root",
    "living_serenotenous_crystal": "material_serenotenous_shard",
    **{"drop_" + item: "dimensional_vulnerability_sensor" for item in
       ("bedrock_chocolate", "distorted_eye", "squirtularity", "eternal_source")},
}

BOOK_DISCOVERIES = {
    "engineer_notes": "root",
    "necromancer_notes": "root",
    "alchemist_journal": "root",
    "lost_engineer_journal": "resonator",
}
EXTRA_DISCOVERIES = {
    "dragon_chestplate": "root",
    "entity_tracking_card": "tracking_bug",
    "basic_microprocessor_development": "book_lost_engineer_journal",
    "advanced_microprocessor_development": "discovery_basic_microprocessor_development",
    "librarian_journal": "book_alchemist_journal",
    "platinum_deposits_map": "discovery_librarian_journal",
    "librarian_journal_ii": "discovery_platinum_deposits_map",
    "magnetic_generator_instruction": "book_engineer_notes",
    "storm_safety_instruction": "book_engineer_notes",
    "explosion_generator_instruction": "discovery_magnetic_generator_instruction",
    "serenotenous_ore": "reacting_spyglass",
    "unreachable_shale": "reacting_spyglass",
}
PARENTS.update({
    **{"book_" + item: parent for item, parent in BOOK_DISCOVERIES.items()},
    **{"discovery_" + item: parent for item, parent in EXTRA_DISCOVERIES.items()},
    "mechanism_heart": "book_engineer_notes",
    "drop_crimson_heart": "book_necromancer_notes",
    "drop_transforming_lens": "book_alchemist_journal",
    "shoe_covers": "mechanism_heart",
    "drop_eternal_source": "drop_distorted_eye",
    "cartographer_bag": "root",
})



def catalog_groups(recipes):
    groups = {}
    for recipe in sorted(recipes):
        if recipe in {"fimoz_dyed", "steel_ingot_from_block", "serenotenous_ore_blasting",
                      "serenotenous_ore_smelting", "serenotenous_orb_from_shards"}:
            continue
        family = ("conveyor_sorter" if recipe == "conveyor_sorter_from_inverted" else
                  "pencil" if "_pencil" in recipe else
                  "voltmeter" if recipe.endswith("_voltmeter") else recipe)
        groups.setdefault(family, []).append(recipe)
    return groups


def parent_for(entry):
    if entry in PARENTS:
        return PARENTS[entry]
    if entry.startswith("steel_"):
        return "steel_ingot"
    return "root"
