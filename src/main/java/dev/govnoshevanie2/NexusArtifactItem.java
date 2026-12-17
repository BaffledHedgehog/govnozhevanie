package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.minecraft.world.item.Items;

/** Twelve artifacts fill a native bundle; progression remains in the lore. */
public final class NexusArtifactItem extends SimplePolymerItem {
    public NexusArtifactItem(Properties properties) {
        super(properties.stacksTo(12), Items.PRISMARINE_SHARD, true);
    }
    @Override public void onCraftedPostProcess(net.minecraft.world.item.ItemStack stack,net.minecraft.world.level.Level level) {
        super.onCraftedPostProcess(stack,level);
        ArtifactItems.revealCrafted(stack);
    }
}
