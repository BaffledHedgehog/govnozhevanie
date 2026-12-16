package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusAbilityTriggers;
import dev.govnoshevanie2.Content;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(ItemStack.class)
abstract class NexusAbilityItemStackMixin {
    @Unique private ItemStack gv2$consuming;
    @Unique private int gv2$damageBefore;
    @Unique private boolean gv2$loadedBefore;
    @Unique private ItemStack gv2$usedItem;
    @Unique private net.minecraft.world.level.block.state.BlockState gv2$stateBefore;
    @Unique private void gv2$fire(String event, LivingEntity owner, ItemStack item) {
        NexusAbilityTriggers.fire(event, owner, null, owner.position(), item);
    }
    @Inject(method = "finishUsingItem", at = @At("HEAD"))
    private void gv2$beforeConsume(Level level, LivingEntity owner, CallbackInfoReturnable<ItemStack> cir) {
        ItemStack self = (ItemStack)(Object)this;
        gv2$consuming = self.has(Content.NEXUS_ABILITY) ? self.copy() : self;
    }
    @Inject(method = "finishUsingItem", at = @At("RETURN"))
    private void gv2$consume(Level level, LivingEntity owner, CallbackInfoReturnable<ItemStack> cir) {
        ItemStack before = gv2$consuming; gv2$consuming = null;
        if (before == null || !before.has(DataComponents.CONSUMABLE)) return;
        ItemStack self = (ItemStack)(Object)this;
        ItemStack carrier = self.isEmpty() ? before : self;
        gv2$fire("consume", owner, carrier);
        if (before.getUseAnimation() == ItemUseAnimation.EAT) gv2$fire("eat", owner, carrier);
        if (before.getUseAnimation() == ItemUseAnimation.DRINK) gv2$fire("drink", owner, carrier);
    }
    @Inject(method = "releaseUsing", at = @At("HEAD"))
    private void gv2$release(Level level, LivingEntity owner, int remaining, CallbackInfo ci) {
        gv2$fire("release_use", owner, (ItemStack)(Object)this);
        gv2$loadedBefore = !((ItemStack)(Object)this).getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY).isEmpty();
    }
    @Inject(method = "releaseUsing", at = @At("RETURN"))
    private void gv2$loaded(Level level, LivingEntity owner, int remaining, CallbackInfo ci) {
        ItemStack stack = (ItemStack)(Object)this;
        if (!gv2$loadedBefore && !stack.getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY).isEmpty()) gv2$fire("crossbow_load", owner, stack);
    }
    @Inject(method = "onUseTick", at = @At("TAIL"))
    private void gv2$charge(Level level, LivingEntity owner, int remaining, CallbackInfo ci) {
        ItemStack stack = (ItemStack)(Object)this;
        if (!gv2$loadedBefore && !stack.getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY).isEmpty()) gv2$fire("crossbow_load", owner, stack);
        if (remaining % 10 != 0) return;
        gv2$fire("charge", owner, stack);
        String specific = switch(stack.getUseAnimation()) {
            case BOW -> "bow_charge"; case CROSSBOW -> "crossbow_charge"; case TRIDENT -> "trident_charge";
            case BRUSH -> "brush"; case TOOT_HORN -> "horn"; case SPYGLASS -> "spyglass"; default -> null;
        };
        if (specific != null) gv2$fire(specific, owner, stack);
    }
    @Inject(method = "onUseTick", at = @At("HEAD"))
    private void gv2$beforeCharge(Level level, LivingEntity owner, int remaining, CallbackInfo ci) {
        gv2$loadedBefore = !((ItemStack)(Object)this).getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY).isEmpty();
    }
    @Inject(method = "onCraftedBy", at = @At("TAIL"))
    private void gv2$crafted(Player player, int amount, CallbackInfo ci) { if (amount > 0) NexusAbilityTriggers.operation("craft", player, (ItemStack)(Object)this); }
    @Inject(method = "hurtAndBreak(ILnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;)V", at = @At("HEAD"))
    private void gv2$beforeDamage(int amount, LivingEntity owner, EquipmentSlot slot, CallbackInfo ci) { gv2$damageBefore = ((ItemStack)(Object)this).getDamageValue(); }
    @Inject(method = "hurtAndBreak(ILnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;)V", at = @At("RETURN"))
    private void gv2$damage(int amount, LivingEntity owner, EquipmentSlot slot, CallbackInfo ci) {
        ItemStack stack = (ItemStack)(Object)this;
        if (stack.getDamageValue() > gv2$damageBefore) gv2$fire("durability_loss", owner, stack);
    }
    @Inject(method = "useOn", at = @At("HEAD"))
    private void gv2$beforeUseOn(UseOnContext context, CallbackInfoReturnable<InteractionResult> cir) {
        ItemStack self = (ItemStack)(Object)this;
        gv2$usedItem = self.has(Content.NEXUS_ABILITY) ? self.copy() : self;
        gv2$stateBefore = context.getLevel().getBlockState(context.getClickedPos());
    }
    @Inject(method = "useOn", at = @At("RETURN"))
    private void gv2$useOn(UseOnContext context, CallbackInfoReturnable<InteractionResult> cir) {
        ItemStack stack = gv2$usedItem; gv2$usedItem = null;
        Player player = context.getPlayer();
        if (player == null || stack == null || !cir.getReturnValue().consumesAction()) return;
        Item item = stack.getItem();
        var after = context.getLevel().getBlockState(context.getClickedPos());
        String event = null;
        if (stack.is(net.minecraft.tags.ItemTags.AXES) && gv2$stateBefore != null && !after.is(gv2$stateBefore.getBlock())) {
            if (HoneycombItem.WAX_OFF_BY_BLOCK.get().containsKey(gv2$stateBefore.getBlock())) event = "unwax";
            else if (gv2$stateBefore.getBlock() instanceof net.minecraft.world.level.block.WeatheringCopper) event = "scrape";
            else event = "strip";
        } else if (stack.is(net.minecraft.tags.ItemTags.HOES) && after != gv2$stateBefore) event = "till";
        else if (stack.is(net.minecraft.tags.ItemTags.SHOVELS) && after.is(net.minecraft.world.level.block.Blocks.DIRT_PATH)) event = "flatten";
        else if (item instanceof FlintAndSteelItem || item instanceof FireChargeItem) event = "ignite";
        else if (item == Items.HONEYCOMB && after != gv2$stateBefore) event = "wax";
        else if (item instanceof ShearsItem && after != gv2$stateBefore) event = "shear";
        ItemStack self = (ItemStack)(Object)this;
        if (event != null) NexusAbilityTriggers.fire(event, player, null, net.minecraft.world.phys.Vec3.atCenterOf(context.getClickedPos()), self.isEmpty() ? stack : self);
    }
}
