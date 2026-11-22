package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ChunkAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;

/** Only active transient effects are visited. No world/entity scans or permanent display entities. */
public final class PhaseEffects {
    private static final Identifier SCREEN = Identifier.parse("govnoshevanie2:phase_ghost");
    private static final Identifier SCREEN_ALTERNATE = Identifier.parse("govnoshevanie2:phase_ghost_alt");
    private static final int MAX_PENDING = 128;
    private static final int MAX_ECHOES = 128;
    private static final IdentityHashMap<ServerPlayer, Viewer> VIEWERS = new IdentityHashMap<>();
    private static final IdentityHashMap<LivingEntity, Teleport> PENDING = new IdentityHashMap<>();
    private static final ArrayList<Echo> ECHOES = new ArrayList<>();
    private static long ticks;

    private static final class Viewer {
        long screenUntil, stopAt;
        boolean screenOwned;
        Identifier screen;
    }
    private record Teleport(ServerLevel level, Vec3 destination, long due, double radius, double minimumTravel,
                            Entity avoid, double minimumAvoid) {}
    private record Echo(ElementHolder holder, long until) {}

    private PhaseEffects() {}

    public static void initialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> tick());
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> clearEffects(handler.player, true));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> clearEffects(handler.player, false));
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, player, alive) -> clearEffects(player, true));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (var player : server.getPlayerList().getPlayers()) clearEffects(player, false);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            for (var echo : ECHOES) echo.holder.destroy();
            ECHOES.clear();
            PENDING.clear();
            VIEWERS.clear();
            ticks = 0;
        });
    }

    public static void stopAttackSounds(ServerPlayer player) {
        VIEWERS.computeIfAbsent(player, ignored -> new Viewer()).stopAt = ticks + 1;
    }

    public static void teleportPlayer(ServerPlayer player, Vec3 destination) {
        if (PENDING.size() >= MAX_PENDING) return;
        var state = VIEWERS.computeIfAbsent(player, ignored -> new Viewer());
        state.screenUntil = ticks + 62;
        if (!PENDING.containsKey(player)) {
            // The client caches PostChain objects and may coalesce same-frame remove/add packets.
            // Switching between two generated identities actually releases the previous history.
            Identifier next = SCREEN.equals(state.screen) ? SCREEN_ALTERNATE : SCREEN;
            if (state.screenOwned) player.removePostEffect(state.screen);
            state.screen = next;
            state.screenOwned = player.addPostEffect(next);
            player.sendPostEffects();
        }
        PENDING.put(player, new Teleport(player.level(), destination, ticks + 2, 25, 5, null, 0));
    }

    public static void teleportZombie(Zombie zombie, Vec3 destination, Entity attacker) {
        if (PENDING.size() >= MAX_PENDING) return;
        if (ECHOES.size() == MAX_ECHOES) ECHOES.removeFirst().holder.destroy();
        var display = new ItemDisplayElement(new ItemStack(Content.PHASE_ECHO));
        display.setItemDisplayContext(ItemDisplayContext.NONE);
        display.setGlowing(true);
        display.setGlowColorOverride(0xD53EFF);
        display.setDisplaySize(0, 0);
        display.setViewRange(1);
        display.setYaw(zombie.yBodyRot);
        float scale = zombie.getScale() * .9375f; // Match the native Avatar renderer's model scale.
        display.setScale(new Vector3f(scale));
        display.setTranslation(new Vector3f(0, scale * .5f, 0));
        var holder = new ElementHolder();
        holder.addElement(display);
        var level = (ServerLevel)zombie.level();
        ChunkAttachment.of(holder, level, zombie.position());
        ECHOES.add(new Echo(holder, ticks + 42));
        PENDING.put(zombie, new Teleport(level, destination, ticks + 2, 15, 1, attacker, 7));
    }

    private static void tick() {
        ticks++;
        if (PENDING.isEmpty() && ECHOES.isEmpty() && VIEWERS.isEmpty()) return;
        var pending = PENDING.entrySet().iterator();
        while (pending.hasNext()) {
            var entry = pending.next();
            var request = entry.getValue();
            if (request.due > ticks) continue;
            var entity = entry.getKey();
            pending.remove();
            if (!entity.isAlive() || entity.isRemoved() || entity.level() != request.level) continue;
            Vec3 destination = request.destination;
            if (destination.distanceToSqr(entity.position()) > request.radius * request.radius
                    || Math.abs(destination.y - entity.getY()) > 3.01
                    || destination.distanceTo(entity.position()) < request.minimumTravel
                    || request.avoid != null && destination.distanceTo(request.avoid.position()) < request.minimumAvoid) continue;
            if (!SafeTeleport.isSafe(request.level, entity, destination)) continue;
            Vec3 before = entity.position();
            if (!entity.teleportTo(request.level, destination.x, destination.y, destination.z,
                    java.util.Set.of(), entity.getYRot(), entity.getXRot(), true)) continue;
            if (entity instanceof Zombie) {
                request.level.playSound(null, before.x, before.y, before.z,
                        Content.PHASE_TELEPORT_MOB, SoundSource.HOSTILE, 1, 1);
            } else if (entity instanceof ServerPlayer player) {
                var viewer = VIEWERS.get(player);
                if (viewer != null) flushAttackSilence(player, viewer);
                player.connection.send(new ClientboundSoundPacket(Holder.direct(Content.PHASE_TELEPORT_PLAYER),
                        SoundSource.PLAYERS, player.getX(), player.getY(), player.getZ(), 1, 1,
                        player.getRandom().nextLong()));
            }
        }
        for (Iterator<Echo> iterator = ECHOES.iterator(); iterator.hasNext();) {
            var echo = iterator.next();
            if (ticks >= echo.until) {
                echo.holder.destroy();
                iterator.remove();
            }
        }
        var viewers = VIEWERS.entrySet().iterator();
        while (viewers.hasNext()) {
            var entry = viewers.next();
            var player = entry.getKey();
            var state = entry.getValue();
            if (player.isRemoved() || player.hasDisconnected()) {
                viewers.remove();
                continue;
            }
            boolean changed = false;
            flushAttackSilence(player, state);
            if (state.screenOwned && ticks >= state.screenUntil) {
                changed |= player.removePostEffect(state.screen);
                state.screenOwned = false;
                state.screen = null;
            }
            if (changed) player.sendPostEffects();
            if (!state.screenOwned && state.stopAt == 0) viewers.remove();
        }
    }

    private static void flushAttackSilence(ServerPlayer player, Viewer state) {
        if (state.stopAt != 0 && ticks >= state.stopAt) {
            player.connection.send(new ClientboundStopSoundPacket(null, null));
            state.stopAt = 0;
        }
    }

    private static void clearEffects(ServerPlayer player, boolean send) {
        boolean changed = player.removePostEffect(SCREEN) | player.removePostEffect(SCREEN_ALTERNATE);
        if (send && changed) player.sendPostEffects();
        VIEWERS.remove(player);
        PENDING.remove(player);
    }
}
