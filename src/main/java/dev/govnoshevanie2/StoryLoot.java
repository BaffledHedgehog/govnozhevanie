package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.storage.loot.LootTable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Extra loot is inserted after vanilla fills the chest, never displacing its ordinary contents. */
public final class StoryLoot {
    private static final AttachmentType<Boolean> FOUND = AttachmentRegistry.create(
            Govnoshevanie2.id("found_alchemist_journal"), builder -> builder.persistent(Codec.BOOL).copyOnDeath());
    private static final AttachmentType<Boolean> PENDING = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("village_journal_pending"), Codec.BOOL);
    private static final AttachmentType<Boolean> VILLAGE = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("village_journal_container"), Codec.BOOL);
    private static final AttachmentType<Boolean> VILLAGE_CHECKED = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("village_journal_container_checked"), Codec.BOOL);
    private static final AttachmentType<Boolean> INITIALIZED = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("village_journal_initialized"), Codec.BOOL);
    private static final Codec<Set<String>> OFFERED_CODEC = Codec.STRING.listOf()
            .xmap(HashSet::new, ArrayList::new);
    private static final AttachmentType<Set<String>> OFFERED = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("village_journal_offers"), OFFERED_CODEC);
    private static final AttachmentType<Boolean> ENGINEER_FOUND = AttachmentRegistry.create(
            Govnoshevanie2.id("found_engineer_notes"), builder -> builder.persistent(Codec.BOOL).copyOnDeath());
    private static final AttachmentType<Boolean> NECROMANCER_FOUND = AttachmentRegistry.create(
            Govnoshevanie2.id("found_necromancer_notes"), builder -> builder.persistent(Codec.BOOL).copyOnDeath());
    private record Journal(Item item, AttachmentType<Boolean> found, int index) {}
    private static final List<Journal> JOURNALS = List.of(
            new Journal(Content.ALCHEMIST_JOURNAL, FOUND, 0), new Journal(Content.ENGINEER_NOTES, ENGINEER_FOUND, 1),
            new Journal(Content.NECROMANCER_NOTES, NECROMANCER_FOUND, 2));

    private StoryLoot() {}
    public static void initialize() {
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, entity) -> {
            if (level instanceof ServerLevel serverLevel && entity instanceof RandomizableContainer container && !player.isSpectator()
                    && (isVillageTable(container.getLootTable())
                    || ((AttachmentTarget) container).getAttachedOrElse(PENDING, false)
                    || isVillageContainer(container, serverLevel))) {
                container.unpackLootTable(player);
            }
            return true;
        });
    }

    public static void beforeUnpack(RandomizableContainer container) {
        if (!isVillageTable(container.getLootTable())) return;
        AttachmentTarget marker = markerTarget(container);
        marker.setAttached(VILLAGE, true);
        marker.setAttached(VILLAGE_CHECKED, true);
        // A double chest's two loot-table halves share this marker, so only its first unpack is first-generation.
        if (!marker.getAttachedOrElse(INITIALIZED, false)) {
            marker.setAttached(INITIALIZED, true);
            marker.setAttached(PENDING, true);
        }
        markChanged(container, marker);
    }

    public static void afterUnpack(RandomizableContainer container, Player opener) {
        if (!(opener instanceof ServerPlayer player) || player.isSpectator()
                || !(container.getLevel() instanceof ServerLevel level)) return;
        AttachmentTarget marker = markerTarget(container);
        boolean firstGeneration = marker.getAttachedOrElse(PENDING, false);
        if (firstGeneration) marker.removeAttached(PENDING);
        if (!isVillageContainer(container, level)) {
            if (firstGeneration) markChanged(container, marker);
            return;
        }

        for (Journal journal : JOURNALS) {
            if (player.getInventory().contains(stack -> stack.is(journal.item))
                    || player.containerMenu.getCarried().is(journal.item)) {
                found(player, journal.item);
                continue;
            }
            boolean discovered = hasFound(player, journal.item);
            if (discovered && (!firstGeneration || player.getRandom().nextInt(10) != 0)) continue;
            String offerKey = player.getUUID() + ":" + journal.index;
            if (offered(marker, offerKey)) continue;

            ItemStack bonus = new ItemStack(journal.item);
            if (insertRandomFreeSlot(container, player, bonus)) {
                markOffered(marker, container, offerKey);
            } else if (firstGeneration) {
                // Preserve the original first-generation full-chest drop. Record it to prevent a repeat-open duplicate.
                if (dropFirstGenerationBonus(container, level, bonus)) markOffered(marker, container, offerKey);
            }
        }
        markChanged(container, marker);
    }

    private static AttachmentTarget markerTarget(RandomizableContainer container) {
        if (!(container instanceof BlockEntity blockEntity)
                || !(container.getLevel() instanceof ServerLevel level)) return (AttachmentTarget) container;

        BlockPos position = container.getBlockPos();
        BlockState state = level.getBlockState(position);
        if (!(state.getBlock() instanceof ChestBlock) || !state.hasProperty(ChestBlock.TYPE)
                || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return (AttachmentTarget) blockEntity;

        BlockPos otherPos = ChestBlock.getConnectedBlockPos(position, state);
        if (level.getChunkSource().getChunkNow(otherPos.getX() >> 4, otherPos.getZ() >> 4) == null) {
            return (AttachmentTarget) blockEntity;
        }
        BlockState otherState = level.getBlockState(otherPos);
        if (otherState.getBlock() != state.getBlock() || !otherState.hasProperty(ChestBlock.TYPE)
                || otherState.getValue(ChestBlock.TYPE) != state.getValue(ChestBlock.TYPE).getOpposite()
                || otherState.getValue(ChestBlock.FACING) != state.getValue(ChestBlock.FACING)) {
            return (AttachmentTarget) blockEntity;
        }

        BlockPos canonical = position.compareTo(otherPos) <= 0 ? position : otherPos;
        BlockEntity canonicalEntity = level.getBlockEntity(canonical);
        return canonicalEntity instanceof AttachmentTarget target ? target : (AttachmentTarget) blockEntity;
    }

    private static boolean isVillageContainer(RandomizableContainer container, ServerLevel level) {
        AttachmentTarget marker = markerTarget(container);
        if (isVillageTable(container.getLootTable())) {
            marker.setAttached(VILLAGE, true);
            marker.setAttached(VILLAGE_CHECKED, true);
            markChanged(container, marker);
            return true;
        }
        if (marker.getAttachedOrElse(VILLAGE, false)) return true;
        if (marker.getAttachedOrElse(VILLAGE_CHECKED, false)) return false;

        BlockPos pos = container.getBlockPos();
        if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) return false;
        boolean village = level.structureManager().getStructureWithPieceAt(pos, StructureTags.VILLAGE).isValid();
        marker.setAttached(VILLAGE_CHECKED, true);
        if (village) marker.setAttached(VILLAGE, true);
        markChanged(container, marker);
        return village;
    }

    private static boolean offered(AttachmentTarget marker, String key) {
        Set<String> offers = marker.getAttached(OFFERED);
        return offers != null && offers.contains(key);
    }

    private static void markOffered(AttachmentTarget marker, RandomizableContainer container, String key) {
        Set<String> offers = marker.getAttached(OFFERED);
        Set<String> updated = offers == null ? new HashSet<>() : new HashSet<>(offers);
        updated.add(key);
        marker.setAttached(OFFERED, updated);
        markChanged(container, marker);
    }

    private static boolean insertRandomFreeSlot(RandomizableContainer container, ServerPlayer player, ItemStack stack) {
        int free = 0;
        int selected = -1;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            if (container.getItem(slot).isEmpty() && player.getRandom().nextInt(++free) == 0) selected = slot;
        }
        if (selected < 0) return false;
        container.setItem(selected, stack);
        return true;
    }

    private static boolean dropFirstGenerationBonus(RandomizableContainer container, ServerLevel level, ItemStack bonus) {
        BlockPos pos = container.getBlockPos();
        return level.addFreshEntity(new ItemEntity(level, pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, bonus));
    }

    private static void markChanged(RandomizableContainer container, AttachmentTarget marker) {
        container.setChanged();
        if (marker instanceof BlockEntity blockEntity && marker != container) blockEntity.setChanged();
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

    private static boolean isVillageTable(net.minecraft.resources.ResourceKey<LootTable> key) {
        return key != null && key.identifier().getNamespace().equals("minecraft")
                && key.identifier().getPath().startsWith("chests/village/");
    }

    public static void inventoryItem(Player player, ItemStack stack) {
        if (player instanceof ServerPlayer serverPlayer && isJournal(stack)) found(serverPlayer, stack.getItem());
    }
}
