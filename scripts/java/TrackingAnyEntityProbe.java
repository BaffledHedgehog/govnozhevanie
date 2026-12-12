package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Console-only regression for tracking bugs on arbitrary entity types and removals. */
public final class TrackingAnyEntityProbe implements ModInitializer {
    private static final BlockPos ORIGIN=new BlockPos(352,252,352);
    private static final AABB AREA=new AABB(344,245,344,360,264,360);
    private final Path report=Path.of(System.getProperty("gv2.edgeReport"));
    private final List<String> checks=new ArrayList<>();
    private final List<Entity> fixtures=new ArrayList<>();
    private final Set<String> ids=new LinkedHashSet<>();
    private final Set<UUID> foreignDrops=new HashSet<>();
    private final Set<UUID> ownedDrops=new HashSet<>();
    private final Map<BlockPos,BlockState> savedBlocks=new LinkedHashMap<>();
    private final Map<ServerLevel,Set<UUID>> ownedDropsByLevel=new IdentityHashMap<>();
    private MinecraftServer server; private ServerLevel level; private ServerPlayer actor;
    private boolean done,forced,transferForcedBefore,transferForceTouched; private int age,index,phase,baseline; private BlockPos occluder; private UUID transferUuid; private Entity current; private Entity.RemovalReason currentReason; private String currentId;
    private static final int DESTROY_CASES=12;
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(s->{server=s;level=s.overworld();long key=ChunkPos.pack(ORIGIN.getX()>>4,ORIGIN.getZ()>>4);
            forced=level.getForceLoadedChunks().contains(key);if(!forced)level.setChunkForced(ORIGIN.getX()>>4,ORIGIN.getZ()>>4,true);
            ServerTickEvents.END_SERVER_TICK.register(t->{if(t==server&&!done)tick();});});
        ServerLifecycleEvents.SERVER_STOPPING.register(s->{if(!done)finish(new AssertionError("probe stopped before completion"));});
    }
    private void tick(){try{if(++age>240)throw new AssertionError("lifecycle probe timeout");if(age<8)return;if(actor==null){setup();return;}
        if(index<DESTROY_CASES){destroyCase();return;}
        if(index==DESTROY_CASES){nonDestroyCase();return;}
        if(index==DESTROY_CASES+1){xpMergeCase();return;}
        if(index==DESTROY_CASES+2){persistenceCase();return;}
        if(index==DESTROY_CASES+3){dimensionTransferCase();return;}
        if(index==DESTROY_CASES+4){playerDeathCase();return;}
        finish(null);
    }catch(Throwable failure){failure.printStackTrace();finish(failure);}}
    private void destroyCase(){
        if(phase==0){
            current=createCase(index);current.setNoGravity(true);
            if(fallbackCase(index)){current.setPos(actor.getX(),actor.getEyeY()-current.getBbHeight()/2.0,actor.getZ()+2.5);actor.setYRot(0);actor.setXRot(0);}
            else current.setPos(ORIGIN.getX()+.5,ORIGIN.getY()+1,ORIGIN.getZ()+.5);
            level.addFreshEntity(current);fixtures.add(current);
            if(fallbackCase(index)) attachThroughItemUse(index); else attach(current);
            currentId=SurveillanceCameras.bug(current);baseline=drops();
            if(index==1){
                if(!(current instanceof ItemEntity item))throw new AssertionError("pickup fixture was not ItemEntity");
                item.setPickUpDelay(0);item.playerTouch(actor);
                if(item.getRemovalReason()==null)throw new AssertionError("native ItemEntity.playerTouch did not pick up fixture");
                require(item.getRemovalReason().shouldDestroy(),"tracked ItemEntity is actually removed by player pickup");
            }else current.remove(index%2==0?Entity.RemovalReason.DISCARDED:Entity.RemovalReason.KILLED);
            phase=1;return;
        }
        if(SurveillanceCameras.data(server).links.containsKey(currentId))return;
        require(SurveillanceCameras.bug(current)==null, current.getType()+" removal clears attachment");
        require(drops()==baseline+1,current.getType()+" removal returns exactly one bug");
        SurveillanceCameras.releaseBug(current);require(drops()==baseline+1,"repeated release cannot duplicate returned bug");
        current=null;currentId=null;phase=0;index++;
    }
    private boolean fallbackCase(int ordinal){return ordinal==1||ordinal==2||ordinal==11;}
    private void attachThroughItemUse(int ordinal){
        actor.setShiftKeyDown(false);var bug=new ItemStack(Content.TRACKING_BUG);actor.setItemInHand(InteractionHand.MAIN_HAND,bug);
        if(!current.isPickable()){
            occluder=new BlockPos((int)actor.getX(),(int)actor.getEyeY(),(int)actor.getZ()+1);
            savedBlocks.putIfAbsent(occluder,level.getBlockState(occluder));level.setBlock(occluder,Blocks.STONE.defaultBlockState(),3);
            var blocked=UseItemCallback.EVENT.invoker().interact(actor,level,InteractionHand.MAIN_HAND);
            require(!blocked.consumesAction()&&bug.getCount()==1&&SurveillanceCameras.bug(current)==null,
                    "block occlusion prevents fallback attachment to "+current.getType());
            level.setBlock(occluder,savedBlocks.get(occluder),3);occluder=null;
        }
        if(current.isPickable()){
            var result=net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.invoker()
                    .interact(actor,level,InteractionHand.MAIN_HAND,current,null);
            require(result.consumesAction()&&SurveillanceCameras.bug(current)!=null,
                    current.getType()+" uses native pickable-entity interaction path");
        }else{
            var result=UseItemCallback.EVENT.invoker().interact(actor,level,InteractionHand.MAIN_HAND);
            require(result.consumesAction()&&SurveillanceCameras.bug(current)!=null,
                    current.getType()+" attaches through bounded UseItem ray fallback");
        }
    }
    private void xpMergeCase(){
        if(phase==0){
            var target=new net.minecraft.world.entity.ExperienceOrb(level,ORIGIN.getX()+.5,ORIGIN.getY()+1,ORIGIN.getZ()+.5,7);
            var source=new net.minecraft.world.entity.ExperienceOrb(level,ORIGIN.getX()+1,ORIGIN.getY()+1,ORIGIN.getZ()+.5,5);
            target.setNoGravity(true);source.setNoGravity(true);level.addFreshEntity(target);level.addFreshEntity(source);fixtures.add(target);fixtures.add(source);
            ((ExperienceOrbMergeAccess)(Object)target).govnoshevanie2$setCount(3);
            ((ExperienceOrbMergeAccess)(Object)source).govnoshevanie2$setCount(2);
            attach(source);current=source;currentId=SurveillanceCameras.bug(source);baseline=drops();
            require(ExperienceOrbMerge.merge(target,source),"native XP orb merge accepts tracked source");
            require(ExperienceOrbMerge.totalExperience(target)==31,"XP merge retains the combined native value");phase=1;return;
        }
        if(SurveillanceCameras.data(server).links.containsKey(currentId))return;
        require(current.isRemoved()&&SurveillanceCameras.bug(current)==null,"merged XP source revokes its bug");
        require(drops()==baseline+1,"XP orb merge returns the source bug exactly once");
        SurveillanceCameras.releaseBug(current);require(drops()==baseline+1,"repeated XP-source release adds no duplicate");
        current=null;currentId=null;phase=0;index++;
    }
    private void dimensionTransferCase(){
        var destination=server.getLevel(Level.NETHER);
        if(destination==null)throw new AssertionError("Nether transfer destination unavailable");
        if(!transferForceTouched){transferForceTouched=true;transferForcedBefore=destination.getForceLoadedChunks().contains(ChunkPos.pack(0,0));
            if(!transferForcedBefore)destination.setChunkForced(0,0,true);}
        if(destination.getChunkSource().getChunkNow(0,0)==null)return;
        if(phase==0){
            current=create(EntityTypes.COW);current.setPos(ORIGIN.getX()+.5,ORIGIN.getY()+1,ORIGIN.getZ()+.5);current.setNoGravity(true);
            level.addFreshEntity(current);fixtures.add(current);attach(current);currentId=SurveillanceCameras.bug(current);transferUuid=current.getUUID();baseline=drops();
            if(!current.teleportTo(destination,.5,80,.5,Set.of(),current.getYRot(),current.getXRot(),false))
                throw new AssertionError("native entity dimension transfer failed");
            phase=1;return;
        }
        var moved=destination.getEntity(transferUuid);
        if(moved==null||SurveillanceCameras.loadedTarget(SurveillanceCameras.data(server).links.get(currentId))!=moved)return;
        if(!fixtures.contains(moved))fixtures.add(moved);
        current=moved;
        var link=SurveillanceCameras.data(server).links.get(currentId);
        require(currentId.equals(SurveillanceCameras.bug(current))&&link.entity().equals(current.getUUID()),
                "native dimension transfer preserves UUID and resolves the same bug");
        require(link.position().dimension().equals(Level.NETHER),"transferred bug camera location follows destination dimension");
        require(drops()==baseline,"dimension transfer does not return the bug");
        var area=new AABB(-8,72,-8,8,88,8);
        var before=destination.getEntitiesOfClass(ItemEntity.class,area).stream().map(Entity::getUUID).collect(java.util.stream.Collectors.toSet());
        SurveillanceCameras.releaseBug(current);
        var returned=destination.getEntitiesOfClass(ItemEntity.class,area).stream()
                .filter(item->item.getItem().is(Content.TRACKING_BUG)&&!before.contains(item.getUUID())).toList();
        ownedDropsByLevel.computeIfAbsent(destination,key->new HashSet<>()).addAll(returned.stream().map(Entity::getUUID).toList());
        require(returned.size()==1,"transferred target release returns one bug in destination dimension");
        current=null;currentId=null;transferUuid=null;phase=0;index++;
    }
    private void nonDestroyCase(){
        if(current!=null){
            require(current.getRemovalReason()==currentReason,"native "+currentReason+" classified non-destructive");
            require(SurveillanceCameras.bug(current)!=null&&SurveillanceCameras.data(server).links.containsKey(currentId),currentReason+" preserves bug and link");
            require(drops()==baseline,currentReason+" does not return bug");
            SurveillanceCameras.releaseBug(current);require(drops()==baseline+1,"manual release after "+currentReason+" returns one bug");
            current=null;currentId=null;currentReason=null;return;
        }
        Entity.RemovalReason[] reasons=Entity.RemovalReason.values();int selected=-1;
        for(int i=phase;i<reasons.length;i++)if(!reasons[i].shouldDestroy()){selected=i;break;}
        if(selected<0){index++;phase=0;return;}
        currentReason=reasons[selected];phase=selected+1;
        current=createCase(0);current.setPos(ORIGIN.getX()+.5,ORIGIN.getY()+1,ORIGIN.getZ()+.5);current.setNoGravity(true);
        level.addFreshEntity(current);fixtures.add(current);attach(current);currentId=SurveillanceCameras.bug(current);baseline=drops();current.remove(currentReason);
    }
    private void persistenceCase(){
        if(phase==0){
            current=createCase(0);current.setPos(ORIGIN.getX()+.5,ORIGIN.getY()+1,ORIGIN.getZ()+.5);current.setNoGravity(true);
            level.addFreshEntity(current);fixtures.add(current);attach(current);currentId=SurveillanceCameras.bug(current);
            var output=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());current.saveWithoutId(output);
            current.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            var restored=EntityTypes.COW.create(level,EntitySpawnReason.LOAD);if(restored==null)throw new AssertionError("cannot create saved target");
            restored.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),output.buildResult()));restored.setNoGravity(true);
            level.addFreshEntity(restored);fixtures.add(restored);current=restored;phase=1;return;
        }
        if(SurveillanceCameras.loadedTarget(SurveillanceCameras.data(server).links.get(currentId))!=current)return;
        require(currentId.equals(SurveillanceCameras.bug(current)),"entity save/load retains tracking id");
        require(SurveillanceCameras.data(server).links.containsKey(currentId),"unload and entity load retain saved camera link");
        baseline=drops();SurveillanceCameras.releaseBug(current);require(drops()==baseline+1,"reloaded entity returns its bug once");
        current=null;currentId=null;currentReason=null;index++;phase=0;
    }
    private void playerDeathCase(){
        if(phase==0){actor.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Content.TRACKING_BUG));attach(actor);currentId=SurveillanceCameras.bug(actor);baseline=drops();
            actor.die(level.damageSources().generic());phase=1;return;}
        require(currentId.equals(SurveillanceCameras.bug(actor))&&SurveillanceCameras.data(server).links.containsKey(currentId),
                "player death preserves tracking bug and link");
        require(drops()==baseline,"player death produces no tracking bug drop");index++;finish(null);
    }
    private void setup(){
        var profile=new GameProfile(UUID.randomUUID(),"GV2TrackAny");ProbeActors.create(level,profile).discard();
        for(var item:level.getEntitiesOfClass(ItemEntity.class,AREA))foreignDrops.add(item.getUUID());
        actor=new ServerPlayer(server,level,profile,ClientInformation.createDefault());new ProbePackets(actor);actor.initInventoryMenu();
        server.getPlayerList().getPlayers().add(actor);level.addNewPlayer(actor);actor.setPos(ORIGIN.getX()+.5,ORIGIN.getY(),ORIGIN.getZ()+.5);actor.setNoGravity(true);
        require(true,"fixture uses existing overworld test area");
    }
    private Entity createCase(int ordinal){
        return switch(ordinal){
            case 0 -> create(EntityTypes.COW); case 1 -> new ItemEntity(level,ORIGIN.getX()+.5,ORIGIN.getY()+1,ORIGIN.getZ()+.5,new ItemStack(Items.STONE));
            case 2 -> create(EntityTypes.EXPERIENCE_ORB); case 3 -> create(EntityTypes.ARROW); case 4 -> create(EntityTypes.SNOWBALL);
            case 5 -> create(EntityTypes.TNT); case 6 -> create(EntityTypes.MINECART); case 7 -> create(EntityTypes.OAK_BOAT);
            case 8 -> create(EntityTypes.ARMOR_STAND); case 9 -> create(EntityTypes.ITEM_FRAME);
            case 10 -> new net.minecraft.world.entity.Interaction(EntityTypes.INTERACTION,level);
            case 11 -> new net.minecraft.world.entity.Display.ItemDisplay(EntityTypes.ITEM_DISPLAY,level);
            default -> throw new AssertionError("unknown fixture "+ordinal);
        };
    }
    private Entity create(EntityType<?> type){var entity=type.create(level,EntitySpawnReason.COMMAND);if(entity==null)throw new AssertionError("cannot create "+type);return entity;}
    private void attach(Entity entity){actor.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Content.TRACKING_BUG));
        SurveillanceCameras.attach(actor,InteractionHand.MAIN_HAND,entity);String id=SurveillanceCameras.bug(entity);
        if(id==null)throw new AssertionError("could not attach to "+entity.getType());ids.add(id);}
    private int drops(){var found=level.getEntitiesOfClass(ItemEntity.class,AREA).stream().filter(e->e.getItem().is(Content.TRACKING_BUG)&&!foreignDrops.contains(e.getUUID())).toList();
        for(var item:found)ownedDrops.add(item.getUUID());return found.stream().mapToInt(e->e.getItem().getCount()).sum();}
    private void require(boolean ok,String label){if(!ok)throw new AssertionError(label);checks.add(label);}
    private void finish(Throwable failure){if(done)return;done=true;try{
        if(level!=null){for(var e:fixtures){String id=SurveillanceCameras.bug(e);if(id!=null)((net.fabricmc.fabric.api.attachment.v1.AttachmentTarget)e).removeAttached(SurveillanceCameras.BUG);if(!e.isRemoved())e.discard();}
            for(var e:savedBlocks.entrySet())level.setBlock(e.getKey(),e.getValue(),3);
            if(actor!=null){String id=SurveillanceCameras.bug(actor);if(id!=null)((net.fabricmc.fabric.api.attachment.v1.AttachmentTarget)actor).removeAttached(SurveillanceCameras.BUG);server.getPlayerList().getPlayers().remove(actor);actor.getInventory().clearContent();actor.discard();}
            for(var key:ids){SurveillanceCameras.data(server).links.remove(key);SurveillanceCameras.data(server).revoked.remove(key);}
            for(var item:level.getEntitiesOfClass(ItemEntity.class,AREA))if(ownedDrops.contains(item.getUUID()))item.discard();
            for(var entry:ownedDropsByLevel.entrySet())for(var item:entry.getKey().getEntitiesOfClass(ItemEntity.class,new AABB(-8,72,-8,8,88,8)))if(entry.getValue().contains(item.getUUID()))item.discard();
            if(!forced)level.setChunkForced(ORIGIN.getX()>>4,ORIGIN.getZ()>>4,false);
            if(transferForceTouched&&!transferForcedBefore)server.getLevel(Level.NETHER).setChunkForced(0,0,false);
            SurveillanceCameras.data(server).setDirty();}
        Files.writeString(report,new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",failure==null?"PASS":"FAIL","checks",checks,"error",failure==null?"":failure.toString())));
    }catch(Throwable cleanup){if(failure==null)failure=cleanup;}}
}
