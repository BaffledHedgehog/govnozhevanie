package dev.govnoshevanie2;

import com.google.gson.*;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.*;
import net.minecraft.server.*;
import net.minecraft.server.level.*;
import net.minecraft.util.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.ZombieVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.parameters.*;
import net.minecraft.world.phys.*;
import java.nio.file.*;
import java.util.*;

/** Console-only native regressions, one distant footprint, restored blocks and owned force ticket. */
public final class WorldDecayProbe implements ModInitializer {
    public static int observedDepth=-1,observedRadius=-1;
    public static int normalLogs,migrationLogs;
    private static Runnable onMigration;
    public static void reenterMigration(){if(onMigration!=null){var action=onMigration;onMigration=null;action.run();}}
    private MinecraftServer server;private ServerLevel level;private ServerPlayer witness;private int ticks;private boolean finished;
    private final BlockPos base=new BlockPos(2_001_032,250,8);
    private final int[] profileDistances={100_000,200_000,500_000,2_000_000,10_000_000,20_000_000,22_000_000,29_998_000};
    private final List<Map<String,Object>> profiles=new ArrayList<>();
    private final List<String> columns=new ArrayList<>();
    private final String[] bandNames={"below0","0_63","64_127","128_255","256_plus"};
    private final long[][] bandTotals=new long[bandNames.length][5];
    public static final ScopedValue<double[][]> INPUT_DENSITY=ScopedValue.newInstance();
    private final double[][] inputDensity=new double[5][4];
    public static void recordInput(int y,double density){
        if(!INPUT_DENSITY.isBound())return;
        int band=y<0?0:y<64?1:y<128?2:y<256?3:4;
        var stats=INPUT_DENSITY.get()[band];
        if(stats[2]==0){stats[0]=density;stats[1]=density;}else{stats[0]=Math.min(stats[0],density);stats[1]=Math.max(stats[1],density);}
        stats[2]++;if(density==0)stats[3]++;
    }
    private int profileIndex,columnIndex;
    private final Map<BlockPos,BlockState> old=new LinkedHashMap<>();
    private final List<Entity> owned=new ArrayList<>();private final List<String> checks=new ArrayList<>();
    private boolean oldForce;private Boolean oldWaterMark,oldBedrockMark;private LevelChunk chunk;
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{this.server=server;level=server.getLevel(ResourceKey.create(Registries.DIMENSION,Identifier.fromNamespaceAndPath("gv2_probe","decay")));
            try{
                witness=ProbeActors.create(level,new GameProfile(UUID.fromString("790d9e71-7dfd-4c7b-8b5c-19a2bc7d486a"),"GV2WorldRot"));
                server.getPlayerList().getPlayers().add(witness);
                // This entire dedicated fixture dimension/footprint belongs to this probe.
                level.setChunkForced(base.getX()>>4,base.getZ()>>4,false);oldForce=false;
                level.setChunkForced(base.getX()>>4,base.getZ()>>4,true);chunk=level.getChunkAt(base);
                oldWaterMark=((AttachmentTarget)chunk).getAttached(WorldDecay.WATER_CONVERTED);
                oldBedrockMark=((AttachmentTarget)chunk).getAttached(WorldDecay.BEDROCK_REMOVED);
            }catch(Throwable failure){finish(failure);}
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{if(finished || level==null || ++ticks<100)return;
            try{if(Boolean.getBoolean("gv2.waterOnly")){waterPreservation();finish(null);return;}if(!profiles())return;run();finish(null);}catch(Throwable failure){finish(failure);}
        });
    }
    private boolean profiles() throws Exception {
        if(profileIndex==profileDistances.length)return true;
        var generator=(NoiseBasedChunkGenerator)level.getChunkSource().getGenerator();
        var spawn=server.overworld().getRespawnData().pos();
        // Eight native altered/baseline column pairs per tick; no chunks are loaded.
        for(int batch=0;batch<8 && columnIndex<256;batch++,columnIndex++){
            int x=spawn.getX()+profileDistances[profileIndex]+(columnIndex%16)*64;
            int z=spawn.getZ()+8+(columnIndex/16)*64;
            var column=ScopedValue.where(INPUT_DENSITY,inputDensity).call(()->generator.getBaseColumn(x,z,level,level.getChunkSource().randomState()));
            var baseline=generator.getBaseColumn(x,z,LevelHeightAccessor.create(level.getMinY(),level.getHeight()),level.getChunkSource().randomState());
            var row=new StringBuilder(level.getHeight());
            for(int y=level.getMinY();y<level.getMaxY();y++){
                var state=column.getBlock(y);
                row.append(state.isAir()?'.':state.getFluidState().isEmpty()?'S':state.getFluidState().is(net.minecraft.tags.FluidTags.WATER)?'W':'L');
                int band=band(y);
                if(band>=0){
                    var vanilla=baseline.getBlock(y);
                    bandTotals[band][0]++;
                    if(!state.isAir())bandTotals[band][1]++;
                    if(!vanilla.isAir())bandTotals[band][2]++;
                    if(!state.equals(vanilla))bandTotals[band][3]++;
                    boolean alteredSolid=!state.isAir() && state.getFluidState().isEmpty();
                    boolean vanillaSolid=!vanilla.isAir() && vanilla.getFluidState().isEmpty();
                    if(alteredSolid!=vanillaSolid)bandTotals[band][4]++;
                }
            }
            columns.add(row.toString());
        }
        if(columnIndex==256){
            var bands=new LinkedHashMap<String,Object>();
            var nativeDensity=new LinkedHashMap<String,Object>();
            for(int i=0;i<bandNames.length;i++){
                bands.put(bandNames[i],Map.of("cells",bandTotals[i][0],"alteredNonAir",bandTotals[i][1],
                        "vanillaNonAir",bandTotals[i][2],"changedStates",bandTotals[i][3],
                        "changedSolidity",bandTotals[i][4]));
                Arrays.fill(bandTotals[i],0);
                nativeDensity.put(bandNames[i],Map.of("min",inputDensity[i][0],"max",inputDensity[i][1],"count",inputDensity[i][2],"zeros",inputDensity[i][3]));
                Arrays.fill(inputDensity[i],0);
            }
            profiles.add(Map.of("distance",profileDistances[profileIndex],"columns",List.copyOf(columns),"bands",bands,"inputDensity",nativeDensity));
            columns.clear();columnIndex=0;profileIndex++;
            if(profileIndex==profileDistances.length){
                var path=Path.of(System.getProperty("gv2.edgeReport")).resolveSibling("world-decay-profiles.json");
                Files.writeString(path,new Gson().toJson(Map.of("minY",level.getMinY(),"maxY",level.getMaxY(),"profiles",profiles)));
                for(var profile:profiles){
                    @SuppressWarnings("unchecked") var rows=(List<String>)profile.get("columns");
                    int distance=(int)profile.get("distance");
                    int uniformAir=0;
                    for(int y=0;y<level.getSeaLevel()-level.getMinY()-32;y++){
                        final int index=y;
                        if(rows.stream().allMatch(row->row.charAt(index)=='.'))uniformAir++;
                    }
                    require(distance<40_000_000 || uniformAir==0,"native 1024-block underground profile has no continuous horizontal air slice at "+distance+": "+uniformAir);
                    int rowBelow=255-level.getMinY(),rowAbove=256-level.getMinY(),solidsBelow=0,solidsAbove=0;
                    for(var row:rows){if(row.charAt(rowBelow)=='S')solidsBelow++;if(row.charAt(rowAbove)=='S')solidsAbove++;}
                    require(Math.abs(solidsAbove-solidsBelow)<=rows.size()*.08,
                            "native terrain has no Y256 solid sky shelf at "+distance+": "+solidsBelow+" to "+solidsAbove);
                    if(distance<=WorldDecayRules.EXTREME_TERRAIN_DISTANCE){
                        @SuppressWarnings("unchecked") var measured=(Map<String,Map<String,Long>>)profile.get("bands");
                        require(measured.get("256_plus").get("changedSolidity")==0,"no extra high-sky terrain before 20M at "+distance);
                        require(measured.get("below0").get("changedSolidity")==0,"no deep 3D terrain replacement before 20M at "+distance);
                    }
                    if(distance>=WorldDecayRules.EXTREME_TERRAIN_DISTANCE+2_000_000){
                        @SuppressWarnings("unchecked") var measured=(Map<String,Map<String,Long>>)profile.get("bands");
                        for(String band:bandNames){
                            var metrics=measured.get(band);
                            if(metrics.get("vanillaNonAir")>0)
                                require(metrics.get("changedSolidity")>0,"native altered-vs-vanilla columns show no solid/air terrain change in occupied band "+band+" at "+distance);
                        }
                    }
                }
            }
        }
        return false;
    }
    private int band(int y){
        if(y<0)return 0;if(y<64)return 1;if(y<128)return 2;if(y<256)return 3;if(y>=256)return 4;return -1;
    }
    private void run() throws Exception {
        var ops=level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var nativeGenerator=(NoiseBasedChunkGenerator)level.getChunkSource().getGenerator();
        var random=level.getChunkSource().randomState();
        verifyBiomeResolvers(nativeGenerator,random);
        int terrainX=server.overworld().getRespawnData().pos().getX()+WorldDecayRules.EXTREME_TERRAIN_DISTANCE;
        var altered=nativeGenerator.getBaseColumn(terrainX,base.getZ(),level,random);
        var original=nativeGenerator.getBaseColumn(terrainX,base.getZ(),LevelHeightAccessor.create(level.getMinY(),level.getHeight()),random);
        int differences=0;for(int y=level.getMinY();y<level.getMaxY();y++)if(altered.getBlock(y)!=original.getBlock(y))differences++;
        require(differences>0,"native height-column path applies distance noise: "+differences+" changed cells");
        int ores=0,tnt=0,water=0,bedrock=0;
        for(var section:chunk.getSections())for(int x=0;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++){
            var state=section.getBlockState(x,y,z);if(OreOrigins.isOre(state))ores++;if(state.is(Blocks.TNT))tnt++;if(state.getFluidState().is(net.minecraft.tags.FluidTags.WATER))water++;if(state.is(Blocks.BEDROCK))bedrock++;
        }
        require(tnt>0 && ores==0,"native feature and noise veins become TNT at capped chance: TNT="+tnt+", ores="+ores);
        require(bedrock==0,"new distant generated chunk contains no bedrock");
        require(Boolean.TRUE.equals(oldWaterMark) && Boolean.TRUE.equals(oldBedrockMark),"new generation is already marked complete without retro-generation jobs");

        var spawn=server.overworld().getRespawnData().pos();
        require(WorldDecay.spawnMeteor(level,new Vec3(spawn.getX()+999999,level.getMaxY()-8,spawn.getZ()))==null,"meteor creation itself rejects the inner one-million boundary");
        var edgeContext=new WorldDecay.Context(true,level.getSeed(),base.getX()-WorldDecayRules.METEOR_MIN_DISTANCE,base.getZ(),level.getMinY(),level.getMaxY(),level.getSeaLevel());
        int accepted=0;
        for(int sample=0;sample<64;sample++){
            var candidate=WorldDecay.meteorPosition(level,edgeContext,chunk.getPos(),0,RandomSource.create(WorldDecayRules.mix(sample)));
            if(candidate==null)continue;
            accepted++;
            require(edgeContext.distance(candidate.x,candidate.z)>=WorldDecayRules.METEOR_MIN_DISTANCE && ChunkPos.containing(BlockPos.containing(candidate)).equals(chunk.getPos()),"chosen boundary point is safe and stays in the loaded candidate chunk");
        }
        require(accepted>0 && accepted<64,"boundary chunk supplies outer positions and rejects its inner portion");
        require(WorldDecay.meteorPosition(level,WorldDecay.context(level),new ChunkPos(chunk.getPos().x()+10000,chunk.getPos().z()),1,RandomSource.create(1))==null,"unloaded surrounding chunks are never generated for a meteor");
        var position=WorldDecay.meteorPosition(level,WorldDecay.context(level),chunk.getPos(),0,RandomSource.create(1));
        require(position!=null,"loaded nearby chunk yields a random meteor point");
        require(position.y==1000,"meteor candidate is above world build height at Y=1000");
        var fireball=WorldDecay.spawnMeteor(level,position);require(fireball!=null,"eligible meteor is added");owned.add(fireball);
        var output=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());fireball.saveWithoutId(output);
        require(output.buildResult().getIntOr("ExplosionPower",0)==250,"legacy power tag 250 retained for saved meteor migration");
        var savedFireball=new net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball(EntityTypes.FIREBALL,level);
        savedFireball.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),output.buildResult()));
        var restoredPower=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());savedFireball.saveWithoutId(restoredPower);
        require(restoredPower.buildResult().getIntOr("ExplosionPower",0)==250,"power 250 survives native save/load instead of overflowing byte");
        require(fireball.getY()==1000 && fireball.getDeltaMovement().y==-1,"meteor spawns at Y=1000 and falls");fireball.discard();

        waterPreservation();
        var logPos=base.offset(2,3,0);old.putIfAbsent(logPos,level.getBlockState(logPos));
        // Ledger logs semantic callbacks, not every raw Level#setBlock invocation.
        Runnable ledgerEvent=()->com.github.quiltservertools.ledger.listeners.BlockEventListenerKt.onBlockChange(
                level,logPos,Blocks.STONE.defaultBlockState(),Blocks.DIRT.defaultBlockState(),null,null,"command",null);
        ledgerEvent.run();ScopedValue.where(WorldDecay.MIGRATING,true).run(ledgerEvent);
        require(normalLogs==1 && migrationLogs==0,"Ledger's native change listener queues normally and skips migration scope (normal="+normalLogs+", migration="+migrationLogs+")");


        var table=LootTable.DIRECT_CODEC.parse(ops,JsonParser.parseString("{\"type\":\"minecraft:chest\",\"pools\":[{\"rolls\":1,\"entries\":[{\"type\":\"minecraft:item\",\"name\":\"minecraft:diamond\"}]}]}" )).getOrThrow();
        var params=new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN,new Vec3(spawn.getX()+16000,250,spawn.getZ())).create(LootContextParamSets.CHEST);
        var container=new SimpleContainer(27);table.fill(container,params,123);
        require(container.countItem(Items.DIAMOND)==3,"container pool gets two additional rolls at 16k");
        require(table.getRandomItems(params,123).stream().mapToInt(ItemStack::getCount).sum()==1 && WorldDecayLoot.bonus()==0,"bonus scope cannot leak into direct/mob loot");
        var nested=LootTable.lootTable().setParamSet(LootContextParamSets.CHEST).withPool(LootPool.lootPool().add(net.minecraft.world.level.storage.loot.entries.NestedLootTable.inlineLootTable(table))).build();
        var nestedContainer=new SimpleContainer(27);nested.fill(nestedContainer,params,123);
        require(nestedContainer.countItem(Items.DIAMOND)==3,"nested tables do not multiply distance bonus again");

        var spawnerPos=base.offset(2,0,0);set(spawnerPos,Blocks.SPAWNER.defaultBlockState());
        var spawner=(SpawnerBlockEntity)level.getBlockEntity(spawnerPos);spawner.getSpawner().serverTick(level,spawnerPos);
        var saved=spawner.saveWithoutMetadata(level.registryAccess());
        require(saved.getBooleanOr("gv2_decay_unrestricted",false),"far spawner always mutates");
        var data=SpawnData.CODEC.parse(level.registryAccess().createSerializationContext(NbtOps.INSTANCE),saved.getCompoundOrEmpty("SpawnData")).getOrThrow();
        require(data.getCustomSpawnRules().orElseThrow().blockLightLimit().equals(new InclusiveRange<Integer>(0,15)),"spawner permits all block light levels");
        require(data.getCustomSpawnRules().orElseThrow().skyLightLimit().equals(new InclusiveRange<Integer>(0,15)),"spawner permits all sky light levels");
        var copy=new SpawnerBlockEntity(spawnerPos,Blocks.SPAWNER.defaultBlockState());copy.setLevel(level);
        copy.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),saved));copy.getSpawner().serverTick(level,spawnerPos);
        require(copy.saveWithoutMetadata(level.registryAccess()).getCompoundOrEmpty("SpawnData").equals(saved.getCompoundOrEmpty("SpawnData")),"spawner contents persist without reroll after reload");
        var types=WorldDecaySpawners.mobTypes(level);
        require(types.contains(EntityTypes.VILLAGER) && types.contains(EntityTypes.IRON_GOLEM) && types.contains(EntityTypes.ENDER_DRAGON) && !types.contains(EntityTypes.FIREBALL),"uniform registry pool contains all mob categories and excludes non-mobs");
        var trialPos=base.offset(3,0,0);set(trialPos,Blocks.TRIAL_SPAWNER.defaultBlockState());
        require(!level.getBlockEntity(trialPos).saveWithoutMetadata(level.registryAccess()).contains("gv2_decay_checked"),"trial spawner is untouched");

        var villager=new Villager(EntityTypes.VILLAGER,level);villager.setPos(base.getX()+.5,base.getY(),base.getZ()+.5);
        var entity=RottenVillagers.replace(level,villager);require(entity instanceof ZombieVillager,"distant template villager is replaced");
        var zombie=(ZombieVillager)entity;owned.add(zombie);
        require(zombie.getMaxHealth()==150 && zombie.getHealth()==150,"rotting villager has 150 health");
        require(Math.abs(zombie.getAttributeValue(Attributes.MOVEMENT_SPEED)-.46)<1e-6 && zombie.getAttributeValue(Attributes.ATTACK_DAMAGE)==9,"movement +100% and attack +200%");
        require(Math.abs(zombie.getAttributeValue(Attributes.JUMP_STRENGTH)-1.26)<1e-6 && zombie.fireImmune() && !zombie.displayFireAnimation(),"jump +200%, permanent fire immunity and no fire overlay");
        zombie.setHealth(19);RottenVillagers.prepare(zombie,false);require(zombie.getHealth()==19,"variant reload does not heal or stack modifiers");

        var template=new StructureTemplate();var templateTag=TagParser.parseCompoundFully("{size:[1,1,1],palette:[{id:\"minecraft:air\"}],blocks:[],entities:[{pos:[0.5d,0d,0.5d],blockPos:[0,0,0],nbt:{id:\"minecraft:villager\"}}]}");
        template.load(level.registryAccess().lookupOrThrow(Registries.BLOCK),templateTag);
        var at=base.offset(5,0,0);template.placeInWorld(level,at,at,new StructurePlaceSettings().setIgnoreEntities(false),RandomSource.create(1),2);
        var spawned=level.getEntitiesOfClass(ZombieVillager.class,new AABB(at).inflate(2));owned.addAll(spawned);
        require(spawned.stream().anyMatch(RottenVillagers::isRotten) && level.getEntitiesOfClass(Villager.class,new AABB(at).inflate(2)).isEmpty(),"native template entity insertion applies village replacement");

        var village=(JigsawStructure)level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(ResourceKey.create(Registries.STRUCTURE,Identifier.withDefaultNamespace("village_plains"))).value();
        var json=JigsawStructure.CODEC.codec().encodeStart(ops,village).getOrThrow().getAsJsonObject();json.addProperty("size",33);
        require(JigsawStructure.CODEC.codec().parse(ops,json).result().isPresent(),"native jigsaw codec accepts depth above 20");
        var generation=new Structure.GenerationContext(level.registryAccess(),nativeGenerator,nativeGenerator.getBiomeSource(),random.createClimateSampler(SamplerContext.EMPTY_UNCACHED),random,server.getStructureTemplateManager(),level.getSeed(),chunk.getPos(),level,biome->true);
        observedDepth=-1;var stub=village.findGenerationPoint(generation);
        require(observedDepth>400,"native jigsaw receives actual distance-based depth: "+observedDepth);
        require(observedRadius==128,"native jigsaw spatial growth reaches bounded 128-block radius");
        if(stub.isPresent())require(stub.get().getPiecesBuilder().build().pieces().size()<=4096,"actual expanded native structure stays within piece budget");
    }
    private void verifyBiomeResolvers(NoiseBasedChunkGenerator generator,RandomState random){
        var source=(net.minecraft.world.level.biome.MultiNoiseBiomeSource)generator.getBiomeSource();
        var sampler=random.createClimateSampler(SamplerContext.builder().enableCaches().build());
        require(((WorldDecayBiomeSeed)(Object)sampler).gv2$hasBiomeSeed(),"climate sampler owns its immutable world seed");
        var locate=source.createUncachedResolver(random);int changed=0;
        for(int x:new int[]{50_000,500_000,5_000_000,-5_000_000}){
            var chunk=source.createResolverForChunk(sampler,x,16,0,4,4,4);
            for(int dx=0;dx<4;dx++)for(int dz=0;dz<4;dz++){
                var generated=chunk.getNoiseBiome(x+dx,16,dz);
                require(generated.equals(locate.getNoiseBiome(x+dx,16,dz)),"generated and located biome agree at far coordinate "+(x+dx));
                var raw=source.getNoiseBiome(sampler.sample(x+dx,16,dz));
                if(!raw.equals(generated))changed++;
            }
        }
        require(changed>0,"seeded coordinate warp changes the biome footprint");
    }
    private void waterPreservation(){
        var context=WorldDecay.context(level);
        require(WorldDecay.replaceWater(context,base,Blocks.WATER.defaultBlockState()).is(Blocks.WATER),"generated water remains water");
        var flowing=Blocks.WATER.defaultBlockState().setValue(BlockStateProperties.LEVEL,7);
        require(WorldDecay.replaceWater(context,base,flowing).getValue(BlockStateProperties.LEVEL)==7 && WorldDecay.replaceWater(context,base,flowing).is(Blocks.WATER),"flowing water remains water");
        var wet=Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED,true);
        require(WorldDecay.replaceWater(context,base,wet).getValue(BlockStateProperties.WATERLOGGED),"waterlogged blocks remain waterlogged");
        var lavaPos=base.offset(5,4,0);set(lavaPos,Blocks.LAVA.defaultBlockState());
        var waterPos=base.offset(0,4,0);
        for(int x=-2;x<=2;x++)for(int y=-2;y<=2;y++)for(int z=-2;z<=2;z++)
            set(waterPos.offset(x,y,z),Math.abs(x)==2 || Math.abs(y)==2 || Math.abs(z)==2?Blocks.STONE.defaultBlockState():Blocks.WATER.defaultBlockState());
        var bedrockPos=waterPos.east(3);set(bedrockPos,Blocks.BEDROCK.defaultBlockState());
        ((AttachmentTarget)chunk).setAttached(WorldDecay.WATER_CONVERTED,false);
        ((AttachmentTarget)chunk).setAttached(WorldDecay.BEDROCK_REMOVED,false);WorldDecay.queueWater(level,chunk);
        var reentrant=new LevelChunk(level,new ChunkPos(chunk.getPos().x()+1,chunk.getPos().z()));
        onMigration=()->WorldDecay.queueWater(level,reentrant);
        require(!WorldDecay.waterMigrationPending(level,waterPos),"bedrock cleanup no longer defers native water ticks");
        for(int i=0;i<64;i++)WorldDecay.migrateWater(level);
        require(level.getBlockState(waterPos).is(Blocks.WATER),"loaded old chunk migration leaves saved water unchanged");
        require(level.getBlockState(waterPos.east()).is(Blocks.WATER) && level.getBlockState(waterPos.west()).is(Blocks.WATER),"loaded water remains water");
        require(!level.getFluidTicks().hasScheduledTick(waterPos,net.minecraft.world.level.material.Fluids.LAVA),"water migration does not enqueue lava fluid ticks");
        require(level.getBlockState(lavaPos).is(Blocks.LAVA),"pre-existing lava is left untouched");
        require(level.getBlockState(bedrockPos).isAir(),"distant bedrock removal remains active");
        require(onMigration==null,"migration tolerates a reentrant queue insertion during native setBlock");
        WorldDecay.migrateWater(level);
        require(level.getBlockState(bedrockPos).isAir(),"loaded old chunk migration removes distant bedrock");
        require(Boolean.TRUE.equals(((AttachmentTarget)chunk).getAttached(WorldDecay.WATER_CONVERTED)),"completed chunk migration has persistent attachment");
        set(waterPos,Blocks.WATER.defaultBlockState());WorldDecay.queueWater(level,chunk);
        require(!WorldDecay.waterMigrationPending(level,waterPos),"completed migration is idempotent and does not change player-placed water");
    }
    private void set(BlockPos pos,BlockState state){old.putIfAbsent(pos,level.getBlockState(pos));level.setBlock(pos,state,2);}
    private void require(boolean value,String label){if(!value)throw new AssertionError(label);checks.add(label);}
    private void finish(Throwable failure){
        if(finished)return;finished=true;
        if(failure!=null)failure.printStackTrace();
        try{
            owned.forEach(Entity::discard);old.forEach((pos,state)->level.setBlock(pos,state,2));
            if(chunk!=null){if(oldWaterMark==null)((AttachmentTarget)chunk).removeAttached(WorldDecay.WATER_CONVERTED);else((AttachmentTarget)chunk).setAttached(WorldDecay.WATER_CONVERTED,oldWaterMark);}
            if(chunk!=null){if(oldBedrockMark==null)((AttachmentTarget)chunk).removeAttached(WorldDecay.BEDROCK_REMOVED);else((AttachmentTarget)chunk).setAttached(WorldDecay.BEDROCK_REMOVED,oldBedrockMark);}
            if(level!=null && !oldForce)level.setChunkForced(base.getX()>>4,base.getZ()>>4,false);
            if(witness!=null){server.getPlayerList().getPlayers().remove(witness);witness.discard();}
            var report=Map.of("status",failure==null?"PASS":"FAIL","checks",checks,"error",failure==null?"":failure.toString());
            var json=new GsonBuilder().setPrettyPrinting().create().toJson(report);Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),json);System.out.println("WORLD_DECAY_PROBE "+json);
        }catch(Exception exception){throw new RuntimeException(exception);}
    }
}
