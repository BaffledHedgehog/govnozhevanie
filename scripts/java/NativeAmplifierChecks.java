package dev.govnoshevanie2;

import io.netty.buffer.Unpooled;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import java.util.Optional;

/** Native server state, persistence, numerical behavior and packet checks; no client-HUD claims. */
final class NativeAmplifierChecks {
    static void run(ServerLevel level, Vec3 at, List<String> checks) {
        var dimensions=net.minecraft.world.entity.EntityDimensions.scalable(2,3).scale(Float.MAX_VALUE);
        require(Float.isFinite(dimensions.width())&&Float.isFinite(dimensions.height())&&Float.isFinite(dimensions.eyeHeight()),"derived float dimensions remain finite at representational limit");
        var ops = RegistryOps.create(NbtOps.INSTANCE, level.registryAccess());
        for (int amplifier : new int[]{0, 5, 28, 29, 31, 32, 255, 256, 1000, Integer.MAX_VALUE}) {
            var effect = new MobEffectInstance(MobEffects.HASTE, 1200, amplifier);
            require(effect.getAmplifier() == amplifier, "constructor truncated amplifier " + amplifier);
            require(new MobEffectInstance(effect).getAmplifier() == amplifier, "copy truncated amplifier");
            var encoded = MobEffectInstance.CODEC.encodeStart(ops, effect).getOrThrow();
            require(MobEffectInstance.CODEC.parse(ops, encoded).getOrThrow().getAmplifier() == amplifier, "effect codec truncated amplifier");
            var potion = new PotionContents(Optional.empty(), Optional.empty(), List.of(effect), Optional.empty());
            var potionTag = PotionContents.CODEC.encodeStart(ops, potion).getOrThrow();
            var decoded = PotionContents.CODEC.parse(ops, potionTag).getOrThrow();
            require(decoded.customEffects().getFirst().getAmplifier() == amplifier, "native potion custom effect truncated amplifier");
            var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
            try {
                ClientboundUpdateMobEffectPacket.STREAM_CODEC.encode(buffer, new ClientboundUpdateMobEffectPacket(42, effect, true));
                var packet = ClientboundUpdateMobEffectPacket.STREAM_CODEC.decode(buffer);
                require(packet.getEffectAmplifier() == amplifier && !buffer.isReadable(), "native effect packet VarInt failed");
            } finally { buffer.release(); }
        }
        require(new MobEffectInstance(MobEffects.HASTE, 100, -1).getAmplifier() == 0, "negative amplifier guard lost");
        checks.add("native amplifier: ctor/copy/effect/potion codecs and packet VarInt preserve1000/intMAX");

        var cow = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
        cow.setPos(at); cow.setNoAi(true);
        try {
            cow.addEffect(new MobEffectInstance(MobEffects.HASTE, 1200, 1000));
            var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            cow.saveWithoutId(output);
            var restored = EntityTypes.COW.create(level, EntitySpawnReason.LOAD);
            try {
                restored.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), output.buildResult()));
                require(restored.getEffect(MobEffects.HASTE).getAmplifier() == 1000, "native living entity NBT truncated amplifier");
            } finally { restored.discard(); }
            for (var holder : List.of(MobEffects.POISON, MobEffects.WITHER, MobEffects.REGENERATION))
                for (int amplifier : new int[]{32, 64, 256, 1000, Integer.MAX_VALUE})
                    require(holder.value().shouldApplyEffectTickThisTick(1, amplifier), "wrapped periodic cadence");
            cow.setHealth(1);
            MobEffects.REGENERATION.value().applyEffectTick(level, cow, 1000);
            require(cow.getHealth() == cow.getMaxHealth(), "high regeneration failed to scale");
            MobEffects.POISON.value().applyEffectTick(level, cow, 1000);
            require(cow.isAlive() && cow.getHealth() >= 1 && cow.getHealth() < 2, "high poison must remain nonlethal");
            cow.setInvulnerableTime(0); cow.damageCooldownTime=0; cow.hurtTime=0; cow.setHealth(cow.getMaxHealth());
            MobEffects.WITHER.value().applyEffectTick(level, cow, 256);
            require(cow.getHealth() == cow.getMaxHealth() - 2, "high wither failed to scale beyond vanilla floor");
            cow.setHealth(1);
            MobEffects.INSTANT_HEALTH.value().applyEffectTick(level, cow, 29);
            require(cow.getHealth() == cow.getMaxHealth(), "instant healing integer shift overflow");
            var zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
            try {
                zombie.setHealth(1);
                MobEffects.INSTANT_DAMAGE.value().applyInstantaneousEffect(level, null, null, zombie, 1000, .5);
                require(zombie.getHealth() == zombie.getMaxHealth(), "high instantaneous undead inversion lost");
            } finally { zombie.discard(); }
            double[] modifierAmount = {0};
            MobEffects.STRENGTH.value().createModifiers(Integer.MAX_VALUE, (attribute, modifier) -> modifierAmount[0] = modifier.amount());
            require(modifierAmount[0] > 0 && Double.isFinite(modifierAmount[0]), "attribute amplifier+1 overflow");
            cow.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 100, Integer.MAX_VALUE));
            require(cow.getAbsorptionAmount() > 0 && Float.isFinite(cow.getAbsorptionAmount()), "absorption integer overflow");
        } finally { cow.discard(); }
        checks.add("native amplifier: entityNBT/periodiccadence/regen/wither/nonlethalpoison/instantundead/attribute/absorption");
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "GV2Amplifier"),
                net.minecraft.server.level.ClientInformation.createDefault());
        player.getFoodData().setFoodLevel(7);
        player.getFoodData().setSaturation(0);
        MobEffects.SATURATION.value().applyEffectTick(level, player, Integer.MAX_VALUE);
        require(player.getFoodData().getFoodLevel() == 20 && player.getFoodData().getSaturationLevel() == 20,
                "saturation intMAX nutrition overflow");
        MobEffects.HUNGER.value().applyEffectTick(level, player, Integer.MAX_VALUE);
        var foodOutput = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        player.getFoodData().addAdditionalSaveData(foodOutput);
        require(foodOutput.buildResult().getFloatOr("foodExhaustionLevel", 0) > 0, "hunger intMAX exhaustion overflow");
        // The synthetic player is never added or connected and requires no world removal hooks.
        checks.add("native amplifier: intMAX hunger/saturation retain positive native food math");
        var foodItem = net.minecraft.world.item.Items.APPLE.getDefaultInstance();
        foodItem.set(net.minecraft.core.component.DataComponents.FOOD,
                new net.minecraft.world.food.FoodProperties(Integer.MAX_VALUE, Float.MAX_VALUE, true));
        var nativeFood = new net.minecraft.world.food.FoodData();
        nativeFood.setFoodLevel(10); nativeFood.setSaturation(0);
        nativeFood.eat(foodItem.get(net.minecraft.core.component.DataComponents.FOOD));
        require(nativeFood.getFoodLevel() == 20 && nativeFood.getSaturationLevel() == 20,
                "native food component intMAX nutrition overflow");
        nativeFood.setFoodLevel(10); nativeFood.setSaturation(0); nativeFood.eat(3, .5f);
        require(nativeFood.getFoodLevel() == 13 && nativeFood.getSaturationLevel() == 3,
                "ordinary native food math changed");
        nativeFood.setFoodLevel(10); nativeFood.eat(Integer.MAX_VALUE, 1);
        require(nativeFood.getFoodLevel() == 20 && nativeFood.getSaturationLevel() == 20,
                "native action-style food intMAX nutrition overflow");
        checks.add("native food: intMAX component/action nutrition fills hunger20; ordinary arithmetic unchanged");
        player.totalExperience = Integer.MAX_VALUE - 10;
        player.setScore(Integer.MAX_VALUE - 10);
        player.experienceLevel = 0; player.experienceProgress = 0;
        player.giveExperiencePoints(100);
        require(player.totalExperience == Integer.MAX_VALUE && player.getScore() == Integer.MAX_VALUE,
                "native XP total/score positive addition overflow");
        require(player.experienceLevel > 0 && Float.isFinite(player.experienceProgress),
                "overflow repair skipped native XP progress/level growth");
        player.totalExperience = 100; player.setScore(100);
        player.experienceLevel = 10; player.experienceProgress = .5f;
        player.giveExperiencePoints(-5);
        require(player.totalExperience == 95 && player.getScore() == 95 && player.experienceLevel == 10,
                "ordinary negative XP/score delta changed");
        player.setScore(10); player.increaseScore(-20);
        require(player.getScore() == -10, "native negative score semantics lost");
        player.setScore(Integer.MIN_VALUE + 1); player.increaseScore(-100);
        require(player.getScore() == Integer.MIN_VALUE, "negative score integer overflow");
        checks.add("native XP: overflowing totals/scores saturate int representation; native level growth and ordinary negative deltas preserved");
        var cooldowns = new net.minecraft.world.item.ItemCooldowns();
        var cooldownStack = net.minecraft.world.item.Items.STICK.getDefaultInstance();
        var cooldownGroup = Govnoshevanie2.id("artifact/cooldown_overflow_check");
        cooldownStack.set(net.minecraft.core.component.DataComponents.USE_COOLDOWN,
                new net.minecraft.world.item.component.UseCooldown(Integer.MAX_VALUE / 20f, Optional.of(cooldownGroup)));
        int nativeDuration = cooldownStack.get(net.minecraft.core.component.DataComponents.USE_COOLDOWN).ticks();
        require(nativeDuration == Integer.MAX_VALUE, "native use cooldown component duration conversion");
        cooldowns.tick();
        cooldowns.addCooldown(cooldownStack, nativeDuration);
        require(cooldowns.isOnCooldown(cooldownStack), "overflowing native cooldown missing immediately");
        cooldowns.tick();
        require(cooldowns.isOnCooldown(cooldownStack) && Float.isFinite(cooldowns.getCooldownPercent(cooldownStack, .5f)),
                "overflowing native cooldown expired on its first tick");
        cooldowns.removeCooldown(cooldownGroup);
        require(!cooldowns.isOnCooldown(cooldownStack), "overflowing native cooldown explicit removal failed");
        cooldowns.addCooldown(cooldownStack, Integer.MAX_VALUE);
        cooldowns.addCooldown(cooldownStack, 2);
        cooldowns.tick();
        require(cooldowns.isOnCooldown(cooldownStack), "ordinary replacement cooldown expired early");
        cooldowns.tick();
        require(!cooldowns.isOnCooldown(cooldownStack), "ordinary replacement cooldown failed to expire");
        checks.add("native cooldowns: intMAX duration survives tick1/removes cleanly; ordinary replacement duration remains native");
        attributeRanges(level, checks);
    }

    private static void attributeRanges(ServerLevel level, List<String> checks) {
        for (var type : List.of(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE,
                net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH)) {
            var range = (net.minecraft.world.entity.ai.attributes.RangedAttribute) type.value();
            var ordinary = new net.minecraft.world.entity.ai.attributes.AttributeInstance(type, ignored -> {});
            ordinary.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                    net.minecraft.resources.Identifier.withDefaultNamespace("ordinary_check"), 5000,
                    net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
            require(ordinary.getValue() == range.getMaxValue(), "ordinary attribute upper limit changed");
            for (String prefix : List.of("artifact/", "ability/")) {
                var generated = new net.minecraft.world.entity.ai.attributes.AttributeInstance(type, ignored -> {});
                var id = Govnoshevanie2.id(prefix + "upper_range_check");
                generated.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(id, 5000,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
                require(generated.getValue() >= 5000, "procedural attribute still clamped " + prefix);
                generated.removeModifier(id);
                generated.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(id, -Double.MAX_VALUE,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
                require(generated.getValue() == range.getMinValue(), "generated attribute lost native minimum");
                generated.removeModifier(id);
                generated.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(id, Double.MAX_VALUE,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
                double representable = type == net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH
                        ? Float.MAX_VALUE : Double.MAX_VALUE;
                require(generated.getValue() == representable, "generated attribute overflow not finite");
            }
        }
        var health = new net.minecraft.world.entity.ai.attributes.AttributeInstance(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH, ignored -> {});
        MobEffects.HEALTH_BOOST.value().createModifiers(1000, (attribute, modifier) -> health.addTransientModifier(modifier));
        require(health.getValue() > 4000, "high native health boost still capped");
        var live = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
        try {
            live.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).addTransientModifier(
                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(Govnoshevanie2.id("artifact/health_check"), 5000,
                            net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
            live.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE).addTransientModifier(
                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(Govnoshevanie2.id("ability/attack_check"), 5000,
                            net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
            live.setHealth(live.getMaxHealth());
            require(live.getMaxHealth() > 5000 && live.getHealth() > 5000
                    && live.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) > 5000,
                    "native living entity health/attack remains capped");
            for (var type : List.of(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH,
                    net.minecraft.world.entity.ai.attributes.Attributes.SCALE,
                    net.minecraft.world.entity.ai.attributes.Attributes.MAX_ABSORPTION)) {
                if (type == net.minecraft.world.entity.ai.attributes.Attributes.MAX_ABSORPTION)
                    live.getAttribute(type).setBaseValue(1);
                live.getAttribute(type).addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        Govnoshevanie2.id("ability/float_overflow_check"), Double.MAX_VALUE,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            }
            require(Float.isFinite(live.getMaxHealth()) && live.getMaxHealth() == Float.MAX_VALUE,
                    "native max health float getter overflow");
            require(Float.isFinite(live.getScale()) && live.getScale() == Float.MAX_VALUE,
                    "native scale float getter overflow");
            require(Float.isFinite(live.getMaxAbsorption()) && live.getMaxAbsorption() == Float.MAX_VALUE,
                    "native max absorption float getter overflow");
            live.setHealth(live.getMaxHealth()); live.setAbsorptionAmount(live.getMaxAbsorption());
            require(Float.isFinite(live.getHealth()) && Float.isFinite(live.getAbsorptionAmount()),
                    "native health/absorption storage overflow");
        } finally { live.discard(); }
        checks.add("native attributes: procedural health/attack5000; ordinary caps/minimums preserved; finite overflow and high effect values");
    }

    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
