package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.minecraft.world.item.Items;

/** Native durability components carry the passive artifact's progress bar. */
public final class NexusArtifactItem extends SimplePolymerItem {
    public NexusArtifactItem(Properties properties) {
        super(properties.durability(1001).stacksTo(1), Items.PRISMARINE_SHARD, true);
    }
}
