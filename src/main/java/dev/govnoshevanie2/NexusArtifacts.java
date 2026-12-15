package dev.govnoshevanie2;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.tags.EnchantmentTags;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/** Shared artifact marker, quality calculation and loot-table functions for Nexus rewards. */
public final class NexusArtifacts {
    private static final String MARKER = "gv2_nexus_artifact";
    private static final Map<MinecraftServer, Map<Identifier, Stats>> ENCHANTMENT_STATS = new IdentityHashMap<>();
    private NexusArtifacts() {}

    /** Counts describe actual benefits; visual effects and curses adjust quality separately. */
    public record Stats(int beneficialEffects, int visualEffects, int curses, int bonusLevels, int usefulness) {
        public Stats(int beneficialEffects, int visualEffects, int curses, int bonusLevels) {
            this(beneficialEffects, visualEffects, curses, bonusLevels, 0);
        }
    }

    public static int quality(Stats stats) {
        int value = 35 + Math.min(20, Math.max(0, stats.beneficialEffects()) * 8)
                + Math.min(35, Math.max(0, stats.usefulness()))
                + Math.min(15, Math.max(0, stats.bonusLevels()) * 2)
                + Math.min(10, Math.max(0, stats.visualEffects()) * 2)
                - Math.min(60, Math.max(0, stats.curses()) * 20);
        return Math.clamp(value, 0, 100);
    }

    /** Scores the actual saved operations, distinguishing combat, survival, utility and cosmetic effects. */
    public static Stats forProgram(NexusEnchantmentEffect program, int bonusLevels) {
        int benefits = 0, visuals = 0, curses = 0, usefulness = 0;
        for (var operation : program.operations()) {
            int weight = switch (operation.kind()) {
                case "heal", "second_wind", "totem", "self_buff", "march", "blink", "harvest", "thaw", "frostpath" -> 4;
                case "shove", "vortex", "poison", "slow", "weakness", "flash", "fire", "lightning", "fangs", "fang_arc", "fang_wall", "xp", "xp_rain", "webbreak" -> 3;
                case "extinguish", "glow", "awakening" -> 2;
                case "echo", "whisper", "chord", "choir", "duet", "rain", "dome", "aura", "rings", "crosses", "stars", "downspiral", "gamma", "shards", "firework", "cloud", "flavor", "recolor", "oath", "farewell" -> 0;
                default -> 1;
            };
            if (weight == 0) visuals++;
            else { benefits++; usefulness += weight * Math.clamp((int)Math.ceil(operation.power() / 4.0), 1, 3); }
        }
        return new Stats(benefits, visuals, curses, bonusLevels, Math.min(35, usefulness));
    }

    /** Retains actual copied vanilla enchantment families and saved native program utility for lazy migration. */
    public static void registerDefinitions(MinecraftServer server, com.google.gson.JsonArray definitions) {
        ENCHANTMENT_STATS.computeIfAbsent(server, ignored -> new HashMap<>()).putAll(definitionStats(definitions));
    }

    private static Map<Identifier, Stats> definitionStats(com.google.gson.JsonArray definitions) {
        var programs = new HashMap<String, NexusEnchantmentEffect>();
        for (var element : definitions) if (element.isJsonObject()) {
            var definition = element.getAsJsonObject();
            if (definition.has("registry") && definition.get("registry").getAsString().equals("govnoshevanie2:enchantment_program"))
                try { programs.put(definition.get("id").getAsString(), NexusPrograms.decode(definition.get("value"))); }
                catch (RuntimeException ignored) { }
        }
        var stats = new HashMap<Identifier, Stats>();
        for (var element : definitions) if (element.isJsonObject()) {
            var definition = element.getAsJsonObject();
            if (!definition.has("registry") || !definition.get("registry").getAsString().equals("minecraft:enchantment")
                    || !definition.has("inherit_tags_from")) continue;
            try {
                var id = Identifier.parse(definition.get("id").getAsString());
                String inherited = definition.get("inherit_tags_from").getAsString();
                var savedProgramId = findProgramId(definition.get("value"));
                var bonus = savedProgramId == null ? null : programs.get(savedProgramId);
                stats.put(id, nativeStats(inherited, bonus));
            } catch (RuntimeException ignored) { }
        }
        return stats;
    }

