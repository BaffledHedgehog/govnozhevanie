package dev.govnoshevanie2;

import com.google.gson.Gson;
import dev.govnoshevanie2.probe.NexusRuntimeProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;

/** Serial native atlas codecs, FULL chunks, cave layers and safe-arrival fixture. */
public final class NexusAtlasProbe implements ModInitializer {
    private record Case(boolean fork, int biomes, int layers, boolean floodedWater) {}
    private record WaterSite(ChunkPos chunk, int x, int supportY, int z) {}
    private record WaterFixture(long seed, int seaLevel, WaterSite site) {}
    private static final List<Case> CASES = List.of(
            new Case(true, 2, 2, false), new Case(true, 100, 30, false),
            new Case(false, 2, 30, false), new Case(false, 100, 2, false),
            new Case(true, 100, 10, true));

    private final List<String> checks = new ArrayList<>();
    private int index, ticks, stage;
    private boolean finished;
    private NexusRuntimeProbeAccess manager;
    private NexusWorlds.World world;
    private NexusAtlasRules.Spec atlas;
    private Case activeCase;
    private WaterFixture activeWaterFixture;
    private CompletableFuture<?> future;
    private ChunkPos forced;
    private net.minecraft.world.item.enchantment.ItemEnchantments oldMending;
    private net.minecraft.world.item.ItemStack savedBook;
    private net.minecraft.resources.ResourceKey<net.minecraft.world.item.enchantment.Enchantment> savedEnchantment;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (finished) return;
            try {
                if (++ticks > 7200) throw new AssertionError("Nexus atlas probe timeout at case " + index + "/" + stage);
                if (manager == null) {
                    var state = NexusRuntimeProbeAccess.nexus$servers().get(server);
                    if (state == null) return;
                    manager = (NexusRuntimeProbeAccess) (Object) state;
                }
                if (future != null) {
                    if (!future.isDone()) return;
                    CompletableFuture<?> completed = future;
                    completed.join(); future = null;
                    if (stage == 1) {
                        inspectFullChunk();
                        future = NexusArrival.find(world.level, world.profile, Optional.of(atlas.anchor()), null, false);
                        stage = 2;
                        return;
                    }
                    if (stage == 2) {
                        checkArrival((BlockPos) completed.join());
                        release();
                        manager.nexus$worlds().remove(world.profile.id());
                        world = null;
                        index++;
                        stage = 0;
                    }
                }
                if (index == CASES.size()) { finish(server, ""); return; }
                if (stage == 0) start(server, CASES.get(index));
            } catch (Throwable failure) {
                failure.printStackTrace();
                finish(server, failure.toString());
            }
        });
    }

    private void start(MinecraftServer server, Case test) {
        if(index==0){
            int forks=0,standardHeights=0;var counts=new java.util.HashSet<Integer>();
            for(int i=0;i<10000;i++){var p=NexusProfile.create(i,i,i,0);counts.add(p.biomeCount());
                if(NexusAtlasRules.overworldFork(p.seed())){forks++;if(p.geometry()!=NexusProfile.Geometry.OPEN)throw new AssertionError("Fork lost open geometry");}
                if(p.height()==384)standardHeights++;
                if(p.height()<128||p.height()>4064||p.height()%16!=0)throw new AssertionError("Profile height outside native section bounds");
            }
            if(forks<7800||forks>8200||counts.size()!=99)throw new AssertionError("Profile distribution changed: "+forks+" forks, "+counts.size()+" biome counts");
            if(standardHeights<8800||standardHeights>9200)throw new AssertionError("384-block height distribution changed: "+standardHeights);
            checks.add("10000 new profiles cover every biome count 2..100; "+forks+" Overworld forks; "+standardHeights+" worlds have height 384");
        }
        activeCase = test;
        activeWaterFixture = test.floodedWater() ? findFloodedWaterFixture(test) : null;
        long seed = activeWaterFixture != null ? activeWaterFixture.seed() : seedFor(test.fork(), test.layers());
        var generated = NexusProfile.create(600000L + index, seed, 600000L, 0);
        if (generated.height() < 128) throw new AssertionError("profile height below atlas minimum");
        var profile = new NexusProfile(generated.id(), generated.seed(), generated.root(), generated.depth(), generated.minY(),
                generated.height(), activeWaterFixture == null ? generated.seaLevel() : activeWaterFixture.seaLevel(), generated.geometry(), generated.terrain(), test.biomes(),
                generated.strongholdSpacing(), generated.strongholdSeparation(), generated.strongholdSalt(), 0,
                generated.gatewaySpacing(), generated.gatewaySalt(), generated.initialTime(), generated.timeRate(),
                generated.pausedTime(), 2);

        var beforeIds = registryIds(server.registryAccess());
        if(oldMending==null){var mutable=new net.minecraft.world.item.enchantment.ItemEnchantments.Mutable(net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);
            mutable.set(server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(net.minecraft.world.item.enchantment.Enchantments.MENDING),3);oldMending=mutable.toImmutable();}
        if (!NexusProfile.read(profile.json()).equals(profile)) throw new AssertionError("Nexus profile JSON round trip failed");
        var compiled = NexusCompiler.compile(server, profile, null);
        atlas = NexusCompiler.savedAtlas(compiled.definitions()).orElseThrow();
        if (atlas.fork() != test.fork() || atlas.biomeCount() != test.biomes() || atlas.caves().size() != test.layers())
            throw new AssertionError("Generated atlas profile dimensions mismatch: " + atlas.fork() + "/" + atlas.biomeCount() + "/" + atlas.caves().size());
        var rockSets=new java.util.HashSet<java.util.Set<net.minecraft.world.level.block.Block>>();
        for(int i=0;i<test.biomes();i++)rockSets.add(NexusBiomeStyles.geology(seed,i,test.fork()).stream().map(BlockState::getBlock).collect(java.util.stream.Collectors.toSet()));
        if(rockSets.size()!=test.biomes())throw new AssertionError("Biome geological palettes are not distinct");
        var encodedAtlas = NexusJson.encode(NexusAtlasDensity.CODEC.codec(), new NexusAtlasDensity(atlas), compiled.access());
        var decodedAtlas = NexusJson.decode(NexusAtlasDensity.CODEC.codec(), encodedAtlas, compiled.access());
        if (!(decodedAtlas instanceof NexusAtlasDensity density) || !density.spec().equals(atlas))
            throw new AssertionError("Native atlas-density codec round trip failed");

        var afterIds = registryIds(compiled.access());
        for (var entry : beforeIds.entrySet()) if (!afterIds.getOrDefault(entry.getKey(), Set.of()).containsAll(entry.getValue()))
            throw new AssertionError("Compiler removed original registry IDs from " + entry.getKey());
        validateStructureVariation(server, compiled);

        world = new NexusWorlds.World(profile, compiled.definitions(),
                new NexusWorlds.Endpoint(Level.OVERWORLD, server.overworld().getRespawnData().pos()));
        manager.nexus$worlds().put(profile.id(), world);
        var level = manager.nexus$open(world);
        if(savedBook==null){savedEnchantment=net.minecraft.resources.ResourceKey.create(Registries.ENCHANTMENT,profile.key("enchantment/0"));
            savedBook=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ENCHANTED_BOOK);
            var enchantments=new net.minecraft.world.item.enchantment.ItemEnchantments.Mutable(net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);
            enchantments.set(server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(savedEnchantment),7);
            savedBook.set(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS,enchantments.toImmutable());}
        checkSavedItems(server,level);
        checkNativeCluster(server);
        var source = (NexusBiomeSource) level.getChunkSource().getGenerator().getBiomeSource();
        var sourceJson = NexusJson.encode(NexusBiomeSource.CODEC.codec(), source, server.registryAccess());
        var decodedSource = NexusJson.decode(NexusBiomeSource.CODEC.codec(), sourceJson, server.registryAccess());
        if (!(decodedSource instanceof NexusBiomeSource decoded) || decoded.atlas.isEmpty()
                || !decoded.atlas.get().equals(atlas) || decoded.biomes.size() != test.biomes())
            throw new AssertionError("Native biome-source codec lost atlas or biome palette");

        var probeChunk = activeWaterFixture != null
                ? activeWaterFixture.site().chunk()
                : caveProbeChunk(atlas);
        if (probeChunk == null) throw new AssertionError("Flooded-water case lost its supported basin column");
        level.getChunkSource().updateChunkForced(probeChunk, true);
        forced = probeChunk;
        future = level.getChunkSource().getChunkFuture(probeChunk.x(), probeChunk.z(), ChunkStatus.FULL, true);
        stage = 1;
        checks.add("case " + index + ": profile, atlas and biome-source codecs round-trip; "
                + (test.fork() ? "Overworld fork" : "wild") + ", " + test.biomes() + " biomes, " + test.layers() + " cave layers");
    }

    private void inspectFullChunk() {
        var chunk = world.level.getChunkSource().getChunkNow(forced.x(), forced.z());
        if (chunk == null) throw new AssertionError("Nexus atlas FULL chunk missing");
        int solid = 0;
        var surfaceMaterials = new TreeSet<String>();
        int[] openLayers = new int[atlas.caves().size()];
        int airVoxels = 0, waterVoxels = 0, lavaVoxels = 0;
        for (int sectionY = world.level.getMinY(); sectionY < world.level.getMaxY(); sectionY += 16) {
            var section = chunk.getSection(chunk.getSectionIndex(sectionY));
            for (int y = Math.max(sectionY, world.level.getMinY()); y < Math.min(sectionY + 16, world.level.getMaxY()); y++)
                for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    BlockState state = section.getBlockState(x, y - sectionY, z);
                    if (!state.isAir()) solid++;
                    boolean air = state.isAir();
                    boolean fluid = !state.getFluidState().isEmpty();
                    if (air) airVoxels++;
                    if (state.getFluidState().is(net.minecraft.world.level.material.Fluids.WATER)) waterVoxels++;
                    if (state.getFluidState().is(net.minecraft.world.level.material.Fluids.LAVA)) lavaVoxels++;
                    if (!air && !fluid) continue;
                    int wx = chunk.getPos().getMinBlockX() + x, wz = chunk.getPos().getMinBlockZ() + z;
                    for (int layer = 0; layer < atlas.caves().size(); layer++) {
                        var cave = atlas.caves().get(layer);
                        if (y >= cave.center() - cave.radius() && y <= cave.center() + cave.radius()
                                && atlas.caveVoid(layer, wx, y, wz) > 0) openLayers[layer]++;
                    }
                }
        }
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
            if (y >= world.level.getMinY() && y < world.level.getMaxY())
                surfaceMaterials.add(BuiltInRegistries.BLOCK.getKey(chunk.getBlockState(new BlockPos(
                        chunk.getPos().getMinBlockX() + x, y, chunk.getPos().getMinBlockZ() + z)).getBlock()).toString());
        }
        if (solid == 0) throw new AssertionError("Nexus atlas FULL chunk contained no real blocks");
        if (surfaceMaterials.isEmpty()) throw new AssertionError("Nexus atlas FULL chunk had no exposed generated material");
        int observed = 0;
        for (int open : openLayers) if (open > 0) observed++;
        if (observed == 0) throw new AssertionError("No generated cave air or fluid matched any atlas cave layer");
        int supportedWaterRuns = 0;
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            for (int y = world.level.getMinY(); y < world.level.getMaxY(); y++) {
                var state = chunk.getBlockState(new BlockPos(chunk.getPos().getMinBlockX() + x, y,
                        chunk.getPos().getMinBlockZ() + z));
                if (!state.is(net.minecraft.world.level.block.Blocks.WATER)) continue;
                var belowPos = new BlockPos(chunk.getPos().getMinBlockX() + x, y - 1,
                        chunk.getPos().getMinBlockZ() + z);
                var below = chunk.getBlockState(belowPos);
                if (below.is(net.minecraft.world.level.block.Blocks.WATER)) continue;
                if (!below.getFluidState().isEmpty() || below.isAir()
                        || !below.isCollisionShapeFullBlock(chunk, belowPos))
                    throw new AssertionError("Native water run lacks a solid basin bed at " + belowPos + ", below=" + below);
                supportedWaterRuns++;
            }
        if (activeCase.floodedWater() && (waterVoxels == 0 || supportedWaterRuns == 0))
            throw new AssertionError("Flooded-water case produced no naturally generated, solid-supported water runs: water="
                    + waterVoxels + ", supported runs=" + supportedWaterRuns);
        if (activeWaterFixture != null) {
            var site = activeWaterFixture.site();
            var bedPos = new BlockPos(site.x(), site.supportY(), site.z());
            var waterPos = bedPos.above();
            var bed = chunk.getBlockState(bedPos);
            if (!chunk.getBlockState(waterPos).is(net.minecraft.world.level.block.Blocks.WATER)
                    || !bed.getFluidState().isEmpty() || bed.isAir() || !bed.isCollisionShapeFullBlock(chunk, bedPos))
                throw new AssertionError("Selected flooded basin did not generate water over its native solid bed: site="
                        + site + ", bed=" + bed + ", water=" + chunk.getBlockState(waterPos));
        }
        checks.add("case " + index + ": FULL chunk has " + solid + " real blocks, " + surfaceMaterials.size()
                + " exposed material(s), and cave air in "
                + observed + "/" + openLayers.length + " cave layers (air=" + airVoxels
                + ", water=" + waterVoxels + ", supported water runs=" + supportedWaterRuns + ", lava=" + lavaVoxels + ")");
    }

    private void checkArrival(BlockPos landing) {
        var level = world.level;
        var floor = level.getBlockState(landing.below());
        if (!floor.getFluidState().isEmpty() || !floor.isCollisionShapeFullBlock(level, landing.below())
                || !level.getBlockState(landing).getCollisionShape(level,landing).isEmpty()
                || !level.getBlockState(landing.above()).getCollisionShape(level,landing.above()).isEmpty()
                || !level.getFluidState(landing).isEmpty() || !level.getFluidState(landing.above()).isEmpty()
                || level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, landing.getX(), landing.getZ()) > landing.getY())
            throw new AssertionError("Nexus atlas arrival is not a safe exposed surface: " + landing);
        checks.add("case " + index + ": NexusArrival found safe exposed landing at " + landing.toShortString());
    }

    private static ChunkPos caveProbeChunk(NexusAtlasRules.Spec spec) {
        int anchorX = spec.anchor().anchorX(), anchorZ = spec.anchor().anchorZ();
        ChunkPos best = new ChunkPos(anchorX >> 4, anchorZ >> 4);
        int bestScore = -1;
        for (int dz = -6; dz <= 6; dz++) for (int dx = -6; dx <= 6; dx++) {
            int cx = (anchorX >> 4) + dx, cz = (anchorZ >> 4) + dz;
            int wx = (cx << 4) + 8, wz = (cz << 4) + 8, score = 0;
            for (int i = 0; i < spec.caves().size(); i++) {
                var cave = spec.caves().get(i);
                if (spec.caveVoid(i, wx, (int) Math.round(cave.center()), wz) > 0) score++;
            }
            if (score > bestScore) { bestScore = score; best = new ChunkPos(cx, cz); }
        }
        return best;
    }

    /** Finds a flooded palette column and a one-block solid-to-air basin edge. */
    private static WaterSite floodedWaterSite(NexusAtlasRules.Spec spec) {
        if (spec.landforms().stream().noneMatch(NexusTerrainRules.Spec::flooded)) return null;
        var seen = new HashSet<Long>();
        for (int gz = -8; gz <= 8; gz++) for (int gx = -8; gx <= 8; gx++) {
            int x = (int) Math.floor((gx + .5) * spec.biomeScale());
            int z = (int) Math.floor((gz + .5) * spec.biomeScale());
            var chunk = new ChunkPos(x >> 4, z >> 4);
            if (!seen.add(chunk.pack())) continue;
            for (int dz = 2; dz < 16; dz += 4) for (int dx = 2; dx < 16; dx += 4) {
                int wx = chunk.getMinBlockX() + dx, wz = chunk.getMinBlockZ() + dz;
                if (!spec.landforms().get(spec.surfaceBiome(wx, wz)).flooded()) continue;
                for (int y = spec.minY() + 8; y < spec.minY() + spec.height() - 17; y++)
                    if (spec.density(wx, y, wz) > 0 && spec.density(wx, y + 1, wz) <= 0)
                        return new WaterSite(chunk, wx, y, wz);
            }
        }
        return null;
    }

    private static WaterFixture findFloodedWaterFixture(Case test) {
        for (long seed = 0; seed < 100_000; seed++) {
            if (!NexusAtlasRules.overworldFork(seed) || NexusAtlasRules.layerCount(seed) != test.layers()) continue;
            var profile = NexusProfile.create(600004L, seed, 600004L, 0);
            var spec = NexusAtlasRules.create(seed, profile.minY(), profile.height(),
                    java.util.Collections.nCopies(test.biomes(), "probe"));
            var site = floodedWaterSite(spec);
            if (site != null) return new WaterFixture(seed, site.supportY() + 8, site);
        }
        throw new AssertionError("No bounded seed has a flooded fork with a solid-to-air column");
    }

    private static long seedFor(boolean fork, int layers) {
        for (long seed = 0; seed < 2_000_000; seed++)
            if (NexusAtlasRules.overworldFork(seed) == fork && NexusAtlasRules.layerCount(seed) == layers) return seed;
        throw new AssertionError("Unable to find Nexus atlas seed for fork=" + fork + " layers=" + layers);
    }

    private static Map<String, Set<String>> registryIds(RegistryAccess access) {
        var result = new TreeMap<String, Set<String>>();
        access.registries().forEach(entry -> {
            var ids = new TreeSet<String>();
            entry.value().keySet().forEach(key -> ids.add(key.toString()));
            result.put(entry.key().identifier().toString(), ids);
        });
        return result;
    }

    private static void validateStructureVariation(MinecraftServer server, NexusCompiler.Result compiled) {
        var id = Identifier.parse("minecraft:village_plains");
        var variation = NexusStructureVariation.forStructure(884422L, id);
        var repeat = NexusStructureVariation.forStructure(884422L, id);
        var other = NexusStructureVariation.forStructure(884422L, Identifier.parse("minecraft:ancient_city"));
        if (variation.spacing() != repeat.spacing() || variation.separation() != repeat.separation())
            throw new AssertionError("Structure variation depends on prior random draws");
        var original = server.registryAccess().lookupOrThrow(Registries.STRUCTURE).get(id).orElseThrow();
        var originalJson = NexusJson.encode(net.minecraft.world.level.levelgen.structure.Structure.DIRECT_CODEC,
                original.value(), server.registryAccess()).getAsJsonObject();
        var changed = originalJson.deepCopy();
        var independent = originalJson.deepCopy();
        variation.applyNativeSize(changed);
        other.applyNativeSize(independent);
        NexusJson.decode(net.minecraft.world.level.levelgen.structure.Structure.DIRECT_CODEC, changed, compiled.access());
        NexusJson.decode(net.minecraft.world.level.levelgen.structure.Structure.DIRECT_CODEC, independent, compiled.access());
        if (!originalJson.has("type") || changed == independent || !originalJson.has("size"))
            throw new AssertionError("Structure variation JSON copies were not independent");
    }

    private void checkNativeCluster(MinecraftServer server){
        var level=world.level;var generator=level.getChunkSource().getGenerator();var random=level.getChunkSource().randomState();
        var nativeTemple=level.registryAccess().lookupOrThrow(Registries.STRUCTURE).get(Identifier.parse("minecraft:desert_pyramid")).orElseThrow().value();
        var source=NexusJson.encode(net.minecraft.world.level.levelgen.structure.Structure.DIRECT_CODEC,nativeTemple,level.registryAccess()).getAsJsonObject();
        var wrapper=source.deepCopy();wrapper.addProperty("type",Govnoshevanie2.id("nexus_cluster").toString());wrapper.add("source",source);wrapper.addProperty("buildings",4);
        var decoded=NexusJson.decode(net.minecraft.world.level.levelgen.structure.Structure.DIRECT_CODEC,wrapper,level.registryAccess());
        var at=new ChunkPos(20,20);
        var context=new net.minecraft.world.level.levelgen.structure.Structure.GenerationContext(level.registryAccess(),generator,generator.getBiomeSource(),
            random.createClimateSampler(net.minecraft.world.level.levelgen.densityfunction.SamplerContext.EMPTY_UNCACHED),random,
            server.getStructureTemplateManager(),level.getSeed(),at,level,biome->true);
        var stub=decoded.findValidGenerationPoint(context);
        if(stub.isEmpty()){
            if(nativeTemple.findValidGenerationPoint(context).isPresent())throw new AssertionError("Cluster lost a valid native placement");
            checks.add("case "+index+": temple complex preserves the native terrain/height placement rejection");return;
        }
        var pieces=stub.get().getPiecesBuilder().build();
        if(pieces.pieces().isEmpty()||pieces.pieces().size()>4)throw new AssertionError("Native placement must retain one to four valid temples, got "+pieces.pieces().size());
        var box=pieces.calculateBoundingBox();
        if(box.minX()<at.getMinBlockX()-112||box.maxX()>at.getMinBlockX()+127||box.minZ()<at.getMinBlockZ()-112||box.maxZ()>at.getMinBlockZ()+127)
            throw new AssertionError("Cluster escaped native reference range");
        checks.add("case "+index+": up-to-four-building temple complex retains "+pieces.pieces().size()+" native-valid pieces inside the reference range");
    }

    private void checkSavedItems(MinecraftServer server,net.minecraft.server.level.ServerLevel level){
        var mending=server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(net.minecraft.world.item.enchantment.Enchantments.MENDING);
        if(oldMending.getLevel(mending)!=3)throw new AssertionError("Existing vanilla enchantment stopped matching a fresh holder");
        var changed=new net.minecraft.world.item.enchantment.ItemEnchantments.Mutable(oldMending);changed.upgrade(mending,4);
        if(changed.toImmutable().size()!=1||changed.getLevel(mending)!=4)throw new AssertionError("Updating enchantment created duplicate same-key entries");
        for(var access:List.of(server.registryAccess(),server.overworld().registryAccess(),level.registryAccess())){
            var ops=access.createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
            var encoded=net.minecraft.world.item.ItemStack.CODEC.encodeStart(ops,savedBook).getOrThrow();
            var restored=net.minecraft.world.item.ItemStack.CODEC.parse(ops,encoded).getOrThrow();
            if(restored.get(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS).getLevel(access.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(savedEnchantment))!=7)
                throw new AssertionError("Generated enchantment was lost during item save/load");
        }
        checks.add("case "+index+": old vanilla levels and generated books survive registry growth and NBT round trips in Overworld/Nexus/server contexts");
    }

    private void release() {
        if (world != null && forced != null) world.level.getChunkSource().updateChunkForced(forced, false);
        forced = null;
    }

    private void finish(MinecraftServer server, String error) {
        finished = true;
        release();
        if (world != null && manager != null) manager.nexus$worlds().remove(world.profile.id());
        try {
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new Gson().toJson(
                    Map.of("status", error.isEmpty() ? "PASS" : "FAIL", "checks", checks, "error", error)));
        } catch (Exception failure) { throw new RuntimeException(failure); }
    }
}
