package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.registries.*;
import java.nio.file.*;
import java.util.*;

/** Agent-only native codec/registry checks. Never registered as a gameplay command. */
public final class NexusGenerationProbe implements ModInitializer {
    public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(server->{
        var checks=new ArrayList<String>();String error="";
        try {
            var before=server.registryAccess();var old=before.lookupOrThrow(Registries.BIOME);
            var frame=Content.NEXUS_PORTAL_FRAME.defaultBlockState();
            for(var tag:List.of(net.minecraft.tags.BlockTags.DRAGON_IMMUNE,net.minecraft.tags.BlockTags.WITHER_IMMUNE,net.minecraft.tags.BlockTags.FEATURES_CANNOT_REPLACE))if(!frame.is(tag))throw new AssertionError("Nexus frame lost native immunity tag: "+tag);
            checks.add("Nexus frames retain native protection against dragons, withers and feature replacement");
            var ids=new ArrayList<Object>();old.forEach(ids::add);
            for(var family:NexusTerrainRules.Family.values())for(var topology:NexusTerrainRules.Topology.values()){
                var spec=new NexusTerrainRules.Spec(family,topology,42,-64,384,48,1.3,1.2,.7);
                var original=new NexusTerrainDensity(spec);
                var json=NexusJson.encode(net.minecraft.world.level.levelgen.densityfunction.DensityFunction.CODEC,original,before);
                var decoded=NexusJson.decode(net.minecraft.world.level.levelgen.densityfunction.DensityFunction.CODEC,json,before);
                if(!(decoded instanceof NexusTerrainDensity terrain)||!terrain.spec().equals(spec))throw new AssertionError("terrain codec lost "+spec.id());
            }
            checks.add("all 256 density geometries round-trip through the native 26.3 density-function codec");
            for(int i=0;i<15;i++) {
                var generated=NexusProfile.create(100000+i,12345+i,100000,0);
                var p=new NexusProfile(generated.id(),generated.seed(),generated.root(),0,i<3?-64:generated.minY(),i<3?128:generated.height(),i<3?0:generated.seaLevel(),NexusProfile.Geometry.values()[i%3],NexusProfile.Terrain.values()[i%5],5,48,12,generated.strongholdSalt(),2,64,5,6000,1,false);
                var result=NexusCompiler.compile(server,p,null);
                if(result.definitions().size()<30)throw new AssertionError("Too few native definitions");
                checks.add("compiled "+p.geometry()+" through native 26.3 codecs ("+result.definitions().size()+" definitions)");
                var newBiomes=server.registryAccess().lookupOrThrow(Registries.BIOME);
                for(int n=0;n<ids.size();n++)if(newBiomes.byId(n)!=ids.get(n))throw new AssertionError("Original network IDs changed");
                checks.add("original biome object identities and numeric network IDs preserved");
            }
            var random=new java.util.SplittableRandom(0x4e585550);
            for(int n=0;n<100000;n++){
                int spacing=random.nextInt(40,113),separation=spacing/4,salt=random.nextInt(Integer.MAX_VALUE),x=random.nextInt(-50000,50001),z=random.nextInt(-50000,50001);long seed=random.nextLong();
                var nativePlacement=new net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement(spacing,separation,net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType.LINEAR,salt);
                var expected=nativePlacement.getPotentialStructureChunk(seed,x*spacing,z*spacing);long actual=NexusBiomeSource.candidate(seed,spacing,separation,salt,x,z);
                if(expected.x()!=(int)actual||expected.z()!=(int)(actual>>>32))throw new AssertionError("allocation-free candidate differs from native");
            }
            checks.add("100000 allocation-free biome/portal candidates exactly match native random-spread placement");
            for(var state:NexusPalette.solids()){
                var id=BuiltInRegistries.BLOCK.getKey(state.getBlock());
                if(id.getNamespace().equals(Govnoshevanie2.ID)&&!Set.of("steel_block","day_sky_block","night_sky_block","end_sky_block","sky_block","serenotenous_ore","unreachable_shale").contains(id.getPath()))throw new AssertionError("Forbidden custom palette block "+id);
                if(state.hasBlockEntity())throw new AssertionError("Terrain palette has a block entity");
            }
            checks.add("native registry palette includes only the seven permitted custom terrain blocks");
        }catch(Throwable failure){error=failure.toString();failure.printStackTrace();}
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new Gson().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}catch(Exception failure){throw new RuntimeException(failure);}
    });}
}
