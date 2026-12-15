package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;

public final class NexusKeyItem extends SimplePolymerItem {
    public NexusKeyItem(Properties p){super(Content.withDescriptions(p,"item.govnoshevanie2.nexus_key.description"),Items.ECHO_SHARD,true);}
    @Override public InteractionResult useOn(UseOnContext context){
        if(context.getPlayer() instanceof ServerPlayer player&&NexusPortals.insert(player,context.getClickedPos(),context.getItemInHand()))return InteractionResult.SUCCESS;
        return InteractionResult.PASS;
    }
}
