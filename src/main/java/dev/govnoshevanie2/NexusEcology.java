package dev.govnoshevanie2;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;

/** Player-local Nexus spawner, using already-loaded chunks and bounded entity budgets. */
public final class NexusEcology {
    private static final String ECOLOGY_TAG_PREFIX = "gv2_nexus_ecology_";
    private static final int TICK_INTERVAL = NexusEcologyRules.TICK_INTERVAL;
    private static final int MAX_WORLD_MOBS = NexusEcologyRules.MAX_WORLD_MOBS;
    private static final int MAX_LOCAL_MOBS = NexusEcologyRules.MAX_LOCAL_MOBS;
    private static final int MAX_SPAWNS_PER_INTERVAL = NexusEcologyRules.MAX_SPAWNS_PER_INTERVAL;
    private static final int POSITION_ATTEMPTS = NexusEcologyRules.POSITION_ATTEMPTS;
    private static final double SPAWN_MIN_RADIUS = 18.0;
    private static final double SPAWN_MAX_RADIUS = 36.0;
    private static final double COUNT_RADIUS = 72.0;

    private NexusEcology() {}

    public static void initialize() {
        ServerTickEvents.END_LEVEL_TICK.register(NexusEcology::tick);
    }

    static void tick(ServerLevel level) {
        NexusProfile profile = NexusWorlds.profile(level);
        if (profile == null || !level.getGameRules().get(GameRules.SPAWN_MOBS)
                || level.getDifficulty() == Difficulty.PEACEFUL
                || Math.floorMod(level.getServer().getTickCount() + profile.id(), TICK_INTERVAL) != 0) return;
        var players = level.players().stream().filter(NexusEcology::eligible).toList();
        if (players.isEmpty()) return;
        var pool = definitions(level, profile);
        if (pool.isEmpty()) return;
        // This cap is the active loaded area around online players; never enumerate/load every world chunk.
        int worldCount = countWorldEcology(level, players);
        if (worldCount >= MAX_WORLD_MOBS) return;
        int spawned = 0;
        int start = Math.floorMod((int)Math.floorDiv(level.getServer().getTickCount(), TICK_INTERVAL), players.size());
        for (int offset = 0; offset < players.size() && spawned < MAX_SPAWNS_PER_INTERVAL; offset++) {
            ServerPlayer player = players.get((start + offset) % players.size());
            int localCount = countNearbyEcology(level, player, COUNT_RADIUS);
            if (localCount >= MAX_LOCAL_MOBS) continue;
            int currentWorldCount=worldCount;
            var candidatePool = pool.stream().filter(definition -> NexusEcologyRules.withinCaps(
                    currentWorldCount, localCount, countNearbyVariant(level, player, definition.id(), 80.0),
                    definition.id().toString())).toList();
            if (candidatePool.isEmpty()) continue;
            var definition = candidatePool.get(level.getRandom().nextInt(candidatePool.size()));
            if (spawnNear(level, profile, player, definition)) { spawned++; worldCount++; }
        }
    }

    private static boolean eligible(ServerPlayer player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.isCreative();
    }

    private static List<MobSummons.Definition> definitions(ServerLevel level, NexusProfile profile) {
        var catalog = MobSummons.catalog();
        var byId = new LinkedHashMap<Identifier, MobSummons.Definition>();
        var baseIds = new ArrayList<Identifier>();
        for (var definition : catalog) {
            Identifier id = definition.id();
            byId.put(id, definition);
            if (!id.equals(Identifier.fromNamespaceAndPath("gv2", "player_corpse"))
                    && !id.equals(NexusSpecialMobs.slotId(1)) && !id.equals(NexusSpecialMobs.slotId(2)))
                baseIds.add(id);
        }
        var selected = new ArrayList<>(NexusEcologyRules.selectIds(profile.seed(),
                baseIds.stream().map(Identifier::toString).toList()).stream().map(Identifier::parse).toList());
        selected.add(NexusSpecialMobs.slotId(1));
        if (NexusSpecialMobs.slotAvailable(profile, 2)) selected.add(NexusSpecialMobs.slotId(2));
        return selected.stream().map(byId::get).filter(java.util.Objects::nonNull)
                .filter(definition -> definition.type(level) != null)
                .toList();
    }

