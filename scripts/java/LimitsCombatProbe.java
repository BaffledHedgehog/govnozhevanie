package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Dev-only native server probe for movement, enchantment and vanilla melee knockback. */
public final class LimitsCombatProbe implements ModInitializer {
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> {
            try {
                ServerLevel level = server.overworld();
                Holder<Enchantment> sharpness = server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                        .getOrThrow(Enchantments.SHARPNESS);

                ItemEnchantments.Mutable mutable = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
                mutable.set(sharpness, 300);
                require(mutable.getLevel(sharpness) == 300, "Mutable.set must retain level 300");
                mutable.upgrade(sharpness, 512);
                require(mutable.getLevel(sharpness) == 512, "Mutable.upgrade must reach level 512");
                ItemEnchantments high = mutable.toImmutable();

                var ops = net.minecraft.resources.RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
                var json = ItemEnchantments.CODEC.encodeStart(ops, high).getOrThrow();
                ItemEnchantments diskRoundTrip = ItemEnchantments.CODEC.parse(ops, json).getOrThrow();
                require(diskRoundTrip.getLevel(sharpness) == 512, "ItemEnchantments data codec roundtrip must retain 512");

                RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess());
                ItemEnchantments.STREAM_CODEC.encode(buffer, high);
                ItemEnchantments wireRoundTrip = ItemEnchantments.STREAM_CODEC.decode(buffer);
                require(wireRoundTrip.getLevel(sharpness) == 255, "vanilla wire representation must clamp to 255");
                buffer.release();

                ItemStack enchantedStack = new ItemStack(Items.DIAMOND_SWORD);
                enchantedStack.set(net.minecraft.core.component.DataComponents.ENCHANTMENTS, high);
                ItemStack polymerStack = PolymerItemUtils.getPolymerItemStack(enchantedStack, PacketContext.get(), level.registryAccess());
                ItemStack restoredStack = PolymerItemUtils.getRealItemStack(polymerStack, level.registryAccess());
                require(restoredStack.get(net.minecraft.core.component.DataComponents.ENCHANTMENTS).getLevel(sharpness) == 512,
                        "Polymer item roundtrip must restore full server enchantment level");

                double speed = Attributes.MOVEMENT_SPEED.value().sanitizeValue(2048.0);
                require(speed == 2048.0, "movement_speed attribute must retain 2048");

                var profile = new GameProfile(UUID.nameUUIDFromBytes("GV2LimitsCombatProbe".getBytes(StandardCharsets.UTF_8)), "GV2LimitsProbe");
                var attacker = FakePlayer.get(level, profile);
                Zombie victim = EntityTypes.ZOMBIE.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
                require(victim != null, "zombie factory returned null");
                victim.setPos(0, 200, 0);
                attacker.setPos(0, 200, 2);
                DamageSource melee = new DamageSource(server.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE)
                        .getOrThrow(DamageTypes.PLAYER_ATTACK), attacker);

                attacker.setXRot(-75.0f);
                victim.setOnGround(true);
                victim.setDeltaMovement(Vec3.ZERO);
                victim.knockback(1.0, 0, 1.0, melee, 0.0f, false);
                Vec3 upward = victim.getDeltaMovement();
                require(victim.needsSync, "native knockback must mark velocity for sync");
                require(upward.distanceTo(new Vec3(0, .4, -1)) < 1e-9,
                        "grounded melee must retain vanilla horizontal impulse and 0.4 upward cap");

                attacker.setXRot(75.0f);
                victim.setDeltaMovement(Vec3.ZERO);
                victim.needsSync = false;
                victim.knockback(1.0, 0, 1.0, melee, 0.0f, false);
                Vec3 downward = victim.getDeltaMovement();
                require(downward.distanceTo(upward) < 1e-9, "attacker pitch must not change native knockback");
                require(victim.needsSync, "native knockback must mark velocity for sync");
                victim.setOnGround(false);
                victim.setDeltaMovement(0, -.2, 0);
                victim.knockback(1.0, 0, 1.0, melee, 0.0f, false);
                require(victim.getDeltaMovement().distanceTo(new Vec3(0, -.2, -1)) < 1e-9,
                        "airborne melee must preserve existing vertical motion");
                victim.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
                victim.setDeltaMovement(Vec3.ZERO);
                victim.needsSync = false;
                victim.knockback(1.0, 0, 1.0, melee, 0.0f, false);
                require(victim.getDeltaMovement().equals(Vec3.ZERO) && !victim.needsSync,
                        "full native knockback resistance must prevent velocity changes");
                victim.discard();
                attacker.discard();
                System.out.println("GV2_LIMITS_COMBAT_OK stored=512 wire=255 speed=2048 knockback=vanilla pitch-independent grounded/airborne/resistance");
            } catch (Throwable error) {
                System.err.println("GV2_LIMITS_COMBAT_FAILED " + error);
                throw new IllegalStateException("GV2 limits/combat probe failed", error);
            }
        }));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
