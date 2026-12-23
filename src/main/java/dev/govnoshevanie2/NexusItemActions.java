package dev.govnoshevanie2;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;

/** Server-side trigger bindings for saved Nexus programs carried by ordinary item stacks. */
public final class NexusItemActions {
    private static final String MARKER = "gv2_nexus_item_action";
    private static final String REGISTRY = "govnoshevanie2:nexus_item_action";
    private static final Map<MinecraftServer, Map<Identifier, Binding>> SERVERS = new IdentityHashMap<>();
    public enum Trigger { USE, ATTACK }
    private record Binding(Identifier program, Trigger trigger, int cooldownTicks) {}
    public record Generated(Identifier actionId, Identifier programId, Trigger trigger, int cooldownTicks) {
        public JsonObject savedDefinition() {
            return NexusItemActions.savedDefinition(actionId, programId, trigger, cooldownTicks);
        }
    }
    private NexusItemActions() {}

    /** Stable identifiers and persistence payload for one new action in an atlas profile. */
    public static Generated generated(NexusProfile profile, int index, Trigger trigger, int cooldownTicks) {
        return new Generated(profile.key("item_action/" + index), profile.key("program/item_action/" + index),
                trigger, Math.clamp(cooldownTicks, 1, 12000));
    }

    /** Register callbacks once from mod initialization; callbacks always pass vanilla interactions through. */
    public static void initialize() {
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!(player instanceof ServerPlayer actor) || actor.isSpectator() || !(level instanceof ServerLevel serverLevel)) return InteractionResult.PASS;
            var stack = actor.getItemInHand(hand);
            NexusArtifacts.refreshLegacy(stack, serverLevel.getServer());
            trigger(actor, serverLevel, stack, Trigger.USE, actor, actionPoint(actor));
            return InteractionResult.PASS;
        });
        AttackEntityCallback.EVENT.register((player, level, hand, target, hit) -> {
            if (!(player instanceof ServerPlayer actor) || actor.isSpectator() || !(level instanceof ServerLevel serverLevel)) return InteractionResult.PASS;
            var stack = actor.getItemInHand(hand);
            NexusArtifacts.refreshLegacy(stack, serverLevel.getServer());
            trigger(actor, serverLevel, stack, Trigger.ATTACK, target, target.position());
            return InteractionResult.PASS;
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                NexusArtifacts.refreshPlayerInventory(handler.player));
    }

    private static Vec3 actionPoint(Player player) {
        var point = player.getEyePosition().add(player.getLookAngle().scale(6));
        return player.level().hasChunkAt(net.minecraft.core.BlockPos.containing(point)) ? point : player.position();
    }

    private static void trigger(ServerPlayer player, ServerLevel level, ItemStack stack, Trigger requested, Entity target, Vec3 at) {
        if (stack.isEmpty()) return;
        var binding = binding(stack, level.getServer());
        if (binding == null || binding.trigger() != requested || player.getCooldowns().isOnCooldown(stack)) return;
        if (NexusPrograms.applyAction(binding.program(), level, player, target, at,NexusArtifacts.actionScale(stack)))
            player.getCooldowns().addCooldown(stack, cooldownTicks(stack, level.getServer()));
    }

    /** New rolls opt into item timing; existing saved actions retain their actual binding cadence. */
    public static int cooldownTicks(ItemStack stack, MinecraftServer server) {
        var component = stack.get(DataComponents.USE_COOLDOWN);
        boolean itemTiming = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag()
                .getCompoundOrEmpty("gv2_nexus_artifact").getBooleanOr("action_cooldown_from_item", false);
        if (itemTiming && component != null) return Math.max(1, component.ticks());
        var binding = binding(stack, server);
        return binding == null ? 20 : binding.cooldownTicks();
    }

    private static Binding binding(ItemStack stack, MinecraftServer server) {
        var marker = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompoundOrEmpty(MARKER);
        if (marker.isEmpty()) return null;
        var idText = marker.getStringOr("id", "");
        final Identifier actionId;
        try { actionId = Identifier.parse(idText); } catch (RuntimeException ignored) { return null; }
        var bindings = SERVERS.get(server);
        return bindings == null ? null : bindings.get(actionId);
    }

    /** Persist this entry beside the generated Nexus program definition. */
    public static JsonObject savedDefinition(Identifier actionId, Identifier programId, Trigger trigger, int cooldownTicks) {
        var value = new JsonObject();
        value.addProperty("program", programId.toString());
        value.addProperty("trigger", trigger.name().toLowerCase(java.util.Locale.ROOT));
        value.addProperty("cooldown_ticks", Math.clamp(cooldownTicks, 1, 12000));
        var definition = new JsonObject();
        definition.addProperty("registry", REGISTRY);
        definition.addProperty("id", actionId.toString());
        definition.add("value", value);
        return definition;
    }

    /** Reinstall action bindings from the world-persisted definitions after a restart. */
    public static void restore(MinecraftServer server, JsonArray definitions) {
        NexusArtifacts.registerDefinitions(server, definitions);
        var bindings = SERVERS.computeIfAbsent(server, ignored -> new HashMap<>());
        for (var element : definitions) {
            if (!element.isJsonObject()) continue;
            var definition = element.getAsJsonObject();
            if (!definition.has("registry") || !REGISTRY.equals(definition.get("registry").getAsString())) continue;
            try {
                var id = Identifier.parse(definition.get("id").getAsString());
                var value = definition.getAsJsonObject("value");
                var program = Identifier.parse(value.get("program").getAsString());
                var trigger = Trigger.valueOf(value.get("trigger").getAsString().toUpperCase(java.util.Locale.ROOT));
                int cooldown = Math.clamp(value.get("cooldown_ticks").getAsInt(), 1, 12000);
                bindings.put(id, new Binding(program, trigger, cooldown));
            } catch (RuntimeException ignored) {
                // Invalid saved action metadata stays inert; it must not prevent a dimension loading.
            }
        }
    }

    public static void clear(MinecraftServer server) { SERVERS.remove(server); NexusArtifacts.clear(server); }

    /** Adds one marked action artifact to every saved Nexus chest loot table; safe to call repeatedly. */
    public static void migrateSavedLoot(JsonArray definitions, String item, Identifier actionId,
                                        Identifier programId, Trigger trigger, int cooldownTicks,
                                        NexusArtifacts.Stats stats) {
        migrateSavedLoot(definitions, item, actionId, programId, trigger, cooldownTicks, stats, null);
    }

    public static void migrateSavedLoot(JsonArray definitions, String item, Identifier actionId,
                                        Identifier programId, Trigger trigger, int cooldownTicks,
                                        NexusArtifacts.Stats stats, NexusEnchantmentEffect program) {
        for (var element : definitions) {
            if (!element.isJsonObject()) continue;
            var definition = element.getAsJsonObject();
            if (!definition.has("registry") || !"minecraft:loot_table".equals(definition.get("registry").getAsString())) continue;
            var id = definition.has("id") ? definition.get("id").getAsString() : "";
            if (!id.contains("/loot/") || id.contains("/loot/entity/")) continue;
            var table = definition.getAsJsonObject("value");
            if (hasAction(table, actionId)) continue;
            var functions = new JsonArray();
            appendActionFunctions(functions, actionId, programId, trigger, cooldownTicks, stats, program);
            var entry = new JsonObject();
            entry.addProperty("type", "minecraft:item");
            entry.addProperty("name", item);
            entry.addProperty("weight", 1);
            var sequence = new JsonObject();
            sequence.addProperty("type", "minecraft:sequence");
            sequence.add("functions", functions);
            entry.add("modifier", sequence);
            var entries = new JsonArray(); entries.add(entry);
            var empty = new JsonObject(); empty.addProperty("type", "minecraft:empty"); empty.addProperty("weight", 9);
            entries.add(empty);
            var pool = new JsonObject(); pool.addProperty("rolls", 1); pool.add("entries", entries);
            if (!table.has("pools")) table.add("pools", new JsonArray());
            table.getAsJsonArray("pools").add(pool);
        }
    }

    /** Native loot functions for one generated action stack, including the shared artifact metadata. */
    public static void appendActionFunctions(JsonArray functions, Identifier actionId, Identifier programId,
                                             Trigger trigger, int cooldownTicks, NexusArtifacts.Stats stats) {
        appendActionFunctions(functions, actionId, programId, trigger, cooldownTicks, stats, null);
    }

    public static void appendActionFunctions(JsonArray functions, Identifier actionId, Identifier programId,
                                             Trigger trigger, int cooldownTicks, NexusArtifacts.Stats stats,
                                             NexusEnchantmentEffect program) {
        var marker = new JsonObject();
        marker.addProperty("id", actionId.toString());
        marker.addProperty("program", programId.toString());
        marker.addProperty("trigger", trigger.name().toLowerCase(java.util.Locale.ROOT));
        var tag = new JsonObject(); tag.add(MARKER, marker);
        var custom = new JsonObject(); custom.addProperty("type", "minecraft:set_custom_data"); custom.add("tag", tag);
        functions.add(custom);

        var cooldown = new JsonObject();
        cooldown.addProperty("seconds", Math.clamp(cooldownTicks, 1, 12000) / 20.0);
        cooldown.addProperty("cooldown_group", actionId.toString());
        var components = new JsonObject(); components.add("minecraft:use_cooldown", cooldown);
        var set = new JsonObject(); set.addProperty("type", "minecraft:set_components"); set.add("components", components);
        functions.add(set);
        appendActionLore(functions, trigger, cooldownTicks, program);
        NexusArtifacts.appendLootFunctions(functions, stats);
    }

    private static void appendActionLore(JsonArray functions, Trigger trigger, int cooldownTicks,
                                         NexusEnchantmentEffect program) {
        JsonArray lines = new JsonArray();
        var triggerLine = new JsonObject();
        triggerLine.addProperty("translate", trigger == Trigger.USE
                ? "item.govnoshevanie2.nexus_action.use" : "item.govnoshevanie2.nexus_action.attack");
        triggerLine.addProperty("color", "aqua"); triggerLine.addProperty("italic", false);
        lines.add(triggerLine);
        var cooldown = new JsonObject();
        cooldown.addProperty("translate", "item.govnoshevanie2.nexus_action.cooldown");
        var seconds = new JsonArray(); seconds.add(Math.max(1, cooldownTicks) / 20.0);
        cooldown.add("with", seconds); cooldown.addProperty("color", "aqua"); cooldown.addProperty("italic", false);
        lines.add(cooldown);
        if (program != null) {
            var seen = new java.util.HashSet<String>();
            for (var operation : program.operations()) {
                if (!seen.add(operation.kind()) || lines.size() >= 5) continue;
                var effect = new JsonObject();
                effect.addProperty("translate", "item.govnoshevanie2.nexus_action.effect." + operation.kind());
                effect.addProperty("color", "aqua"); effect.addProperty("italic", false);
                lines.add(effect);
            }
        }
        var setLore = new JsonObject(); setLore.addProperty("type", "minecraft:set_lore");
        setLore.add("lore", lines); setLore.addProperty("mode", "append"); functions.add(setLore);
    }

    private static boolean hasAction(JsonObject table, Identifier actionId) {
        if (!table.has("pools") || !table.get("pools").isJsonArray()) return false;
        for (var pool : table.getAsJsonArray("pools")) if (pool.isJsonObject() && pool.getAsJsonObject().has("entries"))
            for (var entry : pool.getAsJsonObject().getAsJsonArray("entries")) if (entry.isJsonObject()) {
                var object = entry.getAsJsonObject();
                if (!object.has("modifier") || !object.get("modifier").isJsonObject()) continue;
                var modifier = object.getAsJsonObject("modifier");
                if (!modifier.has("functions") || !modifier.get("functions").isJsonArray()) continue;
                for (var function : modifier.getAsJsonArray("functions"))
                    if (function.isJsonObject() && function.getAsJsonObject().has("tag")
                            && function.getAsJsonObject().getAsJsonObject("tag").has(MARKER)
                            && actionId.toString().equals(function.getAsJsonObject().getAsJsonObject("tag")
                            .getAsJsonObject(MARKER).get("id").getAsString())) return true;
            }
        return false;
    }
}