    private static Stats nativeStats(String inheritedId, NexusEnchantmentEffect program) {
        String path = inheritedId.substring(inheritedId.indexOf(':') + 1);
        boolean curse = path.endsWith("binding_curse") || path.endsWith("vanishing_curse") || path.contains("curse");
        int usefulness = curse ? 0 : switch (path) {
            case "mending", "protection", "sharpness", "efficiency", "unbreaking", "power", "fortune", "looting", "feather_falling" -> 6;
            case "silk_touch", "fire_aspect", "sweeping_edge", "projectile_protection", "blast_protection", "respiration", "depth_strider", "frost_walker", "thorns", "punch", "flame", "quick_charge", "multishot", "piercing", "loyalty", "riptide", "channeling", "impaling", "swift_sneak", "soul_speed", "aqua_affinity", "lure", "luck_of_the_sea" -> 4;
            default -> 2;
        };
        int benefits = curse ? 0 : 1;
        int curses = curse ? 1 : 0;
        if (program != null) {
            var action = forProgram(program, 0);
            benefits += action.beneficialEffects();
            curses += action.curses();
            usefulness += action.usefulness();
        }
        return new Stats(benefits, 0, curses, 0, Math.min(35, usefulness));
    }
    public static Stats forEnchantment(JsonArray definitions,String id,int level){
        var source=definitionStats(definitions).get(Identifier.parse(id));
        if(source==null)return new Stats(1,0,0,Math.max(0,level));
        return new Stats(source.beneficialEffects(),source.visualEffects(),source.curses(),Math.max(0,level),
            Math.min(35,source.usefulness()*Math.max(1,level)));
    }

    private static String findProgramId(com.google.gson.JsonElement value) {
        if (value.isJsonObject()) {
            var object = value.getAsJsonObject();
            for (var entry : object.entrySet()) {
                if ((entry.getKey().equals("function") || entry.getKey().equals("type")) && entry.getValue().isJsonPrimitive()) {
                    String text = entry.getValue().getAsString();
                    if (text.startsWith(Govnoshevanie2.ID + ":nexus/") && text.contains("/program/")) return text;
                }
                var nested = findProgramId(entry.getValue()); if (nested != null) return nested;
            }
        } else if (value.isJsonArray()) for (var element : value.getAsJsonArray()) {
            var nested = findProgramId(element); if (nested != null) return nested;
        }
        return null;
    }

    public static void clear(MinecraftServer server) { ENCHANTMENT_STATS.remove(server); }

    public static boolean isArtifact(ItemStack stack) {
        return !stack.isEmpty() && stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag().contains(MARKER);
    }