    private static boolean spawnNear(ServerLevel level, NexusProfile profile, ServerPlayer player,
                                     MobSummons.Definition definition) {
        var random = level.getRandom();
        int slot = definition.id().equals(NexusSpecialMobs.slotId(1)) ? 1
                : definition.id().equals(NexusSpecialMobs.slotId(2)) ? 2 : 0;
        float scale = slot == 0 ? 1.0F : (float) NexusSpecialMobs.multipliers(profile.seed(), slot).scale();
        if (definition.id().equals(Identifier.fromNamespaceAndPath("gv2", "hell_tower"))) scale = Math.max(scale, 1.5F);
        EntityDimensions dimensions = definition.type(level).getDimensions().scale(scale);

        for (int attempt = 0; attempt < POSITION_ATTEMPTS; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = SPAWN_MIN_RADIUS + random.nextDouble() * (SPAWN_MAX_RADIUS - SPAWN_MIN_RADIUS);
            int x = (int) Math.floor(player.getX() + Math.cos(angle) * radius);
            int z = (int) Math.floor(player.getZ() + Math.sin(angle) * radius);
            int y = net.minecraft.util.Mth.floor(player.getY()) + random.nextInt(-6, 7);
            if (y <= level.getMinY() || y >= level.getMaxY() - dimensions.height()) continue;
            Vec3 position = new Vec3(x + .5, y, z + .5);
            AABB box = dimensions.makeBoundingBox(position.x, position.y, position.z);
            if (box.intersects(player.getBoundingBox()) || !LoadedCollisionView.isClear(level, null, box)) continue;

            CompoundTag data = new CompoundTag();
            ListTag tags = data.getListOrEmpty("Tags");
            tags.add(StringTag.valueOf(ECOLOGY_TAG_PREFIX + definition.id().getPath()));
            data.put("Tags", tags);
            try {
                Entity spawned = MobSummons.summon(level, definition.id(), position, data);
                if (!(spawned instanceof Mob)) {
                    spawned.discard();
                    return false;
                }
                return true;
            } catch (CommandSyntaxException ignored) {
                // Native summon rejected an invalid position/registry state. The bounded attempt ends here.
                return false;
            }
        }
        return false;
    }

    private static int countWorldEcology(ServerLevel level, List<ServerPlayer> players) {
        var seen = new HashSet<Integer>();
        for (ServerPlayer player : players) {
            AABB area = AABB.ofSize(player.position(), COUNT_RADIUS * 2, COUNT_RADIUS * 2, COUNT_RADIUS * 2);
            for (Entity entity : level.getEntities(null, area)) {
                if (entity instanceof Mob && hasEcologyTag(entity)) {
                    seen.add(entity.getId());
                    if (seen.size() >= MAX_WORLD_MOBS) return MAX_WORLD_MOBS;
                }
            }
        }
        return seen.size();
    }

    private static int countNearbyEcology(ServerLevel level, ServerPlayer player, double radius) {
        return (int) level.getEntities(null,
                AABB.ofSize(player.position(), radius * 2, radius * 2, radius * 2)).stream()
                .filter(entity -> entity instanceof Mob && hasEcologyTag(entity)).count();
    }

    private static int countNearbyVariant(ServerLevel level, ServerPlayer player, Identifier id, double radius) {
        String marker = ECOLOGY_TAG_PREFIX + id.getPath();
        return (int) level.getEntities(null,
                AABB.ofSize(player.position(), radius * 2, radius * 2, radius * 2)).stream()
                .filter(entity -> entity instanceof Mob && entity.entityTags().contains(marker)).count();
    }

    private static boolean hasEcologyTag(Entity entity) {
        return entity.entityTags().stream().anyMatch(tag -> tag.startsWith(ECOLOGY_TAG_PREFIX));
    }

}
