package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Isolated End sky A/B fixture. It changes no blocks or chunks. */
public final class EndSkyComparisonFixture implements ModInitializer {
    private static final String TEST_PLAYER = "GV2SkyTest";
    private static final Path WORK = Path.of(System.getProperty("gv2.endSkyWork"));
    private final long started = System.currentTimeMillis();
    private ServerPlayer player;
    private MinecraftServer server;
    private ServerLevel oldLevel;
    private Vec3 oldPosition;
    private float oldYaw, oldPitch;
    private GameType oldGameType;
    private boolean oldMayFly, oldFlying, oldAdvanceTime;
    private boolean captured, restored, timeFrozen;
    private int age;

    @Override public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, currentServer) -> {
            if (!handler.player.getGameProfile().name().equals(TEST_PLAYER)) return;
            player = handler.player;
            server = currentServer;
            oldLevel = (ServerLevel) player.level();
            oldPosition = player.position();
            oldYaw = player.getYRot();
            oldPitch = player.getXRot();
            oldGameType = player.gameMode.getGameModeForPlayer();
            oldMayFly = player.getAbilities().mayfly;
            oldFlying = player.getAbilities().flying;
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
            if (!newPlayer.getGameProfile().name().equals(TEST_PLAYER)) return;
            player = newPlayer;
            newPlayer.setDeltaMovement(Vec3.ZERO);
            newPlayer.resetFallDistance();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, currentServer) -> {
            if (handler.player == player) currentServer.execute(this::restore);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(currentServer -> restore());
        ServerTickEvents.END_SERVER_TICK.register(currentServer -> {
            try {
                if (fresh("end-sky-server-stop")) {
                    currentServer.halt(false);
                    return;
                }
                if (player == null || player.isRemoved()) return;
                if (!captured && fresh("end-sky-client-ready")) prepare(currentServer);
                if (captured && fresh("end-sky-client-finished")) {
                    restore();
                    Files.writeString(WORK.resolve("end-sky-server-restored"), "restored");
                }
            } catch (Throwable failure) {
                failure.printStackTrace();
                try { Files.writeString(WORK.resolve("end-sky-server-error.json"),
                        new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("error", failure.toString()))); }
                catch (Exception ignored) { }
                currentServer.halt(false);
            }
        });
    }

    private void prepare(MinecraftServer currentServer) throws Exception {
        if (++age < 5) return;
        oldAdvanceTime = currentServer.getGameRules().get(GameRules.ADVANCE_TIME);
        currentServer.getGameRules().set(GameRules.ADVANCE_TIME, false, currentServer);
        timeFrozen = true;
        ServerLevel end = currentServer.getLevel(Level.END);
        if (end == null) throw new IllegalStateException("The End dimension is unavailable");
        player.setGameMode(GameType.SPECTATOR);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
        player.teleportTo(end, 0.5, 180.0, 0.5, Set.of(), 0.0F, -30.0F, false);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        captured = true;
        Files.writeString(WORK.resolve("end-sky-end-ready"), "dimension=the_end; y=180; yaw=0; pitch=-30");
    }

    private boolean fresh(String name) {
        try { return Files.getLastModifiedTime(WORK.resolve(name)).toMillis() >= started; }
        catch (Exception ignored) { return false; }
    }

    private void restore() {
        if (restored) return;
        restored = true;
        if (server != null && timeFrozen) {
            try { server.getGameRules().set(GameRules.ADVANCE_TIME, oldAdvanceTime, server); }
            catch (Exception failure) { failure.printStackTrace(); }
            timeFrozen = false;
        }
        if (player != null && !player.isRemoved()) {
            try {
                player.setGameMode(oldGameType);
                if (oldLevel != null && oldPosition != null) {
                    player.teleportTo(oldLevel, oldPosition.x, oldPosition.y, oldPosition.z,
                            Set.of(), oldYaw, oldPitch, false);
                }
                player.setDeltaMovement(Vec3.ZERO);
                player.resetFallDistance();
                player.getAbilities().mayfly = oldMayFly;
                player.getAbilities().flying = oldFlying;
                player.onUpdateAbilities();
            } catch (Exception failure) { failure.printStackTrace(); }
        }
        try { Files.writeString(WORK.resolve("end-sky-restored"), "player mode, position and time rule restored"); }
        catch (Exception failure) { failure.printStackTrace(); }
    }
}
