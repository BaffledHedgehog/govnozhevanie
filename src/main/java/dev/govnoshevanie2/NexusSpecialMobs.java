package dev.govnoshevanie2;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.SplittableRandom;

/** Stable, per-world selections for the two Nexus special summon slots. */
public final class NexusSpecialMobs {
    private static final String TAG_PREFIX = "gv2_nexus_special_";
    private static final List<EntityType<?>> SPECIES_TYPES = List.of(EntityTypes.ZOMBIE,EntityTypes.SKELETON,
            EntityTypes.SPIDER,EntityTypes.HUSK,EntityTypes.STRAY,EntityTypes.DROWNED,EntityTypes.PIGLIN,
            EntityTypes.BLAZE,EntityTypes.WITCH);
    private static final List<Item> LOOT_ITEMS = List.of(Items.IRON_NUGGET,Items.COAL,Items.AMETHYST_SHARD,Items.STRING,
            Items.BONE,Items.GUNPOWDER,Items.ROTTEN_FLESH,Items.LEATHER,Items.ENDER_PEARL,Items.ARROW,
            Items.SLIME_BALL,Items.FLINT);

    private NexusSpecialMobs() {}

    public static boolean slotAvailable(NexusProfile profile, int slot) {
        return NexusSpecialMobRules.slotAvailable(profile.seed(), slot);
    }

    public static Identifier slotId(int slot) {
        if (slot != 1 && slot != 2) throw new IllegalArgumentException("Special mob slot must be 1 or 2");
        return Identifier.fromNamespaceAndPath("gv2", "nexus_special_" + slot);
    }

    public static List<Item> lootItems() { return LOOT_ITEMS; }

    public static List<Item> selectedLootItems(NexusProfile profile) {
        var random = new SplittableRandom(profile.seed() ^ 0x4e45585553504f4fL);
        int count = random.nextInt(2, 7);
        var candidates = new java.util.ArrayList<>(LOOT_ITEMS);
        var selected = new java.util.ArrayList<Item>(count);
        for (int i = 0; i < count; i++) {
            int swapIndex = i + random.nextInt(candidates.size() - i);
            var swap = candidates.get(i);
            candidates.set(i, candidates.get(swapIndex));
            candidates.set(swapIndex, swap);
            selected.add(candidates.get(i));
        }
        return List.copyOf(selected);
    }

    /** Safe entity table JSON shared by fresh generation and legacy saved-definition repair. */
    public static JsonObject lootTable(NexusProfile profile, int tableIndex, List<String> enchantments) {
        return lootTable(profile,tableIndex,enchantments,new JsonArray());
    }
    public static JsonObject lootTable(NexusProfile profile, int tableIndex, List<String> enchantments,JsonArray definitions) {
        if (tableIndex < 0 || tableIndex >= 8) throw new IllegalArgumentException("Entity loot table index");
        var random = new SplittableRandom(profile.seed() ^ 0x4e455855534d4f42L ^ tableIndex);
        var table = NexusJson.object("pools", new JsonArray());
        var entries = new JsonArray();
        for (var item : selectedLootItems(profile)) {
            var entry = NexusJson.object("type", "minecraft:item", "name", BuiltInRegistries.ITEM.getKey(item).toString(),
                    "weight", random.nextInt(1, 21));
            var functions = new JsonArray();
            functions.add(NexusJson.object("type", "minecraft:set_count", "count",
                    NexusJson.object("type", "minecraft:uniform", "min", 1, "max", random.nextInt(1, 4))));
            entry.add("modifier", NexusJson.object("type", "minecraft:sequence", "functions", functions));
            entries.add(entry);
        }
        table.getAsJsonArray("pools").add(NexusJson.object("rolls", 1, "entries", entries));
        if (!enchantments.isEmpty()) {
            var rare = new JsonArray();
            var book = NexusJson.object("type", "minecraft:item",
                    "name", BuiltInRegistries.ITEM.getKey(Items.ENCHANTED_BOOK).toString(), "weight", 1);
            var enchantment = NexusJson.object();
            int level = random.nextInt(1, 11);
            String enchantmentId=enchantments.get(random.nextInt(enchantments.size()));
            enchantment.addProperty(enchantmentId, level);
            var functions = new JsonArray();
            functions.add(NexusJson.object("type", "minecraft:set_enchantments", "enchantments", enchantment));
            NexusArtifacts.appendLootFunctions(functions,NexusArtifacts.forEnchantment(definitions,enchantmentId,level));
            book.add("modifier", NexusJson.object("type", "minecraft:sequence", "functions", functions));
            rare.add(book);
            rare.add(NexusJson.object("type", "minecraft:empty", "weight", 199));
            table.getAsJsonArray("pools").add(NexusJson.object("rolls", 1, "entries", rare));
        }
        return table;
    }

