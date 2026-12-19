package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.minecraft.world.item.Items;

/** Twelve artifacts fill a native bundle; progression remains in the lore. */
public final class NexusArtifactItem extends SimplePolymerItem {
    public NexusArtifactItem(Properties properties) {
        super(properties.stacksTo(12), Items.PRISMARINE_SHARD, true);
    }
    /** Called after Polymer has finished translating the source tooltip. */
    static void refreshClientLore(net.minecraft.world.item.ItemStack original,net.minecraft.world.item.ItemStack output) {
        String key="item.govnoshevanie2.nexus_artifact.description";
        var lines=new java.util.ArrayList<>(original.getOrDefault(net.minecraft.core.component.DataComponents.LORE,
                net.minecraft.world.item.component.ItemLore.EMPTY).lines());
        if(ArtifactItems.isArtifact(original)) {
            // Project saved items with the current wording without touching their
            // sealed rolls. Keep native anvil price and any unrelated custom lore.
            var fresh=original.copy();ArtifactItems.refresh(fresh);
            lines.removeIf(line->line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr
                    &&(tr.getKey().startsWith("artifact.")||tr.getKey().equals(key)));
            lines.addAll(0,fresh.get(net.minecraft.core.component.DataComponents.LORE).lines());
        }
        if(!ArtifactItems.isCraftingPreview(original)&&lines.stream().noneMatch(line->line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr&&tr.getKey().equals(key)))
            lines.add(Content.description(key));
        output.set(net.minecraft.core.component.DataComponents.LORE,new net.minecraft.world.item.component.ItemLore(lines));
    }
    @Override public void onCraftedPostProcess(net.minecraft.world.item.ItemStack stack,net.minecraft.world.level.Level level) {
        super.onCraftedPostProcess(stack,level);
        ArtifactItems.revealCrafted(stack);
    }
}
