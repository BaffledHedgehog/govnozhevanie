package dev.govnoshevanie2;

import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.PatchedDataComponentMap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.component.BundleContents;
import org.apache.commons.lang3.math.Fraction;

/** Capacity metadata kept on native bundle contents; only Fimoz-owned contents use four units. */
public final class FimozBundleCapacity {
    public static final int VANILLA_CAPACITY = 1;
    public static final int FIMOZ_CAPACITY = 4;

    private static final ScopedValue<Integer> COPY_CAPACITY = ScopedValue.newInstance();

    private FimozBundleCapacity() {}

    public static BundleContents empty() {
        var contents = new BundleContents(java.util.List.of());
        setCapacity(contents, FIMOZ_CAPACITY);
        return contents;
    }

    public interface Access {
        int govnoshevanie2$getCapacity();
        void govnoshevanie2$setCapacity(int capacity);
    }

    public static int capacity(ItemInstance owner) {
        return owner.typeHolder().value() instanceof FimozItem ? FIMOZ_CAPACITY : VANILLA_CAPACITY;
    }

    public static int capacity(BundleContents contents) {
        return (Object) contents instanceof Access access ? access.govnoshevanie2$getCapacity() : VANILLA_CAPACITY;
    }

    public static int capacity(BundleContents.Mutable contents) {
        return contents instanceof Access access ? access.govnoshevanie2$getCapacity() : VANILLA_CAPACITY;
    }

    public static int effectiveCapacity(BundleContents.Mutable contents) {
        return capacity(contents);
    }

    public static int copyCapacity() { return COPY_CAPACITY.orElse(VANILLA_CAPACITY); }

    public static Fraction maximumWeight(Fraction vanillaMaximum) {
        return COPY_CAPACITY.isBound() && COPY_CAPACITY.get() > VANILLA_CAPACITY
                ? Fraction.getFraction(COPY_CAPACITY.get(), 1)
                : vanillaMaximum;
    }

    public static BundleContents carryCapacity(BundleContents from, BundleContents to) {
        setCapacity(to, capacity(from));
        return to;
    }

    public static BundleContents carryCapacity(BundleContents.Mutable from, BundleContents to) {
        setCapacity(to, effectiveCapacity(from));
        return to;
    }

    public static BundleContents.Mutable carryCapacity(BundleContents from, BundleContents.Mutable to) {
        setCapacity(to, capacity(from));
        return to;
    }

    public static void normalize(Holder<Item> owner, PatchedDataComponentMap components) {
        if (!(owner.value() instanceof BundleItem)) return;
        int maximum = owner.value() instanceof FimozItem ? FIMOZ_CAPACITY : VANILLA_CAPACITY;
        BundleContents contents = components.get(DataComponents.BUNDLE_CONTENTS);
        if (contents != null && maximum == FIMOZ_CAPACITY) {
            boolean oversized = contents.items().stream().anyMatch(row ->
                    row.count() > row.getOrDefault(DataComponents.MAX_STACK_SIZE, 64));
            if (oversized) {
                var rows = new java.util.ArrayList<net.minecraft.world.item.ItemStackTemplate>();
                int selected = contents.getSelectedItemIndex(), repairedSelected = -1;
                for (int i = 0; i < contents.items().size(); i++) {
                    var row = contents.items().get(i);
                    int limit = Math.max(1, row.getOrDefault(DataComponents.MAX_STACK_SIZE, 64));
                    if (i == selected) repairedSelected = rows.size();
                    for (int remaining = row.count(); remaining > 0; remaining -= limit)
                        rows.add(row.withCount(Math.min(remaining, limit)));
                }
                var repaired = new BundleContents(rows).asMutable();
                if (repairedSelected >= 0) repaired.toggleSelectedItem(repairedSelected);
                contents = repaired.toImmutable();
                components.set(DataComponents.BUNDLE_CONTENTS, contents);
            }
        }
        if (contents == null || capacity(contents) == maximum) return;

        // asMutable/toImmutable clone even EMPTY and retain the selected index.
        BundleContents.Mutable mutable = contents.asMutable();
        setCapacity(mutable, maximum);
        BundleContents normalized = mutable.toImmutable();
        setCapacity(normalized, maximum);
        components.set(DataComponents.BUNDLE_CONTENTS, normalized);
    }

    public static <T> T withCopyCapacity(int capacity, java.util.function.Supplier<T> action) {
        return ScopedValue.where(COPY_CAPACITY, capacity).call(action::get);
    }

    private static void setCapacity(Object target, int capacity) {
        if (target instanceof Access access) access.govnoshevanie2$setCapacity(capacity);
    }
}
