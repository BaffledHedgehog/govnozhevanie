package dev.govnoshevanie2;

import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;

/** Native chest protocol, twelve usable slots and six inert separators. */
public final class ArtifactBagMenu extends AbstractContainerMenu {
    private static final int TOP=18;
    private final ServerPlayer owner;
    private final ArtifactBags.Storage storage;
    private final SimpleContainer separators=new SimpleContainer(6);
    ArtifactBagMenu(int id,ServerPlayer owner,ArtifactBags.Storage storage){
        super(MenuType.GENERIC_9x2,id);this.owner=owner;this.storage=storage;
        int next=0,blocked=0;
        for(int row=0;row<2;row++)for(int col=0;col<9;col++){
            if(col>=1&&col<=6){
                addSlot(new Slot(storage.inventory,next++,8+18*col,18+18*row){
                    @Override public boolean mayPlace(ItemStack stack){return ArtifactItems.isArtifact(stack)&&stack.getCount()==1;}
                    @Override public int getMaxStackSize(){return 1;}
                });
            }else{
                var pane=new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(
                        net.minecraft.resources.Identifier.withDefaultNamespace("gray_stained_glass_pane")));
                pane.set(DataComponents.CUSTOM_NAME,Component.empty());
                separators.setItem(blocked,pane);
                addSlot(new Slot(separators,blocked++,8+18*col,18+18*row){
                    @Override public boolean mayPlace(ItemStack stack){return false;}
                    @Override public boolean mayPickup(Player player){return false;}
                });
            }
        }
        addStandardInventorySlots(owner.getInventory(),8,67);
    }
    @Override public boolean stillValid(Player player){return player==owner&&ArtifactBags.carriesBag(owner);}
    @Override public void clicked(int slot,int button,ContainerInput click,Player player){
        if(!stillValid(player)){broadcastFullState();return;}
        if(slot>=0&&slot<TOP&&slots.get(slot).container==separators){broadcastFullState();return;}
        super.clicked(slot,button,click,player);
    }
    @Override public boolean canTakeItemForPickAll(ItemStack stack,Slot slot){return slot.container!=separators;}
    @Override public ItemStack quickMoveStack(Player player,int index){
        if(!stillValid(player)||index<0||index>=slots.size())return ItemStack.EMPTY;
        var slot=slots.get(index);if(!slot.hasItem()||!slot.mayPickup(player))return ItemStack.EMPTY;
        var stack=slot.getItem();var before=stack.copy();
        if(index<TOP){if(!moveItemStackTo(stack,TOP,slots.size(),true))return ItemStack.EMPTY;}
        else{
            if(!ArtifactItems.isArtifact(stack)||stack.getCount()!=1||!moveItemStackTo(stack,0,TOP,false))return ItemStack.EMPTY;
        }
        if(stack.isEmpty())slot.setByPlayer(ItemStack.EMPTY);else slot.setChanged();
        slot.onTake(player,stack);return before;
    }
}
