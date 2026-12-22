package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import eu.pb4.polymer.core.api.other.PolymerSoundEvent;
import eu.pb4.polymer.soundpatcher.api.SoundPatcher;
import eu.pb4.polymer.core.api.block.PolymerBlockUtils;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.equipment.ArmorType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import java.util.function.Function;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import java.util.List;
import java.util.Set;

/** Register new daily content here; all visual/network conversion stays in reusable types. */
public final class Content {
    public static final net.minecraft.core.component.DataComponentType<NexusAbility> NEXUS_ABILITY =
            component("nexus_ability", NexusAbility.CODEC);
    public static final com.mojang.serialization.MapCodec<NexusArtifactLootFunction> NEXUS_ARTIFACT_FUNCTION =
            lootFunction("nexus_artifact", NexusArtifactLootFunction.CODEC);
    public static final ResourceKey<net.minecraft.world.item.enchantment.Enchantment> MAGIC_PROTECTION =
            ResourceKey.create(Registries.ENCHANTMENT, Govnoshevanie2.id("magic_protection"));
    public static final ResourceKey<net.minecraft.world.item.enchantment.Enchantment> MACHINEGUN =
            ResourceKey.create(Registries.ENCHANTMENT, Govnoshevanie2.id("machinegun"));
    public static final Block ORE = block("serenotenous_ore",
            p -> new TexturedBlock(p.randomTicks(), "serenotenous_ore", OreMovement.HOST_BLOCKS, "serenotenous_ore_reacting"));
    public static final Item ORE_ITEM = blockItem("serenotenous_ore", ORE);
    public static final Block UNREACHABLE_SHALE = block("unreachable_shale",
            p -> new UnreachableShaleBlock(p.strength(4.5F, 3.0F).requiresCorrectToolForDrops()));
    public static final Item UNREACHABLE_SHALE_ITEM = blockItem("unreachable_shale", UNREACHABLE_SHALE);
    public static final Item UNREACHABLE_GEM = item("unreachable_gem", p -> new SimplePolymerItem(
            withDescriptions(p, "item.govnoshevanie2.unreachable_gem.description"), Items.AMETHYST_SHARD, true));
    public static final Item DRAGON_CHESTPLATE = item("dragon_chestplate", p -> new DragonChestplate(
            withDescriptions(p.humanoidArmor(DragonChestplate.ARMOR, ArmorType.CHESTPLATE)
                    .repairable(UNREACHABLE_GEM).stacksTo(1), "item.govnoshevanie2.dragon_chestplate.description",
                    "item.govnoshevanie2.dragon_chestplate.description.2",
                    "item.govnoshevanie2.dragon_chestplate.description.3")));
    public static final Item SHARD = simpleItem("serenotenous_shard");
    public static final Item SQUIRTULARITY = material("squirtularity");
    public static final Item DISTORTED_EYE = material("distorted_eye");
    public static final Item ETERNAL_SOURCE = material("eternal_source");
    public static final Item NEXUS_KEY = item("nexus_key", NexusKeyItem::new);
    public static final net.minecraft.world.item.crafting.RecipeSerializer<ArtifactRecipe> ARTIFACT_RECIPE =
            recipeSerializer("nexus_artifact", ArtifactRecipe.SERIALIZER);
    public static final Item NEXUS_ARTIFACT = item("nexus_artifact", NexusArtifactItem::new);
    public static final Item ARTIFACT_BAG = item("artifact_bag", p -> new ArtifactBagItem(withDescriptions(p,
            "item.govnoshevanie2.artifact_bag.description", "item.govnoshevanie2.artifact_bag.description.2")));
    public static final Item NEXUS_KEY_INSERTED = simpleItem("nexus_key_inserted");
    public static final Item NEXUS_PORTAL_SURFACE = item("nexus_portal_surface",NexusPortalMaterialItem::new);
    public static final Block NEXUS_PORTAL_FRAME = block("nexus_portal_frame", Blocks.END_PORTAL_FRAME, NexusPortalFrameBlock::new);
    public static final Item BEDROCK_CHOCOLATE = item("bedrock_chocolate", p -> new BedrockChocolateItem(
            withDescriptions(p.stacksTo(64), "item.govnoshevanie2.bedrock_chocolate.description",
                    "item.govnoshevanie2.bedrock_chocolate.description.2")));
    public static final net.minecraft.core.component.DataComponentType<Boolean> SHOE_COVERS_WORN = component("shoe_covers_worn", com.mojang.serialization.Codec.BOOL);
    public static final Item SHOE_COVERS = item("shoe_covers", ShoeCoversItem::new);
    public static final Item RONIN_KATANA = item("ronin_katana", RoninKatanaItem::new);
    public static final Item TRACKING_BUG = item("tracking_bug", p -> new SimplePolymerItem(withDescriptions(p,
            "item.govnoshevanie2.tracking_bug.description", "item.govnoshevanie2.tracking_bug.description.2",
            "item.govnoshevanie2.tracking_bug.description.3"), Items.SPIDER_EYE, true));
    public static final Item SURVEILLANCE_CAMERA = item("surveillance_camera", p -> new SurveillanceCameraItem(withDescriptions(p,
            "item.govnoshevanie2.surveillance_camera.description", "item.govnoshevanie2.surveillance_camera.description.2")));
    public static final Item ENTITY_TRACKING_CARD = item("entity_tracking_card", p -> new EntityTrackingCardItem(withDescriptions(p,
            "item.govnoshevanie2.entity_tracking_card.description", "item.govnoshevanie2.entity_tracking_card.description.2",
            "item.govnoshevanie2.entity_tracking_card.description.3")));
    public static final java.util.Map<net.minecraft.world.item.DyeColor, Item> PENCILS = PencilItem.registerItems();
    public static final Item CARTOGRAPHER_BAG = item("cartographer_bag", p -> new CartographerBagItem(withDescriptions(p,
            "item.govnoshevanie2.cartographer_bag.description", "item.govnoshevanie2.cartographer_bag.description.2",
            "item.govnoshevanie2.cartographer_bag.description.3", "item.govnoshevanie2.cartographer_bag.description.7",
            "item.govnoshevanie2.cartographer_bag.description.4", "item.govnoshevanie2.cartographer_bag.description.8",
            "item.govnoshevanie2.cartographer_bag.description.5", "item.govnoshevanie2.cartographer_bag.description.6",
            "item.govnoshevanie2.cartographer_bag.description.9")));
    public static final Item ORB = simpleItem("serenotenous_orb");
    public static final Item STEEL_INGOT = item("steel_ingot", p -> new SimplePolymerItem(
            withDescriptions(p, "item.govnoshevanie2.steel_ingot.description"), Items.IRON_INGOT, true));
    public static final Item SILICON_BALL = material("silicon_ball");
    public static final Item SIMPLE_CHIP = material("simple_chip");
    public static final Item MEDIUM_BOARD = material("medium_board");
    public static final Item EXCELLENT_MICROCIRCUIT = material("excellent_microcircuit");
    public static final Item LIFE_FACTOR_MASKER = item("life_factor_masker", p -> new SimplePolymerItem(
            withDescriptions(p, "item.govnoshevanie2.life_factor_masker.description",
                    "item.govnoshevanie2.life_factor_masker.description.2",
                    "item.govnoshevanie2.life_factor_masker.description.3"), Items.ECHO_SHARD, true));
    public static final Item INSTANT_MAINFRAME = material("instant_mainframe");
    public static final Item LOST_ENGINEER_JOURNAL = item("lost_engineer_journal", p -> new StoryBookItem("lost_engineer", StoryBooks.properties(p,"lost_engineer")));
    public static final Item BASIC_MICROPROCESSOR_DEVELOPMENT = item("basic_microprocessor_development", p -> new StoryBookItem("basic_microprocessor", StoryBooks.properties(p,"basic_microprocessor")));
    public static final Item ADVANCED_MICROPROCESSOR_DEVELOPMENT = item("advanced_microprocessor_development", p -> new StoryBookItem("advanced_microprocessor", StoryBooks.properties(p,"advanced_microprocessor")));
    public static final java.util.Map<String, Item> STEEL_EQUIPMENT = SteelEquipment.registerItems();
    public static final net.minecraft.core.component.DataComponentType<AdvancedArmor.Settings> ADVANCED_ARMOR_SETTINGS = component("advanced_armor_settings",AdvancedArmor.Settings.CODEC);
    public static final java.util.Map<net.minecraft.world.entity.EquipmentSlot,Item> ADVANCED_ARMOR = AdvancedArmor.registerItems();
    public static final Item ARMOR_CONFIGURATOR = item("armor_configurator",p->new ArmorConfigurator(Content.withDescriptions(p,"item.govnoshevanie2.armor_configurator.description")));

