package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import java.nio.file.*;
import java.util.*;

/** Supplies real Polymer inventory stacks; restores the isolated test profile. */
public final class RailwayItemFixture implements ModInitializer {
    private final Path work=Path.of(System.getProperty("gv2.bloomWork"));
    private ServerPlayer player;
    private final List<ItemStack> inventory=new ArrayList<>();
    private GameType mode;
    private boolean flying,mayfly,gravity,active,cleaned;
    public void onInitialize(){
        ServerTickEvents.END_SERVER_TICK.register(server->{try{
            if(player==null)player=server.getPlayerList().getPlayerByName("GV2BloomCheck");
            if(player==null)return;
            if(Files.exists(work.resolve("render-client-done"))){cleanup();Files.writeString(work.resolve("render-cleaned"),"restored");return;}
            if(active||!Files.exists(work.resolve("railway-item-ready")))return;
            active=true;
            for(int i=0;i<player.getInventory().getContainerSize();i++)inventory.add(player.getInventory().getItem(i).copy());
            mode=player.gameMode.getGameModeForPlayer();flying=player.getAbilities().flying;mayfly=player.getAbilities().mayfly;gravity=player.isNoGravity();
            player.setGameMode(GameType.SURVIVAL);player.setNoGravity(true);player.getAbilities().mayfly=true;player.getAbilities().flying=true;player.onUpdateAbilities();
            player.getInventory().clearContent();
            var item=Boolean.getBoolean("gv2.squirtularityItem")?Content.SQUIRTULARITY:Content.RAILWAY_CHARGER_ITEM;
            player.getInventory().setItem(0,new ItemStack(item));
            player.getInventory().setItem(9,new ItemStack(item,16));
            player.getInventory().setItem(10,new ItemStack(Content.STEEL_BLOCK_ITEM));
            player.inventoryMenu.broadcastFullState();
        }catch(Throwable failure){failure.printStackTrace();try{Files.writeString(work.resolve("server-result.json"),failure.toString());}catch(Exception ignored){}}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->cleanup());
    }
    private void cleanup(){
        if(!active||cleaned)return;cleaned=true;
        player.getInventory().clearContent();for(int i=0;i<inventory.size();i++)player.getInventory().setItem(i,inventory.get(i));
        player.setGameMode(mode);player.setNoGravity(gravity);player.getAbilities().mayfly=mayfly;player.getAbilities().flying=flying;player.onUpdateAbilities();player.inventoryMenu.broadcastFullState();
    }
}
