package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import java.nio.file.*;
import java.util.*;

/** Temporary server fixture. All bag mutations under test arrive as native client clicks. */
public final class PassiveArtifactVisualFixture implements ModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.artifactWork"));
    private final List<String> checks=new ArrayList<>();
    private ServerPlayer player;private int age,stage;private boolean finished;
    private ItemStack upgraded;
    private ItemStack anvilExpected;private double experienceBefore;private long anvilPrice;
    public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(server->{
        if(finished)return;
        try{
            if(++age>5400)throw new AssertionError("artifact visual server timeout stage="+stage);
            if(Files.exists(WORK.resolve("fail.txt")))throw new AssertionError(Files.readString(WORK.resolve("fail.txt")));
            player=server.getPlayerList().getPlayers().stream().filter(p->p.getGameProfile().name().equals("GV2ArtClient")).findFirst().orElse(null);
            if(player==null||!Files.exists(WORK.resolve("client-ready")))return;
            switch(stage){
                case 0 -> {
                    player.setGameMode(GameType.SURVIVAL);player.getAbilities().invulnerable=true;player.onUpdateAbilities();
                    player.getInventory().clearContent();
                    player.getInventory().setItem(0,new ItemStack(Content.ARTIFACT_BAG));
                    player.getInventory().setItem(1,new ItemStack(Content.ARTIFACT_BAG));
                    var storage=ArtifactBags.storage(player);storage.inventory.clearContent();
                    upgraded=ArtifactItems.merge(ArtifactItems.create(1,71000),ArtifactItems.create(8.5,72000));
                    require(ArtifactItems.level(upgraded)>0,"fixture contains an upgraded artifact with deterministic bonuses");
                    player.getInventory().setItem(9,upgraded.copy());
                    for(int i=1;i<13;i++)player.getInventory().setItem(9+i,ArtifactItems.create(1+i,71000+i));
                    player.getInventory().setItem(22,new ItemStack(Items.DIRT));
                    player.getInventory().setItem(23,new ItemStack(Content.NEXUS_ARTIFACT));
                    player.getInventory().setSelectedSlot(0);player.inventoryMenu.broadcastChanges();
                    phase("open");stage=1;
                }
                case 1 -> {if(command("open_done")){
                    require(player.containerMenu instanceof ArtifactBagMenu,"bag opened through native item use");
                    require(player.containerMenu.slots.size()==54,"native two-row chest protocol and player inventory");
                    phase("fill");stage=2;
                }}
                case 2 -> {if(command("fill_done")){
                    require(stored()==12,"all twelve artifact slots accept native shift clicks");
                    require(inventoryArtifacts()==1,"exactly one thirteenth artifact remains in inventory");
                    phase("full");stage=3;
                }}
                case 3 -> {if(command("full_done")){
                    require(stored()==12&&inventoryArtifacts()==1,"full bag rejects overflow without duplication");
                    require(player.getInventory().getItem(22).is(Items.DIRT),"dirt rejected through native shift click");
                    require(player.getInventory().getItem(23).is(Content.NEXUS_ARTIFACT)&&!ArtifactItems.isArtifact(player.getInventory().getItem(23)),"unmarked artifact rejected");
                    require(player.containerMenu.getCarried().isEmpty(),"separator click cannot extract decoration");
                    phase("retrieve");stage=4;
                }}
                case 4 -> {if(command("retrieve_done")){
                    require(stored()==11&&inventoryArtifacts()==2,"native retrieval removes one owner-storage stack");
                    require(ArtifactItems.value(player.getInventory().getItem(24))==ArtifactItems.value(upgraded),"retrieved upgraded value is preserved");
                    phase("wrong_empty");stage=5;
                }}
                case 5 -> {if(command("wrong_empty_done")){
                    require(stored()==11&&player.getInventory().getItem(22).is(Items.DIRT),"wrong item rejected even while storage has room");
                    require(!ArtifactItems.isArtifact(player.getInventory().getItem(23)),"unmarked item remains outside storage");
                    phase("insert");stage=6;
                }}
                case 6 -> {if(command("insert_done")){
                    require(stored()==12&&inventoryArtifacts()==1,"native reinsertion restores twelve slots exactly once");
                    require(player.getInventory().getItem(24).isEmpty(),"reinserted source inventory slot consumed");
                    phase("reopen");stage=7;
                }}
                case 7 -> {if(command("reopen_done")){
                    require(player.containerMenu instanceof ArtifactBagMenu,"second physical bag opens same owner storage");
                    require(player.getInventory().getSelectedSlot()==1,"second physical bag selected through client packet");
                    require(stored()==12&&inventoryArtifacts()==1,"second-bag reopen preserves contents without duplication");
                    require(ItemStack.isSameItemSameComponents(ArtifactBags.storage(player).inventory.getItem(0),upgraded),"upgraded bonuses, level and progress survive reopen");
                    phase("capture");stage=8;
                }}
                case 8 -> {if(command("capture_done")){
                    player.closeContainer();player.giveExperiencePoints(1000);
                    player.openMenu(new SimpleMenuProvider((id,inventory,p)->new AnvilMenu(id,inventory,ContainerLevelAccess.NULL),Component.translatable("container.repair")));
                    var menu=(AnvilMenu)player.containerMenu;
                    var target=ArtifactItems.create(1,73000);
                    for(long seed=73001;ArtifactItems.substatCount(target)!=2&&seed<74000;seed++)target=ArtifactItems.create(1,seed);
                    require(ArtifactItems.substatCount(target)==2,"anvil recipient starts with two substats");
                    var donor=ArtifactItems.create(14,74000);
                    anvilExpected=ArtifactItems.merge(target,donor);
                    require(ArtifactItems.substatCount(anvilExpected)==4,"native anvil upgrade reveals two new substats across milestones");
                    menu.getSlot(0).set(target);menu.getSlot(1).set(donor);menu.broadcastChanges();
                    experienceBefore=AnvilExperience.available(player);anvilPrice=((AnvilExperience.Menu)menu).experiencePrice();
                    require(anvilPrice==AnvilExperience.pointsAtLevel(1),"artifact merge uses the existing native one-level point price");
                    require(ArtifactItems.value(menu.getSlot(2).getItem())==15,"actual anvil preview adds target one and donor fourteen");
                    phase("anvil_preview");stage=9;
                }}
                case 9 -> {if(command("anvil_preview_done")){
                    require(player.containerMenu instanceof AnvilMenu,"native anvil preview remained open during framebuffer capture");
                    phase("anvil_take");stage=10;
                }}
                case 10 -> {if(command("anvil_take_done")){
                    var menu=(AnvilMenu)player.containerMenu;
                    require(menu.getSlot(0).getItem().isEmpty()&&menu.getSlot(1).getItem().isEmpty()&&menu.getSlot(2).getItem().isEmpty(),"native anvil pickup consumes both inputs and its result exactly once");
                    require(ArtifactItems.value(menu.getCarried())==15&&menu.getCarried().getCount()==1,"native authoritative cursor carries one value-fifteen artifact");
                    require(ItemStack.isSameItemSameComponents(menu.getCarried(),anvilExpected),"pickup preserves exact expected native artifact components and removes preview-only XP lore");
                    require(Math.abs(experienceBefore-AnvilExperience.available(player)-anvilPrice)<.01,"native anvil pickup charges intended XP points once");
                    phase("done");finish("");
                }}
            }
        }catch(Throwable failure){failure.printStackTrace();finish(failure.toString());}
    });}
    private int stored(){int n=0;for(int i=0;i<12;i++){var stack=ArtifactBags.storage(player).inventory.getItem(i);if(!stack.isEmpty()){if(!ArtifactItems.isArtifact(stack)||stack.getCount()!=1)throw new AssertionError("invalid storage stack "+i);n++;}}return n;}
    private int inventoryArtifacts(){int n=0;for(int i=0;i<player.getInventory().getContainerSize();i++){var stack=player.getInventory().getItem(i);if(ArtifactItems.isArtifact(stack))n+=stack.getCount();}return n;}
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
    private void phase(String name)throws Exception{var data=new LinkedHashMap<String,Object>();data.put("phase",name);if(anvilExpected!=null){data.put("expected_damage",anvilExpected.getDamageValue());data.put("expected_level",ArtifactItems.level(anvilExpected));data.put("xp_before",experienceBefore);data.put("xp_price",anvilPrice);}var temp=WORK.resolve("phase.tmp");Files.writeString(temp,new Gson().toJson(data));Files.move(temp,WORK.resolve("phase.json"),StandardCopyOption.REPLACE_EXISTING);}
    private boolean command(String expected)throws Exception{var path=WORK.resolve("command.txt");if(!Files.exists(path)||!Files.readString(path).equals(expected))return false;Files.delete(path);return true;}
    private void finish(String error){finished=true;try{Files.writeString(WORK.resolve("server-result.json"),new Gson().toJson(Map.of("passed",error.isEmpty(),"checks",checks,"error",error,"upgraded_level",upgraded==null?-1:ArtifactItems.level(upgraded))));}catch(Exception failure){throw new RuntimeException(failure);}}
}
