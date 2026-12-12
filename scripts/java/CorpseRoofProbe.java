package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Agent-only native death probe for corpses created on the Nether roof. */
public final class CorpseRoofProbe implements ModInitializer {
    private static final int X=8, Z=8, FEET_Y=130;
    private static final AABB FIXTURE=new AABB(X-4,FEET_Y-4,Z-4,X+5,FEET_Y+6,Z+5);
    private final List<String> checks=new ArrayList<>(), failures=new ArrayList<>();
    private final Map<BlockPos,BlockState> originalBlocks=new LinkedHashMap<>();
    private MinecraftServer server;
    private ServerLevel nether;
    private net.minecraft.server.level.ServerPlayer owner, stranger;
    private UUID corpseId, ownerId;
    private Vec3 deathPosition;
    private boolean originalKeepInventory, keepInventoryCaptured;
    private int ticks;
    private int claimedAt;
    private boolean started, done;
    private boolean fixtureTicket;

    @Override public void onInitialize() {
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(s->{
            server=s; nether=s.getLevel(Level.NETHER);
            fixtureTicket=!nether.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(0,0));
            if(fixtureTicket)nether.setChunkForced(0,0,true);
            nether.getChunk(0,0);
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(s->{
            if(s!=server||done||++ticks<40||nether.getChunkSource().getChunkNow(0,0)==null)return;
            try {
                if(!started){startDeath();return;}
                if(ticks<70)return;
                finishClaim();
            } catch(Throwable failure){fail(failure);}
        });
    }

    private void startDeath() throws Exception {
        started=true;
        originalKeepInventory=nether.getGameRules().get(GameRules.KEEP_INVENTORY);
        keepInventoryCaptured=true;
        nether.getGameRules().set(GameRules.KEEP_INVENTORY,false,server);
        // Save every touched block so the probe can restore the private test world's fixture.
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++){
            BlockPos pos=new BlockPos(X+dx,FEET_Y-1,Z+dz); remember(pos);
            nether.setBlock(pos,Blocks.STONE.defaultBlockState(),3);
        }
        for(int y=FEET_Y;y<=FEET_Y+2;y++){
            BlockPos pos=new BlockPos(X,y,Z);remember(pos);nether.setBlock(pos,Blocks.AIR.defaultBlockState(),3);
        }
        BlockPos rescueFloor=new BlockPos(X,98,Z);remember(rescueFloor);
        nether.setBlock(rescueFloor,Blocks.STONE.defaultBlockState(),3);
        for(int y=99;y<=101;y++){
            BlockPos pos=new BlockPos(X,y,Z);remember(pos);nether.setBlock(pos,Blocks.AIR.defaultBlockState(),3);
        }
        var profile=new GameProfile(UUID.randomUUID(),"GV2RoofCorpse");ownerId=profile.id();
        owner=ProbeActors.create(nether,profile);
        owner.setPos(X+.5,FEET_Y,Z+.5);owner.setOnGround(true);owner.setHealth(20);
        owner.getInventory().clearContent();owner.getInventory().setItem(0,new ItemStack(Items.DIAMOND,7));
        owner.giveExperiencePoints(155);
        PlayerCorpses.rememberGround(owner);
        require(PlayerCorpses.lastGround(owner).map(g->g.dimension()==Level.NETHER&&g.pos().equals(owner.blockPosition())).orElse(false),
                "safe Nether roof block is remembered as the player's last ground");
        deathPosition=owner.position();
        int expectedXp=owner.getExperienceReward(nether,null);
        owner.setHealth(0);owner.die(nether.damageSources().generic());
        NetherRoofSafety.check(owner);

        var entries=PlayerCorpses.database().listForOwner(ownerId);
        corpseId=entries.isEmpty()?null:entries.getFirst().id();
        require(entries.size()==1,"native player death writes exactly one owner corpse record");
        var entry=PlayerCorpses.database().get(Objects.requireNonNull(corpseId)).orElseThrow();
        require(entry.dimension().equals(Level.NETHER.identifier()),"roof death record remains in Nether");
        require(entry.position().distanceToSqr(deathPosition)<.001,"corpse record preserves exact roof death position");
        require(count(entry.items()).getOrDefault(Items.DIAMOND,0)==7,"roof corpse retains the full death inventory");
        require(entry.experience()==expectedXp&&expectedXp>0,"roof corpse retains native death XP exactly once");
        require(owner.getY()>=128,"dead player's body is not teleported by roof rescue");
        require(!NetherRoofAccess.allow(owner),"corpse death does not grant the roof trip attachment");
        require(nether.getEntity(corpseId) instanceof Mannequin,"native protected corpse handle spawns on the roof");

        stranger=ProbeActors.create(nether,new GameProfile(UUID.randomUUID(),"GV2RoofGuest"));
        stranger.setPos(X+.5,FEET_Y,Z+.5);stranger.setHealth(20);
        require(!NetherRoofAccess.allow(stranger),"unearned live player begins without roof access");
        for(int i=0;i<64&&stranger.getY()>=128;i++)NetherRoofSafety.check(stranger);
        require(stranger.getY()<128,"living unauthorized player is still rescued from the roof");
        require(!NetherRoofAccess.allow(stranger),"roof rescue does not grant an unauthorized player's roof-trip attachment");
        checkPersisted();
    }

