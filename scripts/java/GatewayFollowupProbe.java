package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import java.nio.file.*;
import java.util.*;

/** Isolated native checks and a real-client anvil fixture; never shipped in the content mod. */
public final class GatewayFollowupProbe implements ModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.gatewayWork"));
    private ServerPlayer viewer; private int age; private boolean opened, paid;
    public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{
            var checks=new LinkedHashMap<String,Object>();
            try{
                var level=server.overworld();
                var player=new ServerPlayer(server,level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"TradeProbe"),net.minecraft.server.level.ClientInformation.createDefault());
                var found=new HashSet<String>();
                for(var profession:List.of(VillagerProfession.TOOLSMITH,VillagerProfession.WEAPONSMITH,VillagerProfession.ARMORER))for(int i=0;i<32;i++){
                    var villager=new Villager(EntityTypes.VILLAGER,level);
                    villager.setVillagerData(villager.getVillagerData().withProfession(level.registryAccess(),profession));
                    int vanilla=villager.getOffers().size(); StoryTrades.prepare(villager,player);
                    var books=villager.getOffers().stream().filter(o->o.getResult().is(Items.KNOWLEDGE_BOOK)).toList();
                    if(books.size()!=3||villager.getOffers().size()!=vanilla+4)throw new AssertionError("three books plus instruction preserve vanilla offers");
                    var distinct=new HashSet<Object>();for(var offer:books){var recipes=offer.getResult().get(DataComponents.RECIPES);distinct.add(recipes);recipes.forEach(r->found.add(r.identifier().getPath()));if(offer.getBaseCostA().getCount()<2||offer.getBaseCostA().getCount()>16)throw new AssertionError("price");}
                    if(distinct.size()!=3)throw new AssertionError("duplicate book group");
                    StoryTrades.prepare(villager,player);if(villager.getOffers().size()!=vanilla+4)throw new AssertionError("reopen rerolled offers");
                    villager.getOffers().removeAll(books.subList(1,3));var retained=books.getFirst();StoryTrades.prepare(villager,player);
                    if(villager.getOffers().size()!=vanilla+4||!villager.getOffers().contains(retained))throw new AssertionError("legacy migration");
                }
                if(!found.containsAll(List.of("mechanism_heart","miner_core","cartographic_scanner","mechanical_conveyor","laser_exchanger","oak_voltmeter")))throw new AssertionError("missing pool groups");
                checks.put("all_three_smith_professions_96_villagers",true);checks.put("three_distinct_books_stable_on_reopen",true);checks.put("legacy_one_book_upgraded_without_replacing_original",true);checks.put("vanilla_offers_and_instruction_preserved",true);checks.put("all_six_groups_and_prices_2_to_16",true);checks.put("status","PASS");
            }catch(Throwable t){checks.put("status","FAIL");checks.put("error",t.toString());t.printStackTrace();}
            write("gateway-native.json",checks);
        });
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->{if(handler.player.getGameProfile().name().equals("BaffledHedgehog")){viewer=handler.player;age=0;opened=false;paid=false;}});
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(Files.exists(WORK.resolve("stop.flag"))){server.halt(false);return;}
            if(viewer==null||viewer.isRemoved())return;
            if(!opened&&++age>30){viewer.setGameMode(GameType.SURVIVAL);viewer.getInventory().clearContent();viewer.experienceLevel=0;viewer.experienceProgress=0;viewer.totalExperience=0;viewer.giveExperiencePoints(0);viewer.inventoryMenu.broadcastChanges();open();viewer.containerMenu.getSlot(0).set(new ItemStack(Items.IRON_SWORD));opened=true;}
            if(opened&&!paid&&Files.exists(WORK.resolve("game/anvil-paid.flag"))){
                viewer.closeContainer();viewer.experienceLevel=100;viewer.experienceProgress=.5f;viewer.totalExperience=(int)AnvilExperience.available(viewer);viewer.giveExperiencePoints(0);open();
                var sword=new ItemStack(Items.IRON_SWORD);sword.setDamageValue(100);sword.set(DataComponents.REPAIR_COST,9);viewer.containerMenu.getSlot(0).set(sword);viewer.containerMenu.getSlot(1).set(new ItemStack(Items.IRON_INGOT));paid=true;
            }
        });
    }
    private void open(){viewer.openMenu(new SimpleMenuProvider((id,inventory,p)->new AnvilMenu(id,inventory,ContainerLevelAccess.NULL),net.minecraft.network.chat.Component.translatable("container.repair")));}
    private static void write(String name,Object data){try{Files.writeString(WORK.resolve(name),new GsonBuilder().setPrettyPrinting().create().toJson(data));}catch(Exception e){throw new RuntimeException(e);}}
}
