package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.end.EnderDragonFight;
import net.minecraft.world.level.levelgen.feature.EndSpikeFeature;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import dev.govnoshevanie2.mixin.EnderDragonFightAccessor;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Recovery for the ten native obsidian-spike crystals and End podium. */
public final class EndFightRecovery {
    private static final long RESPAWN_DELAY = 20L * 20L;
    private static final SavedDataType<PendingCrystals> DATA_TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(Govnoshevanie2.ID, "end_fight_crystals"),
            PendingCrystals::new,
            PendingCrystals.CODEC,
            DataFixTypes.LEVEL);

    private EndFightRecovery() { }

    public static void initialize() {
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            if (level.dimension().equals(Level.END)) {
                tick(level);
                EndDragonRebirth.tick(level, System.currentTimeMillis());
            }
        });
    }

    /** Called before the native fight callback removes a crystal. */
    public static void recordDestroyed(ServerLevel level, EndCrystal crystal) {
        EnderDragonFight fight = level.getDragonFight();
        if (!fightCanRecoverCrystals(level, fight)) return;

        BlockPos pos = BlockPos.containing(crystal.getX(), crystal.getY(), crystal.getZ());
        boolean isSpikeCrystal = false;
        for (EndSpikeFeature.EndSpike spike : EndSpikeFeature.getSpikesForLevel(level)) {
            if (pos.getX() == spike.getCenterX() && pos.getZ() == spike.getCenterZ()
                    && pos.getY() == spike.getHeight() + 1) {
                isSpikeCrystal = true;
                break;
            }
        }
        if (!isSpikeCrystal) return;

        PendingCrystals pending = level.getDataStorage().computeIfAbsent(DATA_TYPE);
        pending.schedule(pos.asLong(), level.getGameTime() + RESPAWN_DELAY);
    }

    /** Clears respawns synchronously when the native fight records a real victory. */
    public static void dragonDefeated(ServerLevel level, EnderDragonFight fight) {
        if (!accessor(fight).gv2$isDragonKilled()) return;
        PendingCrystals pending = level.getDataStorage().get(DATA_TYPE);
        if (pending != null) pending.clear();
    }

    public static void maintain(ServerLevel level, EnderDragonFight fight, BlockPos portalPos) {
        if (fight == null) return;
        if (accessor(fight).gv2$needsStateScanning()) return;
        if (portalPos == null) {
            accessor(fight).gv2$spawnExitPortal(true);
            return;
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (dx == 0 && dz == 0 || dx * dx + dz * dz > 6) continue;
                BlockPos portalCell = portalPos.offset(dx, 0, dz);
                if (!level.hasChunkAt(portalCell)) return;
                if (!level.getBlockState(portalCell).is(Blocks.END_PORTAL)) {
                    accessor(fight).gv2$spawnExitPortal(true);
                    return;
                }
            }
        }
    }

    private static void tick(ServerLevel level) {
        EnderDragonFight fight = level.getDragonFight();
        if (fight != null) maintain(level, fight, accessor(fight).gv2$getExitPortalLocation());
        PendingCrystals pending = level.getDataStorage().get(DATA_TYPE);
        if (pending != null && pending.isEmpty()) pending = null;
        if (fight != null && accessor(fight).gv2$isDragonKilled()) {
            if (pending != null) pending.clear();
            return;
        }
        if (!fightCanRecoverCrystals(level, fight) || pending == null) return;

        long now = level.getGameTime();
        var iter = pending.entries.entrySet().iterator();
        boolean changed = false;
        while (iter.hasNext()) {
            Map.Entry<Long, Long> entry = iter.next();
            BlockPos pos = BlockPos.of(entry.getKey());
            if (!level.hasChunkAt(pos)) continue;
            if (!level.getEntities(EntityTypeTest.forClass(EndCrystal.class), new AABB(pos).inflate(0.5), crystal -> true).isEmpty()) {
                iter.remove();
                changed = true;
                continue;
            }
            if (now < entry.getValue()) continue;

            EndCrystal crystal = EntityTypes.END_CRYSTAL.create(level, EntitySpawnReason.STRUCTURE);
            if (crystal == null) continue;
            crystal.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            crystal.setShowBottom(true);
            if (level.addFreshEntity(crystal)) {
                iter.remove();
                changed = true;
            }
        }
        if (changed) pending.setDirty();
    }

    private static boolean fightCanRecoverCrystals(ServerLevel level, EnderDragonFight fight) {
        if (fight == null || accessor(fight).gv2$isDragonKilled()) return false;
        if (fight.dragonUUID() == null) return true;
        return isRealBossPresentOrUnloaded(level, fight);
    }

    private static boolean isRealBossPresentOrUnloaded(ServerLevel level, EnderDragonFight fight) {
        if (fight == null || fight.dragonUUID() == null) return false;
        Entity dragonEntity = level.getEntity(fight.dragonUUID());
        if (dragonEntity == null) return true;
        return dragonEntity instanceof EnderDragon dragon && !EndDragonMechanics.isPhantom(dragon);
    }

    private static EnderDragonFightAccessor accessor(EnderDragonFight fight) {
        return (EnderDragonFightAccessor) (Object) fight;
    }

    public static List<EnderDragon> nonPhantomCandidates(List<? extends EnderDragon> dragons) {
        List<EnderDragon> result = new ArrayList<>(dragons.size());
        for (EnderDragon dragon : dragons) {
            if (!EndDragonMechanics.isPhantom(dragon)) result.add(dragon);
        }
        return result;
    }

    private record Pending(long pos, long due) {
        private static final Codec<Pending> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.LONG.fieldOf("pos").forGetter(Pending::pos),
                Codec.LONG.fieldOf("due").forGetter(Pending::due)
        ).apply(instance, Pending::new));
    }

    private static final class PendingCrystals extends SavedData {
        private static final Codec<PendingCrystals> CODEC = Pending.CODEC.listOf()
                .xmap(PendingCrystals::new, data -> data.entries.entrySet().stream()
                        .map(entry -> new Pending(entry.getKey(), entry.getValue())).toList());
        private final Map<Long, Long> entries = new HashMap<>();

        private PendingCrystals() { }
        private PendingCrystals(List<Pending> pending) {
            for (Pending entry : pending) entries.put(entry.pos(), entry.due());
        }
        private void schedule(long pos, long due) {
            Long previous = entries.put(pos, due);
            if (previous == null || previous != due) setDirty();
        }
        private void clear() {
            if (!entries.isEmpty()) {
                entries.clear();
                setDirty();
            }
        }
        private boolean isEmpty() { return entries.isEmpty(); }
    }
}
