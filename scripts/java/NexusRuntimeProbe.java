package dev.govnoshevanie2;
import com.google.gson.Gson;
import dev.govnoshevanie2.probe.NexusRuntimeProbeAccess;
import dev.govnoshevanie2.mixin.MinecraftServerRegistriesAccessor;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.placement.*;
import java.util.*;
import java.nio.file.*;
import java.util.concurrent.CompletableFuture;

/** Serial native chunk and stronghold checks. Agent fixture only. */
public final class NexusRuntimeProbe implements ModInitializer {
    private final List<String> checks=new ArrayList<>();
    private int index,ticks,phase;private ChunkPos site;private BlockPos portalCenter;private final List<ChunkPos> tickets=new ArrayList<>();private NexusWorlds.World current;private CompletableFuture<?> future;private boolean finished;
    private NexusRuntimeProbeAccess manager;
    public void onInitialize(){
        ServerTickEvents.END_SERVER_TICK.register(server->{if(finished)return;
            try{
                if(++ticks>4800)throw new AssertionError("Nexus chunk generation timeout");
                if(manager==null){var state=NexusRuntimeProbeAccess.nexus$servers().get(server);if(state==null)return;manager=(NexusRuntimeProbeAccess)(Object)state;}
                if(future!=null){
                    if(!future.isDone())return;future.join();future=null;
                    if(phase==0){checkChunk(server);requestStart();phase=1;return;}
                    if(phase==1){requestRoom();phase=2;return;}
                    if(phase==2){checkRoom();phase=3;}
                    if(phase==3){if(!checkPhantom())return;release();manager.nexus$worlds().remove(current.profile.id());index++;phase=0;}
                }
                if(phase==3){if(!checkPhantom())return;release();manager.nexus$worlds().remove(current.profile.id());index++;phase=0;}
                if(index==3){finish(server,"");return;}
                start(server);
            }catch(Throwable failure){failure.printStackTrace();finish(server,failure.toString());}
        });
    }
    private void start(MinecraftServer server){
        var gen=NexusProfile.create(200000+index,12345+index,200000,0);
        var p=new NexusProfile(gen.id(),gen.seed(),gen.root(),0,-64,128,0,NexusProfile.Geometry.values()[index],gen.terrain(),5,48,12,gen.strongholdSalt(),2,64,5,6000,1,false);
        var compiled=NexusCompiler.compile(server,p,null);
        current=new NexusWorlds.World(p,compiled.definitions(),new NexusWorlds.Endpoint(Level.OVERWORLD,server.overworld().getRespawnData().pos()));
        manager.nexus$worlds().put(p.id(),current);var level=manager.nexus$open(current);
        if(level.getSeed()!=p.seed()||level.getMinY()!=p.minY()||level.getHeight()!=p.height())throw new AssertionError("wrong runtime seed/height");
        var source=(NexusBiomeSource)level.getChunkSource().getGenerator().getBiomeSource();
        var placement=new RandomSpreadStructurePlacement(p.strongholdSpacing(),p.strongholdSeparation(),RandomSpreadType.LINEAR,p.strongholdSalt());
        var candidate=placement.getPotentialStructureChunk(p.seed(),0,0);site=candidate;
        var biome=source.createUncachedResolver(level.getChunkSource().randomState()).getNoiseBiome(candidate.x()*4+2,0,candidate.z()*4+2);
        if(!biome.is(ResourceKey.create(Registries.BIOME,p.key("biome/"+p.portalBiome()))))throw new AssertionError("portal biome absent at native candidate");
        checks.add(p.geometry()+": unique stronghold placement has a guaranteed portal biome");
        if(level.getChunkSource().getGeneratorState().possibleStructureSets().stream().anyMatch(h->!h.unwrapKey().orElseThrow().identifier().getPath().startsWith(p.key("set/").getPath())))throw new AssertionError("foreign structure set leaked into Nexus");
        checks.add(p.geometry()+": generator uses only its own structure sets");
        tickets.add(new ChunkPos(0,0));level.getChunkSource().updateChunkForced(new ChunkPos(0,0),true);
        future=level.getChunkSource().getChunkFuture(0,0,ChunkStatus.FULL,true);
    }
    private void checkChunk(MinecraftServer server){
        var level=current.level;var chunk=level.getChunkSource().getChunkNow(0,0);if(chunk==null)throw new AssertionError("FULL chunk missing");
        NexusMobLandingChecks.run(level,new net.minecraft.world.phys.Vec3(8.5,level.getMaxY()-12,8.5),checks);
        long nonAir=0;for(var section:chunk.getSections())if(!section.hasOnlyAir())for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++)if(!section.getBlockState(x,y,z).isAir())nonAir++;
        checks.add(current.profile.geometry()+": native decorated FULL chunk generated, solid blocks="+nonAir);
        var clock=level.nexusClockState();if(clock.totalTicks()<6000)throw new AssertionError("own clock state missing");
        var loot=NexusLoot.table(level,new BlockPos(4,0,4),false);
        if(loot==null||server.reloadableRegistries().getLootTable(loot)==net.minecraft.world.level.storage.loot.LootTable.EMPTY)throw new AssertionError("generated loot table missing");
        checks.add(current.profile.geometry()+": own clock and native loot table available");
        var ow=server.overworld();var owClock=ow.dimensionType().defaultClock().orElseThrow();
        long owBefore=ow.clockManager().getInstance(owClock).packState().totalTicks();
        long before=level.nexusClockState().totalTicks();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withLevel(level),"time add 20");
        if(level.nexusClockState().totalTicks()!=before+20||ow.clockManager().getInstance(owClock).packState().totalTicks()!=owBefore)throw new AssertionError("time command escaped its Nexus clock");
        checks.add(current.profile.geometry()+": native time command updates only the selected dimension's clock");
        for(var live:server.getAllLevels()){
            var old=live.dimensionType().defaultClock();if(old.isEmpty())continue;
            var fresh=server.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(old.get().unwrapKey().orElseThrow());
            if(live.clockManager().getInstance(fresh)!=live.clockManager().getInstance(old.get()))throw new AssertionError("clock lookup depends on registry-holder identity");
        }
        checks.add(current.profile.geometry()+": old managers accept current clock references after registry publication");
    }
    private void requestStart(){
        var level=current.level;tickets.add(site);level.getChunkSource().updateChunkForced(site,true);
        future=level.getChunkSource().getChunkFuture(site.x(),site.z(),ChunkStatus.STRUCTURE_STARTS,true);
    }
    private void requestRoom(){
        var level=current.level;var p=current.profile;
        var chunk=level.getChunkSource().getChunk(site.x(),site.z(),ChunkStatus.STRUCTURE_STARTS,false);
        var structure=level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(ResourceKey.create(Registries.STRUCTURE,p.key("stronghold")));
        var start=chunk.getStartForStructure(structure.value());
        if(start==null||!start.isValid())throw new AssertionError("native stronghold did not start at guaranteed candidate");
        var room=start.getPieces().stream().filter(piece->piece instanceof net.minecraft.world.level.levelgen.structure.structures.StrongholdPieces.PortalRoom).findFirst().orElseThrow(()->new AssertionError("native stronghold has no portal room"));
        portalCenter=((dev.govnoshevanie2.mixin.NexusPieceAccess)(Object)room).nexus$pos(5,3,10).immutable();
        checks.add(p.geometry()+": actual native stronghold assembled with portal room");
        var loads=new ArrayList<CompletableFuture<?>>();
        for(int z=(portalCenter.getZ()-2)>>4;z<=(portalCenter.getZ()+2)>>4;z++)for(int x=(portalCenter.getX()-2)>>4;x<=(portalCenter.getX()+2)>>4;x++){
            var c=new ChunkPos(x,z);tickets.add(c);level.getChunkSource().updateChunkForced(c,true);loads.add(level.getChunkSource().getChunkFuture(x,z,ChunkStatus.FULL,true));
        }
        future=CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new));
    }
    private void checkRoom(){
        var level=current.level;int frames=0,keys=0;
        for(var direction:Direction.Plane.HORIZONTAL)for(int side=-1;side<=1;side++){
            var at=portalCenter.relative(direction,2).relative(direction.getClockWise(),side);var state=level.getBlockState(at);
            if(!state.is(Content.NEXUS_PORTAL_FRAME))throw new AssertionError("missing Nexus frame at "+at+": "+state);
            if(state.getValue(net.minecraft.world.level.block.EndPortalFrameBlock.FACING)!=direction.getOpposite())throw new AssertionError("wrong generated frame orientation");
            frames++;if(state.getValue(net.minecraft.world.level.block.EndPortalFrameBlock.HAS_EYE))keys++;
        }
        if(frames!=12||keys<1||keys>11)throw new AssertionError("expected exactly 12 frames with some but not all keys: "+frames+"/"+keys);
        checks.add(current.profile.geometry()+": decorated portal room preserves all 12 inward-facing frames and "+keys+" initial keys");
        var missing=portalCenter.relative(Direction.NORTH,2);
        var old=eu.pb4.polymer.virtualentity.api.attachment.BlockBoundAttachment.get(level,missing);if(old!=null)old.destroy();
        var loaded=level.getChunkSource().getChunkNow(missing.getX()>>4,missing.getZ()>>4);
        NexusPortalFrameBlock.reconcile(level,loaded);
        var restored=eu.pb4.polymer.virtualentity.api.attachment.BlockBoundAttachment.get(level,missing);
        if(restored==null||restored==old)throw new AssertionError("missing frame visual not reconciled");
        checks.add(current.profile.geometry()+": loaded natural frames recreate a missing Polymer key holder without loading chunks");
        var holder=level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(ResourceKey.create(Registries.STRUCTURE,current.profile.key("stronghold")));
        var located=level.getChunkSource().getGenerator().findNearestMapStructure(level,HolderSet.direct(holder),new BlockPos(site.getMiddleBlockX(),portalCenter.getY(),site.getMiddleBlockZ()),0,false);
        if(located==null||!located.getSecond().is(holder))throw new AssertionError("native Eye-of-Ender structure locator missed generated stronghold");
        checks.add(current.profile.geometry()+": native Eye-of-Ender locator finds the actual generated stronghold");
    }
    private boolean checkPhantom(){
        var level=current.level;var p=current.profile;var pos=new BlockPos(8,p.minY()+p.height()/2,8);
        var sample=PhantomTerrainSampler.get(level,pos);if(sample==null)return false;
        if(sample.level().getSeed()!=p.seed()||sample.level().clockManager()!=level.clockManager())throw new AssertionError("phantom terrain clone lost independent Nexus seed/clock");
        if(!sample.state().equals(level.getBlockState(pos)))throw new AssertionError("phantom terrain differs from untouched Nexus generation");
        checks.add(p.geometry()+": phantom terrain sampler preserves the dimension's own seed, clock and untouched block");return true;
    }
    private void release(){if(current!=null&&current.level!=null)for(var ticket:tickets)current.level.getChunkSource().updateChunkForced(ticket,false);tickets.clear();}
    private void finish(MinecraftServer server,String error){
        finished=true;release();if(current!=null)manager.nexus$worlds().remove(current.profile.id());
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new Gson().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}catch(Exception e){throw new RuntimeException(e);}
    }
}
