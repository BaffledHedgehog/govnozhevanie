package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ChunkAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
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
    private static final int MAX_ECHOES = 64;
    private static final int CAPTURE_TICKS = 4;
    private static final int SCREEN_TICKS = 124; // Shader is fully transparent at four seconds.
    private static final int ECHO_TICKS = 42;
    private static final IdentityHashMap<ServerPlayer, Viewer> VIEWERS = new IdentityHashMap<>();
    private static final IdentityHashMap<ServerPlayer, Teleport> PENDING = new IdentityHashMap<>();
    private static final IdentityHashMap<ServerPlayer, Attack> ATTACKS = new IdentityHashMap<>();
    private static final ArrayList<Echo> ECHOES = new ArrayList<>();
    private static long ticks;

    private static final class Viewer {
        long screenUntil, stopAt;
        boolean screenOwned;
        Identifier screen;
    }
    private record Teleport(ServerLevel level, Vec3 destination, long due) {}
    private record Echo(ElementHolder holder, ItemDisplayElement display, long born, long until) {}
    private record Attack(DamageSource source, Vec3 destination) {}

    private PhaseEffects() {}

    public static void initialize() {
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim, source, damage) -> {
            if (victim instanceof ServerPlayer player) prepareAttack(player, source, damage);
            return true;
        });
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
            ATTACKS.clear();
            ticks = 0;
        });
    }

    private static void prepareAttack(ServerPlayer player, DamageSource source, float damage) {
        ATTACKS.remove(player);
        if (damage <= 0 || !source.is(DamageTypes.MOB_ATTACK)
                || !(source.getEntity() instanceof Zombie zombie) || !PhaseleonZombie.isPhase(zombie)
                || !player.isAlive() || PENDING.containsKey(player) || PENDING.size() >= MAX_PENDING
                || ATTACKS.size() >= MAX_PENDING || !zombie.getRandom().nextBoolean()) return;
        var destination = SafeTeleport.find(player.level(), player, 25, 5, null, 0);
        if (destination != null) ATTACKS.put(player, new Attack(source, destination));
    }

    public static boolean isSilentAttack(ServerPlayer player, DamageSource source) {
        var attack = ATTACKS.get(player);
        return attack != null && attack.source == source;
    }

    public static boolean isSilentAttack(ServerPlayer player) { return ATTACKS.containsKey(player); }

    public static void afterPlayerDamage(ServerPlayer player, DamageSource source, float damage, boolean blocked) {
        var attack = ATTACKS.remove(player);
        if (attack == null || attack.source != source || blocked || damage <= 0 || !player.isAlive()) return;
        if (!teleportPlayer(player, attack.destination)) return;
        player.connection.send(new ClientboundStopSoundPacket(null, null));
        VIEWERS.get(player).stopAt = ticks + 1;
    }

    private static boolean teleportPlayer(ServerPlayer player, Vec3 destination) {
        if (PENDING.size() >= MAX_PENDING) return false;
        var state = VIEWERS.computeIfAbsent(player, ignored -> new Viewer());
        state.screenUntil = ticks + SCREEN_TICKS;
        if (!PENDING.containsKey(player)) {
            // The client caches PostChain objects and may coalesce same-frame remove/add packets.
            // Switching between two generated identities actually releases the previous history.
            Identifier next = SCREEN.equals(state.screen) ? SCREEN_ALTERNATE : SCREEN;
            if (state.screenOwned) player.removePostEffect(state.screen);
            state.screen = next;
            state.screenOwned = player.addPostEffect(next);
            player.sendPostEffects();
        }
        PENDING.put(player, new Teleport(player.level(), destination, ticks + CAPTURE_TICKS));
        return true;
    }

    public static void teleportZombie(Zombie zombie, Vec3 destination) {
        var level = (ServerLevel)zombie.level();
        // The mob moves immediately. The actual model, rather than cached screen pixels, stays here.
        Vec3 before = zombie.position();
        if (!SafeTeleport.isSafe(level, zombie, destination) || !zombie.teleportTo(level,
                destination.x, destination.y, destination.z, java.util.Set.of(),
                zombie.getYRot(), zombie.getXRot(), true)) return;
        if (ECHOES.size() == MAX_ECHOES) ECHOES.removeFirst().holder.destroy();
        var display = new ItemDisplayElement(echoItem(1));
        display.setItemDisplayContext(ItemDisplayContext.NONE);
        display.setDisplaySize(1, 2.5f);
        display.setViewRange(1);
        display.setYaw(zombie.yBodyRot);
        float scale = zombie.getScale() * .9375f; // Match the native Avatar renderer's model scale.
        display.setScale(new Vector3f(scale));
        display.setTranslation(new Vector3f(0, scale * .5f, 0));
        var holder = new ElementHolder();
        holder.addElement(display);
        ChunkAttachment.of(holder, level, before);
        ECHOES.add(new Echo(holder, display, ticks, ticks + ECHO_TICKS));
        level.playSound(null, before.x, before.y, before.z,
                Content.PHASE_TELEPORT_MOB, SoundSource.HOSTILE, 1, 1);
    }

    private static ItemStack echoItem(float opacity) {
        var stack = new ItemStack(Content.PHASE_ECHO);
        int green = 62 + Math.round(193 * (1 - opacity));
        stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(java.util.List.of(),
                java.util.List.of(), java.util.List.of(), java.util.List.of((213 << 16) | (green << 8) | 255)));
        return stack;
    }

    private static void tick() {
        ticks++;
        // Early-returning/blocked damage paths do not always fire AFTER_DAMAGE.
        ATTACKS.clear();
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
            if (destination.distanceToSqr(entity.position()) > 25 * 25
                    || Math.abs(destination.y - entity.getY()) > 3.01
                    || destination.distanceTo(entity.position()) < 5) {
                cancelledTeleport(entity);
                continue;
            }
            if (!SafeTeleport.isSafe(request.level, entity, destination)) {
                cancelledTeleport(entity);
                continue;
            }
            if (!entity.teleportTo(request.level, destination.x, destination.y, destination.z,
                    java.util.Set.of(), entity.getYRot(), entity.getXRot(), true)) {
                cancelledTeleport(entity);
                continue;
            }
            var viewer = VIEWERS.get(entity);
            if (viewer != null) flushAttackSilence(entity, viewer);
            entity.connection.send(new ClientboundSoundPacket(Holder.direct(Content.PHASE_TELEPORT_PLAYER),
                    SoundSource.PLAYERS, entity.getX(), entity.getY(), entity.getZ(), 1, 1,
                    entity.getRandom().nextLong()));
        }
        for (Iterator<Echo> iterator = ECHOES.iterator(); iterator.hasNext();) {
            var echo = iterator.next();
            if (ticks >= echo.until) {
                echo.holder.destroy();
                iterator.remove();
            } else if (((ticks - echo.born) & 1) == 0) {
                float age = (float)(ticks - echo.born) / ECHO_TICKS;
                float fade = Math.clamp((age - .1f) / .9f, 0, 1);
                float opacity = 1 - fade * fade * (3 - 2 * fade);
                echo.display.setItem(echoItem(opacity));
                echo.holder.tick();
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

    private static void cancelledTeleport(ServerPlayer player) {
        clearEffects(player, true);
        player.connection.send(new ClientboundSoundPacket(Holder.direct(SoundEvents.PLAYER_HURT),
                SoundSource.PLAYERS, player.getX(), player.getY(), player.getZ(), 1, 1,
                player.getRandom().nextLong()));
    }

    private static void clearEffects(ServerPlayer player, boolean send) {
        boolean changed = player.removePostEffect(SCREEN) | player.removePostEffect(SCREEN_ALTERNATE);
        if (send && changed) player.sendPostEffects();
        VIEWERS.remove(player);
        PENDING.remove(player);
        ATTACKS.remove(player);
    }
}
