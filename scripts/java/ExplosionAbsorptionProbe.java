package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Console-only native ServerExplosion hook and per-shrieker pulse regression. */
public final class ExplosionAbsorptionProbe implements ModInitializer {
    private static final int CHUNK_X = -38, CHUNK_Z = 30, X = -607, Z = 485;
    private static final Path RESULT = Path.of(System.getProperty("gv2.explosionResult", "../.tools/explosion-absorption-result.json"));
    private static final int STARTUP_GRACE = 80, MAX_TICKS = 180;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> new Session(server).start()));
    }

    private static final class Session {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final ChunkPos chunkPos = new ChunkPos(CHUNK_X, CHUNK_Z);
        private final long chunkKey = chunkPos.pack();
        private final boolean forcedBefore;
        private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
        private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
        private CopperNetworks.Network network;
        private BlockPos heart, first, second, inert, distant;
        private long pulseStart;
        private int ticks, phase;
        private boolean fixtureWritten, done;

        Session(MinecraftServer server) {
            this.server = server;
            this.level = server.overworld();
            forcedBefore = level.getForceLoadedChunks().contains(chunkKey);
        }

        void start() {
            if (!forcedBefore) level.setChunkForced(CHUNK_X, CHUNK_Z, true);
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
            ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                if (stopping == server && !done) { fail("server stopped before explosion probe completed"); finish(); }
            });
            System.out.println("GV2_EXPLOSION_ABSORPTION waiting for fixture chunk");
        }

        private void tick(MinecraftServer tickingServer) {
            if (done || tickingServer != server) return;
            if (++ticks > MAX_TICKS) { fail("probe exceeded " + MAX_TICKS + " ticks"); finish(); return; }
            if (ticks <= STARTUP_GRACE) return;
            try {
                if (phase == 0) prepareAndExplode();
                else if (phase == 1) {
                    if (level.getGameTime() - pulseStart >= 20) verifyExpiry();
                    else require(CopperNetworks.voltage(level, heart.east()) == 600,
                            "full captured power is available on pulse tick " + (level.getGameTime() - pulseStart));
                }
            } catch (Throwable error) {
                fail(error.getClass().getSimpleName() + ": " + error.getMessage());
                finish();
            }
        }

        private void prepareAndExplode() {
            if (level.getChunkSource().getChunkNow(CHUNK_X, CHUNK_Z) == null) return;
            network = CopperNetworks.get(level);
            require(network != null, "CopperNetworks is initialized for the native explosion fixture");
            int y = level.getMaxY() - 8;
            heart = new BlockPos(X, y, Z);
            first = new BlockPos(X + 3, y, Z + 1);
            second = new BlockPos(X + 7, y, Z - 1);
            inert = new BlockPos(X + 5, y, Z + 1);
            distant = new BlockPos(X + 14, y, Z + 1);
            BlockPos silkPlacement = first.above();

            var copperPositions = new ArrayList<BlockPos>();
            for (int x = X + 1; x <= X + 14; x++) copperPositions.add(new BlockPos(x, y, Z));
            copperPositions.add(new BlockPos(X + 2, y, Z + 1));
            copperPositions.add(new BlockPos(X + 4, y, Z + 1));
            copperPositions.add(new BlockPos(X + 6, y, Z - 1));
            copperPositions.add(new BlockPos(X + 8, y, Z - 1));
            var shriekers = List.of(first, second, inert, distant);

            var positions = new ArrayList<BlockPos>();
            positions.add(heart);
            positions.add(silkPlacement);
            positions.addAll(copperPositions);
            positions.addAll(shriekers);
            for (BlockPos pos : positions) {
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null)
                    throw new IllegalStateException("explosion fixture crosses unloaded chunk at " + pos);
                BlockState old = level.getBlockState(pos);
                if (!old.isAir() || level.getBlockEntity(pos) != null || network.data.nodes.containsKey(pos.asLong())
                        || network.data.terminals.containsKey(pos.asLong()))
                    throw new IllegalStateException("explosion fixture position occupied or retained: " + pos + " = " + old);
                originals.put(pos.immutable(), old);
            }
            fixtureWritten = true;
            level.setBlock(heart, Content.MECHANISM_HEART.defaultBlockState(), 3);
            var copper = Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState();
            for (BlockPos pos : copperPositions) level.setBlock(pos, copper, 3);
            var natural = Blocks.SCULK_SHRIEKER.defaultBlockState().setValue(BlockStateProperties.CAN_SUMMON, true);
            level.setBlock(first, natural, 3);
            level.setBlock(second, natural, 3);
            level.setBlock(inert, natural.setValue(BlockStateProperties.CAN_SUMMON, false), 3);
            level.setBlock(distant, natural, 3);
            for (int i = 0; i < 12; i++) network.tick();
            require(CopperNetworks.voltage(level, heart.east()) == 0, "fixture starts with no passive energy source");

            Vec3 center = Vec3.atCenterOf(first);
            var explosion = new ServerExplosion(level, null, null, new ExplosionDamageCalculator(), center, 2.0F,
                    false, Explosion.BlockInteraction.KEEP);
            explosion.explode();
            pulseStart = level.getGameTime();
            network.tick();

            require(level.getBlockState(first).getValue(BlockStateProperties.CAN_SUMMON)
                            && level.getBlockState(second).getValue(BlockStateProperties.CAN_SUMMON)
                            && !level.getBlockState(inert).getValue(BlockStateProperties.CAN_SUMMON)
                            && level.getBlockState(distant).getValue(BlockStateProperties.CAN_SUMMON),
                    "native KEEP explosion preserves natural, inert and out-of-range shriekers");
            require(CopperNetworks.voltage(level, heart.east()) == 600,
                    "one native explosion supplies 200 per shrieker, including non-summoning blocks; multiple copper contacts do not double-count");
            checks.add("shrieker beyond ten blocks contributed zero energy");
            phase = 1;
            System.out.println("GV2_EXPLOSION_ABSORPTION pulse active at " + first + " / " + second);
        }

        private void verifyExpiry() {
            require(level.getGameTime() - pulseStart == 20, "captured explosion pulse lasts exactly twenty ticks");
            require(CopperNetworks.voltage(level, heart.east()) == 0, "explosion energy expires after twenty ticks");
            verifySilkDisablesSummoning();
            finish();
        }

        private void verifySilkDisablesSummoning() {
            Holder<Enchantment> silkTouch = server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                    .getOrThrow(Enchantments.SILK_TOUCH);
            ItemEnchantments.Mutable enchantments = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
            enchantments.set(silkTouch, 1);
            ItemStack tool = new ItemStack(Items.DIAMOND_PICKAXE);
            tool.set(DataComponents.ENCHANTMENTS, enchantments.toImmutable());
            BlockState source = level.getBlockState(first);
            List<ItemStack> drops = net.minecraft.world.level.block.Block.getDrops(source, level, first,
                    level.getBlockEntity(first), null, tool);
            require(drops.size() == 1 && drops.getFirst().is(Items.SCULK_SHRIEKER),
                    "silk-touch native loot table returns one sculk shrieker");
            var copiedProperties = drops.getFirst().get(DataComponents.BLOCK_STATE);
            require(copiedProperties == null || !Boolean.TRUE.equals(copiedProperties.get(BlockStateProperties.CAN_SUMMON)),
                    "silk-touch loot does not preserve natural Warden summoning");
            require(net.minecraft.world.level.block.Block.getDrops(source, level, first,
                            level.getBlockEntity(first), null, new ItemStack(Items.DIAMOND_PICKAXE)).isEmpty(),
                    "harvesting without Silk Touch still produces no shrieker item");

            var profile = new GameProfile(UUID.nameUUIDFromBytes("GV2ExplosionAbsorptionProbe".getBytes(StandardCharsets.UTF_8)),
                    "GV2ExplosionProbe");
            var actor = ProbeActors.create(level, profile);
            actor.setPos(first.getX() - 1.0, first.getY() + 1.0, first.getZ() + .5);
            ItemStack placementStack = drops.getFirst().copy();
            originals.put(first.above(), level.getBlockState(first.above()));
            actor.setItemInHand(InteractionHand.MAIN_HAND, placementStack);
            var hit = new BlockHitResult(Vec3.atCenterOf(first).add(0, .5, 0), Direction.UP, first, false);
            var result = placementStack.useOn(new UseOnContext(actor, InteractionHand.MAIN_HAND, hit));
            BlockPos placed = first.above();
            require(result.consumesAction() && level.getBlockState(placed).is(Blocks.SCULK_SHRIEKER)
                            && !level.getBlockState(placed).getValue(BlockStateProperties.CAN_SUMMON),
                    "native BlockItem placement creates an artificial non-summoning shrieker");

            level.setBlock(placed, Blocks.AIR.defaultBlockState(), 3);
            var legacy = new ItemStack(Items.SCULK_SHRIEKER);
            legacy.set(DataComponents.BLOCK_STATE, net.minecraft.world.item.component.BlockItemStateProperties.EMPTY
                    .with(BlockStateProperties.CAN_SUMMON, true));
            actor.setItemInHand(InteractionHand.MAIN_HAND, legacy);
            require(legacy.useOn(new UseOnContext(actor, InteractionHand.MAIN_HAND, hit)).consumesAction()
                            && !level.getBlockState(placed).getValue(BlockStateProperties.CAN_SUMMON),
                    "old items with CAN_SUMMON=true also place without Warden summoning");
            level.setBlock(placed, Blocks.AIR.defaultBlockState(), 3);
            var automated = new ItemStack(Items.SCULK_SHRIEKER);
            automated.set(DataComponents.BLOCK_STATE, net.minecraft.world.item.component.BlockItemStateProperties.EMPTY
                    .with(BlockStateProperties.CAN_SUMMON, true));
            var automatedResult = ((net.minecraft.world.item.BlockItem) Items.SCULK_SHRIEKER).place(
                    new net.minecraft.world.item.context.DirectionalPlaceContext(level, placed, Direction.UP, automated, Direction.UP));
            require(automatedResult.consumesAction() && automated.isEmpty()
                            && !level.getBlockState(placed).getValue(BlockStateProperties.CAN_SUMMON),
                    "native dispenser placement context also resets legacy summoning and consumes exactly one item");
            require(level.getBlockState(first).getValue(BlockStateProperties.CAN_SUMMON),
                    "the original naturally generated state retains its Warden-summoning flag");
            actor.discard();
        }

        private void require(boolean ok, String check) {
            if (!ok) throw new AssertionError(check);
            checks.add(check);
        }

        private void fail(String message) {
            failures.add(message);
            System.err.println("GV2_EXPLOSION_ABSORPTION_FAIL " + message);
        }

        private void finish() {
            if (done) return;
            done = true;
            if (fixtureWritten) {
                for (var entry : originals.entrySet()) {
                    try {
                        BlockPos pos = entry.getKey();
                        if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null)
                            level.setBlock(pos, entry.getValue(), 3);
                    } catch (Throwable error) { fail("restore " + entry.getKey() + ": " + error); }
                }
                if (network != null) try { for (int i = 0; i < 16; i++) network.tick(); }
                catch (Throwable error) { fail("network cleanup: " + error); }
            }
            try {
                if (!forcedBefore && level.getForceLoadedChunks().contains(chunkKey)) level.setChunkForced(CHUNK_X, CHUNK_Z, false);
            } catch (Throwable error) { fail("force-load cleanup: " + error); }
            var report = new LinkedHashMap<String, Object>();
            report.put("status", failures.isEmpty() ? "PASS" : "FAIL");
            report.put("checks", checks);
            report.put("failures", failures);
            report.put("ticks", ticks);
            try {
                Path parent = RESULT.toAbsolutePath().getParent();
                if (parent != null) Files.createDirectories(parent);
                Files.writeString(RESULT, new GsonBuilder().setPrettyPrinting().create().toJson(report));
            } catch (Throwable error) { fail("write report: " + error); }
            System.out.println("GV2_EXPLOSION_ABSORPTION " + report);
            if (!Boolean.getBoolean("gv2.probesNoHalt")) server.halt(false);
        }
    }
}
