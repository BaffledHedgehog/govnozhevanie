package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Disposable straight minecart track for the real-client Grim regression probe. */
public final class MinecartSpeedFixture implements ModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.minecartWork", "../.tools/minecart-speed-check"));
    private static final boolean HIGH = Boolean.getBoolean("gv2.minecartHigh"), INDUCE = Boolean.getBoolean("gv2.minecartInduce");
    private static final int X0 = 200, RAIL_END = HIGH ? 4296 : 320, X1 = HIGH ? 4328 : 440, Z = 200, RAIL_Y = 100;
    private static final BlockPos MINECART_POS = new BlockPos(X0 + 5, RAIL_Y, Z);
    private final Map<BlockPos, BlockState> originalBlocks = new LinkedHashMap<>();
    private final Map<ChunkPos, Boolean> forcedChunks = new LinkedHashMap<>();
    private final List<String> rows = new ArrayList<>();
    private final List<String> authorityRows = new ArrayList<>();
    private ServerPlayer player;
    private MinecraftServer server;
    private ServerLevel level;
    private AbstractMinecart cart;
    private Vec3 returnPos;
    private float returnYaw, returnPitch;
    private GameType returnGameType;
    private int returnMinecartMaxSpeed;
    private boolean changedMinecartMaxSpeed;
    private boolean returnMayfly, returnFlying, setup, finished;
    private boolean initialVelocityApplied;
    private boolean observedRiding;
    private boolean reportsWritten;
    private int ticks, ridingTicks;
    private double previousX;

    @Override public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (!handler.player.getGameProfile().name().equals("GV2MinecartSpeed")) return;
            if (player != null && !finished) cleanup();
            player = handler.player;
            finished = false; setup = false; ticks = 0; observedRiding = false; reportsWritten = false;
            rows.clear(); authorityRows.clear(); originalBlocks.clear(); forcedChunks.clear();
            cart = null; level = null; server = null; changedMinecartMaxSpeed = false;
            try {
                Files.createDirectories(WORK);
                Files.deleteIfExists(WORK.resolve("client-ready"));
                Files.deleteIfExists(WORK.resolve("server-live.json"));
                Files.deleteIfExists(WORK.resolve("freeze-induced"));
                Files.deleteIfExists(WORK.resolve("client-brake"));
                Files.deleteIfExists(WORK.resolve("server-ready"));
                Files.deleteIfExists(WORK.resolve("client-finished"));
                Files.deleteIfExists(WORK.resolve("server.csv"));
                Files.deleteIfExists(WORK.resolve("authority.csv"));
                Files.deleteIfExists(WORK.resolve("server-dismount.json"));
                Files.deleteIfExists(WORK.resolve("fixture.json"));
            } catch (Exception e) { throw new RuntimeException(e); }
            System.out.println("[minecart-speed-fixture] waiting for GV2MinecartSpeed client handshake");
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (handler.player == player && !finished) server.execute(this::cleanup);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup());
        ServerTickEvents.END_SERVER_TICK.register(server -> tick());
    }

    private void tick() {
        if (player == null || finished) return;
        if (!setup) {
            if (!Files.exists(WORK.resolve("client-ready"))) return;
            setup();
            return;
        }
        if (++ticks > 500 || Files.exists(WORK.resolve("client-finished"))) { finish(); return; }
        if (cart != null && cart.isAlive() && player.getVehicle() == cart) {
            if (HIGH || !initialVelocityApplied) {
                cart.setDeltaMovement(new Vec3(HIGH ? (Files.exists(WORK.resolve("client-brake")) ? 0 : 40) : 2.2, 0.0, 0.0));
                initialVelocityApplied = true;
            }
            ridingTicks++;
            if (HIGH && INDUCE && ridingTicks == 20) {
                int chunk = cart.chunkPosition().x();
                for (int cx = chunk - 16; cx <= chunk + 2; cx++)
                    player.connection.send(new net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket(new ChunkPos(cx, cart.chunkPosition().z())));
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetChunkCacheCenterPacket(chunk + 32, cart.chunkPosition().z()));
                try { Files.writeString(WORK.resolve("freeze-induced"), Integer.toString(ticks)); }
                catch (Exception e) { throw new RuntimeException(e); }
            }
            try { Files.writeString(WORK.resolve("server-live.json"), "{\"tick\":"+ticks+",\"x\":"+cart.getX()+",\"vx\":"+cart.getDeltaMovement().x()+"}"); }
            catch (Exception e) { throw new RuntimeException(e); }
            double dx = cart.getX() - previousX;
            previousX = cart.getX();
            rows.add(ticks + "," + dx + "," + cart.getX() + "," + player.getX());
        }
        if (cart != null && cart.isAlive())
            authorityRows.add(ticks + "," + cart.getX() + "," + cart.getDeltaMovement().x()
                    + "," + (player.getVehicle() == cart));
        if (cart != null && cart.isAlive() && player.getVehicle() == cart) observedRiding = true;
        if (observedRiding && cart != null && cart.isAlive() && player.getVehicle() != cart) {
            observedRiding = false;
            try {
                Files.writeString(WORK.resolve("server-dismount.json"), "{\"tick\":" + ticks
                        + ",\"cart_x\":" + cart.getX() + ",\"cart_y\":" + cart.getY()
                        + ",\"cart_vx\":" + cart.getDeltaMovement().x() + "}");
            } catch (Exception e) { throw new RuntimeException(e); }
        }
    }

    private void setup() {
        level = player.level();
        server = level.getServer();
        returnPos = player.position(); returnYaw = player.getYRot(); returnPitch = player.getXRot();
        returnGameType = player.gameMode.getGameModeForPlayer();
        returnMayfly = player.getAbilities().mayfly; returnFlying = player.getAbilities().flying;
        returnMinecartMaxSpeed = level.getGameRules().get(GameRules.MAX_MINECART_SPEED);
        level.getGameRules().set(GameRules.MAX_MINECART_SPEED, HIGH ? 1000 : 50, server);
        changedMinecartMaxSpeed = true;
        for (int cx = X0 >> 4; cx <= X1 >> 4; cx++) {
            ChunkPos chunk = new ChunkPos(cx, Z >> 4);
            forcedChunks.put(chunk, level.getForceLoadedChunks().contains(chunk.pack()));
            level.setChunkForced(cx, chunk.z(), true);
            level.getChunk(cx, chunk.z());
        }
        for (int x = X0; x <= X1; x++) {
            set(new BlockPos(x, RAIL_Y - 1, Z), Blocks.REDSTONE_BLOCK.defaultBlockState());
            set(new BlockPos(x, RAIL_Y, Z), x <= RAIL_END
                    ? Blocks.POWERED_RAIL.defaultBlockState()
                            .setValue(PoweredRailBlock.SHAPE, RailShape.EAST_WEST)
                            .setValue(PoweredRailBlock.POWERED, true)
                    : Blocks.AIR.defaultBlockState());
            set(new BlockPos(x, RAIL_Y + 1, Z), Blocks.AIR.defaultBlockState());
            set(new BlockPos(x, RAIL_Y + 2, Z), Blocks.AIR.defaultBlockState());
        }
        player.setGameMode(GameType.SURVIVAL);
        player.getAbilities().mayfly = false; player.getAbilities().flying = false; player.onUpdateAbilities();
        player.teleportTo(level, X0 + 3.5, RAIL_Y + 1.1, Z + 0.5, Set.of(), -90.0F, 0.0F, true);
        cart = EntityTypes.MINECART.create(level, EntitySpawnReason.COMMAND);
        if (cart == null) throw new IllegalStateException("native minecart entity type unavailable");
        cart.setPos(MINECART_POS.getX() + 0.5, RAIL_Y + 0.1, MINECART_POS.getZ() + 0.5);
        if (!level.addFreshEntity(cart)) throw new IllegalStateException("could not add native minecart");
        previousX = cart.getX(); setup = true;
        try { Files.writeString(WORK.resolve("server-ready"), "ready"); }
        catch (Exception e) { throw new RuntimeException(e); }
        System.out.println("[minecart-speed-fixture] track ready rails=" + X0 + ".." + RAIL_END
                + " minecart=" + cart.getUUID());
    }

    private void set(BlockPos pos, BlockState state) {
        originalBlocks.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, 3);
    }

    private void finish() {
        if (finished) return;
        finished = true;
        writeReports();
        cleanup();
        System.out.println("[minecart-speed-fixture] finished ticks=" + ticks + " samples=" + rows.size());
    }

    private void writeReports() {
        if (reportsWritten) return;
        reportsWritten = true;
        try {
            Files.writeString(WORK.resolve("server.csv"), "tick,delta_x,minecart_x,player_x\n"
                    + String.join("\n", rows) + "\n");
            Files.writeString(WORK.resolve("authority.csv"), "tick,minecart_x,minecart_vx,riding\n"
                    + String.join("\n", authorityRows) + "\n");
            Files.writeString(WORK.resolve("fixture.json"), "{\"status\":\"finished\",\"ticks\":" + ticks
                    + ",\"samples\":" + rows.size() + "}");
        } catch (Exception e) { e.printStackTrace(); }
    }

    private void cleanup() {
        writeReports();
        if (cart != null) cart.discard();
        if (level != null) for (Map.Entry<BlockPos, BlockState> entry : originalBlocks.entrySet())
            level.setBlock(entry.getKey(), entry.getValue(), 3);
        if (level != null) forcedChunks.forEach((chunk, wasForced) -> level.setChunkForced(chunk.x(), chunk.z(), wasForced));
        if (level != null && server != null && changedMinecartMaxSpeed)
            level.getGameRules().set(GameRules.MAX_MINECART_SPEED, returnMinecartMaxSpeed, server);
        if (player != null && !player.isRemoved() && returnPos != null) {
            if (player.isPassenger()) player.stopRiding();
            player.setGameMode(returnGameType);
            player.getAbilities().mayfly = returnMayfly; player.getAbilities().flying = returnFlying;
            player.onUpdateAbilities();
            player.teleportTo(level, returnPos.x, returnPos.y, returnPos.z, Set.of(), returnYaw, returnPitch, true);
        }
        originalBlocks.clear(); forcedChunks.clear(); changedMinecartMaxSpeed = false;
        cart = null; level = null; server = null; player = null;
    }
}
