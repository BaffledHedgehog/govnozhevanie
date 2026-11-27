package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.EntityFlagsAccess;
import eu.pb4.polymer.core.api.entity.PolymerEntityUtils;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.TeamColor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Recipient-only projection. Work is bounded and runs only while this spyglass is in use. */
public final class TelescopeVision {
    private static final int ORE_RANGE = 96, MAX_MOBS = 128, MAX_ORES = 2048;
    private static final double COS = Math.cos(Math.toRadians(20));
    private static final ConcurrentHashMap<ServerPlayer, Session> ACTIVE = new ConcurrentHashMap<>();
    private static BlockState reactingOre;

    private static final class Session {
        final ServerPlayer player;
        final ServerLevel level;
        final PlayerTeam team = new PlayerTeam(new Scoreboard(), "gv2_scope");
        final ElementHolder holder = new ElementHolder();
        Int2ObjectOpenHashMap<Mob> mobs = new Int2ObjectOpenHashMap<>(), spareMobs = new Int2ObjectOpenHashMap<>();
        final ArrayList<Mob> candidates = new ArrayList<>();
        LongOpenHashSet ores = new LongOpenHashSet(), scratch = new LongOpenHashSet();
        final LongOpenHashSet dirty = new LongOpenHashSet();
        volatile Set<Integer> ids = Set.of();
        volatile boolean refresh;
        volatile boolean refreshMobs;
        Vec3 anchor;
        Session(ServerPlayer player) {
            this.player = player;
            level = player.level();
            anchor = player.getEyePosition();
            team.setColor(Optional.of(TeamColor.LIGHT_PURPLE));
            var control = new ItemStack(Content.SCOPE_CONTROL);
            control.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(),List.of(),List.of(),List.of(0x11E9C7)));
            var display = new ItemDisplayElement(control);
            display.setItemDisplayContext(ItemDisplayContext.NONE);
            display.setGlowing(true);
            display.setGlowColorOverride(0x11E9C7);
            display.setDisplaySize(0, 0);
            display.setViewRange(8);
            holder.addElement(display);
            new ManualAttachment(holder, level, () -> anchor);
        }
    }

    private TelescopeVision() {}

    public static void initialize() {
        // Send a Polymer source state, so the allocated vanilla note state is mapped exactly once.
        reactingOre = Content.ORE.defaultBlockState().setValue(TexturedBlock.REACTING, true);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (var session : ACTIVE.values()) {
                var p = session.player;
                if (!p.isAlive() || p.isRemoved() || p.level() != session.level || !p.isUsingItem()
                        || !p.getUseItem().is(Content.REACTING_SPYGLASS)) stop(p, true);
                else if ((server.getTickCount() & 3) == 0) scan(session);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> stop(handler.player, false));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (var player : ACTIVE.keySet()) stop(player, false);
        });
    }

    public static void start(ServerPlayer player) {
        stop(player, true);
        var session = new Session(player);
        ACTIVE.put(player, session);
        player.connection.send(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(session.team, true));
        session.holder.startWatching(player);
        scan(session);
    }

    public static void stop(ServerPlayer player, boolean send) {
        var session = ACTIVE.remove(player);
        if (session == null) return;
        if (send) {
            player.connection.send(ClientboundSetPlayerTeamPacket.createRemovePacket(session.team));
            for (var mob : session.mobs.values()) {
                restoreTeam(player, mob);
                sendFlags(player, mob);
            }
            if (player.level() == session.level) for (long packed : session.ores) sendBlock(session, packed, false);
        }
        session.holder.destroy();
    }

    public static boolean isTarget(ServerPlayer player, Entity entity) {
        var session = ACTIVE.get(player);
        return session != null && session.ids.contains(entity.getId());
    }

    public static byte visibleFlags(byte flags) { return (byte)((flags & ~0x20) | 0x40); }

    private static void sendFlags(ServerPlayer player, Mob mob) {
        var accessor = EntityFlagsAccess.govnoshevanie2$flags();
        byte flags = mob.getEntityData().get(accessor);
        if (isTarget(player, mob)) flags = visibleFlags(flags);
        var packet = new ClientboundSetEntityDataPacket(mob.getId(), List.of(SynchedEntityData.DataValue.create(accessor, flags)));
        PolymerEntityUtils.setEntityContext(packet, mob);
        player.connection.send(packet);
    }

    private static void restoreTeam(ServerPlayer player, Mob mob) {
        if (mob.getTeam() instanceof PlayerTeam team) player.connection.send(
                ClientboundSetPlayerTeamPacket.createPlayerPacket(team, mob.getStringUUID(), ClientboundSetPlayerTeamPacket.Action.ADD));
    }

    private static double mobRange(ServerPlayer player) {
        // Entity tracking is capped by the recipient's chunk tracking view. The client's
        // entity-distance slider does not arrive as a separate server-side setting.
        if (player.getChunkTrackingView() instanceof net.minecraft.server.level.ChunkTrackingView.Positioned view)
            return (view.viewDistance() + 1) * 16;
        return Math.min(player.requestedViewDistance(), player.level().getServer().getPlayerList().getViewDistance()) * 16;
    }

    private static boolean inCone(Vec3 eye, Vec3 look, double x, double y, double z, double radius, double range) {
        double dx = x-eye.x, dy = y-eye.y, dz = z-eye.z;
        double distance = Math.sqrt(dx*dx + dy*dy + dz*dz);
        return distance <= range + radius && dx*look.x + dy*look.y + dz*look.z >= COS*distance-radius;
    }

    private static void scan(Session session) {
        var player = session.player;
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        double range = mobRange(player);
        if ((BlockPos.containing(session.anchor).getX() >> 4) != (player.blockPosition().getX() >> 4)
                || (BlockPos.containing(session.anchor).getZ() >> 4) != (player.blockPosition().getZ() >> 4)) {
            session.anchor = eye;
            session.holder.tick();
        }
        session.candidates.clear();
        session.level.getEntities(EntityTypeTest.forClass(Mob.class), new AABB(eye, eye.add(look.scale(range))).inflate(range * .4 + 2),
                mob -> mob.isAlive() && inCone(eye, look, mob.getX(), mob.getY()+mob.getBbHeight()*.5, mob.getZ(), mob.getBbWidth(), range)
                        && PlayerLookup.tracking(mob).contains(player), session.candidates, MAX_MOBS);
        var next = session.spareMobs;
        next.clear();
        for (var mob : session.candidates) next.put(mob.getId(), mob);
        var previous = session.mobs;
        session.mobs = next;
        session.spareMobs = previous;
        if (!previous.keySet().equals(next.keySet())) session.ids = Set.copyOf(next.keySet());
        for (var mob : previous.values()) if (!next.containsKey(mob.getId())) {
            player.connection.send(ClientboundSetPlayerTeamPacket.createPlayerPacket(session.team, mob.getStringUUID(), ClientboundSetPlayerTeamPacket.Action.REMOVE));
            restoreTeam(player, mob);
            sendFlags(player, mob);
        }
        boolean refreshMobs = session.refreshMobs;
        session.refreshMobs = false;
        for (var mob : next.values()) if (refreshMobs || !previous.containsKey(mob.getId())) {
            player.connection.send(ClientboundSetPlayerTeamPacket.createPlayerPacket(session.team, mob.getStringUUID(), ClientboundSetPlayerTeamPacket.Action.ADD));
            sendFlags(player, mob);
        }

        var found = session.scratch;
        found.clear();
        int minX = ((int)Math.floor(eye.x)-ORE_RANGE)>>4, maxX = ((int)Math.floor(eye.x)+ORE_RANGE)>>4;
        int minZ = ((int)Math.floor(eye.z)-ORE_RANGE)>>4, maxZ = ((int)Math.floor(eye.z)+ORE_RANGE)>>4;
        outer: for (int x=minX; x<=maxX; x++) for (int z=minZ; z<=maxZ; z++) {
            if (!player.getChunkTrackingView().contains(x,z)) continue;
            var chunk = session.level.getChunkSource().getChunkNow(x,z);
            if (chunk == null) continue;
            for (long packed : OreIndex.get(chunk).positions) {
                var pos = BlockPos.of(packed);
                if (inCone(eye,look,pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,.9,ORE_RANGE)) found.add(packed);
                if (found.size() >= MAX_ORES) break outer;
            }
        }
        var old = session.ores;
        session.ores = found;
        session.scratch = old;
        for (long packed : old) if (!found.contains(packed)) sendBlock(session, packed, false);
        boolean refresh = session.refresh;
        session.refresh = false;
        for (long packed : found) if (refresh || !old.contains(packed) || session.dirty.contains(packed)) sendBlock(session, packed, true);
        session.dirty.clear();
    }

    private static void sendBlock(Session session, long packed, boolean highlight) {
        var pos = BlockPos.of(packed);
        LevelChunk chunk = session.level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if (chunk == null) return;
        var state = chunk.getBlockState(pos);
        session.player.connection.send(new ClientboundBlockUpdatePacket(pos, highlight && state.is(Content.ORE) ? reactingOre : state));
    }

    public static Packet<?> beforeSend(ServerPlayer player, Packet<?> packet) {
        var session = ACTIVE.get(player);
        if (session == null) return packet;
        if (packet instanceof ClientboundSetPlayerTeamPacket team && !team.getName().equals(session.team.getName()))
            session.refreshMobs = true;
        if (!session.level.getServer().isSameThread()) {
            if (packet instanceof ClientboundSetEntityDataPacket data && session.ids.contains(data.id())) session.refreshMobs = true;
            if (packet instanceof ClientboundLevelChunkWithLightPacket || packet instanceof ClientboundSectionBlocksUpdatePacket
                    || packet instanceof ClientboundBlockUpdatePacket) session.refresh = true;
            return packet;
        }
        if (packet instanceof ClientboundSetEntityDataPacket data && session.ids.contains(data.id())) {
            int id = EntityFlagsAccess.govnoshevanie2$flags().id();
            var values = new ArrayList<SynchedEntityData.DataValue<?>>(data.packedItems());
            boolean changed = false;
            for (int i=0; i<values.size(); i++) if (values.get(i).id() == id
                    && (Byte)values.get(i).value() != visibleFlags((Byte)values.get(i).value())) {
                values.set(i,SynchedEntityData.DataValue.create(EntityFlagsAccess.govnoshevanie2$flags(), visibleFlags((Byte)values.get(i).value())));
                changed = true;
            }
            if (changed) {
                var result = new ClientboundSetEntityDataPacket(data.id(),values);
                var mob = session.mobs.get(data.id());
                if (mob != null) PolymerEntityUtils.setEntityContext(result,mob);
                return result;
            }
        } else if (packet instanceof ClientboundBlockUpdatePacket update && update.getBlockState().is(Content.ORE)
                && session.ores.contains(update.getPos().asLong())) {
            return new ClientboundBlockUpdatePacket(update.getPos(),reactingOre);
        } else if (packet instanceof ClientboundLevelChunkWithLightPacket chunk) {
            for (long packed : session.ores) {
                var pos = BlockPos.of(packed);
                if ((pos.getX()>>4)==chunk.x() && (pos.getZ()>>4)==chunk.z()) session.dirty.add(packed);
            }
        } else if (packet instanceof ClientboundSectionBlocksUpdatePacket section) {
            section.runUpdates((pos,state) -> { if (session.ores.contains(pos.asLong())) session.dirty.add(pos.asLong()); });
        }
        return packet;
    }
}
