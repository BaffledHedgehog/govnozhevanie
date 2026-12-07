package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.KatanaDash;
import dev.govnoshevanie2.WeaponDamageSource;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Run native spear contact combat with the casting sword, independently of the melee swing cooldown. */
@Mixin(Player.class)
abstract class KatanaAttackMixin {
    @WrapOperation(method="stabAttack",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/player/Player;getItemBySlot(Lnet/minecraft/world/entity/EquipmentSlot;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack gv2$castingWeapon(Player player, EquipmentSlot slot, Operation<ItemStack> original) {
        var attack=KatanaDash.attack(player);
        return attack==null ? original.call(player,slot) : attack.weapon();
    }
    @WrapOperation(method="stabAttack",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/player/Player;createAttackSource(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/damagesource/DamageSource;"))
    private DamageSource gv2$castingSource(Player player, ItemStack weapon, Operation<DamageSource> original) {
        var source=original.call(player,weapon);
        return KatanaDash.attack(player)==null ? source : new WeaponDamageSource(source,weapon);
    }
    @WrapOperation(method="stabAttack",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/player/Player;getEnchantedDamage(Lnet/minecraft/world/entity/Entity;FLnet/minecraft/world/damagesource/DamageSource;)F"))
    private float gv2$castingEnchantments(Player player, Entity target, float damage, DamageSource source, Operation<Float> original) {
        var attack=KatanaDash.attack(player);
        return attack==null ? original.call(player,target,damage,source)
                : EnchantmentHelper.modifyDamage(((ServerPlayer)player).level(),attack.weapon(),target,source,damage);
    }
    /** Scale the completed contact hit, including enchantments, only inside the dash scope. */
    @ModifyArg(method="stabAttack",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;hurtOrSimulate(Lnet/minecraft/world/damagesource/DamageSource;F)Z"),index=1)
    private float gv2$dashDamage(float damage) {
        return KatanaDash.attack((Player)(Object)this)==null ? damage : damage * .4F;
    }
    @WrapOperation(method="stabAttack",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/player/Player;getAttackStrengthScale(F)F"))
    private float gv2$abilityEnchantScale(Player player,float partialTick,Operation<Float> original) {
        return KatanaDash.attack(player)==null ? original.call(player,partialTick) : 1;
    }
    @WrapOperation(method="stabAttack",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/player/Player;baseDamageScaleFactor()F"))
    private float gv2$abilityDamageScale(Player player,Operation<Float> original) {
        return KatanaDash.attack(player)==null ? original.call(player) : 1;
    }
}
