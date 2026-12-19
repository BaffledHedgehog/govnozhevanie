package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.minecraft.world.item.Items;

/** Twelve artifacts fill a native bundle; progression remains in the lore. */
public final class NexusArtifactItem extends SimplePolymerItem {
    public NexusArtifactItem(Properties properties) {
        super(properties.stacksTo(12), Items.PRISMARINE_SHARD, true);
    }
    @Override public void modifyBasePolymerItemStack(net.minecraft.world.item.ItemStack output,net.minecraft.world.item.ItemStack original,
            net.fabricmc.fabric.api.networking.v1.context.PacketContext context,net.minecraft.core.HolderLookup.Provider lookup) {
        super.modifyBasePolymerItemStack(output,original,context,lookup);
        if(ArtifactItems.isCraftingPreview(original))return;
        String key="item.govnoshevanie2.nexus_artifact.description";
        var lines=new java.util.ArrayList<>(output.getOrDefault(net.minecraft.core.component.DataComponents.LORE,
                net.minecraft.world.item.component.ItemLore.EMPTY).lines());
        if(lines.stream().anyMatch(line->line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr&&tr.getKey().equals(key)))return;
        lines.add(Content.description(key));
        output.set(net.minecraft.core.component.DataComponents.LORE,new net.minecraft.world.item.component.ItemLore(lines));
    }
    @Override public void onCraftedPostProcess(net.minecraft.world.item.ItemStack stack,net.minecraft.world.level.Level level) {
        super.onCraftedPostProcess(stack,level);
        ArtifactItems.revealCrafted(stack);
    }
}
