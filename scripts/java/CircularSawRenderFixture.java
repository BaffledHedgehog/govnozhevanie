package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/** Isolated real-client circular saw animation and work-sound fixture. */
public final class CircularSawRenderFixture implements ModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.beamWork"));
    private static final BlockPos SAW = new BlockPos(0, 110, 0), HEART = SAW.west(), COPPER = HEART.west(), ROD = COPPER.west();
    private final long started = System.currentTimeMillis();
    private final LinkedHashMap<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private ServerPlayer player;
    private ServerLevel level;
    private int age;
    private boolean ready, treePlanted, treeRemoved, unpowered;
    private double oldGravity;
    private float oldHealth;
    private Vec3 oldPosition;
    private float oldYaw, oldPitch;
    private boolean oldFlying;
    private GameType oldGameType;
    private CopperData.Pulse testSupply;

    @Override public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (!handler.player.getGameProfile().name().equals("GV2BloomTest")) return;
            player = handler.player; level = (ServerLevel) player.level(); age = 0;
            oldGravity = player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.GRAVITY).getBaseValue();
            oldPosition = player.position(); oldYaw = player.getYRot(); oldPitch = player.getXRot();
            oldFlying = player.getAbilities().flying; oldGameType = player.gameMode.getGameModeForPlayer();
            oldHealth = player.getHealth(); player.setPermanentlyInvulnerable(true); player.setNoGravity(true);
            player.resetFallDistance();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> { if (handler.player == player) cleanup(); });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            try {
                if (fresh("saw-render-stop") || fresh("circular-saw-client.json")) { server.halt(false); return; }
                if (player == null || player.isRemoved()) return;
                if (!ready && fresh("saw-render-client-ready") && ++age >= 60) prepare();
                if (ready && !unpowered && testSupply == null) {
                    var network = CopperNetworks.get(level);
                    var component = network.members.get(HEART.asLong());
                    if (component != null && !component.dirty && component.hearts > 0) {
                        testSupply = new CopperData.Pulse(HEART.asLong(), level.getGameTime() + 2000, 1000);
                        network.data.pulses.add(testSupply); component.pulses.add(testSupply);
                        network.active.add(component); network.data.setDirty();
                    }
                }
                if (ready && level.getGameTime() % 20 == 0) {
                    var network = CopperNetworks.get(level);
                    var component = network == null ? null : network.members.get(SAW.asLong());
                    var info = new java.util.LinkedHashMap<String,Object>();
                    info.put("voltage", CopperNetworks.voltage(level, SAW));
                    info.put("hearts", component == null ? -1 : component.hearts);
                    info.put("rods", component == null ? -1 : component.rods);
                    info.put("rod_powered", level.getBlockState(ROD).hasProperty(BlockStateProperties.POWERED)
                            && level.getBlockState(ROD).getValue(BlockStateProperties.POWERED));
                    Files.writeString(WORK.resolve("saw-render-power.json"), new GsonBuilder().create().toJson(info));
                }
                if (ready && !unpowered && fresh("saw-render-unpower")) unpower();
                if (ready && !treePlanted && fresh("saw-render-cut")) plantTree();
                if (treePlanted && !treeRemoved && treeGone()) {
                    treeRemoved = true;
                    Files.writeString(WORK.resolve("saw-render-cut-done"), "done");
                }
            } catch (Throwable failure) { failure.printStackTrace(); server.halt(false); }
        });
    }

    private void prepare() throws Exception {
        player.setGameMode(GameType.CREATIVE);
        player.setHealth(player.getMaxHealth()); player.setNoGravity(true);
        player.getAbilities().flying = true; player.onUpdateAbilities();
        var gravity = player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.GRAVITY);
        gravity.setBaseValue(0);
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket(player.getId(), List.of(gravity)));
        player.setDeltaMovement(Vec3.ZERO);
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(player));
        player.teleportTo(level, .5, 114, -8, Set.of(), 0, 0, true);
        for (int x = -4; x <= 4; x++) for (int z = -5; z <= 3; z++) put(new BlockPos(x, 109, z), Blocks.STONE.defaultBlockState());
        put(HEART, Content.MECHANISM_HEART.defaultBlockState());
        put(COPPER, Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState());
        put(ROD, Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.WEST)
                .setValue(BlockStateProperties.POWERED, true));
        put(SAW, Content.CIRCULAR_SAW.defaultBlockState());
        CopperNetworks.setSawOwner(level, SAW, player.getGameProfile());
        Files.writeString(WORK.resolve("saw-render-ready"), "ready");
        ready = true;
    }

    private void plantTree() throws Exception {
        for (int y = 110; y <= 140; y++) put(new BlockPos(2, y, 0), Blocks.OAK_LOG.defaultBlockState());
        for (int x = 1; x <= 3; x++) for (int y = 140; y <= 142; y++) for (int z = -1; z <= 1; z++) {
            put(new BlockPos(x, y, z), Blocks.OAK_LEAVES.defaultBlockState()
                    .setValue(BlockStateProperties.PERSISTENT, true));
        }
        treePlanted = true;
    }

    private boolean treeGone() {
        for (int y = 110; y <= 140; y++) if (level.getBlockState(new BlockPos(2, y, 0)).is(Blocks.OAK_LOG)) return false;
        return true;
    }

    private void unpower() throws Exception {
        unpowered = true;
        var network = CopperNetworks.get(level);
        if (testSupply != null) {
            network.data.pulses.remove(testSupply);
            var component = network.members.get(HEART.asLong());
            if (component != null) { component.pulses.remove(testSupply); network.active.add(component); }
            network.data.setDirty(); testSupply = null;
        }
        level.setBlock(ROD, level.getBlockState(ROD).setValue(BlockStateProperties.POWERED, false), Block.UPDATE_ALL);
        Files.writeString(WORK.resolve("saw-render-unpowered"), "done");
    }

    private void put(BlockPos pos, BlockState state) {
        originals.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, Block.UPDATE_ALL);
    }
    private boolean fresh(String name) {
        try { return Files.getLastModifiedTime(WORK.resolve(name)).toMillis() >= started; }
        catch (Exception ignored) { return false; }
    }
    private void cleanup() {
        if (level != null && testSupply != null) {
            var network = CopperNetworks.get(level);
            network.data.pulses.remove(testSupply);
            var component = network.members.get(HEART.asLong());
            if (component != null) component.pulses.remove(testSupply);
            network.data.setDirty(); testSupply = null;
        }
        if (level != null) for (var entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), Block.UPDATE_ALL);
        originals.clear();
        if (level != null) {
            var network = CopperNetworks.get(level);
            if (network != null) for (int i = 0; i < 16; i++) network.tick();
        }
        if (level != null) for (var item : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(-5, 108, -6, 6, 145, 7))) item.discard();
        if (player != null) {
            player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.GRAVITY).setBaseValue(oldGravity);
            player.setHealth(Math.min(oldHealth, player.getMaxHealth())); player.setNoGravity(false);
            player.setPermanentlyInvulnerable(false); player.setGameMode(oldGameType);
            player.getAbilities().flying = oldFlying; player.onUpdateAbilities();
            if (oldPosition != null) player.teleportTo(player.level(), oldPosition.x, oldPosition.y, oldPosition.z,
                    Set.of(), oldYaw, oldPitch, true);
            player = null;
        }
        level = null;
        try { Files.writeString(WORK.resolve("saw-render-cleaned"), "blocks, drops and mechanism tickets restored"); }
        catch (Exception failure) { failure.printStackTrace(); }
    }
}
