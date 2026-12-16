package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/** Only the owner, never the physical bag stack, identifies its shared storage. */
public final class ArtifactBagItem extends SimplePolymerItem {
    public ArtifactBagItem(Properties properties) { super(properties.stacksTo(1),Items.PAPER,true); }
    @Override public InteractionResult use(Level level,Player player,InteractionHand hand) {
        if(player instanceof ServerPlayer owner&&!owner.isSpectator())ArtifactBags.open(owner);
        return InteractionResult.SUCCESS;
    }
}
