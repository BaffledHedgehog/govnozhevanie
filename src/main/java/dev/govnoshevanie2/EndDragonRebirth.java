package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.govnoshevanie2.mixin.EnderDragonFightAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.dimension.end.EnderDragonFight;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;

/** A persisted real-time deadline followed by the complete native resurrection ritual. */
public final class EndDragonRebirth {
    static final long DELAY_MILLIS = 120L * 60L * 1000L;
    static final SavedDataType<Deadline> DATA = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(Govnoshevanie2.ID, "end_dragon_rebirth"),
            Deadline::new, Deadline.CODEC, DataFixTypes.LEVEL);

    private EndDragonRebirth() { }

    public static void dragonDefeated(ServerLevel level, EnderDragonFight fight, EnderDragon dragon) {
        if (EndDragonMechanics.isPhantom(dragon) || !dragon.getUUID().equals(fight.dragonUUID())
                || !access(fight).gv2$isDragonKilled()) return;
        Deadline deadline = level.getDataStorage().computeIfAbsent(DATA);
        // A repeated callback for the same victory must not postpone the deadline.
        if (deadline.due == 0) deadline.update(System.currentTimeMillis() + DELAY_MILLIS, false);
    }

    public static boolean keepsArenaActive(ServerLevel level) {
        if (level.getServer().getPlayerList().getPlayerCount() == 0) return false;
        Deadline deadline = level.getDataStorage().get(DATA);
        return deadline != null && deadline.automatic;
    }

    static void tick(ServerLevel level, long nowMillis) {
        EnderDragonFight fight = level.getDragonFight();
        if (fight == null) return;
        var access = access(fight);
        Deadline deadline = level.getDataStorage().get(DATA);
        if (!access.gv2$isDragonKilled()) {
            if (deadline != null) deadline.update(0, false);
            return;
        }
        // Adopt an already defeated arena on upgrade without creating a boss in a fresh End.
        if (deadline == null || deadline.due == 0) {
            if (!fight.hasPreviouslyKilledDragon()) return;
            deadline = level.getDataStorage().computeIfAbsent(DATA);
            deadline.update(nowMillis + DELAY_MILLIS, false);
        }
        // DRAGON tickets load the arena, but do not by themselves prevent the native
        // 300-tick empty-dimension entity pause halfway through the resurrection ritual.
        if (deadline.automatic && level.getServer().getPlayerList().getPlayerCount() > 0)
            level.resetEmptyTime();
        // A manually started ritual takes precedence and is never duplicated or restarted.
        if (access.gv2$getRespawnStage() != null || nowMillis < deadline.due
                || level.getServer().getPlayerList().getPlayerCount() == 0) return;
        deadline.update(deadline.due, true);
        // The native fight tick acquires its normal DRAGON ticket. Never synchronously generate chunks here.
        if (access.gv2$needsStateScanning() || !access.gv2$isArenaLoaded()) return;
        BlockPos portal = access.gv2$getExitPortalLocation();
        if (portal == null) return;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos pos = portal.above().relative(side, 3);
            if (!level.getEntitiesOfClass(EndCrystal.class, new AABB(pos)).isEmpty()) continue;
            EndCrystal crystal = EntityTypes.END_CRYSTAL.create(level, EntitySpawnReason.STRUCTURE);
            if (crystal == null) return;
            crystal.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            crystal.setShowBottom(false);
            if (!level.addFreshEntity(crystal)) return;
        }
        fight.tryRespawn();
    }

    private static EnderDragonFightAccessor access(EnderDragonFight fight) {
        return (EnderDragonFightAccessor) (Object) fight;
    }

    static final class Deadline extends SavedData {
        static final Codec<Deadline> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.LONG.optionalFieldOf("due_millis", 0L).forGetter(data -> data.due),
                Codec.BOOL.optionalFieldOf("automatic", false).forGetter(data -> data.automatic)
        ).apply(instance, Deadline::new));
        long due;
        boolean automatic;
        Deadline() { }
        Deadline(long due, boolean automatic) { this.due = due; this.automatic = automatic; }
        void update(long due, boolean automatic) {
            if (this.due == due && this.automatic == automatic) return;
            this.due = due;
            this.automatic = automatic;
            setDirty();
        }
    }
}