    /** Refreshes only already marked items when the player next interacts with them. */
    public static void refreshMarked(ItemStack stack) {
        if (!isArtifact(stack)) return;
        var marker = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompoundOrEmpty(MARKER);
        int quality = Math.clamp(marker.getIntOr("quality", 35), 0, 100);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            var updated = tag.getCompoundOrEmpty(MARKER).copy();
            updated.putInt("version", 1);
            updated.putInt("quality", quality);
            tag.put(MARKER, updated);
        });
        stack.set(DataComponents.MAX_STACK_SIZE, 1);
        var lore = new ArrayList<>(stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
        lore.removeIf(line -> line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr
                && (tr.getKey().equals("item.govnoshevanie2.nexus_artifact.mark")
                || tr.getKey().equals("item.govnoshevanie2.nexus_artifact.quality")));
        lore.add(Content.description("item.govnoshevanie2.nexus_artifact.mark"));
        lore.add(Content.description("item.govnoshevanie2.nexus_artifact.quality", quality));
        stack.set(DataComponents.LORE, new ItemLore(lore));
    }

    /** Bounded lazy migration for a single player's inventory when a menu opens. */
    public static void refreshPlayerInventory(ServerPlayer player) {
        if (player.isSpectator()) return;
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) refreshLegacy(inventory.getItem(slot), player.level().getServer());
    }

    /** Marks old saved stacks only when their enchantment component contains a generated Nexus ID. */
    public static void refreshLegacy(ItemStack stack) {
        refreshLegacy(stack, null);
    }

    public static void refreshLegacy(ItemStack stack, MinecraftServer server) {
        if (stack.isEmpty()) return;
        boolean marked = isArtifact(stack);
        int levels = 0, benefits = 0, curses = 0, usefulness = 0;
        boolean generated = false;
        var saved = server == null ? Map.<Identifier, Stats>of() : ENCHANTMENT_STATS.getOrDefault(server, Map.of());
        for (var component : java.util.List.of(DataComponents.ENCHANTMENTS, DataComponents.STORED_ENCHANTMENTS)) {
            ItemEnchantments enchantments = stack.get(component);
            if (enchantments == null) continue;
            for (var entry : enchantments.entrySet()) {
                var key = entry.getKey().unwrapKey();
                if (key.isEmpty() || !key.get().identifier().getNamespace().equals(Govnoshevanie2.ID)
                        || !key.get().identifier().getPath().startsWith("nexus/")
                        || !key.get().identifier().getPath().contains("/enchantment/")) continue;
                generated = true;
                int level = Math.max(0, entry.getIntValue());
                levels += level;
                var id = key.get().identifier();
                var known = saved.get(id);
                if (known != null) {
                    benefits += known.beneficialEffects(); curses += known.curses();
                    usefulness += known.usefulness() * Math.max(1, level);
                } else if (entry.getKey().is(EnchantmentTags.CURSE)) curses++;
                else benefits++;
            }
        }
        if (generated) applyArtifact(stack, new Stats(benefits, 0, curses, levels, Math.min(35, usefulness)));
        else if (marked) refreshMarked(stack);
    }

    /** Marks a generated stack while preserving unrelated custom data and existing lore. */
    public static ItemStack applyArtifact(ItemStack stack, Stats stats) {
        if (stack.isEmpty()) return stack;
        int quality = quality(stats);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            var marker = tag.getCompoundOrEmpty(MARKER).copy();
            marker.putInt("version", 1);
            marker.putInt("quality", quality);
            tag.put(MARKER, marker);
        });
        stack.set(DataComponents.MAX_STACK_SIZE, 1);
        var old = new ArrayList<>(stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
        old.removeIf(line -> line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr
                && (tr.getKey().equals("item.govnoshevanie2.nexus_artifact.mark")
                || tr.getKey().equals("item.govnoshevanie2.nexus_artifact.quality")));
        old.add(Content.description("item.govnoshevanie2.nexus_artifact.mark"));
        old.add(Content.description("item.govnoshevanie2.nexus_artifact.quality", quality));
        stack.set(DataComponents.LORE, new ItemLore(old));
        return stack;
    }

    /** Appends native loot functions; set_count remains last so every reward is a single item. */
    public static void appendLootFunctions(JsonArray functions, Stats stats) {
        int quality = quality(stats);
        JsonObject marker = new JsonObject();
        marker.addProperty("version", 1);
        marker.addProperty("quality", quality);
        JsonObject data = new JsonObject();
        data.add(MARKER, marker);
        JsonObject customData = new JsonObject();
        customData.addProperty("type", "minecraft:set_custom_data");
        customData.add("tag", data);
        functions.add(customData);

        JsonObject components = new JsonObject();
        components.addProperty("minecraft:max_stack_size", 1);
        JsonObject setComponents = new JsonObject();
        setComponents.addProperty("type", "minecraft:set_components");
        setComponents.add("components", components);
        functions.add(setComponents);

        JsonArray lore = new JsonArray();
        JsonObject artifactLine = new JsonObject();
        artifactLine.addProperty("translate", "item.govnoshevanie2.nexus_artifact.mark");
        artifactLine.addProperty("color", "aqua");
        artifactLine.addProperty("italic", false);
        lore.add(artifactLine);
        JsonObject qualityLine = new JsonObject();
        qualityLine.addProperty("translate", "item.govnoshevanie2.nexus_artifact.quality");
        qualityLine.addProperty("color", "aqua");
        qualityLine.addProperty("italic", false);
        qualityLine.add("with", new JsonArray());
        qualityLine.getAsJsonArray("with").add(quality);
        lore.add(qualityLine);
        JsonObject setLore = new JsonObject();
        setLore.addProperty("type", "minecraft:set_lore");
        setLore.add("lore", lore);
        setLore.addProperty("mode", "append");
        functions.add(setLore);

        JsonObject count = new JsonObject();
        count.addProperty("type", "minecraft:set_count");
        count.addProperty("count", 1);
        functions.add(count);
    }

    /** Adds artifact metadata to enchantment rewards in saved Nexus chest tables without replacing their base items. */
    public static void migrateEnchantLoot(JsonArray definitions) {
        var enchantStats = definitionStats(definitions);
        for (var element : definitions) {
            if (!element.isJsonObject()) continue;
            var definition = element.getAsJsonObject();
            if (!definition.has("registry") || !"minecraft:loot_table".equals(definition.get("registry").getAsString())) continue;
            var id = definition.has("id") ? definition.get("id").getAsString() : "";
            if (!id.contains("/loot/") || id.contains("/loot/entity/")) continue;
            migrateEnchantLootTable(definition.getAsJsonObject("value"), enchantStats);
        }
    }

    /** Same migration for a table before it is decoded into the native loot registry. */
    public static void migrateEnchantLootTable(JsonObject table) {
        migrateEnchantLootTable(table, Map.of());
    }

    /** Same migration with the saved generated-enchantment source definitions available for quality scoring. */
    public static void migrateEnchantLootTable(JsonObject table, JsonArray definitions) {
        migrateEnchantLootTable(table, definitionStats(definitions));
    }

    private static void migrateEnchantLootTable(JsonObject table, Map<Identifier, Stats> enchantStats) {
        if (table.has("pools") && table.get("pools").isJsonArray())
            for (var pool : table.getAsJsonArray("pools")) if (pool.isJsonObject() && pool.getAsJsonObject().has("entries"))
                for (var entry : pool.getAsJsonObject().getAsJsonArray("entries"))
                    if (entry.isJsonObject()) migrateEnchantedEntry(entry.getAsJsonObject(), enchantStats);
    }

    private static void migrateEnchantedEntry(JsonObject entry, Map<Identifier, Stats> enchantStats) {
        if (!entry.has("modifier") || !entry.get("modifier").isJsonObject()) return;
        var modifier = entry.getAsJsonObject("modifier");
        if (!modifier.has("functions") || !modifier.get("functions").isJsonArray()) return;
        var functions = modifier.getAsJsonArray("functions");
        JsonObject enchantmentFunction = null;
        for (var function : functions) if (function.isJsonObject()) {
            var object = function.getAsJsonObject();
            String type = object.has("function") ? object.get("function").getAsString()
                    : object.has("type") ? object.get("type").getAsString() : "";
            if (type.equals("minecraft:set_enchantments")) enchantmentFunction = object;
            if (type.equals("minecraft:set_custom_data") && object.has("tag") && object.getAsJsonObject("tag").has(MARKER)) return;
        }
        if (enchantmentFunction == null) return;
        int levels = 0, benefits = 0, visuals = 0, curseCount = 0, usefulness = 0;
        if (enchantmentFunction.has("enchantments") && enchantmentFunction.get("enchantments").isJsonObject())
            for (var bonus : enchantmentFunction.getAsJsonObject("enchantments").entrySet()) {
                var name = bonus.getKey();
                int level = bonus.getValue().isJsonPrimitive() && bonus.getValue().getAsJsonPrimitive().isNumber()
                        ? Math.max(0, bonus.getValue().getAsInt()) : 1;
                levels += level;
                try {
                    var source = enchantStats.get(Identifier.parse(name));
                    if (source != null) {
                        benefits += source.beneficialEffects(); visuals += source.visualEffects();
                        curseCount += source.curses(); usefulness += source.usefulness() * Math.max(1, level);
                        continue;
                    }
                } catch (RuntimeException ignored) { }
                if (name.contains("binding") || name.contains("vanishing") || name.contains("curse")) curseCount++;
                else { benefits++; usefulness += name.contains("mending") || name.contains("protection") || name.contains("sharpness")
                        || name.contains("efficiency") || name.contains("power") || name.contains("unbreaking") ? 5 * Math.max(1, level) : 2 * Math.max(1, level); }
            }
        var stats = new Stats(Math.max(1, benefits), visuals, curseCount, levels, Math.min(35, usefulness));
        appendLootFunctions(functions, stats);
    }
}
