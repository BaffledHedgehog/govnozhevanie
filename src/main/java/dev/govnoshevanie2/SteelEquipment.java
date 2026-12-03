package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.HolderLookup;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.equipment.ArmorMaterial;
import net.minecraft.world.item.equipment.ArmorType;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.item.equipment.ArmorMaterials;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.core.dispenser.ShearsDispenseItemBehavior;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.sounds.SoundEvents;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/** Native component-based steel gear; Polymer substitutes only its client-side item model. */
public final class SteelEquipment {
    private static final TagKey<Item> STEEL_ARMOR = TagKey.create(Registries.ITEM,
            Govnoshevanie2.id("steel_armor"));
    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };
    private static final TagKey<Item> REPAIRS = TagKey.create(Registries.ITEM,
            Govnoshevanie2.id("repairs_steel_gear"));
    private static final TagKey<Block> MINEABLE = ToolMaterial.NETHERITE.incorrectBlocksForDrops();
    private static final ToolMaterial TOOLS = new ToolMaterial(MINEABLE, 2640,
            ToolMaterial.NETHERITE.speed(), ToolMaterial.NETHERITE.attackDamageBonus(), 14, REPAIRS);
    private static final ArmorMaterial ARMOR = armorMaterial(9, "steel");
    static ArmorMaterial armorMaterial(int enchantability,String asset) {
        return new ArmorMaterial(Math.round(ArmorMaterials.NETHERITE.durability()*1.3f),
                ArmorMaterials.NETHERITE.defense(),enchantability,ArmorMaterials.NETHERITE.equipSound(),
                ArmorMaterials.NETHERITE.toughness(),ArmorMaterials.NETHERITE.knockbackResistance(),REPAIRS,
                net.minecraft.resources.ResourceKey.create(EquipmentAssets.ROOT_ID,Govnoshevanie2.id(asset)));
    }

    private SteelEquipment() {}

    /** Independent reduction after native armor, enchantments and resistance. */
    public static float projectileDamage(LivingEntity wearer, DamageSource source, float damage) {
        if (damage <= 0 || !source.is(DamageTypeTags.IS_PROJECTILE)) return damage;
        int pieces = 0;
        for (int i = 0; i < ARMOR_SLOTS.length; i++)
            if (wearer.getItemBySlot(ARMOR_SLOTS[i]).is(STEEL_ARMOR)) pieces++;
        return damage * (1.0F - pieces * .1F);
    }

    public static Map<String, Item> registerItems() {
        Map<String, Item> items = new LinkedHashMap<>();
        add(items, "steel_sword", p -> p.sword(TOOLS, 3.0f, -2.4f));
        add(items, "steel_pickaxe", p -> p.pickaxe(TOOLS, 1.0f, -2.8f));
        add(items, "steel_axe", p -> p.axe(TOOLS, 5.0f, -3.0f));
        add(items, "steel_shovel", p -> p.shovel(TOOLS, 1.5f, -3.0f));
        add(items, "steel_hoe", p -> p.hoe(TOOLS, -4.0f, 0.0f));
        Item steelShears = Content.item("steel_shears", p -> new SteelShearsItem(p.durability(2380)
                .enchantable(14).repairable(REPAIRS).fireResistant()
                .component(DataComponents.TOOL, SteelShearsItem.createToolProperties())));
        items.put("steel_shears", steelShears);
        DispenserBlock.registerBehavior(steelShears, new ShearsDispenseItemBehavior());
        add(items, "steel_spear", p -> p.spear(TOOLS, 1.15f, 1.2f, 0.4f, 2.5f, 9.0f,
                5.5f, 5.1f, 8.75f, 4.6f));
        add(items, "steel_helmet", p -> armor(p, ArmorType.HELMET));
        add(items, "steel_chestplate", p -> armor(p, ArmorType.CHESTPLATE));
        add(items, "steel_leggings", p -> armor(p, ArmorType.LEGGINGS));
        add(items, "steel_boots", p -> armor(p, ArmorType.BOOTS));
        items.put("steel_bow", Content.item("steel_bow", p -> new SteelBowItem(Content.withDescriptions(p,
                "item.govnoshevanie2.steel_bow.description", "item.govnoshevanie2.steel_bow.description.2")
                .durability(384).enchantable(14).repairable(REPAIRS))));
        items.put("steel_fishing_rod", Content.item("steel_fishing_rod", p -> new SteelFishingRodItem(p
                .stacksTo(1).enchantable(14)
                .component(DataComponents.MAX_DAMAGE, null)
                .component(DataComponents.UNBREAKABLE, net.minecraft.util.Unit.INSTANCE)
                .repairable(REPAIRS))));
        items.put("steel_shield", Content.item("steel_shield", p -> new SteelShieldItem(Content.withDescriptions(p,
                "item.govnoshevanie2.steel_shield.description").stacksTo(1).durability(1700).enchantable(14)
                .component(DataComponents.BANNER_PATTERNS, BannerPatternLayers.EMPTY)
                .repairable(REPAIRS)
                .equippableUnswappable(EquipmentSlot.OFFHAND)
                .component(DataComponents.BREAK_SOUND, SoundEvents.SHIELD_BREAK)
                .delayedComponent(DataComponents.BLOCKS_ATTACKS, SteelEquipment::steelShieldBlocksAttacks))));
        return Map.copyOf(items);
    }

    private static void add(Map<String, Item> out, String id,
                            java.util.function.UnaryOperator<Item.Properties> properties) {
        out.put(id, Content.item(id, p -> {
            Item.Properties configured = properties.apply(p);
            if (id.startsWith("steel_sword") || id.startsWith("steel_pickaxe") || id.startsWith("steel_axe")
                    || id.startsWith("steel_shovel") || id.startsWith("steel_hoe") || id.startsWith("steel_spear")
                    || id.startsWith("steel_shears")
                    || id.startsWith("steel_helmet") || id.startsWith("steel_chestplate")
                    || id.startsWith("steel_leggings") || id.startsWith("steel_boots")) {
                configured.fireResistant();
            }
            return new SimplePolymerItem(configured, clientItem(id), true);
        }));
    }

    private static BlocksAttacks steelShieldBlocksAttacks(HolderLookup.Provider lookup) {
        return new BlocksAttacks(0.25f, 1.0f,
                List.of(new BlocksAttacks.DamageReduction(90.0f, java.util.Optional.empty(), 0.0f, 1.0f)),
                new BlocksAttacks.ItemDamageFunction(3.0f, 1.0f, 1.0f),
                java.util.Optional.of(lookup.getOrThrow(DamageTypeTags.BYPASSES_SHIELD)),
                java.util.Optional.of(SoundEvents.SHIELD_BLOCK), java.util.Optional.of(SoundEvents.SHIELD_BREAK));
    }

    private static Item.Properties armor(Item.Properties properties, ArmorType type) { return armor(properties,type,ARMOR); }
    static Item.Properties armor(Item.Properties properties, ArmorType type,ArmorMaterial material) {
        int netheriteDurability = type.getDurability(ArmorMaterials.NETHERITE.durability());
        int steelDurability = Math.round(netheriteDurability * 1.3f);
        return Content.withDescriptions(properties.humanoidArmor(material, type).durability(steelDurability).fireResistant(),
                "item.govnoshevanie2.steel_armor.description");
    }

    private static Item clientItem(String id) {
        return switch (id) {
            case "steel_sword" -> Items.NETHERITE_SWORD;
            case "steel_pickaxe" -> Items.NETHERITE_PICKAXE;
            case "steel_axe" -> Items.NETHERITE_AXE;
            case "steel_shovel" -> Items.NETHERITE_SHOVEL;
            case "steel_hoe" -> Items.NETHERITE_HOE;
            case "steel_shears" -> Items.SHEARS;
            case "steel_spear" -> Items.NETHERITE_SPEAR;
            case "steel_helmet" -> Items.NETHERITE_HELMET;
            case "steel_chestplate" -> Items.NETHERITE_CHESTPLATE;
            case "steel_leggings" -> Items.NETHERITE_LEGGINGS;
            case "steel_boots" -> Items.NETHERITE_BOOTS;
            case "steel_bow" -> Items.BOW;
            case "steel_fishing_rod" -> Items.FISHING_ROD;
            case "steel_shield" -> Items.SHIELD;
            default -> throw new IllegalArgumentException("Unknown steel item " + id);
        };
    }
}
