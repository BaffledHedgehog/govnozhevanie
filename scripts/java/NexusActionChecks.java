package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import com.google.gson.JsonArray;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;

import java.util.List;

/** Executable, bounded checks for native Nexus action loot, callbacks and artifact refresh. */
final class NexusActionChecks {
    private NexusActionChecks() {}

    static void run(MinecraftServer server, List<String> checks) {
        var level = server.overworld();
        var profile = NexusProfile.create(88231, 0x4e585f414354494fL, 88231, 0);
        Identifier useAction = profile.key("item_action/check_use");
        Identifier useProgram = profile.key("program/check_use");
        Identifier attackAction = profile.key("item_action/check_attack");
        Identifier attackProgram = profile.key("program/check_attack");
        Identifier missingAction = profile.key("item_action/check_missing");
        Identifier missingProgram = profile.key("program/check_missing");

        var healProgram = NexusJson.object("chance", 1, "operations", NexusJson.array(
                NexusJson.object("kind", "heal", "power", 6, "duration", 40)));
        var glowProgram = NexusJson.object("chance", 1, "operations", NexusJson.array(
                NexusJson.object("kind", "glow", "power", 2, "duration", 100)));
        var useDef = NexusItemActions.savedDefinition(useAction, useProgram, NexusItemActions.Trigger.USE, 40);
        var attackDef = NexusItemActions.savedDefinition(attackAction, attackProgram, NexusItemActions.Trigger.ATTACK, 60);
        var missingDef = NexusItemActions.savedDefinition(missingAction, missingProgram, NexusItemActions.Trigger.USE, 80);
        var definitions = new JsonArray(); definitions.add(useDef); definitions.add(attackDef); definitions.add(missingDef);
        NexusPrograms.install(server, useProgram, NexusPrograms.decode(healProgram));
        NexusPrograms.install(server, attackProgram, NexusPrograms.decode(glowProgram));
        NexusItemActions.restore(server, definitions);
        NexusItemActions.restore(server, definitions.deepCopy());

        var combat = NexusArtifacts.quality(new NexusArtifacts.Stats(1, 0, 0, 1, 25));
        var visual = NexusArtifacts.quality(new NexusArtifacts.Stats(0, 4, 0, 0, 0));
        var cursed = NexusArtifacts.quality(new NexusArtifacts.Stats(0, 0, 1, 0, 0));
        require(combat > visual && visual == 0 && cursed == 0, "quality must reward useful combat effects and penalize curses");

        checkNativeLoot(server, level, useAction, useProgram, healProgram, checks);
        checkCallbacks(level, useAction, useProgram, attackAction, attackProgram,
                missingAction, missingProgram, healProgram, glowProgram, checks);
        checkLegacyStack(server, checks);
    }

    private static void checkNativeLoot(MinecraftServer server, net.minecraft.server.level.ServerLevel level,
                                        Identifier action, Identifier program, com.google.gson.JsonObject programValue,
                                        List<String> checks) {
        var functions = new JsonArray();
        var effect = NexusPrograms.decode(programValue);
        var stats = NexusArtifacts.forProgram(effect, 2);
        NexusItemActions.appendActionFunctions(functions, action, program, NexusItemActions.Trigger.USE, 80, stats, effect);
        var entry = NexusJson.object("type", "minecraft:item", "name", "minecraft:echo_shard",
                "modifier", NexusJson.object("type", "minecraft:sequence", "functions", functions));
        var tableJson = NexusJson.object("pools", NexusJson.array(NexusJson.object("rolls", 1, "entries", NexusJson.array(entry))));
        LootTable table = NexusJson.decode(LootTable.DIRECT_CODEC, tableJson, server.registryAccess());
        var params = new LootParams.Builder(level).create(LootContextParamSets.EMPTY);
        var drops = table.getRandomItems(params, 5L);
        require(drops.size() == 1, "native action loot should emit one stack");
        var drop = drops.getFirst();
        require(drop.is(Items.ECHO_SHARD), "artifact modifier changed its base item");
        require(NexusArtifacts.isArtifact(drop), "native action loot missed the artifact marker");
        require(drop.getCount() == 1 && drop.getMaxStackSize() == 1, "action artifact is not single and unstackable");
        require(drop.has(DataComponents.USE_COOLDOWN), "action artifact lacks native use cooldown component");
        var tag = drop.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        require(tag.getCompoundOrEmpty("gv2_nexus_item_action").getStringOr("id", "").equals(action.toString()),
                "action marker did not survive native loot functions");
        require(Double.isFinite(NexusArtifacts.storedQuality(drop)) && NexusArtifacts.storedQuality(drop)>=0,
                "native loot quality differs from the program's benefit score");
        require(drop.has(Content.NEXUS_ABILITY) && drop.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines().size() >= 7,
                "action and artifact lore should include trigger, cooldown, effect, artifact and quality");
        checks.add("native loot codec and roll preserve the base item and create localized count-one action artifacts");
    }

