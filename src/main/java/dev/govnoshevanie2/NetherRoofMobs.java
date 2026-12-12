package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Bounded, player-local natural spawns above the Nether roof. */
public final class NetherRoofMobs {
    private static final int ATTEMPT_INTERVAL = 20;
    private static final int TOTAL_MONSTER_CAP = 70;
    private static final double MIN_PLAYER_DISTANCE = 24.0;
    private static final double MIN_RADIUS = 24.0;
    private static final double MAX_RADIUS = 64.0;
    private static final double LOCAL_RADIUS = 64.0;
    private static final int POSITION_ATTEMPTS = 8;

    private NetherRoofMobs() {}

    public static void initialize() {
        ServerTickEvents.END_LEVEL_TICK.register(NetherRoofMobs::tick);
    }

    static void tick(ServerLevel level) {
        if (level.dimension() != Level.NETHER || level.getGameTime() % ATTEMPT_INTERVAL != 0
                || !level.getGameRules().get(GameRules.SPAWN_MOBS)
                || level.getDifficulty() == Difficulty.PEACEFUL) return;
        if (level.players().stream().noneMatch(NetherRoofMobs::eligible)) return;

        int monsterCount = countLoadedMonsters(level);
        if (monsterCount >= TOTAL_MONSTER_CAP) return;
        for (ServerPlayer player : level.players()) {
            if (!eligible(player)) continue;
            Counts counts = countNearbyVariants(level, player);
            SpawnKind kind = chooseKind(level, counts);
            if (kind == null) continue;
            Mob mob = spawn(level, player, kind);
            if (mob != null && level.addFreshEntity(mob)) monsterCount++;
            if (monsterCount >= TOTAL_MONSTER_CAP) return;
        }
    }

    private static boolean eligible(ServerPlayer player) {
        // Creative players affect natural spawning too, even though mobs cannot
        // select them as hostile targets. Spectators remain excluded.
        return player != null && player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && player.level().dimension() == Level.NETHER
                && Math.max(player.getY(), player.getRootVehicle().getY()) >= 128.0;
    }

    private static int countLoadedMonsters(ServerLevel level) {
        // Underground Nether mobs must not consume every roof spawning slot.
        var seen = new it.unimi.dsi.fastutil.ints.IntOpenHashSet();
        for (var player : level.players()) {
            if (!eligible(player)) continue;
            var area = new AABB(player.getX() - 128, 128, player.getZ() - 128,
                    player.getX() + 128, level.getMaxY(), player.getZ() + 128);
            for (Entity entity : level.getEntities(null, area)) {
                if (entity.isAlive() && entity.getY() >= 128 && entity instanceof Mob
                        && entity.getType().getCategory() == net.minecraft.world.entity.MobCategory.MONSTER) seen.add(entity.getId());
                if (seen.size() >= TOTAL_MONSTER_CAP) return TOTAL_MONSTER_CAP;
            }
        }
        return seen.size();
    }

    private static Counts countNearbyVariants(ServerLevel level, ServerPlayer player) {
        AABB area = AABB.ofSize(player.position(), LOCAL_RADIUS * 2, LOCAL_RADIUS * 2, LOCAL_RADIUS * 2);
        int pigs = 0, invermen = 0, darksts = 0, towers = 0;
        for (Entity entity : level.getEntities(null, area)) {
            if (!entity.isAlive()) continue;
            if (BedrockZombifiedPiglin.isBedrock(entity)) pigs++;
            else if (Inverman.isInverman(entity)) invermen++;
            else if (Darkst.isDarkst(entity)) darksts++;
            else if (HellTower.isTower(entity)) towers++;
        }
        return new Counts(pigs, invermen, darksts, towers);
    }

