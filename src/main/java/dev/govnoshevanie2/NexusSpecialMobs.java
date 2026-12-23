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
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.SplittableRandom;

/** Stable, per-world selections for the two Nexus special summon slots. */
public final class NexusSpecialMobs {
    private static final String TAG_PREFIX = "gv2_nexus_special_";
    private static List<Identifier> species;
    private static final java.util.Map<Identifier, EntityType<?>> SPECIES_TYPES = new java.util.HashMap<>();
    private static final class Selection extends net.minecraft.world.level.saveddata.SavedData {
        static final com.mojang.serialization.Codec<Selection> CODEC = Identifier.CODEC.listOf(0, 2)
                .fieldOf("species").xmap(Selection::new, value -> value.ids).codec();
        List<Identifier> ids;
        Selection(List<Identifier> ids) { this.ids = List.copyOf(ids); }
    }
    private static final net.minecraft.world.level.saveddata.SavedDataType<Selection> SELECTION =
            new net.minecraft.world.level.saveddata.SavedDataType<>(Govnoshevanie2.id("nexus_special_species"),
                    () -> new Selection(List.of()), Selection.CODEC, net.minecraft.util.datafix.DataFixTypes.LEVEL);
    private static final List<Item> LOOT_ITEMS = List.of(Items.IRON_NUGGET,Items.COAL,Items.AMETHYST_SHARD,Items.STRING,
            Items.BONE,Items.GUNPOWDER,Items.ROTTEN_FLESH,Items.LEATHER,Items.ENDER_PEARL,Items.ARROW,
            Items.SLIME_BALL,Items.FLINT);

    private NexusSpecialMobs() {}

    /** Probe each registered native type once; custom summon variants reuse those native Mob classes. */
    public static List<Identifier> speciesCatalog(ServerLevel level) {
        if (species != null) return species;
        var candidates = new java.util.TreeSet<Identifier>(java.util.Comparator.comparing(Identifier::toString));
        for (var type : BuiltInRegistries.ENTITY_TYPE) {
            if (!type.canSerialize()) continue;
            var probe = type.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            if (probe instanceof Mob) {
                var id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
                candidates.add(id); SPECIES_TYPES.put(id, type);
            }
            // Probes are never added to a level; release the reference without running removal hooks.
        }
        for (var definition : MobSummons.catalog()) {
            if (definition.id().getPath().startsWith("nexus_special_") || definition.id().getPath().equals("corpse")) continue;
            var type = definition.type(level);
            if (SPECIES_TYPES.containsValue(type)) { candidates.add(definition.id()); SPECIES_TYPES.put(definition.id(), type); }
        }
        species = List.copyOf(candidates);
        return species;
    }

    public static Identifier selectedId(ServerLevel level, int slot) {
        if (slot != 1 && slot != 2) throw new IllegalArgumentException("Special mob slot must be 1 or 2");
        var catalog = speciesCatalog(level);
        var selection = level.getDataStorage().computeIfAbsent(SELECTION);
        if (selection.ids.size() != 2) {
            var profile = NexusWorlds.profile(level);
            long seed = profile == null ? level.getSeed() : profile.seed();
            selection.ids = List.of(catalog.get(NexusSpecialMobRules.summonSpeciesIndex(seed, 1, catalog.size())),
                    catalog.get(NexusSpecialMobRules.summonSpeciesIndex(seed, 2, catalog.size())));
            selection.setDirty();
        }
        return selection.ids.get(slot - 1);
    }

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
        int newest=0;
        for(var element:definitions){var d=element.getAsJsonObject();if("minecraft:enchantment".equals(d.get("registry").getAsString())&&d.has("artifact_generator"))newest=Math.max(newest,d.get("artifact_generator").getAsInt());}
        for (var element : definitions) {
            var definition = element.getAsJsonObject();
            if ("minecraft:enchantment".equals(definition.get("registry").getAsString())) {
                if(newest>0&&(!definition.has("artifact_generator")||definition.get("artifact_generator").getAsInt()<newest))continue;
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
        if (species == null) throw new IllegalStateException("Initialize special mob catalog with a server level first");
        return species.get(NexusSpecialMobRules.summonSpeciesIndex(profile.seed(), slot, species.size())).toString();
    }

    public static EntityType<?> selectedType(NexusProfile profile, int slot) {
        if (slot < 1 || slot > 2 || !slotAvailable(profile, slot))
            throw new IllegalArgumentException("Unavailable Nexus special mob slot " + slot);
        return SPECIES_TYPES.get(Identifier.parse(selectedSpecies(profile, slot)));
    }

    public static boolean isSpecial(Entity entity) {
        return entity.entityTags().stream().anyMatch(tag -> tag.equals(TAG_PREFIX + "1") || tag.equals(TAG_PREFIX + "2"));
    }

    static EntityType<?> type(ServerLevel level, int slot) {
        var id = selectedId(level, slot);
        var definition = MobSummons.definition(id);
        return definition == null ? BuiltInRegistries.ENTITY_TYPE.getValue(id) : definition.type(level);
    }

    static void prepare(ServerLevel level, CompoundTag data, int slot) {
        var definition = MobSummons.definition(selectedId(level, slot));
        if (definition != null) definition.prepare(level, data);
        prepare(data, slot);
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
        long seed = NexusSpawnPools.seed(profile == null ? 0x56554c544641554cL + slot : profile.seed());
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
