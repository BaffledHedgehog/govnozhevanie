package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.UUID;

/** Console-only native regression for self-attached tracking bugs and player respawn. */
public final class TrackingPlayerProbe implements ModInitializer {
    private final Path report=Path.of(System.getProperty("gv2.edgeReport"));
    private final List<String> checks=new ArrayList<>();
    private final Map<BlockPos,BlockState> savedBlocks=new LinkedHashMap<>();
    private final Set<UUID> foreignDrops=new HashSet<>();
    private MinecraftServer server; private ServerLevel level; private ServerPlayer player,respawned,offhandActor;
    private Cow mob; private boolean done,armed,forced,oldKeepInventory; private int age,stage;
    private String id,mobId,offhandId; private int initialDrops; private BlockPos origin;
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(s->{server=s;level=s.overworld();
            origin=new BlockPos(308,252,308);long packed=ChunkPos.pack(origin.getX()>>4,origin.getZ()>>4);
            forced=level.getForceLoadedChunks().contains(packed);if(!forced)level.setChunkForced(origin.getX()>>4,origin.getZ()>>4,true);
            level.getChunk(origin.getX()>>4,origin.getZ()>>4);oldKeepInventory=level.getGameRules().get(GameRules.KEEP_INVENTORY);
            ServerTickEvents.END_SERVER_TICK.register(t->{if(t==server&&!done)tick();});});
        ServerLifecycleEvents.SERVER_STOPPING.register(s->{if(!done)finish(new AssertionError("probe stopped early"));});
    }
    private void tick(){try{if(++age>180)throw new AssertionError("probe timeout");if(age<10)return;if(!armed){setup();armed=true;return;}
        if(stage==1){require(SurveillanceCameras.bug(player).equals(id),"dead END_SERVER_TICK retains the player's bug id");
            require(SurveillanceCameras.data(server).links.containsKey(id)&&bugDrops()==initialDrops,"dead tick neither revokes the link nor drops a bug");respawn();stage=2;return;}
        if(stage==2){if(respawned==null||SurveillanceCameras.bug(respawned)==null)return;
            require(id.equals(SurveillanceCameras.bug(respawned)),"native restoreFrom(false) and AFTER_RESPAWN rebind the same bug id");
            require(SurveillanceCameras.data(server).links.containsKey(id),"respawn preserves the saved player link");
            require(SurveillanceCameras.loadedTarget(SurveillanceCameras.data(server).links.get(id))==respawned,
                    "camera resolves the new player object after death and respawn");
            require(findCard(respawned,id)!=null&&findCamera(respawned,id)!=null,"keepInventory respawn preserves valid card and camera entry");
            require(bugDrops()==initialDrops,"player death produces no tracking bug drop");platformRemoval();stage=3;return;}
        if(stage==3){if(SurveillanceCameras.bug(respawned)!=null)return;
            require(SurveillanceCameras.data(server).revoked.contains(id)&&findCard(respawned,id)==null,
                    "3x3 lodestone platform alone revokes the player's bug and invalidates cards");
            require(bugDrops()==initialDrops+1,"lodestone removal drops one bug after player death preserved it");finish(null);}
    }catch(Throwable e){e.printStackTrace();finish(e);}}
    private void setup(){
        for(var item:level.getEntitiesOfClass(ItemEntity.class,new net.minecraft.world.phys.AABB(296,244,296,324,268,324)))foreignDrops.add(item.getUUID());
        oldKeepInventory=level.getGameRules().get(GameRules.KEEP_INVENTORY);level.getGameRules().set(GameRules.KEEP_INVENTORY,true,server);
        for(int x=origin.getX()-3;x<=origin.getX()+3;x++)for(int z=origin.getZ()-2;z<=origin.getZ()+4;z++)save(new BlockPos(x,origin.getY()+1,z));
        player=actor("GV2TrackPlayer");player.setPos(origin.getX()+.5,origin.getY(),origin.getZ()+.5);player.setYRot(0);player.setXRot(0);player.setShiftKeyDown(false);
        var bug=new net.minecraft.world.item.ItemStack(Content.TRACKING_BUG);player.setItemInHand(InteractionHand.MAIN_HAND,bug);
        require(UseItemCallback.EVENT.invoker().interact(player,level,InteractionHand.MAIN_HAND).consumesAction()==false&&bug.getCount()==1,
                "self-use without Shift passes and preserves the bug");
        player.setShiftKeyDown(true);player.setItemInHand(InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(Content.TRACKING_BUG));
        require(UseItemCallback.EVENT.invoker().interact(player,level,InteractionHand.MAIN_HAND).consumesAction(),"Shift air use self-attaches through UseItemCallback");
        id=SurveillanceCameras.bug(player);require(id!=null,"self attach assigns the player's tracking id");
        require(findCard(player,id)!=null,"self attach creates the id-bound tracking card");
        var savedCard=findCard(player,id).copy();
        var oldLore=savedCard.get(net.minecraft.core.component.DataComponents.LORE);
        var hint="item.govnoshevanie2.entity_tracking_card.description.3";
        var legacyLines=oldLore.lines().stream().filter(line->!(line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents text&&text.getKey().equals(hint))).toList();
        savedCard.set(net.minecraft.core.component.DataComponents.LORE,new net.minecraft.world.item.component.ItemLore(legacyLines));
        var oldData=savedCard.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        require(SurveillanceCameras.pruneRevoked(savedCard,server)&&id.equals(savedCard.get(SurveillanceCameras.CARD))
                &&oldData.equals(savedCard.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA))
                &&savedCard.get(net.minecraft.core.component.DataComponents.LORE).lines().size()==legacyLines.size()+1,
                "legacy card gains the hand instruction without changing target or installation date");
        require(!SurveillanceCameras.pruneRevoked(savedCard,server),"card lore migration is idempotent");
        var cameraMain=new net.minecraft.world.item.ItemStack(Content.SURVEILLANCE_CAMERA);
        player.setItemInHand(InteractionHand.MAIN_HAND,cameraMain);player.setItemInHand(InteractionHand.OFF_HAND,savedCard.copy());
        require(UseItemCallback.EVENT.invoker().interact(player,level,InteractionHand.MAIN_HAND).consumesAction()
                &&cameraMain.getOrDefault(SurveillanceCameras.ENTRIES,List.of()).contains(id),"main-hand camera imports an offhand card");
        var cameraOff=new net.minecraft.world.item.ItemStack(Content.SURVEILLANCE_CAMERA);player.setItemInHand(InteractionHand.MAIN_HAND,savedCard.copy());
        player.setItemInHand(InteractionHand.OFF_HAND,cameraOff);
        require(UseItemCallback.EVENT.invoker().interact(player,level,InteractionHand.OFF_HAND).consumesAction()
                &&cameraOff.getOrDefault(SurveillanceCameras.ENTRIES,List.of()).contains(id),"offhand camera imports a main-hand card");
        player.setItemInHand(InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(Content.TRACKING_BUG));
        player.setItemInHand(InteractionHand.OFF_HAND,net.minecraft.world.item.ItemStack.EMPTY);
        player.getInventory().setItem(1,cameraMain.copy());player.getInventory().setItem(2,cameraOff.copy());player.getInventory().setItem(3,savedCard);
        player.setItemInHand(InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(Content.TRACKING_BUG));
        UseItemCallback.EVENT.invoker().interact(player,level,InteractionHand.MAIN_HAND);
        require(player.getMainHandItem().getCount()==1,"duplicate self use does not consume another bug");
        var block=origin.offset(0,1,2);level.setBlock(block,Blocks.STONE.defaultBlockState(),3);
        player.setItemInHand(InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(Content.TRACKING_BUG));
        require(!UseItemCallback.EVENT.invoker().interact(player,level,InteractionHand.MAIN_HAND).consumesAction()
                &&player.getMainHandItem().getCount()==1,"looking at a block rejects air self-use without item loss");
        level.setBlock(block,Blocks.AIR.defaultBlockState(),3);
        mob=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);if(mob==null)throw new AssertionError("no cow");
        mob.setPos(origin.getX()+.5,origin.getY()+1,origin.getZ()+2.1);mob.setNoGravity(true);level.addFreshEntity(mob);
        require(!UseItemCallback.EVENT.invoker().interact(player,level,InteractionHand.MAIN_HAND).consumesAction()
                &&player.getMainHandItem().getCount()==1,"living entity in the look ray rejects air self-use; eye="+player.getEyePosition()
                +" look="+player.getLookAngle()+" cow="+mob.getBoundingBox()+" pickable="+mob.isPickable()+" removed="+mob.isRemoved()
                +" query="+level.getEntities(player,player.getBoundingBox().inflate(4)).contains(mob));
        player.setItemInHand(InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(Content.TRACKING_BUG));
        require(UseEntityCallback.EVENT.invoker().interact(player,level,InteractionHand.MAIN_HAND,mob,null).consumesAction()
                &&SurveillanceCameras.bug(mob)!=null,"normal UseEntityCallback still attaches a mob");
        mobId=SurveillanceCameras.bug(mob);initialDrops=bugDrops();mob.hurtServer(level,level.damageSources().genericKill(),1000);
        require(bugDrops()==initialDrops+1,"ordinary tracked mob death drops one bug");
        initialDrops=bugDrops();
        offhandActor=actor("GV2TrackOffhand");offhandActor.setPos(origin.getX()+2.5,origin.getY(),origin.getZ()+.5);offhandActor.setYRot(0);offhandActor.setXRot(0);
        offhandActor.setShiftKeyDown(true);var offhand=new net.minecraft.world.item.ItemStack(Content.TRACKING_BUG);offhandActor.setItemInHand(InteractionHand.OFF_HAND,offhand);
        require(UseItemCallback.EVENT.invoker().interact(offhandActor,level,InteractionHand.OFF_HAND).consumesAction()
                &&SurveillanceCameras.bug(offhandActor)!=null&&offhand.isEmpty(),"offhand air self-use attaches and consumes once");
        offhandId=SurveillanceCameras.bug(offhandActor);player.setHealth(0);player.die(level.damageSources().generic());stage=1;
    }
    private ServerPlayer actor(String name){var profile=new GameProfile(UUID.randomUUID(),name);ProbeActors.create(level,profile).discard();
        var p=new ServerPlayer(server,level,profile,ClientInformation.createDefault());new ProbePackets(p);p.initInventoryMenu();
        server.getPlayerList().getPlayers().add(p);level.addNewPlayer(p);return p;}
    private void respawn(){respawned=new ServerPlayer(server,level,player.getGameProfile(),ClientInformation.createDefault());
        new ProbePackets(respawned);respawned.restoreFrom(player,false);respawned.initInventoryMenu();respawned.setPos(player.position());
        server.getPlayerList().getPlayers().remove(player);player.discard();server.getPlayerList().getPlayers().add(respawned);level.addNewPlayer(respawned);
        ServerPlayerEvents.AFTER_RESPAWN.invoker().afterRespawn(player,respawned,false);}
    private void platformRemoval(){var center=respawned.blockPosition().below();
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++){var p=center.offset(x,0,z);save(p);level.setBlock(p,Blocks.LODESTONE.defaultBlockState(),3);}
        respawned.setOnGround(true);}
    private void save(BlockPos p){savedBlocks.putIfAbsent(p.immutable(),level.getBlockState(p));}
    private net.minecraft.world.item.ItemStack findCard(ServerPlayer p,String key){for(int i=0;i<p.getInventory().getContainerSize();i++){var s=p.getInventory().getItem(i);
        if(s.is(Content.ENTITY_TRACKING_CARD)&&key.equals(s.get(SurveillanceCameras.CARD)))return s;}return null;}
    private net.minecraft.world.item.ItemStack findCamera(ServerPlayer p,String key){for(int i=0;i<p.getInventory().getContainerSize();i++){var s=p.getInventory().getItem(i);
        if(s.is(Content.SURVEILLANCE_CAMERA)&&s.getOrDefault(SurveillanceCameras.ENTRIES,List.of()).contains(key))return s;}return null;}
    private int bugDrops(){return level.getEntitiesOfClass(ItemEntity.class,player.getBoundingBox().inflate(16)).stream()
            .filter(e->e.getItem().is(Content.TRACKING_BUG)).mapToInt(e->e.getItem().getCount()).sum();}
    private void require(boolean ok,String label){if(!ok)throw new AssertionError(label);checks.add(label);}
    private void finish(Throwable failure){if(done)return;done=true;try{
        if(level!=null){for(var e:savedBlocks.entrySet())level.setBlock(e.getKey(),e.getValue(),3);
            level.getGameRules().set(GameRules.KEEP_INVENTORY,oldKeepInventory,server);if(!forced&&origin!=null)level.setChunkForced(origin.getX()>>4,origin.getZ()>>4,false);
            for(var item:level.getEntitiesOfClass(ItemEntity.class,new net.minecraft.world.phys.AABB(296,244,296,324,268,324)))if(!foreignDrops.contains(item.getUUID()))item.discard();}
        for(var p:new ServerPlayer[]{player,respawned,offhandActor})if(p!=null){var attached=SurveillanceCameras.bug(p);
            if(attached!=null){SurveillanceCameras.data(server).links.remove(attached);SurveillanceCameras.data(server).revoked.remove(attached);}
            ((net.fabricmc.fabric.api.attachment.v1.AttachmentTarget)p).removeAttached(SurveillanceCameras.BUG);
            server.getPlayerList().getPlayers().remove(p);p.getInventory().clearContent();p.discard();}
        if(mob!=null&&!mob.isRemoved())mob.discard();if(mobId!=null){SurveillanceCameras.data(server).links.remove(mobId);SurveillanceCameras.data(server).revoked.remove(mobId);}
        if(server!=null){var data=SurveillanceCameras.data(server);for(var key:new String[]{id,offhandId,mobId})if(key!=null){data.links.remove(key);data.revoked.remove(key);}data.setDirty();}
    }catch(Throwable e){if(failure==null)failure=e;}
        try{Files.writeString(report,new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",failure==null?"PASS":"FAIL","checks",checks,"error",failure==null?"":failure.toString())));}catch(Throwable e){e.printStackTrace();}}
}
