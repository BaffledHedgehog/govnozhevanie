package dev.govnoshevanie2;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import eu.pb4.polymer.core.api.item.PolymerItem;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.block.Blocks;

/** A native placeable player head using a packaged skin, with no skin upload. */
public final class BrainBlockItem extends PlayerHeadItem implements PolymerItem {
    private static final ResolvableProfile DEFAULT_PROFILE=ResolvableProfile.CODEC.parse(JsonOps.INSTANCE,
            com.google.gson.JsonParser.parseString("{\"texture\":\"govnoshevanie2:entity/brain_block\"}")).getOrThrow();
    BrainBlockItem(Properties properties){super(Blocks.PLAYER_HEAD,Blocks.PLAYER_WALL_HEAD,
            BrainFood.prepare(properties.component(DataComponents.PROFILE,DEFAULT_PROFILE)));}
    static ItemStack forPlayer(net.minecraft.server.level.ServerPlayer player){
        JsonObject profile=new JsonObject();
        profile.add("id",net.minecraft.core.UUIDUtil.CODEC.encodeStart(JsonOps.INSTANCE,player.getUUID()).getOrThrow());
        profile.addProperty("name",player.getPlainTextName());
        profile.addProperty("texture","govnoshevanie2:entity/brain_block");
        var stack=new ItemStack(Content.BRAIN_BLOCK);
        stack.set(DataComponents.PROFILE,ResolvableProfile.CODEC.parse(JsonOps.INSTANCE,profile).getOrThrow());
        name(stack,stack);
        return stack;
    }
    static void name(ItemStack out,ItemStack original){
        var profile=original.get(DataComponents.PROFILE);
        if(profile==null || profile.skinPatch().body().isEmpty()
                || !profile.skinPatch().body().get().texturePath().equals(Govnoshevanie2.id("textures/entity/brain_block.png")))return;
        var name=Component.translatable("block.govnoshevanie2.brain_block",
                profile.name().orElse("")).withStyle(style->style.withItalic(false));
        out.set(DataComponents.ITEM_NAME,name);
        // Native PlayerHeadItem.getName ignores ITEM_NAME when a profile has
        // a player name. Supply the visible name without replacing an anvil rename.
        if(!original.has(DataComponents.CUSTOM_NAME))out.set(DataComponents.CUSTOM_NAME,name);
    }
    static void present(ItemStack out,ItemStack original){
        var profile=original.get(DataComponents.PROFILE);
        if(profile!=null)out.set(DataComponents.PROFILE,profile);
        if(BrainFood.isBrain(original))BrainFood.prepare(out);
        var food=original.get(DataComponents.FOOD);
        if(food!=null)out.set(DataComponents.FOOD,food);
        var consumable=original.get(DataComponents.CONSUMABLE);
        if(consumable!=null)out.set(DataComponents.CONSUMABLE,consumable);
        name(out,original);
    }
    @Override public Item getPolymerItem(ItemStack stack,PacketContext context){return Items.PLAYER_HEAD;}
    @Override public void modifyBasePolymerItemStack(ItemStack client,ItemStack original,PacketContext context,HolderLookup.Provider lookup){
        present(client,original);
    }
    @Override public Identifier getPolymerItemModel(ItemStack stack,PacketContext context,HolderLookup.Provider lookup){
        return Govnoshevanie2.id("brain_block");
    }
    @Override public Component getName(ItemStack stack){
        var profile=stack.get(DataComponents.PROFILE);
        return Component.translatable("block.govnoshevanie2.brain_block",profile==null?"":profile.name().orElse(""));
    }
}
