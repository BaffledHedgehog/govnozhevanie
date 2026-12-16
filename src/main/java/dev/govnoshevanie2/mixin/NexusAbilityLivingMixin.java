package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusAbilityRuntime;
import dev.govnoshevanie2.NexusAbilityTriggers;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(LivingEntity.class)
abstract class NexusAbilityLivingMixin {
    @Unique private int gv2$abilityState;
    @Unique private boolean gv2$abilityStateKnown;
    @Unique private float gv2$healthBeforeHeal;
    @Inject(method = "tick", at = @At("TAIL"))
    private void gv2$abilityTick(CallbackInfo ci) {
        LivingEntity self = (LivingEntity)(Object)this;
        if (!(self.level() instanceof ServerLevel) || self.tickCount % 10 != 0) return;
        if (!NexusAbilityRuntime.hasAbilities(self)) { gv2$abilityStateKnown = false; return; }
        int now = NexusAbilityTriggers.state(self);
        if (gv2$abilityStateKnown) {
            NexusAbilityTriggers.transitions(self, gv2$abilityState, now);
        }
        gv2$abilityState = now; gv2$abilityStateKnown = true;
        if (self.tickCount % 20 == 0) NexusAbilityTriggers.timers(self);
    }
    @Unique private void gv2$fire(String event, ItemStack stack) {
        LivingEntity self = (LivingEntity)(Object)this;
        NexusAbilityTriggers.fire(event, self, null, self.position(), stack);
    }
    @Inject(method = "jumpFromGround", at = @At("TAIL"))
    private void gv2$jump(CallbackInfo ci) { gv2$fire("jump", null); }
    @Inject(method = "causeFallDamage", at = @At("RETURN"))
    private void gv2$land(double distance, float multiplier, DamageSource source, CallbackInfoReturnable<Boolean> cir) { if (distance > 0) gv2$fire("land", null); }
    @Inject(method = "onEquipItem", at = @At("TAIL"))
    private void gv2$equip(EquipmentSlot slot, ItemStack oldItem, ItemStack newItem, CallbackInfo ci) {
        if (ItemStack.isSameItemSameComponents(oldItem, newItem)) return;
        if (!oldItem.isEmpty()) gv2$fire("unequip", oldItem);
        if (!newItem.isEmpty()) gv2$fire("equip", newItem);
    }
    @Inject(method = "onEquippedItemBroken", at = @At("HEAD"))
    private void gv2$broken(ItemStack stack, EquipmentSlot slot, CallbackInfo ci) { gv2$fire("item_break", stack); }
    @Inject(method = "take", at = @At("HEAD"))
    private void gv2$pickup(Entity entity, int count, CallbackInfo ci) {
        if (count > 0 && entity instanceof ItemEntity item) gv2$fire("pickup", item.getItem());
    }
    @Inject(method = "createItemStackToDrop", at = @At("RETURN"))
    private void gv2$drop(ItemStack stack, boolean random, boolean retainOwnership, CallbackInfoReturnable<ItemEntity> cir) {
        if (cir.getReturnValue() != null) gv2$fire("drop", cir.getReturnValue().getItem());
    }
    @Inject(method = "heal", at = @At("HEAD"))
    private void gv2$beforeHeal(float amount, CallbackInfo ci) { gv2$healthBeforeHeal = ((LivingEntity)(Object)this).getHealth(); }
    @Inject(method = "heal", at = @At("TAIL"))
    private void gv2$heal(float amount, CallbackInfo ci) {
        if (((LivingEntity)(Object)this).getHealth() > gv2$healthBeforeHeal) gv2$fire("heal", null);
    }
    @Inject(method = "checkTotemDeathProtection", at = @At("RETURN"))
    private void gv2$totem(DamageSource source, CallbackInfoReturnable<Boolean> cir) { if (cir.getReturnValue()) gv2$fire("totem_save", null); }
}
