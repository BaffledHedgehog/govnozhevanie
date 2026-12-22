package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.item.trading.*;
import java.nio.file.*;
import java.util.*;

/** Old inventory/trade references must retain native enchantment tooltips after registry publication. */
public final class LegacyBookTooltipProbe implements ModInitializer {
    private final List<String> checks=new ArrayList<>();private int age;private boolean finished;
    public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(server->{
        if(finished||++age<40)return;finished=true;String error="";
        try{
            var old=server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.MENDING);
            var enchants=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);enchants.set(old,1);
            var book=new ItemStack(Items.ENCHANTED_BOOK,6);book.set(DataComponents.MAX_STACK_SIZE,64);book.set(DataComponents.STORED_ENCHANTMENTS,enchants.toImmutable());
            var pick=new ItemStack(Items.DIAMOND_PICKAXE);pick.enchant(old,1);
            var ops=server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var saved=ItemStack.CODEC.encodeStart(ops,book).getOrThrow();book=ItemStack.CODEC.parse(ops,saved).getOrThrow();
            var offer=new MerchantOffer(new ItemCost(Items.EMERALD,18),book.copyWithCount(1),12,2,.05f);
            var batch=NexusRegistries.begin(server);batch.edit(Registries.ENCHANTMENT);batch.finish();
            var current=server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.MENDING);
            require(old!=current,"publication gives native tooltip order a different Mending holder");
            require(book.get(DataComponents.STORED_ENCHANTMENTS).getLevel(current)==1,"old saved book still has functional Mending I");
            var context=Item.TooltipContext.of(server.registryAccess());
            require(mendingLines(book,context)==1,"old six-book stack displays Mending once in native tooltip");
            require(mendingLines(pick,context)==1,"old applied enchantment displays once in native tooltip");
            require(mendingLines(offer.getResult(),context)==1,"pre-publication villager offer displays Mending once");
            var payment=new ItemStack(Items.EMERALD,18);require(offer.take(payment,ItemStack.EMPTY)&&payment.isEmpty(),"native existing trade accepts its emerald price");
            var purchased=offer.assemble();require(purchased.get(DataComponents.STORED_ENCHANTMENTS).getLevel(current)==1&&mendingLines(purchased,context)==1,"buying the old offer yields a readable functional enchanted book");
            var actor=ProbeActors.create(server.overworld(),new GameProfile(UUID.randomUUID(),"LegacyBooks"));actor.giveExperienceLevels(100);
            var menu=new AnvilMenu(73,actor.getInventory(),ContainerLevelAccess.NULL);menu.getSlot(0).set(new ItemStack(Items.DIAMOND_PICKAXE));menu.getSlot(1).set(purchased);
            require(!menu.getSlot(2).getItem().isEmpty()&&menu.getSlot(2).getItem().getEnchantments().getLevel(current)==1,"native anvil applies Mending from the old villager book");
            var beforeProjection=ItemStack.CODEC.encodeStart(server.registryAccess().createSerializationContext(NbtOps.INSTANCE),book).getOrThrow();
            var wire=PolymerItemUtils.createItemStack(book,PacketContext.get(),server.registryAccess());
            require(wire.getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines().stream().filter(LegacyBookTooltipProbe::mending).count()==1,"Polymer client projection contains exactly one Mending tooltip row");
            var afterProjection=ItemStack.CODEC.encodeStart(server.registryAccess().createSerializationContext(NbtOps.INSTANCE),book).getOrThrow();
            require(beforeProjection.equals(afterProjection)&&book.getCount()==6,"tooltip projection does not rewrite saved books, counts or components");
            var second=NexusRegistries.begin(server);second.edit(Registries.ENCHANTMENT);second.finish();
            require(mendingLines(book,Item.TooltipContext.of(server.registryAccess()))==1,"same old book remains readable after another publication");
        }catch(Throwable failure){error=failure.toString();failure.printStackTrace();}
        try{var path=Path.of(System.getProperty("gv2.edgeReport"));Files.createDirectories(path.getParent());Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error))+"\n");}catch(Exception failure){throw new RuntimeException(failure);}
    });}
    private static long mendingLines(ItemStack stack,Item.TooltipContext context){
        var lines=new ArrayList<Component>();var type=stack.is(Items.ENCHANTED_BOOK)?DataComponents.STORED_ENCHANTMENTS:DataComponents.ENCHANTMENTS;
        stack.get(type).addToTooltip(context,lines::add,TooltipFlag.NORMAL,stack.getComponents());return lines.stream().filter(LegacyBookTooltipProbe::mending).count();
    }
    private static boolean mending(Component line){return line.getContents() instanceof TranslatableContents tr&&tr.getKey().equals("enchantment.minecraft.mending")||line.getSiblings().stream().anyMatch(LegacyBookTooltipProbe::mending);}
    private void require(boolean passed,String label){if(!passed)throw new AssertionError(label);checks.add(label);}
}