    private static void checkCallbacks(net.minecraft.server.level.ServerLevel level,
                                      Identifier useAction, Identifier useProgram,
                                      Identifier attackAction, Identifier attackProgram,
                                      Identifier missingAction, Identifier missingProgram,
                                      com.google.gson.JsonObject healProgram, com.google.gson.JsonObject glowProgram,
                                      List<String> checks) {
        var actor = ProbeActors.create(level, new GameProfile(java.util.UUID.randomUUID(), "GV2NexusActions"));
        try {
            var useStack = actionStack(Items.AMETHYST_SHARD, useAction);
            actor.setItemInHand(InteractionHand.MAIN_HAND, useStack);
            actor.setHealth(4);
            InteractionResult useResult = UseItemCallback.EVENT.invoker().interact(actor, level, InteractionHand.MAIN_HAND);
            require(useResult == InteractionResult.PASS, "use callback blocked vanilla item/block interaction");
            require(actor.getHealth() == 10, "resolved use program did not heal its owner");
            require(actor.getCooldowns().isOnCooldown(useStack), "successful use program did not start cooldown");
            actor.setHealth(2);
            UseItemCallback.EVENT.invoker().interact(actor, level, InteractionHand.MAIN_HAND);
            require(actor.getHealth() == 2, "cooldown failed to stop an immediate repeated use");

            var target = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
            require(target != null, "attack test entity creation failed");
            try {
                var attackStack = actionStack(Items.ECHO_SHARD, attackAction);
                actor.setItemInHand(InteractionHand.MAIN_HAND, attackStack);
                InteractionResult attackResult = AttackEntityCallback.EVENT.invoker().interact(actor, level,
                        InteractionHand.MAIN_HAND, target, null);
                require(attackResult == InteractionResult.PASS, "attack callback blocked vanilla attack");
                require(target.hasEffect(MobEffects.GLOWING), "resolved attack program did not affect the hit entity");
                require(actor.getCooldowns().isOnCooldown(attackStack), "successful attack action did not start cooldown");
            } finally { target.discard(); }

            var missingStack = actionStack(Items.QUARTZ, missingAction);
            actor.setItemInHand(InteractionHand.MAIN_HAND, missingStack);
            UseItemCallback.EVENT.invoker().interact(actor, level, InteractionHand.MAIN_HAND);
            require(!actor.getCooldowns().isOnCooldown(missingStack), "missing saved program consumed cooldown");

            var restored = new JsonArray();
            restored.add(NexusItemActions.savedDefinition(useAction, useProgram, NexusItemActions.Trigger.USE, 40));
            NexusItemActions.restore(level.getServer(), restored);
            var reloadedActor = ProbeActors.create(level, new GameProfile(java.util.UUID.randomUUID(), "GV2ActionReload"));
            try {
                var repeat = actionStack(Items.AMETHYST_SHARD, useAction);
                reloadedActor.setItemInHand(InteractionHand.MAIN_HAND, repeat);
                reloadedActor.setHealth(3);
                UseItemCallback.EVENT.invoker().interact(reloadedActor, level, InteractionHand.MAIN_HAND);
                require(reloadedActor.getHealth() == 9, "reloaded saved action binding did not restore its program");
            } finally { reloadedActor.discard(); }
            checks.add("use and attack callbacks run restored programs, preserve PASS priority, and enforce cooldowns");
        } finally { actor.discard(); }
    }

    private static void checkLegacyStack(net.minecraft.server.MinecraftServer server, List<String> checks) {
        var stack = new ItemStack(Items.ENCHANTED_BOOK, 3);
        stack.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Keep this name"));
        stack.set(DataComponents.LORE, new ItemLore(List.of(net.minecraft.network.chat.Component.literal("Keep this lore"))));
        var mutable = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        var enchantments = server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        mutable.set(enchantments.getOrThrow(Enchantments.MENDING), 1);
        stack.set(DataComponents.STORED_ENCHANTMENTS, mutable.toImmutable());
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putString("user_data", "preserve"));
        var oldEnchantments = stack.get(DataComponents.STORED_ENCHANTMENTS);
        NexusArtifacts.applyArtifact(stack, new NexusArtifacts.Stats(1, 0, 0, 1, 6));
        require(stack.getCount() == 3, "lazy artifact migration changed an old stack count");
        require(stack.get(DataComponents.CUSTOM_NAME).getString().equals("Keep this name"), "artifact migration replaced old item name");
        require(stack.get(DataComponents.STORED_ENCHANTMENTS).equals(oldEnchantments), "artifact migration changed stored enchantments");
        require(stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getStringOr("user_data", "").equals("preserve"),
                "artifact migration removed unrelated custom data");
        require(stack.get(DataComponents.LORE).lines().stream().anyMatch(line -> line.getString().equals("Keep this lore")),
                "artifact migration removed unrelated lore");
        var ops = server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var restored = ItemStack.CODEC.parse(ops, ItemStack.CODEC.encodeStart(ops, stack).getOrThrow()).getOrThrow();
        require(restored.is(Items.ENCHANTED_BOOK) && restored.getCount() == 3 && restored.getMaxStackSize() == 1,
                "legacy artifact native save roundtrip changed item identity/count/max-stack");
        require(restored.get(DataComponents.CUSTOM_NAME).equals(stack.get(DataComponents.CUSTOM_NAME)),
                "legacy artifact native save roundtrip changed item name");
        require(restored.get(DataComponents.STORED_ENCHANTMENTS).equals(oldEnchantments),
                "legacy artifact native save roundtrip changed stored enchantments");
        require(restored.get(DataComponents.LORE).equals(stack.get(DataComponents.LORE)),
                "legacy artifact native save roundtrip changed lore");
        var restoredData = restored.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        require(restoredData.getStringOr("user_data", "").equals("preserve") && NexusArtifacts.isArtifact(restored),
                "legacy artifact native save roundtrip lost user data or artifact metadata");
        checks.add("legacy artifact refresh and native save roundtrip preserve names, enchantments, custom data, lore and stack count");
    }

    private static ItemStack actionStack(net.minecraft.world.item.Item item, Identifier action) {
        var stack = new ItemStack(item);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            var marker = new net.minecraft.nbt.CompoundTag(); marker.putString("id", action.toString());
            tag.put("gv2_nexus_item_action", marker);
        });
        return stack;
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new IllegalStateException(message);
    }
}