    private void remember(BlockPos pos){originalBlocks.putIfAbsent(pos,nether.getBlockState(pos));}

    private void checkPersisted() throws Exception {
        var reloaded=new CorpseStore(server.getWorldPath(LevelResource.ROOT)
                .resolve("govnoshevanie2/corpses"),server.registryAccess());
        var entry=reloaded.get(corpseId).orElseThrow();
        require(entry.dimension().equals(Level.NETHER.identifier())&&entry.position().distanceToSqr(deathPosition)<.001,
                "fresh store reload preserves the roof corpse dimension and exact position");
        require(count(entry.items()).getOrDefault(Items.DIAMOND,0)==7&&entry.experience()>0,
                "fresh store reload preserves inventory and XP");
    }

    private void finishClaim() throws Exception {
        if(claimedAt==0){
            var corpse=(Mannequin)nether.getEntity(corpseId);
            require(corpse!=null&&!corpse.isRemoved()&&corpse.position().distanceToSqr(deathPosition)<1,
                    "corpse stays on its roof pad after 30 server ticks");
            owner.setHealth(20);
            require(PlayerCorpses.collect(owner,corpse),"roof corpse inventory can be claimed once after ticks");
            require(!PlayerCorpses.collect(owner,corpse),"roof corpse cannot be claimed twice");
            claimedAt=ticks;return;
        }
        // Native entity-section queries expose newly added loot on the next tick.
        if(ticks<claimedAt+2)return;
        var drops=nether.getEntitiesOfClass(ItemEntity.class,FIXTURE);
        require(drops.stream().map(ItemEntity::getItem).mapToInt(s->s.is(Items.DIAMOND)?s.getCount():0).sum()==7,
                "single claim releases the exact roof inventory");
        require(nether.getEntitiesOfClass(ExperienceOrb.class,FIXTURE).stream().mapToInt(ExperienceOrb::getValue).sum()>0,
                "single claim releases saved roof XP");
        require(PlayerCorpses.database().get(corpseId).isEmpty(),"claimed roof corpse is removed from durable storage");
        complete();
    }

    private void fail(Throwable failure){
        failure.printStackTrace();failures.add(failure.toString());complete();
    }

    private void complete(){
        if(done)return;done=true;cleanup();writeReport();
    }

    private void cleanup(){
        try{
            if(corpseId!=null){
                Entity entity=nether.getEntity(corpseId);if(entity!=null)entity.discard();
                PlayerCorpses.database().claim(corpseId);CorpseRecovery.remove(corpseId);
            }
            if(ownerId!=null)for(var metadata:PlayerCorpses.database().listForOwner(ownerId)){
                Entity entity=nether.getEntity(metadata.id());if(entity!=null)entity.discard();
                PlayerCorpses.database().claim(metadata.id());CorpseRecovery.remove(metadata.id());
            }
        }catch(Exception error){failures.add("corpse/store cleanup: "+error);}
        try{if(owner!=null){NetherRoofAccess.teleported(owner);owner.getInventory().clearContent();owner.discard();}}
        catch(Exception error){failures.add("owner cleanup: "+error);}
        try{if(stranger!=null){
            stranger.setPos(X+.5,FEET_Y-3,Z+.5);NetherRoofSafety.check(stranger);
            NetherRoofAccess.teleported(stranger);stranger.getInventory().clearContent();stranger.discard();
        }}catch(Exception error){failures.add("stranger cleanup: "+error);}
        if(nether!=null){
            try{for(var entity:nether.getEntitiesOfClass(ItemEntity.class,FIXTURE))entity.discard();
                for(var orb:nether.getEntitiesOfClass(ExperienceOrb.class,FIXTURE))orb.discard();}
            catch(Exception error){failures.add("drop cleanup: "+error);}
            for(var item:originalBlocks.entrySet())try{nether.setBlock(item.getKey(),item.getValue(),3);}
            catch(Exception error){failures.add("block restore "+item.getKey()+": "+error);}
        }
        try{if(keepInventoryCaptured)nether.getGameRules().set(GameRules.KEEP_INVENTORY,originalKeepInventory,server);}
        catch(Exception error){failures.add("game rule restore: "+error);}
        try{if(fixtureTicket)nether.setChunkForced(0,0,false);}
        catch(Exception error){failures.add("fixture ticket restore: "+error);}
    }

    private void writeReport(){
        try{
            String target=System.getProperty("gv2.edgeReport");
            if(target==null||target.isBlank())throw new IllegalStateException("Missing -Dgv2.edgeReport for probe report");
            Path report=Path.of(target).toAbsolutePath().normalize();
            Files.createDirectories(report.getParent());
            Files.writeString(report,new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(
                    Map.of("status",failures.isEmpty()?"PASS":"FAIL","checks",checks,"failures",failures))+"\n");
        }catch(Exception error){error.printStackTrace();failures.add("report write: "+error);}
        System.out.println("GV2_CORPSE_ROOF_PROBE "+(failures.isEmpty()?"PASS":"FAIL")+" "+checks+" "+failures);
    }

    private static Map<Item,Integer> count(List<ItemStack> stacks){
        Map<Item,Integer> result=new HashMap<>();for(var stack:stacks)result.merge(stack.getItem(),stack.getCount(),Integer::sum);return result;
    }
    private void require(boolean passed,String check){if(!passed)throw new AssertionError(check);checks.add(check);}
}
