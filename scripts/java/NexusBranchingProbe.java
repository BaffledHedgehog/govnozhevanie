package dev.govnoshevanie2;

import com.google.gson.*;
import dev.govnoshevanie2.probe.NexusRuntimeProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.EndPortalFrameBlock;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Fixed, private fixture: real portal activation, branch allocation and restart identity. */
public final class NexusBranchingProbe implements ModInitializer {
    private static final BlockPos A=new BlockPos(5,120,8),B=new BlockPos(11,120,8),C=new BlockPos(8,120,8),D=new BlockPos(24,120,8);
    private final List<String> checks=new ArrayList<>();
    private int age,stage;private boolean finished,wasForced;private CompletableFuture<?> loading;
    public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(server->{
        if(finished||++age<100)return;
        try{
            if(age>1800)throw new AssertionError("branching timeout stage="+stage);
            if(loading==null){wasForced=server.overworld().getForceLoadedChunks().contains(new ChunkPos(0,0).pack());server.overworld().getChunkSource().updateChunkForced(new ChunkPos(0,0),true);loading=server.overworld().getChunkSource().getChunkFuture(0,0,ChunkStatus.FULL,true);return;}
            if(!loading.isDone())return;loading.join();
            var manager=(NexusRuntimeProbeAccess)(Object)NexusRuntimeProbeAccess.nexus$servers().get(server);
            String phase=System.getProperty("gv2.branchPhase");
            if(stage==0&&!phase.equals("restart")){
                ring(server,A);ring(server,B);
                NexusWorlds.activate(server.overworld(),A);NexusWorlds.activate(server.overworld(),A);
                NexusWorlds.activate(server.overworld(),B);NexusWorlds.activate(server.overworld(),B);stage=1;return;
            }
            if(!NexusWorlds.hasRoute(server.overworld(),A)||!NexusWorlds.hasRoute(server.overworld(),B))return;
            var roots=List.of(manager.nexus$reserve(Level.OVERWORLD,A),manager.nexus$reserve(Level.OVERWORLD,B));
            require(roots.get(0)!=roots.get(1),"different OW portals alias a root");
            require(NexusPortals.isOpen(server.overworld(),A)&&NexusPortals.isOpen(server.overworld(),B),"real ring apertures missing");
            checks.add("two complete OW rings activate through the real queue; repeated enqueue retains two distinct destinations");
            if(phase.equals("reset")){checkReset(server,manager,roots);finish(server,"");return;}
            var worlds=branches(manager,roots);
            check(worlds,manager);
            Path manifest=Path.of(System.getProperty("gv2.branchManifest"));
            if(phase.equals("prepare"))Files.writeString(manifest,new Gson().toJson(snapshot(worlds)));
            else{
                var previous=JsonParser.parseString(Files.readString(manifest)).getAsJsonArray();
                if(phase.equals("restart")){
                    require(previous.size()==worlds.size(),"restart changed world count");
                    for(int i=0;i<worlds.size();i++){
                        var entry=previous.get(i).getAsJsonObject();
                        require(NexusProfile.read(entry.getAsJsonObject("profile")).equals(worlds.get(i).profile),"restart changed typed profile at "+i);
                        require(NexusWorlds.Endpoint.read(entry.getAsJsonObject("home")).equals(worlds.get(i).home),"restart changed home at "+i);
                    }
                    require(manager.nexus$worlds().size()==7,"same endpoint reservation grew persisted graph");
                    var extraA=manager.nexus$reserve(roots.get(0).profile.dimension(),new BlockPos(32,120,8));
                    var extraB=manager.nexus$reserve(roots.get(1).profile.dimension(),new BlockPos(32,120,8));
                    require(extraA!=extraB&&!worlds.contains(extraA)&&!worlds.contains(extraB),"new restart branches reused an old child");
                    require(extraA.profile.depth()==1&&extraB.profile.depth()==1,"new high-ID sibling used allocation index as depth");
                    checks.add("restart preserves all seven routes/seeds/homes/depths and new same-coordinate portals in different parents create fresh depth-two destinations");
                }else{
                    require(worlds.get(0).profile.seed()!=previous.get(0).getAsJsonObject().getAsJsonObject("profile").get("seed").getAsLong(),"fresh complete save reused first Nexus seed");
                    checks.add("fresh full save has a different first Nexus seed; root ID may still be one");
                }
            }
            var nativeLevel=manager.nexus$open(roots.get(0));
            require(nativeLevel.getSeed()==roots.get(0).profile.seed(),"native dimension does not expose its saved random seed");
            checks.add("opened native Nexus getSeed agrees with persisted random profile seed");
            finish(server,"");
        }catch(Throwable failure){failure.printStackTrace();finish(server,failure.toString());}
    });}
    private static void ring(MinecraftServer server,BlockPos center){
        var level=server.overworld();
        for(var direction:Direction.Plane.HORIZONTAL)for(int side=-1;side<=1;side++)level.setBlock(center.relative(direction,2).relative(direction.getClockWise(),side),Content.NEXUS_PORTAL_FRAME.defaultBlockState().setValue(EndPortalFrameBlock.FACING,direction.getOpposite()).setValue(EndPortalFrameBlock.HAS_EYE,true),3);
    }
    private void checkReset(MinecraftServer server,NexusRuntimeProbeAccess manager,List<NexusWorlds.World> roots)throws Exception{
        var old=JsonParser.parseString(Files.readString(Path.of(System.getProperty("gv2.branchResetBaseline")))).getAsJsonObject();
        var oldIds=new HashSet<Long>();var oldSeeds=new HashSet<Long>();long maximum=0;boolean enchantChecked=false;
        for(var entry:old.getAsJsonArray("worlds")){
            var data=entry.getAsJsonObject();var profile=NexusProfile.read(data.getAsJsonObject("profile"));oldIds.add(profile.id());oldSeeds.add(profile.seed());maximum=Math.max(maximum,profile.id());
            require(!manager.nexus$worlds().containsKey(profile.id()),"archived world restored as an active destination");
            require(NexusWorlds.restoreLevel(server,profile.dimension())==null,"registry-only world can still be entered");
            for(var definition:data.getAsJsonArray("definitions")){
                var d=definition.getAsJsonObject();if(d.get("registry").getAsString().equals("minecraft:enchantment")){
                    require(server.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT).get(net.minecraft.resources.Identifier.parse(d.get("id").getAsString())).isPresent(),"archived generated enchantment no longer resolves");enchantChecked=true;
                }
            }
        }
        require(oldIds.size()==9&&enchantChecked,"reset fixture lacks archived branches or generated item definitions");
        require(manager.nexus$worlds().size()==2,"reset reopened archived branches or duplicated root portals");
        for(var root:roots){require(root.profile.id()>maximum&&!oldSeeds.contains(root.profile.seed()),"reset reused an old world ID/seed");require(root.profile.depth()==0&&root.profile.qualityDepth()==1,"reset first-world progression depends on high retained ID");require(manager.nexus$reserve(Level.OVERWORLD,root.home.center())==root,"reset endpoint not stable");}
        var saved=JsonParser.parseString(Files.readString(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("gv2_nexus/chains.json"))).getAsJsonObject();
        int archived=0;for(var entry:saved.getAsJsonArray("worlds")){var d=entry.getAsJsonObject();if(d.has("registry_only")&&d.get("registry_only").getAsBoolean())archived++;}
        require(archived==9,"new route save lost registry-only definitions");
        checks.add("offline reset archives nine old worlds, retains generated enchantment IDs, replaces root placeholders with two fresh high-ID first-level worlds, and cannot restore archived dimensions");
    }
    private static List<NexusWorlds.World> branches(NexusRuntimeProbeAccess manager,List<NexusWorlds.World> roots){
        var first=manager.nexus$reserve(roots.get(0).profile.dimension(),C);
        var second=manager.nexus$reserve(roots.get(0).profile.dimension(),D);
        var other=manager.nexus$reserve(roots.get(1).profile.dimension(),C);
        var grandA=manager.nexus$reserve(first.profile.dimension(),C);
        var grandB=manager.nexus$reserve(first.profile.dimension(),D);
        return List.of(roots.get(0),roots.get(1),first,second,other,grandA,grandB);
    }
    private void check(List<NexusWorlds.World> worlds,NexusRuntimeProbeAccess manager){
        var ids=new HashSet<Long>();var seeds=new HashSet<Long>();int[] depths={0,0,1,1,1,2,2};
        for(int i=0;i<worlds.size();i++){
            var world=worlds.get(i);require(ids.add(world.profile.id())&&seeds.add(world.profile.seed()),"branch ID or random seed was reused");
            require(world.profile.depth()==depths[i]&&world.profile.qualityDepth()==depths[i]+1,"quality depth mismatch at node "+i);
            var root=worlds.get(i==1||i==4?1:0);
            require(world.profile.root()==root.profile.id()&&world.home.equals(root.home),"root/home inheritance mismatch");
        }
        require(manager.nexus$reserve(worlds.get(0).profile.dimension(),C)==worlds.get(2),"reactivation changed destination object");
        require(NexusArtifactQuality.weight(1,worlds.get(2).profile.qualityDepth())==NexusArtifactQuality.weight(1,worlds.get(3).profile.qualityDepth()),"parallel branches have different quality distribution");
        checks.add("seven nodes: unique seeds/IDs, first levels1/1, siblings2/2/2, grandchildren3/3; root homes and parallel quality distributions remain independent of ID");
    }
    private static JsonArray snapshot(List<NexusWorlds.World> worlds){var list=new JsonArray();for(var world:worlds){var j=new JsonObject();j.add("profile",world.profile.json());j.add("home",world.home.json());list.add(j);}return list;}
    private void finish(MinecraftServer server,String error){
        if(finished)return;finished=true;
        if(!wasForced)server.overworld().getChunkSource().updateChunkForced(new ChunkPos(0,0),false);
        try{Files.writeString(Path.of(System.getProperty("gv2.branchReport")),new Gson().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}catch(Exception failure){throw new RuntimeException(failure);}
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
