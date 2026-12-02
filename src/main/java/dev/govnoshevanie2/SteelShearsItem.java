package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItem;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShearsItem;
import net.minecraft.world.item.component.Tool;

import java.util.List;

/** Native shears behavior with steel durability and faster native tool rules. */
public final class SteelShearsItem extends ShearsItem implements PolymerItem {
    private static final float SPEED_MULTIPLIER = 1.5f;

    public SteelShearsItem(Properties properties) { super(properties); }

    public static Tool createToolProperties() {
        Tool vanilla = ShearsItem.createToolProperties();
        List<Tool.Rule> rules = vanilla.rules().stream()
                .map(rule -> new Tool.Rule(rule.blocks(), rule.speed().map(speed -> speed * SPEED_MULTIPLIER),
                        rule.correctForDrops()))
                .toList();
        return new Tool(rules, vanilla.defaultMiningSpeed() * SPEED_MULTIPLIER,
                vanilla.damagePerBlock(), vanilla.canDestroyBlocksInCreative());
    }

    @Override public Item getPolymerItem(ItemStack stack, PacketContext context) { return Items.SHEARS; }
    @Override public Identifier getPolymerItemModel(ItemStack stack, PacketContext context,
                                                     HolderLookup.Provider lookup) {
        return Govnoshevanie2.id("steel_shears");
    }
}