    /** Replaces only existing per-world special entity loot values, preserving registry IDs. */
    public static int rewriteEntityLootDefinitions(NexusProfile profile, JsonArray definitions) {
        var enchantments = new java.util.ArrayList<String>();
        boolean modern=false;
        for(var element:definitions){var d=element.getAsJsonObject();if(d.has("artifact_generator")&&d.get("artifact_generator").getAsInt()>=2)modern=true;}
        for (var element : definitions) {
            var definition = element.getAsJsonObject();
            if ("minecraft:enchantment".equals(definition.get("registry").getAsString())) {
                if(modern&&(!definition.has("artifact_generator")||definition.get("artifact_generator").getAsInt()<2))continue;
                String id = definition.get("id").getAsString();
                if (id.startsWith(profile.key("enchantment/").toString())) enchantments.add(id);
            }
        }
        int replaced = 0;
        String lootRegistry = Registries.LOOT_TABLE.identifier().toString();
        for (var element : definitions) {
            var definition = element.getAsJsonObject();
            if (!lootRegistry.equals(definition.get("registry").getAsString())) continue;
            String id = definition.get("id").getAsString();
            for (int index = 0; index < 8; index++) {
                if (!id.equals(profile.key("loot/entity/" + index).toString())) continue;
                JsonObject safeTable = lootTable(profile, index, enchantments,definitions);
                if (!safeTable.equals(definition.get("value"))) {
                    definition.add("value", safeTable);
                    replaced++;
                }
                break;
            }
        }
        return replaced;
    }

    public static String selectedSpecies(NexusProfile profile, int slot) {
        if (slot < 1 || slot > 2 || !slotAvailable(profile, slot))
            throw new IllegalArgumentException("Unavailable Nexus special mob slot " + slot);
        return NexusSpecialMobRules.SPECIES.get(NexusSpecialMobRules.speciesIndex(profile.seed(), slot));
    }

    public static EntityType<?> selectedType(NexusProfile profile, int slot) {
        if (slot < 1 || slot > 2 || !slotAvailable(profile, slot))
            throw new IllegalArgumentException("Unavailable Nexus special mob slot " + slot);
        return SPECIES_TYPES.get(NexusSpecialMobRules.speciesIndex(profile.seed(), slot));
    }

    public static boolean isSpecial(Entity entity) {
        return entity.entityTags().stream().anyMatch(tag -> tag.equals(TAG_PREFIX + "1") || tag.equals(TAG_PREFIX + "2"));
    }

    static EntityType<?> type(ServerLevel level, int slot) {
        NexusProfile profile = NexusWorlds.profile(level);
        if (profile == null) return slot == 1 ? EntityTypes.ZOMBIE : EntityTypes.SKELETON;
        // The explicit /summon aliases remain usable in every world; the natural spawner
        // consults slotAvailable and does not generate slot 2 in a one-slot world.
        return SPECIES_TYPES.get(NexusSpecialMobRules.summonSpeciesIndex(profile.seed(), slot));
    }

    static void prepare(CompoundTag data, int slot) {
        ListTag tags = data.getListOrEmpty("Tags");
        String marker = TAG_PREFIX + slot;
        if (!tags.contains(StringTag.valueOf(marker))) tags.add(StringTag.valueOf(marker));
        data.put("Tags", tags);
        data.putBoolean("CustomNameVisible", false);
    }

    static void afterSummon(ServerLevel level, Identifier id, Entity entity) {
        int slot = id.equals(slotId(1)) ? 1 : id.equals(slotId(2)) ? 2 : 0;
        if (slot == 0 || !(entity instanceof Mob mob)) return;
        NexusProfile profile = NexusWorlds.profile(level);
        long seed = profile == null ? 0x56554c544641554cL + slot : profile.seed();
        NexusSpecialMobRules.Multipliers multipliers = multipliers(seed, slot);
        var health = mob.getAttribute(Attributes.MAX_HEALTH);
        if (health != null) {
            health.setBaseValue(health.getBaseValue() * multipliers.health());
            mob.setHealth((float) mob.getMaxHealth());
        }
        var damage = mob.getAttribute(Attributes.ATTACK_DAMAGE);
        if (damage != null) damage.setBaseValue(damage.getBaseValue() * multipliers.damage());
        var speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) speed.setBaseValue(speed.getBaseValue() * multipliers.speed());
        var scale = mob.getAttribute(Attributes.SCALE);
        if (scale != null) scale.setBaseValue(scale.getBaseValue() * multipliers.scale());
    }

    public static NexusSpecialMobRules.Multipliers multipliers(long seed, int slot) {
        return NexusSpecialMobRules.multipliers(seed, slot);
    }
}
