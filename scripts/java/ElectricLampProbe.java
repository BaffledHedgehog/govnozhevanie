package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.PalettedContainer;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Real copper reservations, async light and native light-packet regression. No client input. */
public final class ElectricLampProbe implements ModInitializer {
    private static final BlockPos HEART=new BlockPos(8,250,8), LAMP=HEART.east(), FAR=LAMP.east(199);
    private final Map<BlockPos,BlockState> blocks=new LinkedHashMap<>();
    private final Set<Long> forced=new HashSet<>();
    private final List<String> checks=new ArrayList<>();
    private final Map<String,Object> metrics=new LinkedHashMap<>();
    private ServerLevel level;private ServerPlayer player;private CopperNetworks.Component circuit;private CopperData.Pulse pulse;
    private record Detached(List<String> failures,Map<String,Object> metrics) {}
    private ExecutorService solver;private Future<Detached> detached;
    private int ticks,stage,changedAt,gapPublication;private boolean done,cleaned;
    private boolean terrainStress = true;
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{level=server.overworld();
            for(int x=0;x<=13;x++){long key=ChunkPos.pack(x,0);if(!level.getForceLoadedChunks().contains(key)){forced.add(key);level.setChunkForced(x,0,true);}level.getChunk(x,0);}
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{if(level==null||done)return;try{tick();}catch(Throwable error){error.printStackTrace();finish(error);}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("lamp check stopped early"));});
    }
    private void tick()throws Exception{
        if(++ticks>1200)throw new AssertionError("lamp timeout stage="+stage+" source="+ElectricLamps.extended(level,LAMP));
        if(ticks==20){setup();return;}
        if(stage==1){
            if(!detached.isDone())return;
            circuit=CopperNetworks.get(level).members.get(LAMP.asLong());if(circuit==null||circuit.dirty||circuit.hearts==0)return;
            feed(1000);stage=2;return;
        }
        if(stage==2){
            // A moving piston or a player building beside a lamp must not starve
            // the first publication by invalidating the worker every game tick.
            if (terrainStress) {
                set(LAMP.north(3), ticks % 2 == 0 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
                if(ElectricLamps.extended(level,FAR)!=1)return;
                terrainStress = false;
                metrics.put("first_publication_during_continuous_terrain_changes_at_tick", ticks);
                set(LAMP.north(3), Blocks.AIR.defaultBlockState());
            }
            var ready=ElectricLamps.state(level);if(ready.builder!=null||ready.future!=null||ready.dirty)return;
            require(level.getBlockState(LAMP).getValue(BlockStateProperties.POWERED),"native cube turns on after a paid tick");
            require(circuit.voltage==980,"one lamp reserves exactly twenty energy every tick");
            require(ElectricLamps.extended(level,LAMP.east(185))==15&&ElectricLamps.extended(level,LAMP.east(200))==0,"extended falloff reaches level one at 199 and zero at 200");
            require(level.getBrightness(LightLayer.BLOCK,FAR)==1&&level.getLightEngine().getRawBrightness(FAR,15)==1,"native gameplay brightness sees clamped extended light");
            require(level.getLightEngine().getLayerListener(LightLayer.BLOCK).getLightValue(FAR)==0,"native propagation storage is not polluted by the overlay");
            packet(FAR,1);packet(LAMP.east(40),15);
            var diagnostics = ElectricLamps.state(level);
            diagnostics.notices.clear();
            ElectricLamps.chunkSent(level, ChunkPos.containing(FAR));
            require(diagnostics.notices.containsKey(ChunkPos.containing(FAR).pack()),
                    "actual full-chunk delivery schedules a fresh extended light correction");
            var lampChunk = level.getChunkSource().getChunkNow(0, 0);
            ServerChunkEvents.CHUNK_UNLOAD.invoker().onChunkUnload(level, lampChunk);
            require(ElectricLamps.known(level, LAMP.asLong()),
                    "chunk unload preserves the indexed lamp for its next copper reservation");
            changedAt = ticks; stage = 25; return;
        }
        if(stage==25){
            if(ticks-changedAt<2)return;
            long paidAt = ElectricLamps.state(level).lamps.get(LAMP.asLong());
            require(ElectricLamps.withinLightGrace(paidAt + 19, paidAt)
                            && !ElectricLamps.withinLightGrace(paidAt + 20, paidAt)
                            && !ElectricLamps.withinLightGrace(paidAt - 1, paidAt),
                    "lamp grace is exactly twenty game ticks and rejects future payment stamps");
            require(circuit.voltage==980&&ElectricLamps.extended(level,FAR)==1,
                    "lamp keeps its regular twenty-energy reservation and light across the unload callback");
            var lampChunk=level.getChunkSource().getChunkNow(0,0);
            ServerChunkEvents.CHUNK_LOAD.invoker().onChunkLoad(level,lampChunk,false);
            require(ElectricLamps.known(level,LAMP.asLong()),
                    "reloading the lamp chunk reconciles the cached lamp index");
            require(ElectricLamps.state(level).lamps.get(LAMP.asLong()) == paidAt,
                    "chunk-load reconciliation preserves the last fully paid lamp tick");
            stage=26;return;
        }
        if(stage==26){
            var diagnostics=ElectricLamps.state(level);
            if(diagnostics.builder!=null||diagnostics.future!=null||diagnostics.dirty)return;
            metrics.put("solve_ms",diagnostics.lastSolveNanos/1e6);metrics.put("max_snapshot_slice_ms",diagnostics.maxSnapshotNanos/1e6);metrics.put("visited_cells",diagnostics.lastVisited);
            gapPublication=diagnostics.completedJobs;
            long coldColumn=ChunkPos.pack(5,0);
            diagnostics.loaded.remove(coldColumn);
            var cold=new HashMap<>(diagnostics.terrain);cold.keySet().removeIf(key->SectionPos.x(key)==5&&SectionPos.z(key)==0);
            var missing=new HashSet<>(diagnostics.missing);missing.remove(coldColumn);
            diagnostics.terrain=Map.copyOf(cold);diagnostics.missing=Set.copyOf(missing);diagnostics.dirty=true;stage=20;return;
        }
        if(stage==20){
            var diagnostics=ElectricLamps.state(level);if(diagnostics.completedJobs<=gapPublication)return;
            require(diagnostics.lastDiskReads>0&&ElectricLamps.extended(level,FAR)==1,
                    "cold unloaded terrain is read from saved chunks and light crosses the snapshot gap: reads="+diagnostics.lastDiskReads+" light="+ElectricLamps.extended(level,FAR));
            require(!diagnostics.loaded.contains(ChunkPos.pack(5,0)),"reading saved terrain does not integrate a gameplay chunk");
            diagnostics.loaded.add(ChunkPos.pack(5,0));
            set(LAMP.east(),Blocks.STONE.defaultBlockState());changedAt=ticks;stage=3;return;
        }
        if(stage==3){
            if(ElectricLamps.extended(level,LAMP.east())!=0||ticks-changedAt<3)return;
            require(ElectricLamps.extended(level,LAMP.east())==0,"placing an opaque block invalidates and rebuilds the light field");
            set(LAMP.east(),Blocks.AIR.defaultBlockState());stage=4;return;
        }
        if(stage==4){
            if(ElectricLamps.extended(level,LAMP.east())!=199)return;
            require(true,"removing a block restores propagation asynchronously");
            feed(19);changedAt=ticks;stage=5;return;
        }
        if(stage==5){
            if(ticks-changedAt<ElectricLamps.LIGHT_GRACE_TICKS+2)return;
            require(!level.getBlockState(LAMP).getValue(BlockStateProperties.POWERED)&&ElectricLamps.extended(level,FAR)==0,"nineteen energy cannot power a lamp and old light is removed");
            var bits=new BitSet();bits.set((FAR.getY()>>4)-level.getLightEngine().getMinLightSection());
            var off=new ClientboundLightUpdatePacketData(ChunkPos.containing(FAR),level.getLightEngine(),new BitSet(),bits);
            require(packetValue(off,FAR)==0,"turn-off packet explicitly clears the formerly lit section");
            feed(20);changedAt=ticks;stage=6;return;
        }
        if(stage==6){
            if(ticks-changedAt<4)return;
            require(level.getBlockState(LAMP).getValue(BlockStateProperties.POWERED)&&circuit.voltage==0,"exactly twenty energy works even when no energy remains afterward");
            feed(0);set(LAMP,Blocks.AIR.defaultBlockState());changedAt=ticks;stage=7;return;
        }
        if(stage==7){
            if(ticks-changedAt<6||!detached.isDone())return;
            var result=detached.get();metrics.putAll(result.metrics());require(result.failures().isEmpty(),"detached propagation, overlap, negative coordinates, bounds and shape checks: "+result.failures());
            require(((Number)result.metrics().get("open_air_cells")).intValue()==10_587_199,"full three-dimensional radius-200 propagation completes on a background thread");
            require(ElectricLamps.extended(level,FAR)==0,"breaking the lamp removes its field");
            cleanup();changedAt=ticks;stage=8;return;
        }
        if(stage==8&&ticks-changedAt>30)finish(null);
    }
    private void setup(){
        var profile=new GameProfile(UUID.randomUUID(),"GV2LampProbe");ProbeActors.create(level,profile).discard();
        player=new ServerPlayer(level.getServer(),level,profile,ClientInformation.createDefault());new ProbePackets(player);player.initInventoryMenu();
        player.setGameMode(GameType.SPECTATOR);player.setPos(8.5,260,8.5);level.getServer().getPlayerList().getPlayers().add(player);level.addNewPlayer(player);
        var key=ResourceKey.<Recipe<?>>create(Registries.RECIPE,Govnoshevanie2.id("electric_lamp"));var recipe=level.recipeAccess().byKey(key);
        require(recipe.isPresent(),"native electric-lamp crafting recipe is loaded");
        require(StoryRecipeMigration.isBookGated(key)&&!StoryRecipeMigration.mayCraft(player,recipe.orElseThrow()),"recipe is locked until the purchased book teaches it");
        player.awardRecipes(List.of(recipe.orElseThrow()));require(StoryRecipeMigration.mayCraft(player,recipe.orElseThrow()),"purchased-book recipe reward unlocks existing and new players");
        for(int i=0;i<8;i++){
            var engineer=new net.minecraft.world.entity.npc.villager.Villager(net.minecraft.world.entity.EntityTypes.VILLAGER,level);
            var data=new net.minecraft.nbt.CompoundTag();LostEngineer.prepareSummon(data);
            engineer.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess(),data));
            engineer.setVillagerData(engineer.getVillagerData().withLevel(3).withProfession(level.registryAccess(),net.minecraft.world.entity.npc.villager.VillagerProfession.TOOLSMITH));
            var book=engineer.getOffers().stream().filter(offer->offer.getResult().getOrDefault(net.minecraft.core.component.DataComponents.RECIPES,List.of()).contains(key)).findFirst();
            require(book.isPresent()&&engineer.getOffers().size()==9&&book.get().getItemCostA().count()>=1&&book.get().getItemCostA().count()<=2,
                    "level-three engineer always sells the lamp recipe among all nine offers; book="+book.isPresent()+" offers="+engineer.getOffers().size());
            engineer.getOffers().remove(book.orElseThrow());LostEngineer.reconcileOffers(engineer,level);
            require(engineer.getOffers().stream().anyMatch(offer->offer.getResult().getOrDefault(net.minecraft.core.component.DataComponents.RECIPES,List.of()).contains(key)),
                    "existing engineers gain the new lamp recipe when trades refresh");
        }
        var chunkSections=level.getChunkSource().getChunkNow(0,0).getSections();
        PalettedContainer<BlockState> prototype=chunkSections[chunkSections.length-1].getStates().copy();
        solver=Executors.newSingleThreadExecutor(task->{var t=new Thread(task,"gv2-lamp-detached-checks");t.setPriority(Thread.MIN_PRIORITY);return t;});
        detached=solver.submit(()->new Detached(LampLightFieldChecks.run(prototype),LampLightFieldChecks.benchmark(prototype)));
        for(int x=8;x<=210;x++)set(new BlockPos(x,250,8),Blocks.AIR.defaultBlockState());
        set(HEART,Content.MECHANISM_HEART.defaultBlockState());set(LAMP,Content.ELECTRIC_LAMP.defaultBlockState());
        require(!level.getBlockState(LAMP).hasBlockEntity()&&!level.getBlockState(LAMP).isRandomlyTicking(),"lamp is a native full cube without entity or random ticks");
        require(CopperContacts.isInsulated(level.getBlockState(LAMP))&&!CopperContacts.isRedstoneSource(level.getBlockState(LAMP)),"lamp is insulated and does not output native redstone");stage=1;
    }
    private void feed(int amount){
        var network=CopperNetworks.get(level);if(pulse!=null){network.data.pulses.remove(pulse);circuit.pulses.remove(pulse);}
        pulse=null;if(amount>0){pulse=new CopperData.Pulse(HEART.asLong(),level.getGameTime()+1100,amount);network.data.pulses.add(pulse);circuit.pulses.add(pulse);}
        network.active.add(circuit);network.data.setDirty();
    }
    private void packet(BlockPos position,int expected){
        var data=new ClientboundLightUpdatePacketData(ChunkPos.containing(position),level.getLightEngine(),null,null);
        require(packetValue(data,position)==expected,"native chunk/light packet clamps extended block light to "+expected);
        var collision=(BitSet)data.blockYMask().clone();collision.and(data.emptyBlockYMask());
        require(collision.isEmpty()&&data.blockYMask().cardinality()==data.blockUpdates().size()&&data.blockUpdates().stream().allMatch(bytes->bytes.length==2048),"light packet masks and nibble arrays stay aligned");
    }
    private int packetValue(ClientboundLightUpdatePacketData data,BlockPos position){
        int bit=(position.getY()>>4)-level.getLightEngine().getMinLightSection();if(!data.blockYMask().get(bit))return 0;
        int index=data.blockYMask().get(0,bit).cardinality(),cell=((position.getY()&15)<<8)|((position.getZ()&15)<<4)|(position.getX()&15);
        return (data.blockUpdates().get(index)[cell>>1] >>> ((cell&1)*4))&15;
    }
    private void set(BlockPos pos,BlockState state){blocks.putIfAbsent(pos,level.getBlockState(pos));level.setBlock(pos,state,2);}
    private void require(boolean valid,String text){if(!valid)throw new AssertionError(text);checks.add(text);}
    private void cleanup(){if(cleaned)return;cleaned=true;
        if(pulse!=null&&circuit!=null)feed(0);
        for(var entry:blocks.entrySet())level.setBlock(entry.getKey(),entry.getValue(),2);
        if(player!=null){level.getServer().getPlayerList().getPlayers().remove(player);player.discard();}
        for(long key:forced)level.setChunkForced(ChunkPos.getX(key),ChunkPos.getZ(key),false);
        if(solver!=null)solver.shutdownNow();
    }
    private void finish(Throwable failure){if(done)return;done=true;try{cleanup();Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
        "status",failure==null?"PASS":"FAIL","checks",checks,"metrics",metrics,"error",failure==null?"":failure.toString())));}catch(Exception error){throw new RuntimeException(error);}}
}
