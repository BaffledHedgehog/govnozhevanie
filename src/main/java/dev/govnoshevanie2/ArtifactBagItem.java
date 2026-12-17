package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItem;
import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.level.Level;

/** Native bundle interactions over an owner's ledger; physical bags contain no items. */
public final class ArtifactBagItem extends BundleItem implements PolymerItem {
    public ArtifactBagItem(Properties properties) {
        super(properties.stacksTo(1).component(DataComponents.BUNDLE_CONTENTS,BundleContents.EMPTY));
    }
    @Override public Item getPolymerItem(ItemStack stack,PacketContext context){return Items.BUNDLE;}
    @Override public Identifier getPolymerItemModel(ItemStack stack,PacketContext context,HolderLookup.Provider lookup){return Govnoshevanie2.id("artifact_bag");}
    @Override public void modifyBasePolymerItemStack(ItemStack output,ItemStack original,PacketContext context,HolderLookup.Provider lookup){
        var profile=context==null?null:context.get(PacketContext.GAME_PROFILE);
        var source=profile==null?BundleContents.EMPTY:ArtifactBags.view(profile.id());
        var rows=source.itemCopies().map(real->ItemStackTemplate.fromStack(PolymerItemUtils.getPolymerItemStack(real,context,lookup))).toList();
        var editor=new BundleContents(rows).asMutable();
        if(source.getSelectedItemIndex()>=0)editor.toggleSelectedItem(source.getSelectedItemIndex());
        output.set(DataComponents.BUNDLE_CONTENTS,editor.toImmutable());
    }
    @Override public boolean overrideStackedOnOther(ItemStack bag,Slot slot,ClickAction action,Player player){
        if(!(player instanceof ServerPlayer owner)||owner.isSpectator())return false;
        if(action==ClickAction.PRIMARY&&!slot.getItem().isEmpty()&&!ArtifactItems.isArtifact(slot.getItem())){owner.containerMenu.broadcastFullState();return true;}
        return ArtifactBags.interact(owner,bag,()->super.overrideStackedOnOther(bag,slot,action,player));
    }
    @Override public boolean overrideOtherStackedOnMe(ItemStack bag,ItemStack other,Slot slot,ClickAction action,Player player,SlotAccess cursor){
        if(!(player instanceof ServerPlayer owner)||owner.isSpectator())return false;
        if(action==ClickAction.PRIMARY&&!other.isEmpty()&&!ArtifactItems.isArtifact(other)){owner.containerMenu.broadcastFullState();return true;}
        return ArtifactBags.interact(owner,bag,()->super.overrideOtherStackedOnMe(bag,other,slot,action,player,cursor));
    }
    @Override public InteractionResult use(Level level,Player player,InteractionHand hand){
        if(!(player instanceof ServerPlayer owner)||owner.isSpectator())return InteractionResult.PASS;
        return ArtifactBags.interact(owner,player.getItemInHand(hand),()->super.use(level,player,hand));
    }
    @Override public void onUseTick(Level level,LivingEntity entity,ItemStack bag,int remaining){
        if(entity instanceof ServerPlayer owner&&!owner.isSpectator())ArtifactBags.interact(owner,bag,()->{super.onUseTick(level,entity,bag,remaining);return true;});
    }
    // Losing or destroying a physical bag must never empty the owner's ledger.
    @Override public void onDestroyed(net.minecraft.world.entity.item.ItemEntity entity){}
}
