package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootTable;

/** Extra loot is inserted after vanilla fills the chest, never displacing its ordinary contents. */
public final class StoryLoot {
    private static final AttachmentType<Boolean> FOUND = AttachmentRegistry.create(
            Govnoshevanie2.id("found_alchemist_journal"), builder -> builder.persistent(Codec.BOOL).copyOnDeath());
    private static final AttachmentType<Boolean> PENDING = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("village_journal_pending"), Codec.BOOL);

    private StoryLoot() {}
    public static void initialize() { /* Register persistent attachment types before players/chests load. */ }

    public static void beforeUnpack(RandomizableContainer container) {
        ResourceKey<LootTable> key = container.getLootTable();
        if (key != null && key.identifier().getNamespace().equals("minecraft")
                && key.identifier().getPath().startsWith("chests/village/")) {
            ((AttachmentTarget) container).setAttached(PENDING, true);
            container.setChanged();
        }
    }

    public static void afterUnpack(RandomizableContainer container, Player opener) {
        if (!(opener instanceof ServerPlayer player) || player.isSpectator()
                || !(container.getLevel() instanceof ServerLevel level)
                || !((AttachmentTarget) container).getAttachedOrElse(PENDING, false)) return;
        ((AttachmentTarget) container).removeAttached(PENDING);
        container.setChanged();
        if (player.getInventory().contains(stack -> stack.is(Content.ALCHEMIST_JOURNAL))) {
            found(player);
            return;
        }
        if (hasFound(player) && player.getRandom().nextInt(10) != 0) return;
        var bonus = new ItemStack(Content.ALCHEMIST_JOURNAL);
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            if (container.getItem(slot).isEmpty()) {
                container.setItem(slot, bonus);
                return;
            }
        }
        // A full chest still keeps every vanilla stack; the independent bonus drops above it.
        var pos = container.getBlockPos();
        level.addFreshEntity(new ItemEntity(level, pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, bonus));
    }

    public static boolean hasFound(ServerPlayer player) {
        return ((AttachmentTarget) player).getAttachedOrElse(FOUND, false);
    }

    public static void found(ServerPlayer player) {
        if (!hasFound(player)) ((AttachmentTarget) player).setAttached(FOUND, true);
    }

    public static void inventoryItem(Player player, ItemStack stack) {
        if (player instanceof ServerPlayer serverPlayer && stack.is(Content.ALCHEMIST_JOURNAL)) found(serverPlayer);
    }
}
