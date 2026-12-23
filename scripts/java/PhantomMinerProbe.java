package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Console-only probe for full phantom mining, repeatable loot and source-world restoration. */
public final class PhantomMinerProbe implements ModInitializer {
    private enum Phase { WAITING_FOR_SOURCE, WAITING_FOR_SAMPLE, MINING, NOISE_SAMPLE }

    private Phase phase = Phase.WAITING_FOR_SOURCE;
    private ServerLevel source;
    private BlockPos samplePos;
    private BlockPos target;
    private BlockPos core;
    private int targetCursor;
    private net.minecraft.world.level.chunk.LevelChunk sourceChunk;
    private BlockState original;
    private PhantomTerrainSampler.BlockSample sample;
    private MechanismMiner.State state;
    private final Set<UUID> initialItems = new HashSet<>();
    private final Set<UUID> initialExperience = new HashSet<>();
    private final List<Entity> ownOutputEntities = new ArrayList<>();
    private Map<Item, Integer> expectedLoot;
    private Map<Item, Integer> firstCycleLoot;
    private int firstCycleExperience;
    private int cycle;
    private int ticks;
    private boolean sourceMutated;
    private boolean finished;
    private boolean forceCaptured, wasForced;
    private int forcedX, forcedZ;
    private final Set<String> checks = new java.util.LinkedHashSet<>();
    private String failure = "";
    private ServerLevel noiseSource;
    private final BlockPos noisePos = new BlockPos(4096,64,-4096);
    private net.minecraft.world.level.chunk.LevelChunk originalNoiseChunk;
    private final Map<BlockPos,BlockState> outputFixtures=new java.util.LinkedHashMap<>();
    private List<MechanismMiner.Port> outputPorts=List.of();
    private BlockPos outputBarrel;
    private BlockPos outputCopper,outputChest,outputHopper;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
    }

    private void tick(MinecraftServer server) {
        if (finished) return;
        try {
            ticks++;
            if (phase == Phase.WAITING_FOR_SOURCE) {
                if (!prepareSource(server)) {
                    require(ticks < 800, "spawn chunk never loaded naturally");
                    return;
                }
                phase = Phase.WAITING_FOR_SAMPLE;
                checkScanOrder();
            }
            if (phase == Phase.WAITING_FOR_SAMPLE) {
                sample = PhantomTerrainSampler.get(source, samplePos);
                if (sample == null) {
                    require(ticks < 1600, "isolated full chunk generation did not finish");
                    return;
                }
                prepareMine();
                phase = Phase.MINING;
            }
            if (phase == Phase.MINING) mineTick(server);
            if (phase == Phase.NOISE_SAMPLE) {
                var noise = PhantomTerrainSampler.get(noiseSource, noisePos);
                if (noise == null) { require(ticks < 1600, "native noise chunk generation timed out"); return; }
                require(noise.level().getChunkSource().getGenerator() instanceof net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator,
                        "full decorated noise-based terrain is supported in addition to the flat preset");
                require(PhantomTerrainSampler.sourceDimension(noise.level()).equals(noiseSource.dimension())
                                && WorldDecay.context(noise.level()).equals(WorldDecay.context(noiseSource)),
                        "noise sampling preserves the source dimension and generation context");
                require(noiseSource.getChunkSource().getChunkNow(noisePos.getX() >> 4,noisePos.getZ() >> 4) == originalNoiseChunk,
                        "sampling untouched noise terrain does not load the real source chunk");
                finish(server, "five mining cycles, exclusive copper routing/overflow, native loot/XP, preset and noise generation, and zero terrain damage passed");
            }
        } catch (Throwable failure) {
            this.failure = failure.toString(); failure.printStackTrace();
            finish(server, "FAILED: " + failure);
        }
    }

    private boolean prepareSource(MinecraftServer server) {
        source = server.overworld();
        var spawn = source.getRespawnData().pos();
        int chunkX = spawn.getX() >> 4;
        int chunkZ = spawn.getZ() >> 4;
        if (!forceCaptured) {
            forceCaptured = true; forcedX = chunkX; forcedZ = chunkZ;
            wasForced = source.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(chunkX, chunkZ));
            if (!wasForced) source.setChunkForced(chunkX, chunkZ, true);
        }
        samplePos = new BlockPos((chunkX << 4) + 8, 24, (chunkZ << 4) + 8);
        if (!source.hasChunkAt(samplePos)) return false;
        sourceChunk = source.getChunkSource().getChunkNow(samplePos.getX() >> 4, samplePos.getZ() >> 4);
        if (sourceChunk == null) return false;
        rememberOutputEntities();
        return true;
    }

    private void prepareMine() {
        require(sample.level() != source && PhantomTerrainSampler.isIsolated(sample.level()),
                "terrain was read from the source world");
        require(PhantomTerrainSampler.sourceDimension(sample.level()).equals(source.dimension()),
                "hidden world lost the source dimension context");
        require(WorldDecay.context(sample.level()).equals(WorldDecay.context(source)),
                "phantom terrain preserves the source distance, seed, height and decay rules");
        var generatorOps = net.minecraft.resources.RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE, source.registryAccess());
        var generatorCodec = net.minecraft.world.level.chunk.ChunkGenerator.CODEC;
        require(generatorCodec.encodeStart(generatorOps, source.getChunkSource().getGenerator()).getOrThrow().equals(
                        generatorCodec.encodeStart(generatorOps, sample.level().getChunkSource().getGenerator()).getOrThrow()),
                "phantom terrain clones the actual source generator and its preset settings");
        var biomes = new ArrayList<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>>();
        source.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BIOME).listElements().forEach(biomes::add);
        net.minecraft.world.level.biome.BiomeResolver resolver = (x, y, z) -> biomes.get(Math.floorMod(x * 7 + y * 31 + z * 131, biomes.size()));
        var realZoom = source.getBiomeManager().withDifferentSource(resolver);
        var phantomZoom = sample.level().getBiomeManager().withDifferentSource(resolver);
        for (int i = 0; i < 128; i++) {
            var position = samplePos.offset(i * 13 - 832, i * 7 % 129 - 64, i * 19 - 1216);
            require(realZoom.getBiome(position).equals(phantomZoom.getBiome(position)),
                    "native biome zoom seed matches across 128 coordinate-coded probes");
        }
        require(sample.chunk() != sourceChunk, "sample reused the source chunk");

        target = findStone(samplePos, sample.level());
        sample = PhantomTerrainSampler.get(source, target);
        core = new BlockPos(target.getX() + 3, target.getY() - 8, target.getZ() + 3);
        targetCursor=(source.getMaxY()-target.getY())*49;
        original = sourceChunk.getBlockState(target);
        require(sourceChunk.getBlockEntity(target) == null, "probe target unexpectedly has a block entity");
        require(!original.is(Blocks.DIAMOND_BLOCK), "probe target already contains a diamond block");
        require(target.getY()>core.getY(),"native mining target is above the core");
        require(PhantomMiner.targetAt(source,core,targetCursor).equals(target), "scan position above the core is incorrect");
        expectedLoot = nativeDrops();
        require(!expectedLoot.isEmpty(), "generated stone has no native mining drops");
        require(!expectedLoot.containsKey(Blocks.DIAMOND_BLOCK.asItem()), "native stone loot unexpectedly includes diamond blocks");

        outputBarrel=new BlockPos(samplePos.getX()-6,source.getMaxY()-4,samplePos.getZ()-6);
        var fullChest=outputBarrel.east(3);
        outputCopper=fullChest;outputChest=outputBarrel.south(3);outputHopper=outputBarrel.south(5);
        for(var pos:List.of(outputBarrel,fullChest,outputChest,outputHopper)){
            require(source.getBlockEntity(pos)==null,"phantom output fixture must not overwrite an inventory");
            outputFixtures.put(pos,source.getBlockState(pos));
        }
        source.setBlock(outputBarrel,Blocks.BARREL.defaultBlockState(),2);
        source.setBlock(outputChest,Blocks.CHEST.defaultBlockState(),2);
        source.setBlock(outputHopper,Blocks.HOPPER.defaultBlockState().setValue(net.minecraft.world.level.block.HopperBlock.ENABLED,false),2);
        source.setBlock(fullChest,Blocks.COPPER_CHEST.weathering().unaffected().defaultBlockState(),2);
        var inventory=(net.minecraft.world.Container)source.getBlockEntity(fullChest);
        for(int slot=0;slot<inventory.getContainerSize();slot++)inventory.setItem(slot,new ItemStack(net.minecraft.world.item.Items.COBBLESTONE,64));
        outputPorts=List.of(new MechanismMiner.Port(outputBarrel,net.minecraft.core.Direction.NORTH),new MechanismMiner.Port(outputChest,net.minecraft.core.Direction.NORTH),
                new MechanismMiner.Port(outputHopper,net.minecraft.core.Direction.NORTH),new MechanismMiner.Port(fullChest,net.minecraft.core.Direction.NORTH));

        source.setBlock(target, Blocks.DIAMOND_BLOCK.defaultBlockState(), 3);
        sourceMutated = true;
        require(sourceChunk.getBlockState(target).is(Blocks.DIAMOND_BLOCK), "could not install source-world decoy block");
        state = targetState();
        cycle = 1;
    }

    private void mineTick(MinecraftServer server) {
        boolean worked = PhantomMiner.work(source, core, state, outputPorts);
        require(sourceChunk.getBlockState(target).is(Blocks.DIAMOND_BLOCK),
                "phantom mining changed the real diamond-block decoy");
        require(sample.chunk().getBlockState(target) == sample.state(),
                "phantom mining changed the generated terrain sample");
        if (!worked || state.cursor() == targetCursor) {
            require(ticks < 3000, "phantom miner did not complete one block");
            return;
        }
        require(state.cursor() == targetCursor+1, "phantom miner advanced beyond the selected target");
        collectOwnOutputEntities();
        var loot = outputItems();
        if(cycle==3){
            require(loot.isEmpty(),"phantom native emission must fit in an empty copper chest without loose items");
            var container=(net.minecraft.world.Container)source.getBlockEntity(outputCopper);
            for(int slot=0;slot<container.getContainerSize();slot++){var stack=container.getItem(slot);if(!stack.isEmpty())loot.merge(stack.getItem(),stack.getCount(),Integer::sum);}
        }
        var experience = outputExperience();
        require(loot.equals(expectedLoot), "native generated-block loot mismatch: expected " + expectedLoot + ", got " + loot);
        require(!loot.containsKey(Blocks.DIAMOND_BLOCK.asItem()), "source decoy diamond block was mined");
        for(var pos:List.of(outputBarrel,outputChest,outputHopper))require(((net.minecraft.world.Container)source.getBlockEntity(pos)).isEmpty(),
                "actual phantom emission never inserts into ordinary chest/barrel/hopper, cycle="+cycle);
        if(cycle>=4&&source.getBlockEntity(outputCopper) instanceof net.minecraft.world.Container container)
            require(container.isEmpty(),"cached former copper endpoint cannot receive phantom loot after replacement by barrel");

        if (cycle == 1) {
            firstCycleLoot = loot;
            firstCycleExperience = experience;
            roundTripState();
            state = targetState();
            cycle = 2;
            discardOwnOutputEntities();
            return;
        }

        require(loot.equals(firstCycleLoot), "untouched-terrain cycle produced different loot: "+cycle);
        require(experience == firstCycleExperience, "untouched-terrain cycle produced different experience: "+cycle);
        if(cycle<5){
            discardOwnOutputEntities();
            if(source.getBlockEntity(outputCopper) instanceof net.minecraft.world.Container container)container.clearContent();
            if(cycle==3)source.setBlock(outputCopper,Blocks.BARREL.defaultBlockState(),2);
            if(cycle==4)source.setBlock(outputCopper,Blocks.AIR.defaultBlockState(),2);
            cycle++;state=targetState();return;
        }
        checks.add("Actual PhantomMiner.work/emitLoot: full copper twice, empty copper, cached copper-to-barrel replacement and absent copper preserve exact native loot/XP while ordinary chest/barrel/hopper remain empty");
        noiseSource = server.getLevel(net.minecraft.world.level.Level.NETHER);
        require(noiseSource != null, "native Nether source dimension is available");
        originalNoiseChunk = noiseSource.getChunkSource().getChunkNow(noisePos.getX() >> 4,noisePos.getZ() >> 4);
        phase = Phase.NOISE_SAMPLE;
    }

    private Map<Item, Integer> nativeDrops() {
        var drops = net.minecraft.world.level.block.Block.getDrops(sample.state(), sample.level(), target,
                sample.blockEntity(), null, MiningDamage.diamondTool(sample.state()));
        Map<Item, Integer> result = new HashMap<>();
        for (ItemStack drop : drops) result.merge(drop.getItem(), drop.getCount(), Integer::sum);
        return result;
    }

    private void roundTripState() {
        var ops = source.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var tag = MechanismMiner.CODEC.encodeStart(ops, state).getOrThrow();
        var restored = MechanismMiner.CODEC.parse(ops, tag).getOrThrow();
        require(restored.cursor() == targetCursor+1, "state codec lost cursor after a mined block");
        require(restored.phantomTarget() == target.asLong() && restored.phantomDamage() >= 1,
                "state codec lost mining progress");
        state = restored;
    }

    private void rememberOutputEntities() {
        var bounds = outputBounds();
        for (var item : source.getEntitiesOfClass(ItemEntity.class, bounds)) initialItems.add(item.getUUID());
        for (var orb : source.getEntitiesOfClass(ExperienceOrb.class, bounds)) initialExperience.add(orb.getUUID());
    }

    private void collectOwnOutputEntities() {
        var bounds = outputBounds();
        for (var item : source.getEntitiesOfClass(ItemEntity.class, bounds))
            if (!initialItems.contains(item.getUUID())) ownOutputEntities.add(item);
        for (var orb : source.getEntitiesOfClass(ExperienceOrb.class, bounds))
            if (!initialExperience.contains(orb.getUUID())) ownOutputEntities.add(orb);
    }

    private AABB outputBounds() {
        if (core == null) return new AABB(samplePos).inflate(2);
        return new AABB(core).inflate(2);
    }

    private Map<Item, Integer> outputItems() {
        Map<Item, Integer> result = new HashMap<>();
        for (Entity entity : ownOutputEntities) {
            if (entity instanceof ItemEntity item && !item.isRemoved())
                result.merge(item.getItem().getItem(), item.getItem().getCount(), Integer::sum);
        }
        return result;
    }

    private int outputExperience() {
        int total = 0;
        for (Entity entity : ownOutputEntities)
            if (entity instanceof ExperienceOrb orb && !orb.isRemoved()) total += orb.getValue();
        return total;
    }

    private void discardOwnOutputEntities() {
        if (source == null || samplePos == null) {
            ownOutputEntities.clear();
            return;
        }
        for (Entity entity : ownOutputEntities) entity.discard();
        ownOutputEntities.clear();
    }

    private static BlockPos findStone(BlockPos near, ServerLevel generated) {
        for (int y = 16; y <= 48; y++) {
            var pos = new BlockPos(near.getX(), y, near.getZ());
            var state = generated.getBlockState(pos);
            if (state.is(Blocks.STONE) || state.is(Blocks.DEEPSLATE)) return pos;
        }
        throw new IllegalStateException("No stone sample at test column");
    }

    private void checkScanOrder() {
        var core = new BlockPos(50, 90, -20);
        int top=source.getMaxY();
        require(PhantomMiner.targetAt(source,core,0).equals(new BlockPos(47,top,-23)),"scan starts at dimension ceiling");
        require(PhantomMiner.targetAt(source,core,6).equals(new BlockPos(53,top,-23)),"scan row end mismatch");
        require(PhantomMiner.targetAt(source,core,7).equals(new BlockPos(47,top,-22)),"scan row advance mismatch");
        require(PhantomMiner.targetAt(source,core,48).equals(new BlockPos(53,top,-17)),"scan layer end mismatch");
        require(PhantomMiner.targetAt(source,core,49).equals(new BlockPos(47,top-1,-23)),"scan layer advance mismatch");
        for(var level:source.getServer().getAllLevels()){
            int total=level.getHeight()*49;
            require(PhantomMiner.targetAt(level,core,total-1).equals(new BlockPos(53,level.getMinY(),-17)),
                    "scan includes bottom layer of "+level.dimension().identifier());
            require(PhantomMiner.targetAt(level,core.atY(level.getMinY()+1),0).equals(
                            PhantomMiner.targetAt(level,core.atY(level.getMaxY()),0)),
                    "scan height is independent of core placement in "+level.dimension().identifier());
        }
        var loop = new MechanismMiner.State();
        int total=source.getHeight()*49;
        for (int i = 0; i < total; i++) loop.advancePhantom(total);
        require(loop.cursor() == 0, "phantom cursor did not loop at the bottom");
    }

    private MechanismMiner.State targetState(){
        return new MechanismMiner.State(targetCursor,-1,0,java.util.Optional.empty(),java.util.Optional.empty(),Long.MIN_VALUE,0);
    }

    private void finish(MinecraftServer server, String message) {
        if (finished) return;
        finished = true;
        try {
            discardOwnOutputEntities();
            if (sourceMutated && source != null && target != null && sourceChunk != null) {
                source.setBlock(target, original, 3);
                sourceMutated = false;
                require(sourceChunk.getBlockState(target) == original, "failed to restore source-world block");
            }
            if (state != null) state.stopLaser();
            outputFixtures.forEach((pos,previous)->{
                if(source.getBlockEntity(pos) instanceof net.minecraft.world.Container inventory)inventory.clearContent();
                source.setBlock(pos,previous,2);
            });
            if (source != null && forceCaptured && !wasForced) source.setChunkForced(forcedX, forcedZ, false);
        } catch (Throwable cleanup) {
            failure = cleanup.toString(); cleanup.printStackTrace();
        } finally {
            System.out.println("[PhantomMinerProbe] " + message);
            try {
                java.nio.file.Files.writeString(java.nio.file.Path.of(System.getProperty("gv2.edgeReport")),
                        new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
                                "status", failure.isEmpty() ? "PASS" : "FAIL", "checks", checks,
                                "error", failure, "ticks", ticks, "mining_cycles", cycle)));
            } catch (Exception output) { output.printStackTrace(); }
        }
    }

    private void require(boolean valid, String message) {
        if (!valid) throw new IllegalStateException(message);
        checks.add(message);
    }
}
