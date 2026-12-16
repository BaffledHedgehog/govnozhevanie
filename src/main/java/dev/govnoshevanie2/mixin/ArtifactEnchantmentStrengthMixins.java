package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.ArtifactEnchanting;
import dev.govnoshevanie2.ArtifactPassives;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.ApplyBonusCount;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.At;

/** Adds artifact levels to local enchantment views without changing item components. */
public final class ArtifactEnchantmentStrengthMixins {
    private ArtifactEnchantmentStrengthMixins() {}

    @Mixin(EnchantmentHelper.class)
    public static abstract class Helper {
        @ModifyReturnValue(method="getItemEnchantmentLevel", at=@At("RETURN"))
        private static int gv2$directStrength(int level, net.minecraft.core.Holder<net.minecraft.world.item.enchantment.Enchantment> enchantment, ItemInstance item) {
            return item instanceof ItemStack stack ? ArtifactEnchanting.directLevel(level, stack) : level;
        }

        @WrapMethod(method="modifyDamage")
        private static float gv2$weaponDamage(net.minecraft.server.level.ServerLevel level, ItemStack stack, Entity entity,
                                               net.minecraft.world.damagesource.DamageSource source, float amount,
                                               Operation<Float> original) {
            if (source.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)
                return ArtifactEnchanting.withOwner(player, () -> original.call(level, stack, entity, source, amount));
            return original.call(level, stack, entity, source, amount);
        }

        @WrapMethod(method="modifyFallBasedDamage")
        private static float gv2$fallWeaponDamage(net.minecraft.server.level.ServerLevel level, ItemStack stack, Entity entity,
                                                   net.minecraft.world.damagesource.DamageSource source, float amount,
                                                   Operation<Float> original) {
            if (source.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)
                return ArtifactEnchanting.withOwner(player, () -> original.call(level, stack, entity, source, amount));
            return original.call(level, stack, entity, source, amount);
        }

        @WrapMethod(method="modifyArmorEffectiveness")
        private static float gv2$armorEffectiveness(net.minecraft.server.level.ServerLevel level, ItemStack stack, Entity entity,
                                                     net.minecraft.world.damagesource.DamageSource source, float amount,
                                                     Operation<Float> original) {
            if (source.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)
                return ArtifactEnchanting.withOwner(player, () -> original.call(level, stack, entity, source, amount));
            return original.call(level, stack, entity, source, amount);
        }

        @WrapMethod(method="modifyKnockback")
        private static float gv2$knockbackEnchantment(net.minecraft.server.level.ServerLevel level, ItemStack stack, Entity entity,
                                                       net.minecraft.world.damagesource.DamageSource source, float amount,
                                                       Operation<Float> original) {
            if (source.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)
                return ArtifactEnchanting.withOwner(player, () -> original.call(level, stack, entity, source, amount));
            return original.call(level, stack, entity, source, amount);
        }

        @WrapOperation(method="runIterationOnItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/enchantment/EnchantmentHelper$EnchantmentVisitor;)V",
                at=@At(value="INVOKE", target="Lnet/minecraft/world/item/ItemStack;getOrDefault(Lnet/minecraft/core/component/DataComponentType;Ljava/lang/Object;)Ljava/lang/Object;"))
        private static Object gv2$virtualVisitor(ItemStack stack, net.minecraft.core.component.DataComponentType<?> component, Object fallback,
                                                  Operation<Object> original) {
            Object value = original.call(stack, component, fallback);
            if (component != DataComponents.ENCHANTMENTS || !(value instanceof ItemEnchantments ench)) return value;
            return ArtifactEnchanting.virtual(stack, ench);
        }

        @WrapOperation(method="runIterationOnItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlot;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/enchantment/EnchantmentHelper$EnchantmentInSlotVisitor;)V",
                at=@At(value="INVOKE", target="Lnet/minecraft/world/item/ItemStack;get(Lnet/minecraft/core/component/DataComponentType;)Ljava/lang/Object;"))
        private static Object gv2$virtualEquipped(ItemStack stack, net.minecraft.core.component.DataComponentType<?> component,
                                                   Operation<Object> original, @Local(argsOnly=true) LivingEntity entity) {
            Object value = original.call(stack, component);
            if (component != DataComponents.ENCHANTMENTS || !(value instanceof ItemEnchantments ench)) return value;
            return ArtifactEnchanting.virtual(stack, ench, entity);
        }
    }

    /** Preserve the shooter context when native helpers iterate over copied weapon stacks. */
    @Mixin(EnchantmentHelper.class)
    public static abstract class EntityScopedHelpers {
        @WrapOperation(method="processProjectileCount", at=@At(value="INVOKE", target="Lnet/minecraft/world/item/enchantment/EnchantmentHelper;runIterationOnItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/enchantment/EnchantmentHelper$EnchantmentVisitor;)V"))
        private static void gv2$projectileCount(ItemStack stack, @Coerce Object visitor,
                                                Operation<Void> original, @Local(argsOnly=true) Entity shooter) {
            if (shooter instanceof net.minecraft.server.level.ServerPlayer player)
                ArtifactEnchanting.withOwner(player, () -> { original.call(stack, visitor); return null; });
            else original.call(stack, visitor);
        }

