package dev.govnoshevanie2;

import com.google.gson.Gson;
import dev.govnoshevanie2.terrainprobe.mixin.NetherRoofHoleTerrainProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Console-only regression for deferred Nether roof loading and loaded-only collision checks. */
public final class NetherRoofLoadingProbe implements ModInitializer {
    private static final long OPERATION_LIMIT_NANOS = 5_000_000_000L;
    private static final int MAX_DRAIN_CALLS = 4096;
    private final List<String> checks = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();
    private final Map<ServerLevel, Map<BlockPos, BlockState>> savedBlocks = new LinkedHashMap<>();
    private MinecraftServer server;
    private ServerLevel nether;
    private ServerLevel overworld;
    private LevelChunk roofChunk;
    private Entity collisionBoat;
    private BlockPos shaft;
    private long targetChunkKey;
    private boolean forced, done, loadEventSeen, v4WasFalseInLoadEvent;
    private long loadEventNanos;

    @Override public void onInitialize() {
        ServerChunkEvents.CHUNK_LOAD.register(this::onChunkLoad);
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            try { setup(); } catch (Throwable error) { finish(error); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            if (!done) finish(new AssertionError("server stopped before Nether roof load probe finished"));
        });
    }

    private void onChunkLoad(ServerLevel level, LevelChunk chunk, boolean generated) {
        if (nether == null || level != nether || chunk.getPos().pack() != targetChunkKey) return;
        long start = System.nanoTime();
        loadEventSeen = true;
        v4WasFalseInLoadEvent = !Boolean.TRUE.equals(((AttachmentTarget) chunk)
                .getAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessedV4()));
        loadEventNanos = System.nanoTime() - start;
    }

    private void setup() {
        nether = server.getLevel(Level.NETHER);
        overworld = server.overworld();
        require(nether != null, "Nether level exists");
        require(overworld != null, "Overworld exists");

        long cellX = 1_400L + Math.floorMod(System.nanoTime(), 512L);
        long cellZ = -1_400L;
        for (int attempt = 0; attempt < 64; attempt++) {
            BlockPos candidate = NetherRoofHoles.candidate(nether, cellX + attempt, cellZ);
            int cx = candidate.getX() >> 4, cz = candidate.getZ() >> 4;
            boolean freshNeighborhood = true;
            for (int dx = -1; dx <= 1 && freshNeighborhood; dx++)
                for (int dz = -1; dz <= 1; dz++)
                    if (nether.getChunkSource().getChunkNow(cx + dx, cz + dz) != null) {
                        freshNeighborhood = false;
                        break;
                    }
            if (freshNeighborhood) { shaft = candidate; break; }
        }
        require(shaft != null, "found a fresh roof chunk in the bounded candidate window");
        int cx = shaft.getX() >> 4, cz = shaft.getZ() >> 4;
        targetChunkKey = ChunkPos.pack(cx, cz);
        forced = !nether.getForceLoadedChunks().contains(targetChunkKey);
        if (forced) nether.setChunkForced(cx, cz, true);

        long loadStart = System.nanoTime();
        roofChunk = nether.getChunk(cx, cz);
        long loadElapsed = System.nanoTime() - loadStart;
        require(loadElapsed < OPERATION_LIMIT_NANOS, "fresh Nether chunk load returns within five seconds");
        require(loadEventSeen, "fixture CHUNK_LOAD listener observed its exact target chunk");
        require(loadEventNanos < OPERATION_LIMIT_NANOS, "fixture CHUNK_LOAD listener returns within five seconds");
        require(v4WasFalseInLoadEvent, "v4 bulk terrain marker is false inside CHUNK_LOAD");
        require(roofChunk.getPos().pack() == targetChunkKey, "getChunk returns the event's target chunk");
        AttachmentTarget target = (AttachmentTarget) roofChunk;
        require(!Boolean.TRUE.equals(target.getAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessedV4())),
                "bulk terrain is still pending when getChunk returns");
        check("chunk-load-defers-bulk-roof-work");

        long drainStart = System.nanoTime();
        int calls = 0;
        while (!Boolean.TRUE.equals(target.getAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessedV4()))
                && calls < MAX_DRAIN_CALLS && System.nanoTime() - drainStart < OPERATION_LIMIT_NANOS) {
            NetherRoofHoleTerrainProbeAccess.gv2$processPending(nether);
            calls++;
        }
        require(Boolean.TRUE.equals(target.getAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessedV4())),
                "invoked queue drain completes the target chunk within five seconds");
        require(calls > 0, "probe had to drain deferred roof work");
        check("budgeted-queue-completes-target");

        testMissingNeighborCollision();
        testVanillaCollisionParity();
        finish(null);
    }

    private void testMissingNeighborCollision() {
        // A force ticket also readies neighbors. Find the outer edge of that
        // already loaded neighborhood without requesting any extra chunks.
        LevelChunk edge=null;int[][] neighbors=null;
        int missingDirection = -1;
        outer:for(int radius=0;radius<=8;radius++)for(int dx=-radius;dx<=radius;dx++)for(int dz=-radius;dz<=radius;dz++){
            if(Math.max(Math.abs(dx),Math.abs(dz))!=radius)continue;
            var chunk=nether.getChunkSource().getChunkNow(roofChunk.getPos().x()+dx,roofChunk.getPos().z()+dz);
            if(chunk==null)continue;
            int cx=chunk.getPos().x(),cz=chunk.getPos().z();
            int[][] faces={{cx+1,cz},{cx-1,cz},{cx,cz+1},{cx,cz-1}};
            for(int i=0;i<faces.length;i++)if(nether.getChunkSource().getChunkNow(faces[i][0],faces[i][1])==null){
                edge=chunk;neighbors=faces;missingDirection=i;break outer;
            }
        }
        require(missingDirection >= 0, "at least one face neighbor remains unloaded");
        if (missingDirection < 0) return;
        int minX=edge.getPos().getMinBlockX(),minZ=edge.getPos().getMinBlockZ();
        int[] neighbor = neighbors[missingDirection];
        AABB acrossEdge = switch (missingDirection) {
            case 0 -> new AABB(minX + 15.4, 64.1, minZ + 8.2, minX + 16.2, 64.9, minZ + 8.8);
            case 1 -> new AABB(minX - .2, 64.1, minZ + 8.2, minX + .6, 64.9, minZ + 8.8);
            case 2 -> new AABB(minX + 8.2, 64.1, minZ + 15.4, minX + 8.8, 64.9, minZ + 16.2);
            default -> new AABB(minX + 8.2, 64.1, minZ - .2, minX + 8.8, 64.9, minZ + .6);
        };
        long start = System.nanoTime();
        boolean clear = LoadedCollisionView.isClear(nether, null, acrossEdge);
        long elapsed = System.nanoTime() - start;
        require(!clear, "loaded collision view treats an absent edge neighbor as blocked");
        require(elapsed < 500_000_000L, "missing-neighbor collision check returns within half a second");
        require(nether.getChunkSource().getChunkNow(neighbor[0], neighbor[1]) == null,
                "missing-neighbor collision check does not load the adjacent chunk");
        check("missing-neighbor-is-blocked-without-loading");
    }

    private void testVanillaCollisionParity() {
        int minX = roofChunk.getPos().getMinBlockX(), minZ = roofChunk.getPos().getMinBlockZ();
        BlockPos air = new BlockPos(minX + 4, 64, minZ + 4);
        BlockPos solid = new BlockPos(minX + 5, 64, minZ + 4);
        BlockPos slab = new BlockPos(minX + 6, 64, minZ + 4);
        BlockPos fence = new BlockPos(minX + 7, 64, minZ + 4);
        put(nether, air, Blocks.AIR.defaultBlockState());
        put(nether, solid, Blocks.STONE.defaultBlockState());
        put(nether, slab, Blocks.OAK_SLAB.defaultBlockState());
        put(nether, fence, Blocks.OAK_FENCE.defaultBlockState());

        compare(nether, new AABB(air.getX() + .1, 64.1, air.getZ() + .1,
                air.getX() + .9, 64.9, air.getZ() + .9), "air");
        compare(nether, new AABB(solid.getX() + .1, 64.1, solid.getZ() + .1,
                solid.getX() + .9, 64.9, solid.getZ() + .9), "solid block");
        compare(nether, new AABB(slab.getX() + .1, 64.1, slab.getZ() + .1,
                slab.getX() + .9, 64.4, slab.getZ() + .9), "slab collision shape");
        compare(nether, new AABB(fence.getX() + .1, 64.1, fence.getZ() + .1,
                fence.getX() + .9, 64.9, fence.getZ() + .9), "fence collision shape");

        int spawnX = overworld.getRespawnData().pos().getX() >> 4;
        int spawnZ = overworld.getRespawnData().pos().getZ() >> 4;
        long loadStart = System.nanoTime();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) overworld.getChunk(spawnX + dx, spawnZ + dz);
        require(System.nanoTime() - loadStart < OPERATION_LIMIT_NANOS,
                "bounded 3x3 entity collision fixture loads within five seconds");
        collisionBoat = EntityTypes.OAK_BOAT.create(overworld, EntitySpawnReason.COMMAND);
        require(collisionBoat != null, "native boat collision fixture is available");
        collisionBoat.setNoGravity(true);
        collisionBoat.setPos((spawnX << 4) + 8.5, 200, (spawnZ << 4) + 8.5);
        require(overworld.addFreshEntity(collisionBoat), "native boat collision fixture spawns");
        AABB boatBox = collisionBoat.getBoundingBox();
        compare(overworld, boatBox, "entity collision inside fully loaded 3x3");
        require(!LoadedCollisionView.isClear(overworld,null,boatBox),"native boat actually obstructs the collision query");
        check("vanilla-no-collision-parity-air-solid-slab-fence-entity");
    }

    private void compare(ServerLevel level, AABB box, String label) {
        long start = System.nanoTime();
        boolean loaded = LoadedCollisionView.isClear(level, null, box);
        boolean vanilla = level.noCollision(null, box);
        long elapsed = System.nanoTime() - start;
        require(loaded == vanilla, "loaded collision view matches vanilla for " + label);
        require(elapsed < OPERATION_LIMIT_NANOS, "collision comparison returns within five seconds for " + label);
    }

    private void put(ServerLevel level, BlockPos pos, BlockState state) {
        savedBlocks.computeIfAbsent(level, ignored -> new LinkedHashMap<>())
                .putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, 2|16);
    }

    private void check(String check) { checks.add(check); }

    private void require(boolean valid, String message) {
        if (!valid) failures.add(message);
    }

    private void finish(Throwable failure) {
        if (done) return;
        done = true;
        try {
            if (collisionBoat != null) collisionBoat.discard();
            for (var worldEntry : savedBlocks.entrySet()) for (var entry : worldEntry.getValue().entrySet())
                worldEntry.getKey().setBlock(entry.getKey(), entry.getValue(), 2|16);
            if (forced && shaft != null) nether.setChunkForced(shaft.getX() >> 4, shaft.getZ() >> 4, false);
        } catch (Throwable cleanup) {
            if (failure == null) failure = cleanup; else failure.addSuppressed(cleanup);
        }
        if (failure != null) failures.add(failure.toString());
        var report = Map.of("status", failures.isEmpty() ? "PASS" : "FAIL", "checks", checks, "failures", failures);
        String path = System.getProperty("gv2.edgeReport");
        if (path != null) try { Files.writeString(Path.of(path), new Gson().toJson(report)); }
        catch (Exception writeFailure) { writeFailure.printStackTrace(); }
    }
}
