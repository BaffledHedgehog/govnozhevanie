package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Native player, hopper, extraction, popout, and break conservation checks for stacked records. */
public final class JukeboxStackSafetyProbe implements ModInitializer {
    private static final BlockPos JUKEBOX = new BlockPos(-604, 211, 568);
    private static final BlockPos HOPPER = JUKEBOX.east();
    private final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> original = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>();
    private ServerLevel level;
    private JukeboxBlockEntity jukebox;
    private HopperBlockEntity hopper;
    private int age;
    private int stage;
    private boolean forced;
    private boolean done;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done && level != null) finish(server, new AssertionError("server stopped before jukebox probe completed"));
        });
    }

    private void tick(MinecraftServer server) {
        if (done) return;
        try {
            if (level == null) {
                level = server.overworld();
                int cx = JUKEBOX.getX() >> 4, cz = JUKEBOX.getZ() >> 4;
                forced = !level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(cx, cz));
                if (forced) level.setChunkForced(cx, cz, true);
                level.getChunk(cx, cz);
                snapshot(JUKEBOX);
                snapshot(HOPPER);
                level.setBlock(JUKEBOX, Blocks.JUKEBOX.defaultBlockState(), 3);
                jukebox = (JukeboxBlockEntity) level.getBlockEntity(JUKEBOX);
                require(jukebox != null, "native jukebox block entity created");
                return;
            }
            if (++age > 1200) throw new AssertionError("jukebox probe timed out at stage " + stage);
            if (stage == 0) {
                ServerPlayer player = fake(level);
                player.setPos(JUKEBOX.getX() + .5, JUKEBOX.getY() + .5, JUKEBOX.getZ() + 2.5);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.MUSIC_DISC_13, 64));
                var hit = new BlockHitResult(Vec3.atCenterOf(JUKEBOX), Direction.UP, JUKEBOX, false);
                var result = player.gameMode.useItemOn(player, level,
                        player.getItemInHand(InteractionHand.MAIN_HAND), InteractionHand.MAIN_HAND, hit);
                require(result.consumesAction() && jukebox.getTheItem().getCount() == 1,
                        "player interaction inserts one disc: result=" + result + ", jukebox=" + jukebox.getTheItem());
                require(player.getMainHandItem().getCount() == 63,
                        "player retains 63 discs: hand=" + player.getMainHandItem());
                jukebox.setTheItem(ItemStack.EMPTY);
                level.setBlock(HOPPER, Blocks.HOPPER.defaultBlockState()
                        .setValue(HopperBlock.FACING, Direction.WEST), 3);
                hopper = (HopperBlockEntity) level.getBlockEntity(HOPPER);
                hopper.setItem(0, new ItemStack(Items.MUSIC_DISC_13, 64));
                hopper.setChanged();
                stage = 1;
                age = 0;
                return;
            }
            if (stage == 1) {
                if (jukebox.getTheItem().getCount() != 1 || hopper.getItem(0).getCount() != 63) return;
                require(true, "native hopper inserts one and retains 63");
                hopper.clearContent();
                jukebox.setTheItem(new ItemStack(Items.MUSIC_DISC_13, 64)); // legacy invalid stack
                SimpleContainer destination = new SimpleContainer(1);
                destination.setItem(0, new ItemStack(Items.MUSIC_DISC_13, 63));
                // Native hopper extraction first removes exactly one item. The
                // jukebox's canTakeItem deliberately requires an empty destination
                // slot, so a bulk helper with a nearly full one-slot container is
                // not a valid test of its split contract.
                ItemStack extracted = jukebox.removeItem(0, 1);
                require(extracted.getCount() == 1 && jukebox.getTheItem().getCount() == 63,
                        "native one-record extraction preserves the legacy remainder");
                ItemStack remainder = HopperBlockEntity.addItem(jukebox, destination, extracted, null);
                require(remainder.isEmpty() && destination.getItem(0).getCount() == 64
                                && jukebox.getTheItem().getCount() == 63,
                        "partial destination extraction conserves legacy stack: remainder=" + remainder
                                + ", destination=" + destination.getItem(0)
                                + ", jukebox=" + jukebox.getTheItem());
                jukebox.setTheItem(ItemStack.EMPTY);
                age = 0;
                stage = 2;
                return;
            }
            if (stage == 2) {
                if (!level.isPositionTickingWithEntitiesLoaded(net.minecraft.world.level.ChunkPos.containing(JUKEBOX).pack())) return;
                jukebox.setTheItem(new ItemStack(Items.MUSIC_DISC_13, 64));
                jukebox.popOutTheItem();
                require(jukebox.getTheItem().isEmpty() && droppedCount() == 64,
                        "explicit jukebox popout ejects whole legacy stack once: stored="+jukebox.getTheItem()+", drops="+droppedCount());
                discardDrops();
                jukebox.setTheItem(new ItemStack(Items.MUSIC_DISC_13, 64));
                require(level.destroyBlock(JUKEBOX, false), "native jukebox break succeeds");
                require(droppedCount() == 64, "native break ejects whole legacy stack once");
                finish(server, null);
            }
        } catch (Throwable error) {
            error.printStackTrace();
            finish(server, error);
        }
    }

    private void snapshot(BlockPos pos) {
        if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
            throw new AssertionError("occupied jukebox fixture cell: " + pos);
        original.put(pos, level.getBlockState(pos));
    }

    private long droppedCount() {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(JUKEBOX).inflate(3)).stream()
                .filter(item -> item.getItem().is(Items.MUSIC_DISC_13)).mapToLong(item -> item.getItem().getCount()).sum();
    }

    private void discardDrops() {
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, new AABB(JUKEBOX).inflate(3)))
            if (item.getItem().is(Items.MUSIC_DISC_13)) item.discard();
    }

    private static ServerPlayer fake(ServerLevel level) {
        String name = "JukeboxStackProbe";
        ServerPlayer player = ProbeActors.create(level,
                new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), name));
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private void require(boolean passed, String label) {
        checks.add((passed ? "PASS " : "FAIL ") + label);
        if (!passed) throw new AssertionError(label);
    }

    private void finish(MinecraftServer server, Throwable error) {
        if (done) return;
        done = true;
        try {
            if (hopper != null) hopper.clearContent();
            discardDrops();
            for (var entry : original.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
            if (forced) level.setChunkForced(JUKEBOX.getX() >> 4, JUKEBOX.getZ() >> 4, false);
            var report = new LinkedHashMap<String,Object>();
            report.put("status", error == null ? "PASS" : "FAIL");
            report.put("checks", checks);
            if (error != null) report.put("error", error.toString());
            String json = new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(report);
            System.out.println("GV2_JUKEBOX_STACK_PROBE " + json);
            String output = System.getProperty("gv2.jukeboxStackOutput");
            if (output != null && !output.isBlank()) Files.writeString(Path.of(output), json + System.lineSeparator());
        } catch (Exception failure) { failure.printStackTrace(); }
        if (!Boolean.getBoolean("gv2.probesNoHalt")) server.halt(false);
    }
}
