package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider;
import eu.pb4.polymer.core.api.block.PolymerBlockUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Real outgoing packet / vanilla-prediction regression, without OS input. */
public final class BlockResyncFixture implements ModInitializer {
    private static final BlockPos POS=new BlockPos(8,281,8);
    private final Path work=Path.of(System.getProperty("gv2.bloomWork"));
    private final ArrayList<Case> cases=new ArrayList<>();
    private ServerPlayer player;
    private BlockState original;
    private Vec3 oldPosition;
    private GameType oldMode;
    private ItemStack oldItem;
    private boolean oldGravity,oldFlying,oldMayfly,cleaned;
    private int index=-1;
    private record Case(Block block,Item item,int action) {}
    public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server->{try{
            if(player==null)player=server.getPlayerList().getPlayerByName("GV2BloomCheck");
            if(player==null)return;
            if(Files.exists(work.resolve("render-client-done"))){cleanup();Files.writeString(work.resolve("render-cleaned"),"restored");return;}
            if(original==null){
                if(!Files.exists(work.resolve("block-resync-ready")))return;
                var level=player.level();level.getChunk(POS);
                original=level.getBlockState(POS);
                if(!original.isAir())throw new AssertionError("occupied resync fixture");
                oldPosition=player.position();oldMode=player.gameMode.getGameModeForPlayer();oldItem=player.getInventory().getItem(0).copy();
                oldGravity=player.isNoGravity();oldFlying=player.getAbilities().flying;oldMayfly=player.getAbilities().mayfly;
                player.setGameMode(GameType.SURVIVAL);player.setNoGravity(true);
                player.getAbilities().mayfly=true;player.getAbilities().flying=true;player.onUpdateAbilities();
                player.teleportTo(level,8.5,280,5.5,Set.of(),0,0,false);
                for(var block:List.of(Content.DAY_SKY_BLOCK,Content.NIGHT_SKY_BLOCK,Content.END_SKY_BLOCK,Content.SUN_BLOCK,Content.MOON_BLOCK,Content.STEEL_BLOCK,Content.SMART_MECHANISMS)){
                    for(var item:List.of(Content.PHANTOM_PICKAXE,Items.STICK,Items.WOODEN_PICKAXE,Items.IRON_SWORD))cases.add(new Case(block,item,0));
                    cases.add(new Case(block,Content.PHANTOM_PICKAXE,1));
                    cases.add(new Case(block,Content.PHANTOM_PICKAXE,2));
                }
            }
            var request=work.resolve("request.txt");if(!Files.exists(request))return;
            int wanted=Integer.parseInt(Files.readString(request).trim());
            if(wanted!=index){
                index=wanted;var spec=cases.get(index);
                player.level().setBlock(POS,spec.block.defaultBlockState(),3);
                player.getInventory().setItem(0,new ItemStack(spec.item));player.inventoryMenu.broadcastChanges();
                var context=((PacketContextProvider)player.connection).getPacketContext();
                int expected=Block.getId(PolymerBlockUtils.getPolymerBlockState(player.level().getBlockState(POS),context));
                String item=spec.item==Content.PHANTOM_PICKAXE?"minecraft:light":net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(spec.item).toString();
                Files.writeString(work.resolve("resync-case.json"),new Gson().toJson(Map.of("index",index,"count",cases.size(),"expected",expected,"item",item,"label",spec.block+"/"+spec.item+"/"+(spec.action==1?"restore":spec.action==2?"left-click":"right-click"))));
            }
            var action=work.resolve("resync-action.txt");
            if(Files.exists(action)&&Integer.parseInt(Files.readString(action).trim())==index){
                Files.delete(action);var spec=cases.get(index);
                if(spec.action==1)PhantomMining.restore(player,POS);
                if(!player.level().getBlockState(POS).is(spec.block))throw new AssertionError("server block changed after interaction");
            }
        }catch(Throwable failure){failure.printStackTrace();try{Files.writeString(work.resolve("server-result.json"),new Gson().toJson(Map.of("error",failure.toString())));}catch(Exception ignored){}}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->cleanup());
    }
    private void cleanup(){
        if(cleaned||original==null)return;cleaned=true;
        player.level().setBlock(POS,original,3);player.getInventory().setItem(0,oldItem);player.inventoryMenu.broadcastChanges();
        player.setGameMode(oldMode);player.setNoGravity(oldGravity);player.getAbilities().flying=oldFlying;player.getAbilities().mayfly=oldMayfly;player.onUpdateAbilities();
        player.teleportTo(player.level(),oldPosition.x,oldPosition.y,oldPosition.z,Set.of(),0,0,false);
    }
}
