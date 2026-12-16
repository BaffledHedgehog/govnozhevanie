package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.govnoshevanie2.NexusEnchantmentDiscovery;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.item.enchantment.providers.SingleEnchantment;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hooks native candidate selection, never enchantment reads, merging, or effects. */
public final class NexusEnchantmentDiscoveryMixins {
    private NexusEnchantmentDiscoveryMixins() {}

    @Mixin(EnchantmentHelper.class)
    public static abstract class Candidates {
        @WrapMethod(method = "getAvailableEnchantmentResults")
        private static List<EnchantmentInstance> gv2$pool(int power, ItemStack item,
                Stream<Holder<Enchantment>> pool, Operation<List<EnchantmentInstance>> original) {
            return original.call(power, item, NexusEnchantmentDiscovery.filter(pool));
        }
    }

    @Mixin(EnchantmentMenu.class)
    public static abstract class Table {
        @Shadow @Final private ContainerLevelAccess access;
        @WrapMethod(method = "getEnchantmentList")
        private List<EnchantmentInstance> gv2$table(RegistryAccess registries, ItemStack item,
                int slot, int cost, Operation<List<EnchantmentInstance>> original) {
            return access.evaluate((level, pos) -> NexusEnchantmentDiscovery.in(level,
                    () -> original.call(registries, item, slot, cost)), List.of());
        }
    }

    // In 26.3 villager book/equipment trades use these same native loot functions.
    @Mixin({EnchantRandomlyFunction.class, EnchantWithLevelsFunction.class, SetEnchantmentsFunction.class})
    public static abstract class Loot {
        @WrapMethod(method = "run")
        private ItemStack gv2$loot(ItemStack item, LootContext context, Operation<ItemStack> original) {
            return NexusEnchantmentDiscovery.in(context.getLevel(), () -> original.call(item, context));
        }
    }

    @Mixin(EnchantRandomlyFunction.class)
    public static abstract class RandomLoot {
        @ModifyExpressionValue(method = "run", at = @At(value = "INVOKE",
                target = "Ljava/util/stream/Stream;filter(Ljava/util/function/Predicate;)Ljava/util/stream/Stream;"))
        private Stream<Holder<Enchantment>> gv2$randomPool(Stream<Holder<Enchantment>> pool) {
            return NexusEnchantmentDiscovery.filter(pool);
        }
    }

    @Mixin(SetEnchantmentsFunction.class)
    public static abstract class FixedLoot {
        @WrapOperation(method = {"lambda$run$1", "lambda$run$2"}, at = @At(value = "INVOKE",
                target = "Lnet/minecraft/world/item/enchantment/ItemEnchantments$Mutable;set(Lnet/minecraft/core/Holder;I)V"))
        private static void gv2$fixed(ItemEnchantments.Mutable values, Holder<Enchantment> enchantment,
                int level, Operation<Void> original) {
            if (NexusEnchantmentDiscovery.allowed(enchantment)) original.call(values, enchantment, level);
        }
    }

    @Mixin(Mob.class)
    public static abstract class Equipment {
        @WrapMethod(method = "enchantSpawnedEquipment")
        private void gv2$equipment(ServerLevelAccessor level, EquipmentSlot slot, RandomSource random,
                float chance, DifficultyInstance difficulty, Operation<Void> original) {
            NexusEnchantmentDiscovery.in(level.getLevel(), () -> {
                original.call(level, slot, random, chance, difficulty); return null;
            });
        }
    }

    @Mixin(SingleEnchantment.class)
    public static abstract class SingleProvider {
        @Shadow public abstract Holder<Enchantment> enchantment();
        @Inject(method = "enchant", at = @At("HEAD"), cancellable = true)
        private void gv2$single(ItemStack item, ItemEnchantments.Mutable enchantments,
                RandomSource random, DifficultyInstance difficulty, CallbackInfo ci) {
            if (!NexusEnchantmentDiscovery.allowed(enchantment())) ci.cancel();
        }
    }
}