    public static final Item UNLOADING_FRAME_ARROW = simpleItem("unloading_frame_arrow");
    public static final Item UNLOADING_FRAME = item("unloading_frame", p -> new UnloadingFrameItem(withDescriptions(p,
            "item.govnoshevanie2.unloading_frame.description", "item.govnoshevanie2.unloading_frame.description.2",
            "item.govnoshevanie2.unloading_frame.description.3")));
    public static final Item SLOW_UNLOADING_FRAME = item("slow_unloading_frame", p -> new SlowUnloadingFrameItem(withDescriptions(p,
            "item.govnoshevanie2.slow_unloading_frame.description", "item.govnoshevanie2.slow_unloading_frame.description.2",
            "item.govnoshevanie2.slow_unloading_frame.description.3")));
    public static final Item HOPPER_ENHANCER = item("hopper_enhancer", p -> new HopperEnhancerItem(withDescriptions(p,
            "item.govnoshevanie2.hopper_enhancer.description")));
    public static final Item CRIMSON_HEART = item("crimson_heart", p ->
            new SimplePolymerItem(described(p, "crimson_heart"), Items.AMETHYST_SHARD, true));
    public static final Item FIMOZ = item("fimoz", p -> new FimozItem(withDescriptions(p,
            "item.govnoshevanie2.fimoz.description", "item.govnoshevanie2.fimoz.description.2", "item.govnoshevanie2.fimoz.description.3")));
    public static final Item BLOOD_WAND = item("blood_wand", p -> new BloodWandItem(withDescriptions(p.durability(5000).enchantable(15),
            "item.govnoshevanie2.blood_wand.description", "item.govnoshevanie2.blood_wand.description.2",
            "item.govnoshevanie2.blood_wand.description.3", "item.govnoshevanie2.blood_wand.description.4",
            "item.govnoshevanie2.blood_wand.description.5", "item.govnoshevanie2.blood_wand.description.6")));
    public static final Item GOODWILL_SCEPTER = item("goodwill_scepter", p -> new GoodwillScepterItem(withYellowDescriptions(
            p.durability(250).enchantable(15), List.of("item.govnoshevanie2.goodwill_scepter.description",
                    "item.govnoshevanie2.goodwill_scepter.description.2", "item.govnoshevanie2.goodwill_scepter.description.3",
                    "item.govnoshevanie2.goodwill_scepter.description.4", "item.govnoshevanie2.goodwill_scepter.description.5"),
            "item.govnoshevanie2.goodwill_scepter.description.6", "item.govnoshevanie2.goodwill_scepter.description.7")));
    public static final Item RESONATOR = item("resonator", p -> new ResonatorItem(withDescriptions(p.durability(52).enchantable(15),
            "item.govnoshevanie2.resonator.description", "item.govnoshevanie2.resonator.description.2",
            "item.govnoshevanie2.resonator.description.3", "item.govnoshevanie2.resonator.description.4",
            "item.govnoshevanie2.resonator.description.5", "item.govnoshevanie2.resonator.description.6")));
    public static final Item PACKAGER = item("packager", p -> new PackagerItem(withDescriptions(p.stacksTo(1),
            "item.govnoshevanie2.packager.description", "item.govnoshevanie2.packager.description.2",
            "item.govnoshevanie2.packager.description.3")));
    public static final Item PHASE_ECHO = simpleItem("phaseleon_echo");
    // All six creeper parts reuse the existing server-only display-model carrier.
    public static final Item RESONANT_CREEPER_MODEL = PHASE_ECHO;
    public static final Item DRILLING_SUSPENSION = item("drilling_suspension", p -> new DrillingSuspensionItem(
            p.component(DataComponents.LORE, new ItemLore(List.of(
                    description("item.govnoshevanie2.drilling_suspension.action").copy().withStyle(ChatFormatting.YELLOW)
                            .append(description("item.govnoshevanie2.drilling_suspension.description")),
                    description("item.govnoshevanie2.drilling_suspension.brewing"))))));
    public static final Item OBSCENE_BALL = item("obscene_ball", p -> new ObsceneBallItem(described(p.stacksTo(64), "obscene_ball")));
    public static final Item TRANSFORMING_LENS = item("transforming_lens", p ->
            new SimplePolymerItem(described(p, "transforming_lens"), Items.AMETHYST_SHARD, true));
    public static final Item REACTING_SPYGLASS = item("reacting_spyglass", p ->
            new ReactingSpyglassItem(described(p.stacksTo(64), "reacting_spyglass")));
    public static final Item SCOPE_CONTROL = simpleItem("scope_control");
    public static final Item ALCHEMIST_JOURNAL = item("alchemist_journal", p ->
            new StoryBookItem("alchemist", StoryBooks.properties(p, "alchemist")));
    public static final Item LIBRARIAN_JOURNAL = item("librarian_journal", p ->
            new StoryBookItem("librarian", StoryBooks.properties(p, "librarian")));
    public static final Item ENGINEER_NOTES = item("engineer_notes", p ->
            new StoryBookItem("engineer", StoryBooks.properties(p, "engineer")));
    public static final Item NECROMANCER_NOTES = item("necromancer_notes", p ->
            new StoryBookItem("necromancer", StoryBooks.properties(p, "necromancer")));
    public static final Item LIBRARIAN_JOURNAL_II = item("librarian_journal_ii", p ->
            new StoryBookItem("librarian_ii", StoryBooks.properties(p, "librarian_ii")));
    public static final Item MAGNETIC_GENERATOR_INSTRUCTION = item("magnetic_generator_instruction", p ->
            new StoryMapItem(described(p.stacksTo(1), "magnetic_generator_instruction")));
    public static final Item STORM_SAFETY_INSTRUCTION = item("storm_safety_instruction", p ->
            new StoryMapItem(described(p.stacksTo(1), "storm_safety_instruction")));
    public static final Item EXPLOSION_GENERATOR_INSTRUCTION = item("explosion_generator_instruction", p ->
            new StoryMapItem(described(p.stacksTo(1), "explosion_generator_instruction")));
    public static final Item MINER_LASER = simpleItem("miner_laser");
    public static final Item PLATINUM_DEPOSITS_MAP = item("platinum_deposits_map", p ->
            new StoryMapItem(p.stacksTo(1)));
    public static final Item PHANTOM_ENDER_PEARL = item("phantom_ender_pearl", p -> new SimplePolymerItem(
            p.component(DataComponents.LORE, new ItemLore(List.of(
                    description("item.govnoshevanie2.phantom_ender_pearl.description"),
                    description("item.govnoshevanie2.phantom_ender_pearl.description.2")))),
            Items.AMETHYST_SHARD, true));
    public static final Block MECHANISM_HEART = block("mechanism_heart", p ->
            new TexturedBlock(p.sound(SoundType.COPPER), "mechanism_heart"));
    /** Packet-only stand-in: the vanilla client may push this state's lodestone model. */
    public static final Block PISTON_LODESTONE_VISUAL = block("piston_lodestone_visual", p ->
            new TexturedBlock(p, "piston_lodestone_visual"));
    public static final Item MECHANISM_HEART_ITEM = blockItem("mechanism_heart", MECHANISM_HEART,
            "block.govnoshevanie2.mechanism_heart.description", "block.govnoshevanie2.mechanism_heart.description.2",
            "block.govnoshevanie2.mechanism_heart.description.5", "block.govnoshevanie2.mechanism_heart.description.6");
    public static final Block MINER_CORE = block("miner_core", p -> new MinerCoreBlock(p.sound(SoundType.METAL)));
    public static final Block PHANTOM_MINER_CORE = block("phantom_miner_core", p -> new MinerCoreBlock(p.sound(SoundType.METAL), "phantom_miner_core"));
    public static final Block REDSTONE_RECEIVER = block("redstone_receiver", p -> new WirelessRedstoneBlock(
            p.strength(3.5F).sound(SoundType.STONE), true));
    public static final Item REDSTONE_RECEIVER_ITEM = blockItem("redstone_receiver", REDSTONE_RECEIVER,
            "block.govnoshevanie2.redstone_receiver.description", "block.govnoshevanie2.redstone_receiver.description.2");
    public static final Block REDSTONE_TRANSMITTER = block("redstone_transmitter", p -> new WirelessRedstoneBlock(
            p.strength(3.5F).sound(SoundType.STONE), false));
    public static final Item REDSTONE_TRANSMITTER_ITEM = blockItem("redstone_transmitter", REDSTONE_TRANSMITTER,
            "block.govnoshevanie2.redstone_transmitter.description", "block.govnoshevanie2.redstone_transmitter.description.2");
    public static final Block RAILWAY_CHARGER = block("railway_charger", p -> new RailwayChargerBlock(p.strength(3.5F).sound(SoundType.METAL)));
    public static final Item RAILWAY_CHARGER_ITEM = blockItem("railway_charger", RAILWAY_CHARGER,
            "block.govnoshevanie2.railway_charger.description", "block.govnoshevanie2.railway_charger.description.2");
    public static final Block STEEL_BLOCK = block("steel_block", p -> new TexturedBlock(
            p.strength(5, 1200).sound(SoundType.METAL), "steel_block"));
    public static final Item STEEL_BLOCK_ITEM = blockItem("steel_block", STEEL_BLOCK);
    public static final Block ELECTRIC_LAMP = block("electric_lamp", p -> new ElectricLampBlock(p.strength(3).sound(SoundType.GLASS)));
    public static final Block SUN_BLOCK = block("sun_block", p -> new TexturedBlock(p.strength(1.5F,6F).sound(SoundType.STONE).requiresCorrectToolForDrops().lightLevel(s->15), "sun_block"));
    public static final Block MOON_BLOCK = block("moon_block", p -> new TexturedBlock(p.strength(1.5F,6F).sound(SoundType.STONE).requiresCorrectToolForDrops(), "moon_block"));
    public static final Block END_SKY_BLOCK = block("end_sky_block", Blocks.DIRT, p -> new TexturedBlock(p.strength(0).sound(SoundType.STONE), "end_sky_block"));
    public static final Block DAY_SKY_BLOCK = block("day_sky_block", Blocks.DIRT, p -> new TexturedBlock(p.strength(0).sound(SoundType.STONE), "day_sky_block"));
    public static final Block NIGHT_SKY_BLOCK = block("night_sky_block", Blocks.DIRT, p -> new TexturedBlock(p.strength(0).sound(SoundType.STONE), "night_sky_block"));
    public static final Block SKY_BLOCK = block("sky_block", Blocks.DIRT, p -> new TexturedBlock(p.strength(0).sound(SoundType.STONE), "sky_block"));
    public static final Item SUN_BLOCK_ITEM = blockItem("sun_block", SUN_BLOCK);
    public static final Item MOON_BLOCK_ITEM = blockItem("moon_block", MOON_BLOCK);
    public static final Item END_SKY_BLOCK_ITEM = blockItem("end_sky_block", END_SKY_BLOCK);
    public static final Item DAY_SKY_BLOCK_ITEM = blockItem("day_sky_block", DAY_SKY_BLOCK);
    public static final Item NIGHT_SKY_BLOCK_ITEM = blockItem("night_sky_block", NIGHT_SKY_BLOCK);
    public static final Item SKY_BLOCK_ITEM = blockItem("sky_block", SKY_BLOCK);
    public static final Item AIR_BLOCK_ITEM = item("air_block", AirBlockItem::new);
    public static final Item PHANTOM_PICKAXE = item("phantom_pickaxe", p -> new PhantomPickaxeItem(withDescriptions(p,
            "item.govnoshevanie2.phantom_pickaxe.description", "item.govnoshevanie2.phantom_pickaxe.description.2",
            "item.govnoshevanie2.phantom_pickaxe.description.3", "item.govnoshevanie2.phantom_pickaxe.description.4")));
    public static final Item STEEL_FLINT_AND_STEEL = item("steel_flint_and_steel", SteelFlintAndSteelItem::new);
    public static final Item BRAIN_BLOCK = item("brain_block", BrainBlockItem::new);
    public static final Item ELECTRIC_LAMP_ITEM = blockItem("electric_lamp", ELECTRIC_LAMP,
            "block.govnoshevanie2.electric_lamp.description", "block.govnoshevanie2.electric_lamp.description.2");
    public static final Item CIRCULAR_SAW_BLADE = simpleItem("circular_saw_blade");
    public static final Block CIRCULAR_SAW = block("circular_saw", p -> new CircularSawBlock(p.strength(5, 1200).sound(SoundType.METAL)));
    public static final Item CIRCULAR_SAW_ITEM = blockItem("circular_saw", CIRCULAR_SAW,
            "block.govnoshevanie2.circular_saw.description", "block.govnoshevanie2.circular_saw.description.2",
            "block.govnoshevanie2.circular_saw.description.3", "block.govnoshevanie2.circular_saw.description.4");
    public static final Block STEEL_FURNACE = block("steel_furnace", p -> new SteelFurnaceBlock(p.strength(5, 1200).sound(SoundType.METAL)));
    public static final Item STEEL_FURNACE_ITEM = blockItem("steel_furnace", STEEL_FURNACE,
            "block.govnoshevanie2.steel_furnace.description", "block.govnoshevanie2.steel_furnace.description.2",
            "block.govnoshevanie2.steel_furnace.description.3");
    public static final Block SILICON_SMELTER = block("silicon_smelter", p -> new SteelFurnaceBlock(p.strength(5,1200).sound(SoundType.METAL), "silicon_smelter"));
    public static final Item SILICON_SMELTER_ITEM = blockItem("silicon_smelter", SILICON_SMELTER,
            "block.govnoshevanie2.silicon_smelter.description", "block.govnoshevanie2.silicon_smelter.description.2");
    public static final Block MICROPROCESSOR_FACTORY = block("microprocessor_factory", p -> new SteelFurnaceBlock(p.strength(5,1200).sound(SoundType.METAL), "microprocessor_factory"));
    public static final Item MICROPROCESSOR_FACTORY_ITEM = blockItem("microprocessor_factory", MICROPROCESSOR_FACTORY,
            "block.govnoshevanie2.microprocessor_factory.description", "block.govnoshevanie2.microprocessor_factory.description.2");
    public static final Block SMART_MECHANISMS = block("smart_mechanisms", p -> new TexturedBlock(
            p.strength(5, 1200).sound(SoundType.METAL), "smart_mechanisms"));
    public static final Item SMART_MECHANISMS_ITEM = blockItem("smart_mechanisms", SMART_MECHANISMS);
    public static final BlockEntityType<SteelFurnaceBlockEntity> STEEL_FURNACE_ENTITY = blockEntity("steel_furnace",
            new BlockEntityType<>(SteelFurnaceBlockEntity::new, Set.of(STEEL_FURNACE, SILICON_SMELTER, MICROPROCESSOR_FACTORY)));
    public static final Block CARTOGRAPHIC_SCANNER = block("cartographic_scanner", p ->
            new TexturedBlock(p.sound(SoundType.COPPER), "cartographic_scanner"));
    public static final Item CARTOGRAPHIC_SCANNER_ITEM = blockItem("cartographic_scanner", CARTOGRAPHIC_SCANNER,
            "block.govnoshevanie2.cartographic_scanner.description",
            "block.govnoshevanie2.cartographic_scanner.description.2");
    public static final Block MECHANICAL_CONVEYOR = block("mechanical_conveyor", ConveyorBlock::new);
    public static final Item MECHANICAL_CONVEYOR_ITEM = blockItem("mechanical_conveyor", MECHANICAL_CONVEYOR,
            "block.govnoshevanie2.mechanical_conveyor.description",
            "block.govnoshevanie2.mechanical_conveyor.description.2",
            "item.minecraft.crafter.description", "item.minecraft.crafter.description.2");
    public static final Block CONVEYOR_CROSSING = block("conveyor_crossing", p -> new TexturedBlock(p, "conveyor_crossing"));
    public static final Item CONVEYOR_CROSSING_ITEM = blockItem("conveyor_crossing", CONVEYOR_CROSSING,
            "block.govnoshevanie2.conveyor_crossing.description");
    public static final Block CONVEYOR_ROUTER = block("conveyor_router", p -> new TexturedBlock(p, "conveyor_router"));
    public static final Item CONVEYOR_ROUTER_ITEM = blockItem("conveyor_router", CONVEYOR_ROUTER,
            "block.govnoshevanie2.conveyor_router.description", "block.govnoshevanie2.conveyor_router.description.2");
    public static final Block CONVEYOR_SORTER = block("conveyor_sorter", p -> new ConveyorSorterBlock(p, "conveyor_sorter", false));
    public static final Item CONVEYOR_SORTER_ITEM = blockItem("conveyor_sorter", CONVEYOR_SORTER,
            "block.govnoshevanie2.conveyor_sorter.description", "block.govnoshevanie2.conveyor_sorter.description.2");
    public static final Block INVERTED_CONVEYOR_SORTER = block("inverted_conveyor_sorter", p -> new ConveyorSorterBlock(p, "inverted_conveyor_sorter", true));
    public static final Item INVERTED_CONVEYOR_SORTER_ITEM = blockItem("inverted_conveyor_sorter", INVERTED_CONVEYOR_SORTER,
            "block.govnoshevanie2.inverted_conveyor_sorter.description", "block.govnoshevanie2.inverted_conveyor_sorter.description.2");
    public static final Block DIMENSIONAL_VULNERABILITY_SENSOR = block("dimensional_vulnerability_sensor", p ->
            new TexturedBlock(p.strength(5, 6).sound(SoundType.METAL), "dimensional_vulnerability_sensor"));
    public static final Item DIMENSIONAL_VULNERABILITY_SENSOR_ITEM = blockItem("dimensional_vulnerability_sensor", DIMENSIONAL_VULNERABILITY_SENSOR,
            "block.govnoshevanie2.dimensional_vulnerability_sensor.description",
            "block.govnoshevanie2.dimensional_vulnerability_sensor.description.2",
            "block.govnoshevanie2.dimensional_vulnerability_sensor.description.3",
            "block.govnoshevanie2.dimensional_vulnerability_sensor.description.4");
    public static final Block LASER_EXCHANGER = block("laser_exchanger", LaserExchangerBlock::new);
    public static final Block LINKED_BARREL = block("linked_barrel", Blocks.BARREL, LinkedBarrelBlock::new);
    public static final Item LINKED_BARREL_ITEM = blockItem("linked_barrel", LINKED_BARREL,
            "block.govnoshevanie2.linked_barrel.description", "block.govnoshevanie2.linked_barrel.description.2");
    public static final BlockEntityType<LinkedBarrelBlockEntity> LINKED_BARREL_ENTITY = blockEntity("linked_barrel",
            new BlockEntityType<>(LinkedBarrelBlockEntity::new, Set.of(LINKED_BARREL)));
    public static final Item LASER_EXCHANGER_ITEM = blockItem("laser_exchanger", LASER_EXCHANGER,
            "block.govnoshevanie2.laser_exchanger.description",
            "block.govnoshevanie2.laser_exchanger.description.2",
            "block.govnoshevanie2.laser_exchanger.description.3",
            "block.govnoshevanie2.laser_exchanger.description.4");
    public static final java.util.Map<String, Item> VOLTMETERS = Voltmeters.registerItems();
    public static final Item MINER_CORE_ITEM = blockItem("miner_core", MINER_CORE,
            "block.govnoshevanie2.miner_core.description", "block.govnoshevanie2.miner_core.description.2",
            "block.govnoshevanie2.miner_core.description.3", "block.govnoshevanie2.miner_core.description.4",
            "block.govnoshevanie2.miner_core.description.5");
    public static final Item PHANTOM_MINER_CORE_ITEM = blockItem("phantom_miner_core", PHANTOM_MINER_CORE,
            "block.govnoshevanie2.phantom_miner_core.description", "block.govnoshevanie2.phantom_miner_core.description.2",
            "block.govnoshevanie2.phantom_miner_core.description.3", "block.govnoshevanie2.phantom_miner_core.description.4",
            "block.govnoshevanie2.phantom_miner_core.description.5");
    public static final Block LIVING_DRILL = block("living_drill", LivingDrillBlock::new);
    public static final Item LIVING_DRILL_ITEM = blockItem("living_drill", LIVING_DRILL,
            "block.govnoshevanie2.living_drill.description", "block.govnoshevanie2.living_drill.description.2",
            "block.govnoshevanie2.living_drill.description.3");
    public static final BlockEntityType<LivingDrillBlockEntity> LIVING_DRILL_ENTITY = blockEntity("living_drill",
            new BlockEntityType<>(LivingDrillBlockEntity::new, Set.of(LIVING_DRILL)));
    public static final SoundEvent PHASE_APPEAR = sound("entity.phaseleon_zombie.appear");
    public static final SoundEvent PHASE_DISAPPEAR = sound("entity.phaseleon_zombie.disappear");
    public static final SoundEvent PHASE_TELEPORT_MOB = sound("entity.phaseleon_zombie.teleport_mob");
    public static final SoundEvent PHASE_TELEPORT_PLAYER = sound("entity.phaseleon_zombie.teleport_player");
    public static final SoundEvent PHASE_AMBIENT = sound("entity.phaseleon_zombie.ambient");
    public static final SoundEvent PHASE_HURT = sound("entity.phaseleon_zombie.hurt");
    public static final SoundEvent PHASE_DEATH = sound("entity.phaseleon_zombie.death");
    public static final SoundEvent PHASE_STEP = sound("entity.phaseleon_zombie.step");
    public static final SoundEvent SCOPE_OPEN = sound("scope_open");
    public static final SoundEvent STEEL_FURNACE_SOUND = sound("steel_furnace");
    public static final SoundEvent STEEL_SAW = sound("steel_saw");
    public static final SoundEvent DRILL_PLACE_FINE = sound("drill_place_fine");
    public static final SoundEvent DRILL_PLACE_NOT_FINE = sound("drill_place_not_fine");
    public static final SoundEvent VOMITING = sound("vomiting");
    public static final SoundEvent DRILL_LOOT = sound("drill_loot");
    public static final SoundEvent DRILL_AMBIENT = sound("drill_ambient");
    public static final SoundEvent CREEPER_CHARGE_SPHERE = sound("creaper_charge_sphere");
    public static final SoundEvent SUSPENSION_USE = sound("drilling_suspension_use");
    public static final SoundEvent CARTOGRAPHER_LOOP = sound("cartographer_loop");
    public static final SoundEvent CRIMSON_ATTACK = sound("crimson_attack");
    public static final SoundEvent RONIN_ATTACK = sound("ronin_attack");
    public static final SoundEvent RONIN_EXECUTE_PREPARE = sound("ronin_execute_prepare");
    public static final SoundEvent RONIN_EXECUTE = sound("ronin_execute");
    public static final SoundEvent RONIN_DASH_ATTACK = sound("ronin_dash_attack");
    public static final SoundEvent MICROPROCESSOR_FACTORY_FAIL = sound("microprocessor_factory_fail");
    public static final SoundEvent MICROPROCESSOR_FACTORY_FINISH = sound("microprocessor_factory_finish");
    public static final SoundEvent MICROPROCESSOR_FACTORY_LOOP = sound("microprocessor_factory_loop");
    public static final SoundEvent SILICON_FURNACE_LOOP = sound("silicon_furnace_loop");
    public static final SoundEvent RESONATOR_USE = sound("resonator_use");
    public static final SoundEvent WEAK_POINT_MARK = sound("weak_point_mark");
    public static final SoundEvent WEAK_POINT_CAST = sound("weak_point_cast");
    public static final SoundEvent WEAK_POINT_HIT = sound("weak_point_hit");
    public static final SoundEvent BEDROCK_PIGLIN_IDLE = sound("bedrock_piglin_idle");
    public static final SoundEvent INVERMAN_AMBIENT = sound("entity.inverman.ambient");
    public static final SoundEvent INVERMAN_DEATH = sound("entity.inverman.death");
    public static final SoundEvent INVERMAN_HURT = sound("entity.inverman.hurt");
    public static final SoundEvent INVERMAN_SCREAM = sound("entity.inverman.scream");
    public static final SoundEvent INVERMAN_STARE = sound("entity.inverman.stare");
    public static final SoundEvent INVERMAN_TELEPORT = sound("entity.inverman.teleport");
    public static final SoundEvent DARKST_AMBIENT = sound("entity.darkst.ambient");
    public static final SoundEvent DARKST_DEATH = sound("entity.darkst.death");
    public static final SoundEvent DARKST_HURT = sound("entity.darkst.hurt");
    public static final SoundEvent DARKST_SCREAM = sound("entity.darkst.scream");
    public static final SoundEvent DARKST_SHOOT = sound("entity.darkst.shoot");
    public static final SoundEvent DARKST_WARN = sound("entity.darkst.warn");
    public static final SoundEvent DIMLASER_START = sound("dimlaser_start");
    public static final SoundEvent DIMLASER_LOOP = sound("dimlaser_loop");
    public static final SoundEvent DIMLASER_STOP = sound("dimlaser_stop");
    private Content() {}
    public static void initialize() {
        eu.pb4.polymer.core.api.item.PolymerItemUtils.ITEM_MODIFICATION_EVENT.register(Content::clientRepairPreview);
        ArtifactPassives.registerAttributes();
        net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry.register(
                EntityTypes.PLAYER, net.minecraft.world.entity.player.Player.createAttributes());
        // Every allocated carrier must silence its local prediction, including target/grass
        // after the compact wood pool fills. Polymer emits the actual server sound instead;
        // genuine vanilla blocks retain their sounds through its server-side aliases.
        var carrierSounds = new java.util.HashSet<SoundType>();
        carrierSounds.add(SoundType.WOOD); // Preserve aliases shipped with earlier packs.
        for (Block block : BuiltInRegistries.BLOCK) {
            if (!(block instanceof TexturedBlock textured)) continue;
            for (var state : block.getStateDefinition().getPossibleStates())
                carrierSounds.add(textured.getPolymerBlockState(state, null).getSoundType());
        }
        carrierSounds.forEach(SoundPatcher::convertIntoServerSound);
        // A piston may change placement validity after the client predicted its
        // click. Use the existing Polymer aliases for placement sounds so only
        // accepted server placements play, including for the placing player.
        var placementSounds = new java.util.HashSet<SoundEvent>();
        for (Block block : BuiltInRegistries.BLOCK) {
            SoundEvent sound = block.defaultBlockState().getSoundType().getPlaceSound();
            if (sound.location().getNamespace().equals("minecraft") && placementSounds.add(sound))
                SoundPatcher.convertIntoServerSound(sound);
        }
        SoundPatcher.convertIntoServerSound(net.minecraft.sounds.SoundEvents.SPYGLASS_USE);
        summonMob("lost_engineer", EntityTypes.VILLAGER, LostEngineer::prepareSummon);
        summonMob("rotten_villager", EntityTypes.ZOMBIE_VILLAGER, RottenVillagers::prepareSummon);
        summonMob("phaseleon_zombie", EntityTypes.ZOMBIE, PhaseleonZombie::prepareSummon);
        summonMob("resonant_creeper", EntityTypes.CREEPER, ResonantCreeper::prepareSummon);
        summonMob("crimson_wither_skeleton", EntityTypes.WITHER_SKELETON, CrimsonWitherSkeleton::prepareSummon);
        summonMob("ronin", EntityTypes.ENDERMAN, Ronin::prepareSummon);
        summonMob("bedrock_zombified_piglin", EntityTypes.ZOMBIFIED_PIGLIN, BedrockZombifiedPiglin::prepareSummon);
        summonMob("darkst", EntityTypes.GHAST, Darkst::prepareSummon);
        summonMob("inverman", EntityTypes.ENDERMAN, Inverman::prepareSummon);
        summonMob("hell_tower", EntityTypes.BLAZE, HellTower::prepareSummon);
        summonMob("ronin_clone", EntityTypes.ENDERMAN, Ronin::prepareCloneSummon);
        summonMob("player_corpse", EntityTypes.MANNEQUIN, PlayerCorpses::prepareSummon);
        summonMob("phantom_dragon", EntityTypes.ENDER_DRAGON, EndDragonMechanics::preparePhantomSummon);
        summonMob("dragon_endermite", EntityTypes.ENDERMITE, EndDragonMechanics::prepareMiteSummon);
        summonMob("nexus_special_1", level -> NexusSpecialMobs.type(level, 1),
                (level, data) -> NexusSpecialMobs.prepare(level, data, 1));
        summonMob("nexus_special_2", level -> NexusSpecialMobs.type(level, 2),
                (level, data) -> NexusSpecialMobs.prepare(level, data, 2));
        MobSummons.initialize();
        NexusEcology.initialize();
        TelescopeVision.initialize();
        PhantomPearls.initialize();
        VanillaItemHints.register(Items.CRAFTER, "item.minecraft.crafter.description", "item.minecraft.crafter.description.2");
        VanillaItemHints.register(Items.SHIELD, "item.minecraft.shield.description");
        VanillaItemHints.register(Items.KNOWLEDGE_BOOK, StoryTrades::normalizeKnowledgeBookName);
        StackAndStairs.initialize();
        EnchantmentLevels.initialize();
        OreOrigins.initialize();
        DrillProductionData.initialize();
        StoryLoot.initialize();
        StoryMaps.initialize();
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> {
            if (!PhantomTerrainSampler.isIsolated(level)) LivingDrillBlockEntity.loadedChunk(level, chunk);
        });
    }
    public static Component description(String translationKey) {
        return description(translationKey, new Object[0]);
    }
    public static Component description(String translationKey, Object... arguments) {
        return Component.translatable(translationKey, arguments)
                .withStyle(style -> style.withColor(ChatFormatting.AQUA).withItalic(false));
    }
    private static Item.Properties described(Item.Properties properties, String name) {
        return withDescriptions(properties,"item." + Govnoshevanie2.ID + "." + name + ".description");
    }
    public static Item.Properties withDescriptions(Item.Properties properties,String... keys){
        return properties.component(DataComponents.LORE,new ItemLore(java.util.Arrays.stream(keys).map(Content::description).toList()));
    }
    public static Item.Properties withYellowDescriptions(Item.Properties properties, List<String> aquaKeys, String... yellowKeys) {
        var lore = new java.util.ArrayList<Component>();
        aquaKeys.stream().map(Content::description).forEach(lore::add);
        java.util.Arrays.stream(yellowKeys).map(key -> description(key).copy().withStyle(ChatFormatting.YELLOW)).forEach(lore::add);
        return properties.component(DataComponents.LORE, new ItemLore(lore));
    }
    public static void summonMob(String name, EntityType<?> type, Consumer<CompoundTag> prepare) {
        MobSummons.register(name, type, prepare);
    }
    public static void summonMob(String name, Function<net.minecraft.server.level.ServerLevel, EntityType<?>> type,
                                 java.util.function.BiConsumer<net.minecraft.server.level.ServerLevel, CompoundTag> prepare) {
        MobSummons.register(name, type, prepare);
    }
    public static SoundEvent sound(String path) {
        var id = Govnoshevanie2.id(path);
        return PolymerSoundEvent.registerOverlay(Registry.register(BuiltInRegistries.SOUND_EVENT, id,
                SoundEvent.createVariableRangeEvent(id)));
    }
    private static Item material(String name) {
        return item(name, p -> new SimplePolymerItem(withDescriptions(p, "item.govnoshevanie2."+name+".description"), Items.AMETHYST_SHARD, true));
    }
    public static Item simpleItem(String name) {
        return item(name, p -> new SimplePolymerItem(p, Items.AMETHYST_SHARD, true));
    }
    public static Item blockItem(String name, Block block, String... descriptions) {
        return item(name, p -> {
            p.useBlockDescriptionPrefix();
            if (descriptions.length > 0) withDescriptions(p,descriptions);
            return new TexturedBlockItem(block, p);
        });
    }
    public static <T> net.minecraft.core.component.DataComponentType<T> component(String name,com.mojang.serialization.Codec<T> codec) {
        var type=Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,Govnoshevanie2.id(name),net.minecraft.core.component.DataComponentType.<T>builder().persistent(codec).cacheEncoding().build());
        eu.pb4.polymer.core.api.other.PolymerComponent.registerDataComponent(type);
        return type;
    }
    public static Item item(String name, Function<Item.Properties, Item> factory) {
        var id = Govnoshevanie2.id(name);
        return Registry.register(BuiltInRegistries.ITEM, id, factory.apply(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id))));
    }
    /** Native anvil prediction needs the carriers of server-only repair materials.
     * Polymer copies REPAIRABLE, but strips custom items from synchronized tags. */
    private static net.minecraft.world.item.ItemStack clientRepairPreview(
            net.minecraft.world.item.ItemStack original, net.minecraft.world.item.ItemStack client,
            net.fabricmc.fabric.api.networking.v1.context.PacketContext context) {
        if (!BuiltInRegistries.ITEM.getKey(original.getItem()).getNamespace().equals("govnoshevanie2")) return client;
        var repairable = original.get(net.minecraft.core.component.DataComponents.REPAIRABLE);
        if (repairable == null || repairable.items().stream().noneMatch(
                holder -> holder.value() instanceof eu.pb4.polymer.core.api.item.PolymerItem)) return client;
        var materials = repairable.items().stream().map(holder -> {
            if (holder.value() instanceof eu.pb4.polymer.core.api.item.PolymerItem polymer) {
                return eu.pb4.polymer.core.api.item.PolymerItemUtils.getItemSafely(polymer,
                        new net.minecraft.world.item.ItemStack(holder.value()), context,
                        context == null ? net.minecraft.core.RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)
                                : context.orElseThrow(net.fabricmc.fabric.api.networking.v1.context.PacketContext.REGISTRY_ACCESS))
                        .item().builtInRegistryHolder();
            }
            return holder;
        }).distinct().toList();
        client.set(net.minecraft.core.component.DataComponents.REPAIRABLE,
                new net.minecraft.world.item.enchantment.Repairable(net.minecraft.core.HolderSet.direct(materials)));
        return client;
    }
    public static <T extends net.minecraft.world.item.crafting.Recipe<?>> net.minecraft.world.item.crafting.RecipeSerializer<T>
            recipeSerializer(String name, net.minecraft.world.item.crafting.RecipeSerializer<T> serializer) {
        return Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, Govnoshevanie2.id(name), serializer);
    }
    public static net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute(
            String name, net.minecraft.world.entity.ai.attributes.Attribute attribute) {
        var holder = Registry.registerForHolder(BuiltInRegistries.ATTRIBUTE, Govnoshevanie2.id(name), attribute);
        eu.pb4.polymer.core.api.entity.PolymerEntityUtils.registerAttribute(holder);
        return holder;
    }
    public static <T extends net.minecraft.world.level.storage.loot.functions.LootItemFunction>
            com.mojang.serialization.MapCodec<T> lootFunction(String name,com.mojang.serialization.MapCodec<T> codec) {
        Registry.register(BuiltInRegistries.LOOT_FUNCTION_TYPE,Govnoshevanie2.id(name),codec);
        return codec;
    }
    public static Block block(String name, Function<BlockBehaviour.Properties, Block> factory) {
        return block(name, Blocks.IRON_ORE, factory);
    }
    public static Block block(String name, Block template, Function<BlockBehaviour.Properties, Block> factory) {
        var id = Govnoshevanie2.id(name);
        return Registry.register(BuiltInRegistries.BLOCK, id, factory.apply(BlockBehaviour.Properties.ofFullCopy(template)
                .setId(ResourceKey.create(Registries.BLOCK, id))));
    }
    private static <T extends BlockEntity> BlockEntityType<T> blockEntity(String name, BlockEntityType<T> type) {
        Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Govnoshevanie2.id(name), type);
        PolymerBlockUtils.registerBlockEntity(type);
        return type;
    }
}
