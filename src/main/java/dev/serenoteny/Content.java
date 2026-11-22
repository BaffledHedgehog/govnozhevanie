package dev.serenoteny;

import eu.pb4.polymer.core.api.item.PolymerBlockItem;
import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import java.util.function.Function;

/** Register new daily content here; all visual/network conversion stays in reusable types. */
public final class Content {
    public static final Block ORE = block("serenotenous_ore",
            p -> new TexturedBlock(p.randomTicks(), "serenotenous_ore", OreMovement.HOST_BLOCKS));
    public static final Item ORE_ITEM = blockItem("serenotenous_ore", ORE);
    public static final Item SHARD = simpleItem("serenotenous_shard");
    public static final Item ORB = simpleItem("serenotenous_orb");
    private Content() {}
    public static void initialize() {}
    public static Item simpleItem(String name) {
        return item(name, p -> new SimplePolymerItem(p, Items.AMETHYST_SHARD, true));
    }
    public static Item blockItem(String name, Block block) {
        return item(name, p -> new PolymerBlockItem(block, p.useBlockDescriptionPrefix(), Items.STONE, true));
    }
    public static Item item(String name, Function<Item.Properties, Item> factory) {
        var id = Serenoteny.id(name);
        return Registry.register(BuiltInRegistries.ITEM, id, factory.apply(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id))));
    }
    public static Block block(String name, Function<BlockBehaviour.Properties, Block> factory) {
        var id = Serenoteny.id(name);
        return Registry.register(BuiltInRegistries.BLOCK, id, factory.apply(BlockBehaviour.Properties.ofFullCopy(Blocks.IRON_ORE)
                .setId(ResourceKey.create(Registries.BLOCK, id))));
    }
}
