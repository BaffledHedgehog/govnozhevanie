package dev.govnoshevanie2;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;

/** Client-only native-item hints; no components are written into saved stacks. */
public final class PistonItemHints {
    private PistonItemHints() {}

    public static void initialize() {
        for (var piston : new net.minecraft.world.item.Item[]{Items.PISTON, Items.STICKY_PISTON}) {
            VanillaItemHints.register(piston, client -> {
                var line = Content.description("item.minecraft.piston.description", PistonBlockEntities.PUSH_LIMIT);
                var lines = new ArrayList<>(client.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
                if (!lines.contains(line)) lines.add(line);
                client.set(DataComponents.LORE, new ItemLore(lines));
            });
        }
        // A custom block-item alias (the brain head) can replace Block.asItem's map entry.
        // Iterate real native item registrations so the original player-head item still gets its hint.
        for (var item : BuiltInRegistries.ITEM) {
            if (!BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("minecraft")
                    || !(item instanceof net.minecraft.world.item.BlockItem blockItem)) continue;
            var block = blockItem.getBlock();
            if (block == Blocks.LODESTONE || PistonBlockEntities.single(block.defaultBlockState()))
                VanillaItemHints.register(item, "item.minecraft.piston.movable");
        }
    }
}
