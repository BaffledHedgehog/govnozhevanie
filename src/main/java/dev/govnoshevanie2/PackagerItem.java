package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.ChestBlock;
import java.util.ArrayList;

/** Native inventory contents, transferred atomically on the server thread. */
public final class PackagerItem extends SimplePolymerItem {
    public PackagerItem(Properties properties){super(properties,Items.AMETHYST_SHARD,true);}
    public static void initialize(){UseBlockCallback.EVENT.register((player,level,hand,hit)->
            player.getItemInHand(hand).is(Content.PACKAGER)?transfer(new UseOnContext(player,hand,hit)):InteractionResult.PASS);}
    @Override public InteractionResult useOn(UseOnContext context){return transfer(context);}
    private static InteractionResult transfer(UseOnContext context){
        if(!(context.getPlayer() instanceof ServerPlayer player))return InteractionResult.SUCCESS;
        var level=player.level();var pos=context.getClickedPos();var state=level.getBlockState(pos);var be=level.getBlockEntity(pos);
        if(be instanceof RandomizableContainer randomizable)randomizable.unpackLootTable(player);
        var stack=context.getItemInHand();var stored=stack.get(DataComponents.CONTAINER);
        Container container=be instanceof Container c?c:null;
        // New captures belong to the clicked physical block, not both chest halves.
        // Old 54-slot carriers can still be unpacked without deleting their contents.
        if(stored!=null && container!=null && stored.size()>container.getContainerSize()
                && state.getBlock() instanceof ChestBlock chest)
            container=ChestBlock.getContainer(chest,state,level,pos,false);
        if(container==null||!container.stillValid(player))return InteractionResult.PASS;
        if(stored==null){
            if(container.isEmpty())return InteractionResult.SUCCESS;
            var items=new ArrayList<ItemStack>(container.getContainerSize());
            boolean hasContents=false;
            for(int i=0;i<container.getContainerSize();i++){
                var item=container.getItem(i);if(item.is(Content.PACKAGER)){message(player,"nested");return InteractionResult.SUCCESS;}
                if(item.is(ItemTags.SHULKER_BOXES)){items.add(ItemStack.EMPTY);continue;}
                items.add(item.copy());
                hasContents|=!item.isEmpty();
            }
            if(!hasContents)return InteractionResult.SUCCESS;
            stack.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(items));
            stack.set(DataComponents.ITEM_MODEL,Govnoshevanie2.id("packager_full"));
            for(int i=0;i<items.size();i++)if(!items.get(i).isEmpty())container.setItem(i,ItemStack.EMPTY);
        }else{
            if(!container.isEmpty()){message(player,"occupied");return InteractionResult.SUCCESS;}
            var items=stored.itemCopies().toList();
            if(items.size()>container.getContainerSize()){message(player,"small");return InteractionResult.SUCCESS;}
            for(int i=0;i<items.size();i++)if(!items.get(i).isEmpty()&&!container.canPlaceItem(i,items.get(i))){message(player,"incompatible");return InteractionResult.SUCCESS;}
            // Clear the carrier first. No callbacks can observe both inventories owning the snapshot.
            stack.remove(DataComponents.CONTAINER);stack.set(DataComponents.ITEM_MODEL,Govnoshevanie2.id("packager"));
            for(int i=0;i<items.size();i++)container.setItem(i,items.get(i));
        }
        container.setChanged();level.updateNeighbourForOutputSignal(pos,state.getBlock());
        player.containerMenu.broadcastChanges();player.inventoryMenu.broadcastChanges();
        level.playSound(null,pos,net.minecraft.sounds.SoundEvents.BUNDLE_INSERT,net.minecraft.sounds.SoundSource.PLAYERS,1,1);
        level.gameEvent(player,net.minecraft.world.level.gameevent.GameEvent.ITEM_INTERACT_FINISH,pos);
        return InteractionResult.SUCCESS;
    }
    private static void message(ServerPlayer player,String reason){player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("text.govnoshevanie2.packager."+reason),true);}
}
