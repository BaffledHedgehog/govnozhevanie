package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.*;
import java.util.*;

/** Persistent counted storage. GUI previews never become real items or accept deposits. */
final class MeteorLoot extends SavedData {
    static final class Entry {
        static final Codec<Entry> CODEC=RecordCodecBuilder.create(i->i.group(
                ItemStack.CODEC.fieldOf("item").forGetter(e->e.item),
                Codec.intRange(1,Integer.MAX_VALUE).fieldOf("count").forGetter(e->e.count)
        ).apply(i,Entry::new));
        final ItemStack item;int count;
        Entry(ItemStack item,int count){this.item=item.copyWithCount(1);this.count=count;}
    }
    static final class Vault {
        static final Codec<Vault> CODEC=RecordCodecBuilder.create(i->i.group(
                BlockPos.CODEC.fieldOf("impact").forGetter(v->v.impact),
                Codec.LONG.fieldOf("seed").forGetter(v->v.seed),
                Codec.INT.fieldOf("column").forGetter(v->v.column),
                Codec.INT.fieldOf("y").forGetter(v->v.y),
                Codec.BOOL.fieldOf("complete").forGetter(v->v.complete),
                Codec.BOOL.optionalFieldOf("installed",false).forGetter(v->v.installed),
                BlockPos.CODEC.fieldOf("core").forGetter(v->v.core),
                Entry.CODEC.listOf().fieldOf("loot").forGetter(v->v.entries.stream().filter(e->e.count>0).toList())
        ).apply(i,Vault::new));
        final BlockPos impact;final long seed;int column,y;boolean complete,installed;BlockPos core;
        final List<Entry> entries;
        Vault(BlockPos impact,long seed,int column,int y,boolean complete,boolean installed,BlockPos core,List<Entry> entries){
            this.impact=impact;this.seed=seed;this.column=column;this.y=y;this.complete=complete;this.installed=installed;this.core=core;this.entries=new ArrayList<>(entries);
        }
        void add(ItemStack stack){
            long remaining=stack.getCount();if(stack.isEmpty())return;
            for(var entry:entries)if(ItemStack.isSameItemSameComponents(entry.item,stack)){
                int n=(int)Math.min(remaining,(long)Integer.MAX_VALUE-entry.count);entry.count+=n;remaining-=n;if(remaining==0)return;
            }
            if(remaining>0)entries.add(new Entry(stack,(int)remaining));
        }
    }
    private static final Codec<MeteorLoot> CODEC=Vault.CODEC.listOf().fieldOf("vaults").xmap(MeteorLoot::new,d->List.copyOf(d.vaults)).codec();
    private static final SavedDataType<MeteorLoot> TYPE=new SavedDataType<>(Govnoshevanie2.id("meteor_loot"),()->new MeteorLoot(List.of()),CODEC,DataFixTypes.LEVEL);
    final List<Vault> vaults;
    private MeteorLoot(List<Vault> vaults){this.vaults=new ArrayList<>(vaults);}
    static MeteorLoot get(ServerLevel level){return level.getDataStorage().computeIfAbsent(TYPE);}
    Vault create(BlockPos pos,long seed){var v=new Vault(pos,seed,0,Integer.MIN_VALUE,false,false,pos,List.of());vaults.add(v);setDirty();return v;}
    static void initialize(){
        UseBlockCallback.EVENT.register((player,level,hand,hit)->{
            if(!(player instanceof ServerPlayer server)||player.isSpectator()||!(level instanceof ServerLevel world)
                    ||!world.getBlockState(hit.getBlockPos()).is(Blocks.COMMAND_BLOCK))return InteractionResult.PASS;
            var data=get(world);
            for(var vault:data.vaults)if(vault.installed&&vault.core.equals(hit.getBlockPos())){
                server.openMenu(new SimpleMenuProvider((id,inventory,ignored)->new Menu(id,server,world,data,vault),
                        Component.translatable("container.govnoshevanie2.meteor_loot")));
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });
    }
    static final class Menu extends AbstractContainerMenu {
        final ServerPlayer owner;final ServerLevel level;final MeteorLoot data;final Vault vault;
        final SimpleContainer preview=new SimpleContainer(54);int page;
        Menu(int id,ServerPlayer owner,ServerLevel level,MeteorLoot data,Vault vault){
            super(MenuType.GENERIC_9x6,id);this.owner=owner;this.level=level;this.data=data;this.vault=vault;
            for(int i=0;i<54;i++)addSlot(new Slot(preview,i,8+(i%9)*18,18+(i/9)*18){
                @Override public boolean mayPlace(ItemStack stack){return false;}
                @Override public boolean mayPickup(Player player){return false;}
            });
            addStandardInventorySlots(owner.getInventory(),8,139);refresh();
        }
        private Entry entry(int slot){int index=page*52+slot;return slot>=0&&slot<52&&index<vault.entries.size()?vault.entries.get(index):null;}
        private void refresh(){
            for(int i=0;i<52;i++){
                var entry=entry(i);var stack=entry==null||entry.count==0?ItemStack.EMPTY:entry.item.copyWithCount(Math.min(entry.count,entry.item.getMaxStackSize()));
                if(!stack.isEmpty())stack.set(DataComponents.CUSTOM_NAME,Component.translatable("item.govnoshevanie2.meteor_loot_count",entry.item.getHoverName(),entry.count));
                preview.setItem(i,stack);
            }
            for(int i=52;i<54;i++){
                var arrow=new ItemStack(Items.ARROW);arrow.set(DataComponents.CUSTOM_NAME,Component.translatable(i==52?"container.govnoshevanie2.meteor_previous":"container.govnoshevanie2.meteor_next",page+1,(vault.entries.size()+51)/52));preview.setItem(i,arrow);
            }
        }
        ItemStack take(Entry entry,int amount){
            if(entry==null||amount<=0||entry.count==0)return ItemStack.EMPTY;
            int n=Math.min(entry.count,amount);entry.count-=n;data.setDirty();return entry.item.copyWithCount(n);
        }
        @Override public void broadcastChanges(){refresh();super.broadcastChanges();}
        @Override public boolean stillValid(Player player){return player==owner&&player.level()==level&&player.distanceToSqr(vault.core.getX()+.5,vault.core.getY()+.5,vault.core.getZ()+.5)<=64&&level.getBlockState(vault.core).is(Blocks.COMMAND_BLOCK);}
        @Override public ItemStack quickMoveStack(Player player,int index){
            var entry=entry(index);if(player!=owner||entry==null||entry.count==0)return ItemStack.EMPTY;
            var output=entry.item.copyWithCount(Math.min(entry.count,entry.item.getMaxStackSize()));int before=output.getCount();
            moveItemStackTo(output,54,slots.size(),true);int moved=before-output.getCount();
            take(entry,moved);return moved==0?ItemStack.EMPTY:entry.item.copyWithCount(moved);
        }
        @Override public void clicked(int slot,int button,ContainerInput click,Player player){
            if(player!=owner||!stillValid(player))return;
            if(slot>=54||slot<0){super.clicked(slot,button,click,player);return;}
            if(slot>=52){
                if(click==ContainerInput.PICKUP){page=Math.clamp(page+(slot==52?-1:1),0,Math.max(0,(vault.entries.size()-1)/52));refresh();}
                broadcastFullState();return;
            }
            var entry=entry(slot);
            if(entry!=null&&entry.count>0){
                int max=entry.item.getMaxStackSize();
                if(click==ContainerInput.PICKUP){
                    var carried=getCarried();
                    if(carried.isEmpty())setCarried(take(entry,button==1?(Math.min(entry.count,max)+1)/2:max));
                    else if(ItemStack.isSameItemSameComponents(carried,entry.item))carried.grow(take(entry,button==1?Math.min(1,max-carried.getCount()):max-carried.getCount()).getCount());
                }else if(click==ContainerInput.QUICK_MOVE)quickMoveStack(player,slot);
                else if(click==ContainerInput.THROW&&getCarried().isEmpty())player.drop(take(entry,button==1?max:1),true,net.minecraft.util.Prediction.SERVER_ONLY);
                else if(click==ContainerInput.SWAP&&((button>=0&&button<9)||button==40)){
                    var existing=owner.getInventory().getItem(button);
                    if(existing.isEmpty())owner.getInventory().setItem(button,take(entry,max));
                    else if(ItemStack.isSameItemSameComponents(existing,entry.item))existing.grow(take(entry,max-existing.getCount()).getCount());
                }else if(click==ContainerInput.PICKUP_ALL&&!getCarried().isEmpty()){
                    var carried=getCarried();for(var candidate:vault.entries)if(ItemStack.isSameItemSameComponents(candidate.item,carried))carried.grow(take(candidate,carried.getMaxStackSize()-carried.getCount()).getCount());
                }
            }
            refresh();broadcastFullState();
        }
    }
}