        @WrapOperation(method="processProjectileSpread", at=@At(value="INVOKE", target="Lnet/minecraft/world/item/enchantment/EnchantmentHelper;runIterationOnItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/enchantment/EnchantmentHelper$EnchantmentVisitor;)V"))
        private static void gv2$projectileSpread(ItemStack stack, @Coerce Object visitor,
                                                  Operation<Void> original, @Local(argsOnly=true) Entity shooter) {
            if (shooter instanceof net.minecraft.server.level.ServerPlayer player)
                ArtifactEnchanting.withOwner(player, () -> { original.call(stack, visitor); return null; });
            else original.call(stack, visitor);
        }

        @WrapOperation(method="onProjectileSpawned", at=@At(value="INVOKE", target="Lnet/minecraft/world/item/enchantment/EnchantmentHelper;runIterationOnItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/enchantment/EnchantmentHelper$EnchantmentVisitor;)V"))
        private static void gv2$projectileSpawned(ItemStack stack, @Coerce Object visitor,
                                                   Operation<Void> original, @Local(argsOnly=true) Projectile projectile) {
            if (projectile.getOwner() instanceof net.minecraft.server.level.ServerPlayer player)
                ArtifactEnchanting.withOwner(player, () -> { original.call(stack, visitor); return null; });
            else original.call(stack, visitor);
        }

        @WrapOperation(method="onHitBlock", at=@At(value="INVOKE", target="Lnet/minecraft/world/item/enchantment/EnchantmentHelper;runIterationOnItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/enchantment/EnchantmentHelper$EnchantmentVisitor;)V"))
        private static void gv2$projectileHitBlock(ItemStack stack, @Coerce Object visitor,
                                                    Operation<Void> original, @Local(argsOnly=true) LivingEntity entity) {
            if (entity instanceof net.minecraft.server.level.ServerPlayer player)
                ArtifactEnchanting.withOwner(player, () -> { original.call(stack, visitor); return null; });
            else original.call(stack, visitor);
        }
    }

    /** Loot tool stacks can be copies; bind the native loot actor for Fortune's helper read. */
    @Mixin(EnchantmentHelper.class)
    public static abstract class NativeAttributes {
        @WrapMethod(method="forEachModifier(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlot;Ljava/util/function/BiConsumer;)V")
        private static void gv2$nativeSlot(ItemStack item,net.minecraft.world.entity.EquipmentSlot slot,
                java.util.function.BiConsumer<net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute>,net.minecraft.world.entity.ai.attributes.AttributeModifier> consumer,Operation<Void> original) {
            ArtifactEnchanting.nativeAttributes(()->{original.call(item,slot,consumer);return null;});
        }
        @WrapMethod(method="forEachModifier(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlotGroup;Ljava/util/function/BiConsumer;)V")
        private static void gv2$nativeGroup(ItemStack item,net.minecraft.world.entity.EquipmentSlotGroup slot,
                java.util.function.BiConsumer<net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute>,net.minecraft.world.entity.ai.attributes.AttributeModifier> consumer,Operation<Void> original) {
            ArtifactEnchanting.nativeAttributes(()->{original.call(item,slot,consumer);return null;});
        }
    }
    @Mixin(ItemStack.class)
    public static abstract class Wear {
        @WrapOperation(method="processDurabilityChange",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/enchantment/EnchantmentHelper;processDurabilityChange(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;I)I"))
        private int gv2$wearStrength(net.minecraft.server.level.ServerLevel level,ItemStack item,int amount,Operation<Integer> original,
                @Local(argsOnly=true) net.minecraft.server.level.ServerPlayer player) {
            return player==null?original.call(level,item,amount):ArtifactEnchanting.withOwner(player,()->original.call(level,item,amount));
        }
    }
    @Mixin(ApplyBonusCount.class)
    public static abstract class Loot {
        @WrapOperation(method="run", at=@At(value="INVOKE", target="Lnet/minecraft/world/item/enchantment/EnchantmentHelper;getItemEnchantmentLevel(Lnet/minecraft/core/Holder;Lnet/minecraft/world/item/ItemInstance;)I"))
        private int gv2$lootStrength(net.minecraft.core.Holder<net.minecraft.world.item.enchantment.Enchantment> enchantment,
                                     ItemInstance item, Operation<Integer> original, @Local(argsOnly=true) LootContext context) {
            int level = original.call(enchantment, item);
            var actor = context.getOptional(LootContextParams.THIS_ENTITY);
            if (level > 0 && item instanceof ItemStack stack && ArtifactEnchanting.owner(stack) == null
                    && actor instanceof net.minecraft.server.level.ServerPlayer player)
                return (int)Math.min(Integer.MAX_VALUE, (long)level
                        + ArtifactPassives.fractional(player, ArtifactPassives.value(player, "enchantment_strength")));
            return level;
        }
    }
}
