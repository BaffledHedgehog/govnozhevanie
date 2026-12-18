package dev.govnoshevanie2;

import com.google.gson.*;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.piston.*;
import net.minecraft.world.phys.*;
import java.nio.file.*;
import java.util.*;

/** An untouched chest compass crosses a real world save and a fresh server JVM. */
public final class PistonCompassRestartProbe implements ModInitializer {
    private final Path work = Path.of(System.getProperty("gv2.compassWork"));
    private final Path marker = work.resolve("piston-compass-recovery.json");
    private final Path report = Path.of(System.getProperty("gv2.compassReport"));
    private final String phase = System.getProperty("gv2.compassPhase", "prepare");
    private final List<String> checks = new ArrayList<>();
    private ServerLevel level;
    private BlockPos source;
    private boolean originalForce, owned, done;
    private int ticks;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            try {
                level = server.overworld();
                if (phase.equals("prepare")) {
                    if (Files.exists(marker)) throw new IllegalStateException("recover previous compass fixture first");
                    source = new BlockPos(8, level.getMaxY() - 8, 8);
                    originalForce = level.getForceLoadedChunks().contains(ChunkPos.pack(0, 0));
                    checkpoint(); // Written before even the temporary forceload is changed.
                } else {
                    JsonObject saved = JsonParser.parseString(Files.readString(marker)).getAsJsonObject();
                    BlockPos restored = new BlockPos(saved.get("x").getAsInt(), saved.get("y").getAsInt(), saved.get("z").getAsInt());
                    if (restored.getX() != 8 || restored.getZ() != 8
                            || restored.getY() > level.getMaxY() - 8 || restored.getY() < level.getMaxY() - 39)
                        throw new IllegalStateException("invalid compass recovery coordinates");
                    source = restored;
                    originalForce = saved.get("originalForce").getAsBoolean();
                    owned = saved.get("owned").getAsBoolean();
                }
                level.setChunkForced(0, 0, true);
            } catch (Throwable failure) { fail(failure); }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null || source == null) return;
            try {
                if (++ticks > 200) throw new IllegalStateException("compass fixture chunk load timeout");
                if (level.getChunkSource().getChunkNow(0, 0) == null) return;
                if (phase.equals("prepare")) prepare();
                else {
                    if (!phase.equals("recover")) verify();
                    cleanup();
                    writeReport("PASS", "");
                }
            } catch (Throwable failure) { fail(failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done && level != null) fail(new IllegalStateException("compass probe stopped early"));
        });
    }

    private List<BlockPos> positions() {
        return positions(source);
    }

    private List<BlockPos> positions(BlockPos center) {
        return List.of(center.west(), center, center.east(), center.offset(3, 0, 0), center.west().below());
    }

    private void checkpoint() throws Exception {
        Files.createDirectories(work);
        Files.writeString(marker, new Gson().toJson(Map.of("x", source.getX(), "y", source.getY(),
                "z", source.getZ(), "originalForce", originalForce, "owned", owned)));
    }

    private void prepare() throws Exception {
        BlockPos fresh = null;
        // Old aliases deliberately outlive removed stones. Reuse this one bounded chunk,
        // selecting a fresh origin instead of clearing production identity history.
        for (int offset = 0; offset < 32; offset++) {
            BlockPos candidate = new BlockPos(8, level.getMaxY() - 8 - offset, 8);
            if (!positions(candidate).stream().allMatch(pos -> level.getBlockState(pos).is(Blocks.AIR)
                    && level.getBlockEntity(pos) == null)) continue;
            ItemStack probe = new ItemStack(Items.COMPASS);
            probe.set(DataComponents.LODESTONE_TRACKER,
                    new LodestoneTracker(Optional.of(GlobalPos.of(level.dimension(), candidate)), true));
            MovingLodestones.refresh(level, probe);
            // Air cannot create an identity; only a previously saved alias tags this probe.
            if (!probe.has(DataComponents.CUSTOM_DATA)) { fresh = candidate; break; }
        }
        if (fresh == null) throw new IllegalStateException("no fresh compass origin in bounded 32-position fixture column");
        source = fresh;
        for (BlockPos pos : positions())
            require(level.getBlockState(pos).is(Blocks.AIR) && level.getBlockEntity(pos) == null,
                    "fixture starts with air at " + pos);
        owned = true;
        checkpoint(); // All five original states are known air, with no inventories/entities to restore.
        var piston = Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST);
        level.setBlock(source.west(), piston, 2);
        level.setBlock(source, Blocks.LODESTONE.defaultBlockState(), 2);
        level.setBlock(source.offset(3, 0, 0), Blocks.CHEST.defaultBlockState(), 2);
        Container chest = (Container) level.getBlockEntity(source.offset(3, 0, 0));
        ItemStack legacy = new ItemStack(Items.COMPASS);
        legacy.set(DataComponents.LODESTONE_TRACKER,
                new LodestoneTracker(Optional.of(GlobalPos.of(level.dimension(), source)), true));
        chest.setItem(0, legacy);
        var actor = ProbeActors.create(level, new GameProfile(UUID.fromString("72f60931-0508-46ae-8845-7cb69bb70b64"), "GV2CompassSave"));
        GameType previousMode = actor.gameMode.getGameModeForPlayer();
        actor.setGameMode(GameType.SURVIVAL);
        ItemStack previous = actor.getItemInHand(InteractionHand.MAIN_HAND);
        try {
            ItemStack bound = new ItemStack(Items.COMPASS);
            actor.setItemInHand(InteractionHand.MAIN_HAND, bound);
            Items.COMPASS.useOn(new UseOnContext(actor, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(source), Direction.UP, source, false)));
            require(bound.has(DataComponents.CUSTOM_DATA), "second chest compass uses native binding identity");
            chest.setItem(1, bound);
        } finally {
            actor.setItemInHand(InteractionHand.MAIN_HAND, previous);
            actor.setGameMode(previousMode);
        }
        level.setBlock(source.west().below(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 2);
        require(piston.triggerEvent(level, source.west(), 0, Direction.EAST.get3DDataValue()), "native piston moves lodestone before save");
        require(level.getBlockEntity(source.east()) instanceof PistonMovingBlockEntity, "native moving lodestone exists");
        ((PistonMovingBlockEntity) level.getBlockEntity(source.east())).finalTick();
        require(level.getBlockState(source.east()).is(Blocks.LODESTONE), "native lodestone settles before world save");
        require(!legacy.has(DataComponents.CUSTOM_DATA) && target(legacy, source), "stored legacy compass remains untouched at old coordinate before shutdown");
        chest.setChanged();
        level.setChunkForced(0, 0, originalForce);
        writeReport("PASS", ""); // Keep fixture blocks and recovery marker for the next process.
    }

    private void verify() {
        require(owned && level.getBlockState(source.east()).is(Blocks.LODESTONE), "fresh JVM loads moved lodestone from saved chunk");
        require(level.getBlockEntity(source.offset(3, 0, 0)) instanceof Container, "fresh JVM loads chest from disk");
        Container chest = (Container) level.getBlockEntity(source.offset(3, 0, 0));
        ItemStack legacy = chest.getItem(0), bound = chest.getItem(1);
        require(legacy.is(Items.COMPASS) && !legacy.has(DataComponents.CUSTOM_DATA) && target(legacy, source),
                "disk-loaded legacy compass still has untouched old target and no identity");
        require(bound.is(Items.COMPASS) && bound.has(DataComponents.CUSTOM_DATA) && target(bound, source),
                "native-bound companion compass retains identity and old coordinates across restart");
        var actor = ProbeActors.create(level, new GameProfile(UUID.fromString("72f60931-0508-46ae-8845-7cb69bb70b64"), "GV2CompassSave"));
        for (ItemStack stack : List.of(legacy, bound))
            stack.getItem().inventoryTick(stack, level, actor, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
        require(target(legacy, source.east()) && legacy.has(DataComponents.CUSTOM_DATA),
                "first native inventory tick resolves untouched legacy compass using persisted movement identity");
        require(target(bound, source.east()), "first native inventory tick resolves persisted native binding");
    }

    private boolean target(ItemStack stack, BlockPos pos) {
        LodestoneTracker tracker = stack.get(DataComponents.LODESTONE_TRACKER);
        return tracker != null && tracker.target().map(GlobalPos::pos).filter(pos::equals).isPresent();
    }

    private void cleanup() throws Exception {
        if (source == null) return;
        if (owned) {
            if (level.getChunkSource().getChunkNow(0, 0) == null)
                throw new IllegalStateException("retain recovery marker: fixture chunk unavailable during cleanup");
            var chest = level.getBlockEntity(source.offset(3, 0, 0));
            if (chest instanceof Container container) container.clearContent();
            for (BlockPos pos : positions()) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
            owned = false;
            require(positions().stream().allMatch(pos -> level.getBlockState(pos).isAir() && level.getBlockEntity(pos) == null),
                    "all fixture blocks and chest inventory restored to original air");
        }
        level.setChunkForced(0, 0, originalForce);
        require(level.getForceLoadedChunks().contains(ChunkPos.pack(0, 0)) == originalForce, "original forceload state restored");
        Files.deleteIfExists(marker);
    }

    private void require(boolean valid, String text) { if (!valid) throw new AssertionError(text); checks.add(text); }
    private void fail(Throwable failure) {
        failure.printStackTrace();
        try { cleanup(); } catch (Throwable cleanupFailure) { failure.addSuppressed(cleanupFailure); }
        writeReport("FAIL", failure.toString());
    }
    private void writeReport(String status, String error) {
        done = true;
        try { Files.writeString(report, new Gson().toJson(Map.of("status", status, "phase", phase,
                "pid", ProcessHandle.current().pid(), "checks", checks, "error", error))); }
        catch (Exception failure) { throw new RuntimeException(failure); }
    }
}
