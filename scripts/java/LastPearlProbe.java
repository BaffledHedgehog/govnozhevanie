package dev.govnoshevanie2;

import com.google.gson.*;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import java.nio.file.*;
import java.util.*;

/** Disposable native inventory/use checks plus a real-client last-pearl input fixture. */
public final class LastPearlProbe implements ModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.pearlWork"));
    private static final AABB AREA=new AABB(-128,60,-128,128,320,128);
    private static final int[] COUNTS={1,2,1,1,1,1,1,1};
    private ServerPlayer viewer; private ServerLevel level; private int next, active=-1, ticks;
    public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{
            level=server.overworld();level.setChunkForced(0,0,true);level.getChunk(0,0);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{clear();level.setChunkForced(0,0,false);});
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->{if(handler.player.getGameProfile().name().equals("GV2PearlTest")){viewer=handler.player;next=0;active=-1;}});
        ServerTickEvents.END_SERVER_TICK.register(server->{try{
            if(Files.exists(WORK.resolve("stop.flag"))){server.halt(false);return;}
            if(++ticks==40)nativeChecks();
            if(viewer==null||viewer.isRemoved())return;
            for(var item:level.getEntitiesOfClass(ItemEntity.class,AREA))item.setPickUpDelay(100);
            if(active<0&&next<COUNTS.length&&Files.exists(WORK.resolve("request-"+next))){
                clear();PhantomPearls.disconnected(viewer);viewer.getInventory().clearContent();viewer.setGameMode(GameType.SURVIVAL);
                var stack=new ItemStack(Items.ENDER_PEARL,COUNTS[next]);viewer.getCooldowns().removeCooldown(viewer.getCooldowns().getCooldownGroup(stack));
                viewer.getInventory().setSelectedSlot(0);viewer.setItemInHand(InteractionHand.MAIN_HAND,stack);
                viewer.teleportTo(level,.5,80,.5,Set.of(),0,-80,true);viewer.inventoryMenu.broadcastFullState();
                active=next;Files.writeString(WORK.resolve("ready-"+active),"ready");
            }
            if(active>=0&&Files.exists(WORK.resolve("done-"+active))){
                var result=counts(viewer);int held=active==1?1:0;
                boolean combo=active==0||active==1||active==3||active==6;
                boolean pass=result.get("phantom")== (combo?1:0)&&result.get("thrown")== ((combo||active==7)?1:0)
                        &&result.get("regular_drop")== ((combo||active==7)?0:1)&&result.get("held")==held;
                var output=new LinkedHashMap<String,Object>();output.put("case",active);output.putAll(result);output.put("status",pass?"PASS":"FAIL");
                write("result-"+active+".json",output);active=-1;next++;
            }
        }catch(Exception error){throw new RuntimeException(error);}});
    }
    private void nativeChecks(){
        var checks=new ArrayList<String>();
        try{
            for(int size:new int[]{1,2,3})for(boolean first:new boolean[]{true,false})for(boolean all:new boolean[]{false,true}){
                clear();var p=actor();p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.ENDER_PEARL,size));
                if(first)PhantomPearls.drop(p,all);
                p.gameMode.useItem(p,level,p.getMainHandItem(),InteractionHand.MAIN_HAND);
                if(!first)PhantomPearls.drop(p,all);
                var c=counts(p);if(c.get("phantom")!=1||c.get("thrown")!=1||c.get("held")!=(all?0:size-1)||c.get("regular_drop")!=(all?size-1:0)||c.get("server_remainder")!=0)throw new AssertionError("pair "+size+"/"+first+"/"+all+" "+c);
                PhantomPearls.disconnected(p);p.discard();checks.add("size="+size+",drop_first="+first+",all="+all);
            }
            clear();var p=actor();p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.ENDER_PEARL));
            PhantomPearls.drop(p,false);PhantomPearls.drop(p,false);PhantomPearls.disconnected(p);
            if(counts(p).get("regular_drop")!=1||counts(p).get("phantom")!=0)throw new AssertionError("repeated last Q duplicated");
            p.discard();checks.add("repeated Q and disconnect keep exactly one regular pearl");
            clear();p=actor();p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.ENDER_PEARL));PhantomPearls.drop(p,false);
            p.getInventory().setSelectedSlot(1);p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.ENDER_PEARL));
            p.gameMode.useItem(p,level,p.getMainHandItem(),InteractionHand.MAIN_HAND);PhantomPearls.disconnected(p);
            if(counts(p).get("regular_drop")!=1||counts(p).get("phantom")!=0||counts(p).get("thrown")!=1)throw new AssertionError("slot switch paired unrelated throw");
            p.discard();checks.add("slot switch does not pair a different stack");
            clear();p=actor();p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.ENDER_PEARL));
            var stack=p.getMainHandItem();p.getCooldowns().addCooldown(stack,100);PhantomPearls.drop(p,false);
            p.gameMode.useItem(p,level,stack,InteractionHand.MAIN_HAND);PhantomPearls.disconnected(p);
            if(counts(p).get("regular_drop")!=1||counts(p).get("phantom")!=0||counts(p).get("thrown")!=0)throw new AssertionError("failed use produced phantom");
            p.discard();checks.add("cooldown failure remains a regular drop");
            write("native.json",Map.of("status","PASS","checks",checks));
        }catch(Throwable t){write("native.json",Map.of("status","FAIL","error",t.toString(),"checks",checks));t.printStackTrace();}
        finally{clear();}
    }
    private FakePlayer actor(){var p=ProbeActors.create(level,new GameProfile(UUID.randomUUID(),"PearlProbe"));p.initInventoryMenu();p.setGameMode(GameType.SURVIVAL);p.getInventory().setSelectedSlot(0);p.setPos(.5,80,.5);p.setXRot(-80);return p;}
    private Map<String,Integer> counts(ServerPlayer p){int real=0,phantom=0,thrown=0;for(var e:level.getEntitiesOfClass(Entity.class,AREA)){
        if(e instanceof ItemEntity item){if(item.getItem().is(Items.ENDER_PEARL))real+=item.getItem().getCount();if(item.getItem().is(Content.PHANTOM_ENDER_PEARL))phantom+=item.getItem().getCount();}
        if(e instanceof ThrownEnderpearl)thrown++;
    }return Map.of("regular_drop",real,"phantom",phantom,"thrown",thrown,"held",p.getMainHandItem().getCount(),
            "server_remainder",p.getMainHandItem().has(net.minecraft.core.component.DataComponents.USE_REMAINDER)?1:0);}
    private void clear(){if(level!=null)for(var e:level.getEntitiesOfClass(Entity.class,AREA))if(e instanceof ItemEntity||e instanceof ThrownEnderpearl)e.discard();}
    private static void write(String name,Object value){try{Files.writeString(WORK.resolve(name),new GsonBuilder().setPrettyPrinting().create().toJson(value));}catch(Exception e){throw new RuntimeException(e);}}
}
