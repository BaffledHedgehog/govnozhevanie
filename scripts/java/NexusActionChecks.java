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
        checkAbilityLore(level, checks);
        checkImpossibleSelfActions(level, checks);
        NexusRelicUsabilityChecks.run(level,checks);
        NexusRelicEffectChecks.run(level,checks);
        NexusReactiveDefenseChecks.run(level,checks);
    }

    private static void checkImpossibleSelfActions(net.minecraft.server.level.ServerLevel level,List<String> checks) {
        var target=new NexusAbility.TargetSpec(NexusAbility.Target.SELF,NexusAbility.Filter.PLAYER);
        var params=new NexusAbility.Parameters(1,40,1,1);
        var heal=new NexusAbility.Effect(new NexusAbility.PositionSpec(NexusAbility.Position.SELF_FEET,0,0,0,8),target,
                new NexusAbility.ActionSpec(NexusAbility.Kind.HEAL,Identifier.withDefaultNamespace("stone"),params));
        var impossible=List.of(NexusAbility.Kind.MOUNT,NexusAbility.Kind.SWAP,NexusAbility.Kind.LEASH,NexusAbility.Kind.ANGER,NexusAbility.Kind.LOOK);
        var conditions=new NexusAbility.Conditions(.37808184968218744,0,1,0,NexusAbility.Flag.ANY);
        var actor=ProbeActors.create(level,new GameProfile(java.util.UUID.randomUUID(),"GV2SelfActions"));
        var cow=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);
        var zombie=EntityTypes.ZOMBIE.create(level,EntitySpawnReason.COMMAND);
        require(cow!=null&&zombie!=null,"native self-action fixture actors");
        try {
            var at=net.minecraft.world.phys.Vec3.atCenterOf(level.getRespawnData().pos()).add(0,12,0);
            actor.setPos(at);cow.setPos(at);zombie.setPos(at);
            require(level.hasChunkAt(actor.blockPosition()),"self-action dispatch fixture chunk is not loaded");
            for(var kind:impossible) {
                var invalid=new NexusAbility.Effect(new NexusAbility.PositionSpec(NexusAbility.Position.BELOW,-.86155,-.04972,.17186,3.57813),target,
                        new NexusAbility.ActionSpec(kind,Identifier.withDefaultNamespace("stone"),params));
                // Smelting now permits furnace bonuses only; exercise independent-action
                // preservation through an ordinary compatible item event instead.
                var oldProgram=new NexusAbility("use_air",conditions,List.of(heal,invalid),3);
                var oldStack=Items.CROSSBOW.getDefaultInstance();oldStack.set(Content.NEXUS_ABILITY,oldProgram);
                var ops=level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
                var restored=ItemStack.CODEC.parse(ops,ItemStack.CODEC.encodeStart(ops,oldStack).getOrThrow()).getOrThrow();
                var saved=restored.get(Content.NEXUS_ABILITY);
                require(saved.equals(oldProgram),"saved pre-fix self-action program did not round trip: "+kind);
                require(!NexusAbilityMetrics.possible(invalid,saved.trigger(),restored),"impossible self action still allowed: "+kind);
                var prepared=NexusAbilityMetrics.prepare(saved,restored,false);
                require(prepared.effects().equals(List.of(heal)),"self-action repair discarded or replaced independent heal: "+kind);
                require(prepared.trigger().equals(saved.trigger())&&prepared.conditions().equals(conditions)
                                &&prepared.cooldownTicks()==saved.cooldownTicks(),"self-action repair changed trigger/chance/conditions/cooldown");
                var other=new NexusAbility.Effect(invalid.position(),new NexusAbility.TargetSpec(NexusAbility.Target.NEAREST,NexusAbility.Filter.ANY),invalid.action());
                require(NexusAbilityMetrics.possible(other,saved.trigger(),restored),"non-self action was rejected: "+kind);
                if(kind==NexusAbility.Kind.LOOK)require(NexusAbilityMetrics.possible(invalid,"tick",ItemStack.EMPTY),"mob-authored LOOK SELF was rejected");
                // Verify the exact native guard, rather than only testing the preparation predicate.
                var recipient=kind==NexusAbility.Kind.LEASH?cow:kind==NexusAbility.Kind.ANGER?zombie:actor;
                var before=recipient.position();float yaw=recipient.getYRot();
                NexusAbilityEffects.apply(invalid.action(),recipient,recipient,at,ItemStack.EMPTY);
                require(recipient.position().equals(before)&&recipient.getYRot()==yaw&&recipient.getVehicle()==null,
                        "native self-action counterexample changed position/riding: "+kind);
                require(!cow.isLeashed()&&zombie.getTarget()==null,"native self-action counterexample created leash/anger");
                if(kind==NexusAbility.Kind.MOUNT) {
                    restored.set(Content.NEXUS_ABILITY,prepared);actor.setItemInHand(InteractionHand.MAIN_HAND,restored);actor.setHealth(10);
                    for(int i=0;i<512&&actor.getHealth()==10;i++)NexusAbilityTriggers.operation("use_air",actor,ItemStack.EMPTY);
                    require(actor.getHealth()==11,"prepared native item dispatch failed to preserve exact heal");
                    NexusAbilityTriggers.operation("use_air",actor,ItemStack.EMPTY);
                    require(actor.getHealth()==11,"prepared program lost its native cooldown");
                }
            }
        } finally {actor.discard();cow.discard();zombie.discard();}
        var carriers=List.of(Items.CROSSBOW,Items.ECHO_SHARD,Items.DIAMOND_SWORD,Items.APPLE);
        for(int i=0;i<4096;i++) {
            var stack=carriers.get(i%carriers.size()).getDefaultInstance();
            var generated=NexusItemAbilityGenerator.generate(stack,net.minecraft.util.RandomSource.create(0x4d4f554e5453454cL+i),1,1);
            require(generated.effects().stream().noneMatch(effect->impossible.contains(effect.action().kind())
                    &&effect.target().mode()==NexusAbility.Target.SELF),"generator emitted impossible self action at seed index "+i);
        }
        checks.add("self actions: native guards confirm MOUNT/SWAP/LEASH/ANGER/player LOOK are inert; saved-stack preparation removes them while preserving heal/chance/cooldown; non-self and mob LOOK survive; 4096 generated programs checked");
    }

    private static void checkAbilityLore(net.minecraft.server.level.ServerLevel level,List<String> checks) {
        var actor=ProbeActors.create(level,new GameProfile(java.util.UUID.randomUUID(),"GV2RelicLore"));
        try {
            actor.setPos(net.minecraft.world.phys.Vec3.atCenterOf(level.getRespawnData().pos()).add(0,12,0));
            var arcane=NexusActiveActionCatalog.find(Govnoshevanie2.id("active/arcane_cone"));
            var frost=NexusActiveActionCatalog.find(Govnoshevanie2.id("active/frost_cone"));
            var effects=new java.util.ArrayList<NexusAbility.Effect>();
            // Same description with different powers represents two legitimate bonuses.
            for(int i=0;i<3;i++) {
                var definition=i<2?arcane:frost;
                var action=new NexusAbility.ActionSpec(NexusAbility.Kind.ACTIVE_ACTION,definition.id(),
                        new NexusAbility.Parameters(4+i*2,40,.1,1));
                effects.add(new NexusAbility.Effect(new NexusAbility.PositionSpec(NexusAbility.Position.AIM,0,0,0,.1),
                        new NexusAbility.TargetSpec(NexusAbility.Target.POINT,NexusAbility.Filter.ANY),action));
            }
            var ability=new NexusAbility("use_air",NexusAbility.Conditions.ALWAYS,effects,20);
            var stack=Items.ECHO_SHARD.getDefaultInstance();
            stack.set(Content.NEXUS_ABILITY,ability);
            var literal=net.minecraft.network.chat.Component.literal("kept player inscription");
            var distinct=Content.description(arcane.nameKey());
            var unknown=Content.description("item.govnoshevanie2.nexus_active.player_note.description");
            stack.set(DataComponents.LORE,new ItemLore(List.of(literal,distinct,unknown,literal)));
            NexusArtifacts.applyArtifact(stack,new NexusArtifacts.Stats(1,0,0,1,1));
            var legacy=new java.util.ArrayList<>(stack.get(DataComponents.LORE).lines());
            for(int i=0;i<40;i++)legacy.add(Content.description(arcane.descriptionKey()));
            legacy.add(Content.description(NexusActiveActionCatalog.find(Govnoshevanie2.id("active/arcane_bolt")).descriptionKey()));
            stack.set(DataComponents.LORE,new ItemLore(legacy));
            NexusArtifacts.refreshLegacy(stack,level.getServer());
            var expected=stack.get(DataComponents.LORE);
            require(countLoreKey(stack,arcane.descriptionKey())==0&&countLoreKey(stack,frost.descriptionKey())==0
                            &&countLoreKey(stack,NexusRelicLore.PREFIX+"magic_damage")==2
                            &&countLoreKey(stack,NexusRelicLore.PREFIX+"damage")==1
                            &&hasLoreValue(stack,NexusRelicLore.PREFIX+"magic_damage","4")
                            &&hasLoreValue(stack,NexusRelicLore.PREFIX+"magic_damage","6")
                            &&hasLoreValue(stack,NexusRelicLore.PREFIX+"damage","4")
                            &&stack.get(Content.NEXUS_ABILITY).effects().equals(effects),
                    "old active descriptions rebuild once per real numerical bonus without losing effects");
            require(countLoreKey(stack,"item.govnoshevanie2.nexus_active.arcane_bolt.description")==0,
                    "obsolete generated description survived refresh");
            require(expected.lines().stream().filter(literal::equals).count()==2&&expected.lines().contains(distinct)
                            &&expected.lines().contains(unknown),"refresh stripped unrelated literal/translated lore");
            actor.setItemInHand(InteractionHand.MAIN_HAND,stack);
            for(int i=0;i<32;i++) {
                NexusItemAbilityGenerator.refreshLore(stack);
                NexusArtifacts.refreshLegacy(stack,level.getServer());
                NexusAbilityRuntime.refund(actor,20);
                UseItemCallback.EVENT.invoker().interact(actor,level,InteractionHand.MAIN_HAND);
                require(expected.equals(stack.get(DataComponents.LORE)),"right-click/refresh grew or reordered relic lore at iteration "+i);
            }
            require(stack.get(Content.NEXUS_ABILITY).equals(ability),"lore repair changed the relic's ability");
            for(int i=0;i<256&&NexusAbilityJobs.pending(level)>0;i++)NexusAbilityJobs.tick(level);
            require(NexusAbilityJobs.pending(level)==0,"relic lore callbacks left ability jobs");
            checks.add("echo shard relic lore: 40 legacy duplicate active rows repaired; 32 native use callbacks and refreshes stay identical; distinct bonuses and player lore preserved");
        } finally {actor.discard();}
    }

    private static long countLoreKey(ItemStack stack,String key) {
        return stack.getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines().stream().filter(line->
                NexusRelicLore.key(line).equals(key)).count();
    }
    private static boolean hasLoreValue(ItemStack stack,String key,String value){
        return stack.getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines().stream().anyMatch(line->hasLoreValue(line,key,value));
    }
    private static boolean hasLoreValue(net.minecraft.network.chat.Component line,String key,String value){
        if(line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr){
            if(tr.getKey().equals(key)&&tr.getArgs().length>0&&String.valueOf(tr.getArgs()[0]).equals(value))return true;
            for(var argument:tr.getArgs())if(argument instanceof net.minecraft.network.chat.Component child&&hasLoreValue(child,key,value))return true;
        }
        return line.getSiblings().stream().anyMatch(child->hasLoreValue(child,key,value));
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
        require(drop.getCount() == 1 && drop.getMaxStackSize() == 64, "generated action relic is one item with a stack limit of sixty-four");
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
        require(restored.is(Items.ENCHANTED_BOOK) && restored.getCount() == 3 && restored.getMaxStackSize() == 64,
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
