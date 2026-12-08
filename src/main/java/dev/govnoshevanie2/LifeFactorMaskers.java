package dev.govnoshevanie2;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;

/** Persistent entity-mounted life factor maskers. */
public final class LifeFactorMaskers {
    private static final AttachmentType<ItemStack> MASKER = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("life_factor_masker"), ItemStack.CODEC);

    private LifeFactorMaskers() {}

    public static void initialize() {
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;
            if (entity instanceof EnderDragonPart part) entity = part.parentMob;
            if (player.isSpectator() || !(entity instanceof LivingEntity) || !entity.isAlive()) return InteractionResult.PASS;
            ItemStack held = player.getItemInHand(hand);
            if (player.isShiftKeyDown() && held.is(Items.LODESTONE)) {
                ItemStack installed = remove(entity);
                if (installed.isEmpty()) return InteractionResult.PASS;
                returnItem(serverPlayer, entity, installed);
                return InteractionResult.SUCCESS;
            }
            if (!held.is(Content.LIFE_FACTOR_MASKER) || player.isShiftKeyDown() || isMasked(entity)) return InteractionResult.PASS;
            ((AttachmentTarget) entity).setAttached(MASKER, held.copyWithCount(1));
            if (!player.getAbilities().instabuild) held.shrink(1);
            return InteractionResult.SUCCESS;
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> dropInstalled(entity));
        // Dragons finish their own death animation through KILLED removal instead of
        // the ordinary LivingEntity.die path. Chunk unload/dimension changes keep it equipped.
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof LivingEntity && entity.getRemovalReason() == Entity.RemovalReason.KILLED)
                dropInstalled(entity);
        });
    }

    public static boolean isMasked(Entity entity) {
        if (entity instanceof EnderDragonPart part) entity = part.parentMob;
        return ((AttachmentTarget) entity).getAttached(MASKER) != null;
    }

    private static void dropInstalled(Entity entity) {
        ItemStack installed = remove(entity);
        if (!installed.isEmpty()) entity.level().addFreshEntity(new ItemEntity(entity.level(),
                entity.getX(), entity.getY(), entity.getZ(), installed));
    }

    private static ItemStack remove(Entity entity) {
        ItemStack installed = ((AttachmentTarget) entity).getAttached(MASKER);
        if (installed != null) ((AttachmentTarget) entity).removeAttached(MASKER);
        return installed == null ? ItemStack.EMPTY : installed;
    }

    private static void returnItem(ServerPlayer player, Entity entity, ItemStack returned) {
        if (!player.getInventory().add(returned)) {
            entity.level().addFreshEntity(new ItemEntity(entity.level(), entity.getX(), entity.getY(), entity.getZ(), returned));
        }
        player.inventoryMenu.broadcastChanges();
    }
}