    private static SpawnKind chooseKind(ServerLevel level, Counts counts) {
        int weight = (counts.pigs < 8 ? 4 : 0) + (counts.invermen < 3 ? 2 : 0)
                + (counts.darksts < 2 ? 1 : 0) + (counts.towers < 1 ? 1 : 0);
        if (weight == 0) return null;
        int choice = level.getRandom().nextInt(weight);
        if (counts.pigs < 8) {
            if (choice < 4) return SpawnKind.PIGLIN;
            choice -= 4;
        }
        if (counts.invermen < 3) {
            if (choice < 2) return SpawnKind.INVERMAN;
            choice -= 2;
        }
        if (counts.darksts < 2) {
            if (choice < 1) return SpawnKind.DARKST;
            choice--;
        }
        return counts.towers < 1 ? SpawnKind.TOWER : null;
    }

    private static Mob spawn(ServerLevel level, ServerPlayer owner, SpawnKind kind) {
        if (kind == SpawnKind.DARKST) return spawnDarkstNearSpike(level, owner);
        for (int attempt = 0; attempt < POSITION_ATTEMPTS; attempt++) {
            double angle = level.getRandom().nextDouble() * (Math.PI * 2.0);
            double radius = MIN_RADIUS + level.getRandom().nextDouble() * (MAX_RADIUS - MIN_RADIUS);
            double x = owner.getX() + Math.cos(angle) * radius;
            double z = owner.getZ() + Math.sin(angle) * radius;
            BlockPos feet = surface(level, (int)Math.floor(x), (int)Math.floor(z));
            if (feet == null) continue;
            Vec3 point = new Vec3(x, feet.getY(), z);
            if (owner.position().distanceToSqr(point) > MAX_RADIUS * MAX_RADIUS) continue;
            if (nearAnyPlayer(level, point)) continue;
            if (!maySpawnAt(level, kind, BlockPos.containing(point))) continue;

            Mob mob = create(level, kind);
            if (mob == null) continue;
            mob.setPos(x, feet.getY(), z);
            if (!chunksLoaded(level, mob.getBoundingBox())
                    || !level.noCollision(mob, mob.getBoundingBox())) continue;

            BlockPos pos = mob.blockPosition();
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(pos), EntitySpawnReason.NATURAL, null);
            switch (kind) {
                case PIGLIN -> BedrockZombifiedPiglin.markNatural((ZombifiedPiglin) mob);
                case INVERMAN -> Inverman.markNatural((Enderman) mob);
                case DARKST -> Darkst.markNatural((Ghast) mob);
                case TOWER -> HellTower.markNatural((net.minecraft.world.entity.monster.Blaze) mob);
            }
            return mob;
        }
        return null;
    }

    /** Darksts use deterministic spike-adjacent air positions, not random roof floor samples. */
    static Mob spawnDarkstNearSpike(ServerLevel level, ServerPlayer owner) {
        int baseCellX = Math.floorDiv((int)Math.floor(owner.getX()), 256);
        int baseCellZ = Math.floorDiv((int)Math.floor(owner.getZ()), 256);
        var candidates = new java.util.ArrayList<BlockPos>();
        for (int cx = baseCellX - 1; cx <= baseCellX + 1; cx++) for (int cz = baseCellZ - 1; cz <= baseCellZ + 1; cz++) {
            var spike = NetherRoofTerrainRules.spikeAtCell(level.getSeed(), cx, cz, level.getMaxY());
            if (spike == null) continue;
            for (int i = 0; i < 12; i++) {
                double angle = level.getRandom().nextDouble() * Math.PI * 2.0;
                double radius = spike.radius() + 3.0 + level.getRandom().nextDouble() * 5.0;
                int x = spike.x() + (int)Math.round(Math.cos(angle) * radius);
                int z = spike.z() + (int)Math.round(Math.sin(angle) * radius);
                if (Math.abs(x + .5 - owner.getX()) > MAX_RADIUS || Math.abs(z + .5 - owner.getZ()) > MAX_RADIUS) continue;
                int sideX=spike.x()+(int)Math.round(Math.cos(angle)*spike.radius()*.65);
                int sideZ=spike.z()+(int)Math.round(Math.sin(angle)*spike.radius()*.65);
                int top = NetherRoofTerrainRules.surfaceY(level.getSeed(), sideX, sideZ, level.getMaxY());
                int y = Math.max(144, Math.min(level.getMaxY() - 6, top - 3 + level.getRandom().nextInt(7)));
                candidates.add(new BlockPos(x, y, z));
            }
        }
        java.util.Collections.shuffle(candidates, new java.util.Random(level.getRandom().nextLong()));
        for (BlockPos pos : candidates) {
            Vec3 point = Vec3.atBottomCenterOf(pos);
            if (owner.position().distanceToSqr(point) > MAX_RADIUS * MAX_RADIUS || nearAnyPlayer(level, point)
                    || !nearNaturalSpikeBedrock(level, pos) || !maySpawnAt(level, SpawnKind.DARKST, pos)) continue;
            Mob mob = create(level, SpawnKind.DARKST);
            if (mob == null) continue;
            mob.setPos(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
            if (!chunksLoaded(level, mob.getBoundingBox()) || !level.noCollision(mob, mob.getBoundingBox())) continue;
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(pos), EntitySpawnReason.NATURAL, null);
            Darkst.markNatural((Ghast)mob);
            return mob;
        }
        return null;
    }

    /** Accept only generated spike bedrock within ten blocks; edited flat roofs fail the seed geometry check. */
    static boolean nearNaturalSpikeBedrock(ServerLevel level, BlockPos pos) {
        int cellX = Math.floorDiv(pos.getX(), 256), cellZ = Math.floorDiv(pos.getZ(), 256);
        for (int cx = cellX - 1; cx <= cellX + 1; cx++) for (int cz = cellZ - 1; cz <= cellZ + 1; cz++) {
            var spike = NetherRoofTerrainRules.spikeAtCell(level.getSeed(), cx, cz, level.getMaxY());
            if (spike == null) continue;
            for (int dx = -spike.radius(); dx <= spike.radius(); dx++) for (int dz = -spike.radius(); dz <= spike.radius(); dz++) {
                int x = spike.x() + dx, z = spike.z() + dz;
                if ((long)dx * dx + (long)dz * dz > (long)spike.radius() * spike.radius()) continue;
                int y = NetherRoofTerrainRules.surfaceY(level.getSeed(), x, z, level.getMaxY());
                var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk == null || !chunk.getBlockState(new BlockPos(x, y, z)).is(Blocks.BEDROCK)) continue;
                double px = x + .5 - (pos.getX() + .5), py = y + 1.0 - pos.getY(), pz = z + .5 - (pos.getZ() + .5);
                if (px * px + py * py + pz * pz <= 100.0) return true;
            }
        }
        return false;
    }

    private static Mob create(ServerLevel level, SpawnKind kind) {
        return switch (kind) {
            case PIGLIN -> EntityTypes.ZOMBIFIED_PIGLIN.create(level, EntitySpawnReason.NATURAL);
            case INVERMAN -> EntityTypes.ENDERMAN.create(level, EntitySpawnReason.NATURAL);
            case DARKST -> EntityTypes.GHAST.create(level, EntitySpawnReason.NATURAL);
            case TOWER -> EntityTypes.BLAZE.create(level, EntitySpawnReason.NATURAL);
        };
    }

    private static boolean nearAnyPlayer(ServerLevel level, Vec3 point) {
        double limit = MIN_PLAYER_DISTANCE * MIN_PLAYER_DISTANCE;
        for (ServerPlayer player : level.players())
            if (player.position().distanceToSqr(point) < limit) return true;
        return false;
    }

    private static boolean chunksLoaded(ServerLevel level, AABB bounds) {
        int minX = ((int) Math.floor(bounds.minX)) >> 4;
        int maxX = ((int) Math.floor(bounds.maxX)) >> 4;
        int minZ = ((int) Math.floor(bounds.minZ)) >> 4;
        int maxZ = ((int) Math.floor(bounds.maxZ)) >> 4;
        for (int x = minX; x <= maxX; x++)
            for (int z = minZ; z <= maxZ; z++)
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
        return true;
    }

    static BlockPos surface(ServerLevel level, int x, int z) {
        var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return null;
        int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
        return y >= 128 && y < level.getMaxY() ? new BlockPos(x, y, z) : null;
    }

    static boolean maySpawnAt(ServerLevel level, SpawnKind kind, BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null || pos.getY() < 128 || pos.getY() >= level.getMaxY()
                || (kind != SpawnKind.DARKST && !chunk.getBlockState(pos.below()).is(Blocks.BEDROCK))
                || !chunk.getBlockState(pos).isAir()
                || !chunk.getBlockState(pos).getFluidState().isEmpty()
                || Math.max(level.getBrightness(LightLayer.BLOCK, pos), level.getBrightness(LightLayer.SKY, pos)) > 3)
            return false;
        return switch (kind) {
            case INVERMAN -> level.getBiome(new BlockPos(pos.getX(), 120, pos.getZ()))
                    .is(net.minecraft.world.level.biome.Biomes.WARPED_FOREST);
            case TOWER -> overFortress(level, pos);
            case DARKST -> nearNaturalSpikeBedrock(level, pos);
            default -> true;
        };
    }

    /** Structure references and starts from loaded chunks only; spawning never generates a chunk. */
    static boolean overFortress(ServerLevel level, BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return false;
        var fortress = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.STRUCTURE)
                .getOrThrow(net.minecraft.world.level.levelgen.structure.BuiltinStructures.FORTRESS).value();
        var local = chunk.getStartForStructure(fortress);
        if (above(local, pos)) return true;
        for (long reference : chunk.getReferencesForStructure(fortress)) {
            var startChunk = level.getChunkSource().getChunkNow(net.minecraft.world.level.ChunkPos.getX(reference),
                    net.minecraft.world.level.ChunkPos.getZ(reference));
            if (startChunk != null && above(startChunk.getStartForStructure(fortress), pos)) return true;
        }
        return false;
    }

    private static boolean above(net.minecraft.world.level.levelgen.structure.StructureStart start, BlockPos pos) {
        if (start == null || !start.isValid()) return false;
        for (var piece : start.getPieces()) {
            var box = piece.getBoundingBox();
            if (pos.getX() >= box.minX() && pos.getX() <= box.maxX()
                    && pos.getZ() >= box.minZ() && pos.getZ() <= box.maxZ()) return true;
        }
        return false;
    }

    public static boolean isRoofMob(Entity entity) {
        return BedrockZombifiedPiglin.isBedrock(entity) || Darkst.isDarkst(entity)
                || Inverman.isInverman(entity) || HellTower.isTower(entity);
    }

    /** A translated entity type name without populating the client's nametag. */
    public static net.minecraft.network.chat.Component defaultName(Entity entity) {
        String key = BedrockZombifiedPiglin.isBedrock(entity) ? "entity.govnoshevanie2.bedrock_zombified_piglin"
                : Darkst.isDarkst(entity) ? "entity.govnoshevanie2.darkst"
                : Inverman.isInverman(entity) ? "entity.govnoshevanie2.inverman"
                : HellTower.isTower(entity) ? "entity.govnoshevanie2.hell_tower" : null;
        return key == null ? null : net.minecraft.network.chat.Component.translatable(key);
    }

    /** Migrate automatic names from earlier saves; genuine player names stay native. */
    static void clearGeneratedName(Entity entity) {
        var old = entity.getCustomName();
        var expected = defaultName(entity);
        if (old != null && expected != null && old.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents text
                && expected.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents type
                && text.getKey().equals(type.getKey())) {
            entity.setCustomName(null);
            entity.setCustomNameVisible(false);
        }
    }

    enum SpawnKind { PIGLIN, INVERMAN, DARKST, TOWER }
    private record Counts(int pigs, int invermen, int darksts, int towers) {}
}
