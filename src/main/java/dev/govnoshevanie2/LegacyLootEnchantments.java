package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ContainerComponent;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/** Event-driven, one-time repair of unmarked old loot; native containers keep their slots and metadata. */
public final class LegacyLootEnchantments {
    private LegacyLootEnchantments() {}
    private static final class Budget { int left = 4096; }

    static void initialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> repairPlayer(handler.player));
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (PhantomTerrainSampler.isIsolated(level)) return;
            if (entity instanceof ItemEntity item && repair(item.getItem())) item.setItem(item.getItem().copy());
        });
    }

    static void repairPlayer(ServerPlayer player) {
        Budget budget = new Budget();
        boolean changed = container(player.getInventory(), budget);
        changed |= container(player.getEnderChestInventory(), budget);
        changed |= walk(player.containerMenu.getCarried(), 0, budget);
        if (changed) player.containerMenu.broadcastFullState();
    }

    private static boolean container(Container inventory, Budget budget) {
        boolean changed = false;
        for (int i = 0; i < inventory.getContainerSize() && budget.left > 0; i++)
            changed |= walk(inventory.getItem(i), 0, budget);
        if (changed) inventory.setChanged();
        return changed;
    }

    public static boolean repair(ItemStack stack) { return walk(stack, 0, new Budget()); }

    /** Called only after merging already repaired inputs, before native result snapshots. */
    public static void markAnvilResult(ItemStack result) {
        if (!MobGearEnchantments.isCurrent(result)
                && (high(result.get(DataComponents.ENCHANTMENTS)) || high(result.get(DataComponents.STORED_ENCHANTMENTS))))
            MobGearEnchantments.markCrafted(result);
    }

    private static boolean walk(ItemStack stack, int depth, Budget budget) {
        if (stack.isEmpty() || depth > 32 || --budget.left < 0) return false;
        boolean changed = RelicBalanceMigration.repair(stack,NexusArtifacts.itemServer());
        if(ArtifactItems.isArtifact(stack)){
            var before=stack.getComponentsPatch();ArtifactItems.refresh(stack);
            changed|=!before.equals(stack.getComponentsPatch());
        }
        changed |= enchants(stack);
        if (depth < 32 && budget.left > 0) {
            changed |= contents(stack, DataComponents.CONTAINER, depth, budget);
            changed |= contents(stack, DataComponents.BUNDLE_CONTENTS, depth, budget);
            changed |= contents(stack, DataComponents.CHARGED_PROJECTILES, depth, budget);
        }
        return changed;
    }

    private static <T extends ContainerComponent<T>> boolean contents(ItemStack owner, DataComponentType<T> type,
                                                                      int depth, Budget budget) {
        T component = owner.get(type);
        if (component == null || budget.left <= 0) return false;
        var copies = component.itemCopies().toList();
        boolean changed = false;
        for (var item : copies) {
            if (budget.left <= 0) break;
            changed |= walk(item, depth + 1, budget);
        }
        if (changed) {
            if (component instanceof BundleContents bundle) {
                // Native copyWithContents reinserts items and resets the selected slot.
                var rebuilt = new BundleContents(copies.stream().map(ItemStackTemplate::fromStack).toList());
                var editor = rebuilt.asMutable();
                if (bundle.getSelectedItemIndex() >= 0) editor.toggleSelectedItem(bundle.getSelectedItemIndex());
                owner.set(DataComponents.BUNDLE_CONTENTS, editor.toImmutable());
            } else owner.set(type, component.copyWithContents(copies.stream()));
        }
        return changed;
    }

    private static boolean enchants(ItemStack stack) {
        if (!high(stack.get(DataComponents.ENCHANTMENTS)) && !high(stack.get(DataComponents.STORED_ENCHANTMENTS))) return false;
        if (MobGearEnchantments.isCurrent(stack)) return false;
        double origin = MobGearEnchantments.originDistance(stack);
        double inferred = rescale(stack, DataComponents.ENCHANTMENTS, origin);
        inferred = Math.max(inferred, rescale(stack, DataComponents.STORED_ENCHANTMENTS, origin));
        if (Double.isFinite(origin)) MobGearEnchantments.mark(stack, origin);
        else MobGearEnchantments.markEstimated(stack, inferred);
        return true;
    }

    private static boolean high(ItemEnchantments enchantments) {
        if (enchantments != null) for (var entry : enchantments.entrySet()) if (!MobGearEnchantments.isNexusGenerated(entry.getKey()) && entry.getIntValue() > 10) return true;
        return false;
    }

    private static double rescale(ItemStack stack, DataComponentType<ItemEnchantments> type, double origin) {
        var current = stack.get(type);
        if (current == null || current.isEmpty()) return 0;
        var updated = new ItemEnchantments.Mutable(current);
        double furthest = 0;
        for (var entry : current.entrySet()) {
            if (MobGearEnchantments.isNexusGenerated(entry.getKey())) continue;
            double distance = Double.isFinite(origin) ? origin
                    : MobGearEnchantments.inferLegacyDistance(entry.getIntValue(), entry.getKey().value().getMaxLevel());
            furthest = Math.max(furthest, distance);
            // A repair never upgrades a lower-level enchantment accompanying the overpowered one.
            updated.set(entry.getKey(), Math.min(entry.getIntValue(), MobGearEnchantments.level(entry.getKey(), distance, 5_000)));
        }
        stack.set(type, updated.toImmutable());
        return furthest;
    }
}
