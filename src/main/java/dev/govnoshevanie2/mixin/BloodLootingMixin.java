package dev.govnoshevanie2.mixin;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.BloodWandItem;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.storage.loot.LootContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
@Mixin(net.minecraft.world.level.storage.loot.functions.EnchantedCountIncreaseFunction.class)
abstract class BloodLootingMixin {
    @WrapOperation(method="run",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/enchantment/EnchantmentHelper;getEnchantmentLevel(Lnet/minecraft/core/Holder;Lnet/minecraft/world/entity/LivingEntity;)I"))
    private int gv2$captured(Holder<Enchantment> enchantment,LivingEntity entity,Operation<Integer> original,@Local(argsOnly=true)LootContext context){return BloodWandItem.lootLevel(enchantment,entity,context,original);}
}
@Mixin(net.minecraft.world.level.storage.loot.predicates.LootItemRandomChanceWithEnchantedBonusCondition.class)
abstract class BloodLootChanceMixin {
    @WrapOperation(method="test(Lnet/minecraft/world/level/storage/loot/LootContext;)Z",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/enchantment/EnchantmentHelper;getEnchantmentLevel(Lnet/minecraft/core/Holder;Lnet/minecraft/world/entity/LivingEntity;)I"))
    private int gv2$captured(Holder<Enchantment> enchantment,LivingEntity entity,Operation<Integer> original,@Local(argsOnly=true)LootContext context){return BloodWandItem.lootLevel(enchantment,entity,context,original);}
}
