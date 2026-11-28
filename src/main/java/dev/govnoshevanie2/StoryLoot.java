package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.storage.loot.LootTable;

/** Extra loot is inserted after vanilla fills the chest, never displacing its ordinary contents. */
public final class StoryLoot {
    private static final AttachmentType<Boolean> FOUND = AttachmentRegistry.create(
            Govnoshevanie2.id("found_alchemist_journal"), builder -> builder.persistent(Codec.BOOL).copyOnDeath());
    private static final AttachmentType<Boolean> PENDING = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("village_journal_pending"), Codec.BOOL);
    private static final AttachmentType<Boolean> ENGINEER_FOUND = AttachmentRegistry.create(
            Govnoshevanie2.id("found_engineer_notes"), builder -> builder.persistent(Codec.BOOL).copyOnDeath());
    private record Journal(Item item, AttachmentType<Boolean> found) {}
    private static final java.util.List<Journal> JOURNALS = java.util.List.of(
            new Journal(Content.ALCHEMIST_JOURNAL, FOUND), new Journal(Content.ENGINEER_NOTES, ENGINEER_FOUND));

    private StoryLoot() {}
    public static void initialize() {
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, entity) -> {
            if (entity instanceof RandomizableContainer container && !player.isSpectator()
                    && (isVillageTable(container.getLootTable())
                    || ((AttachmentTarget) container).getAttachedOrElse(PENDING, false))) {
                container.unpackLootTable(player);
            }
            return true;
        });
    }

    public static void beforeUnpack(RandomizableContainer container) {
        ResourceKey<LootTable> key = container.getLootTable();
        if (isVillageTable(key)) {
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
        for (Journal journal : JOURNALS) {
            if (player.getInventory().contains(stack -> stack.is(journal.item))
                    || player.containerMenu.getCarried().is(journal.item)) {
                found(player, journal.item);
                continue;
            }
            if (hasFound(player, journal.item) && player.getRandom().nextInt(10) != 0) continue;
            addBonus(container, level, new ItemStack(journal.item));
        }
    }

    private static void addBonus(RandomizableContainer container, ServerLevel level, ItemStack bonus) {
        for (int slot = 0; slot < container.getContainerSize(); slot++) if (container.getItem(slot).isEmpty()) {
            container.setItem(slot, bonus);
            return;
        }
        // A full chest still keeps every vanilla stack; the independent bonus drops above it.
        var pos = container.getBlockPos();
        level.addFreshEntity(new ItemEntity(level, pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, bonus));
    }

    public static boolean hasFound(ServerPlayer player) {
        return hasFound(player, Content.ALCHEMIST_JOURNAL);
    }

    public static void found(ServerPlayer player) {
        found(player, Content.ALCHEMIST_JOURNAL);
    }

    public static boolean hasFound(ServerPlayer player, Item item) {
        for (Journal journal : JOURNALS) if (journal.item == item)
            return ((AttachmentTarget) player).getAttachedOrElse(journal.found, false);
        return false;
    }

    public static void found(ServerPlayer player, Item item) {
        for (Journal journal : JOURNALS) if (journal.item == item
                && !((AttachmentTarget) player).getAttachedOrElse(journal.found, false)) {
            ((AttachmentTarget) player).setAttached(journal.found, true);
            return;
        }
    }

    public static boolean isJournal(ItemStack stack) {
        for (Journal journal : JOURNALS) if (stack.is(journal.item)) return true;
        return false;
    }

    private static boolean isVillageTable(ResourceKey<LootTable> key) {
        return key != null && key.identifier().getNamespace().equals("minecraft")
                && key.identifier().getPath().startsWith("chests/village/");
    }

    public static void inventoryItem(Player player, ItemStack stack) {
        if (player instanceof ServerPlayer serverPlayer && isJournal(stack)) found(serverPlayer, stack.getItem());
    }
}
