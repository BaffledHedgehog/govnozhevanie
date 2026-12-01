package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Server fixture for a vanilla-client furnace quick-move synchronization check. */
public final class FurnaceClickSyncFixture implements ModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.clickSyncWork",
            "E:/servers_mew/govnozhevanie/.tools/scanner-beam-check/furnace-click-sync"));
    private static final GsonBuilder JSON = new GsonBuilder().setPrettyPrinting();
    private final List<String> checks = new ArrayList<>();
    private ServerPlayer player;
    private ServerLevel level;
    private BlockPos furnacePos;
    private BlockPos blastFurnacePos;
    private BlockState originalFurnaceState;
    private BlockState originalBlastFurnaceState;
    private AbstractFurnaceBlockEntity furnace;
    private AbstractFurnaceBlockEntity blastFurnace;
    private long startedAt;
    private int ticks;
    private int stage;
    private boolean oldInvulnerable, oldNoGravity;
    private net.minecraft.world.phys.Vec3 oldPosition;
    private int cookingTicks;

    @Override public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if ("GV2FurnaceTest".equals(handler.player.getGameProfile().name())) {
                player = handler.player;
                oldPosition=player.position();
                oldInvulnerable=player.getAbilities().invulnerable;oldNoGravity=player.isNoGravity();
                player.getAbilities().invulnerable=true;player.onUpdateAbilities();player.setNoGravity(true);player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);player.resetFallDistance();
                level = (ServerLevel) player.level();
                startedAt = System.currentTimeMillis();
                ticks = 0;
                stage = 0;
                clearOldSignals();
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (handler.player == player) server.execute(this::restoreBlocks);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> restoreBlocks());
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
    }

    private void tick(MinecraftServer server) {
        if (player == null || player.isRemoved() || stage == 4) return;
        try {
            if (stage == 0) {
                if (++ticks < 20 || !fresh("client-ready")) return;
                prepareNormal();
                stage = 1;
                return;
            }
            if (stage == 1 && fresh("normal-done")) {
                validate("normal", furnace, 1);
                prepareBlast();
                stage = 2;
            } else if (stage == 2 && fresh("blast-done")) {
                validate("blast", blastFurnace, 64);
                // Retain a single input for the cooking phase: 26.3 fuel components
                // may speed up native cooking depending on the furnace type.
                blastFurnace.setItem(0, new ItemStack(Content.ORE_ITEM, 1));
                blastFurnace.setItem(1, new ItemStack(Items.COAL, 1));
                blastFurnace.setChanged();
                cookingTicks = 0;
                stage = 3;
            } else if (stage == 3 && ++cookingTicks >= 120) {
                validateBlastCooking();
                write("server-result.json", report("PASS"));
                write("complete", "done");
                stage = 4;
            }
        } catch (Throwable failure) {
            failure.printStackTrace();
            try {
                JsonObject result = report("FAIL");
                result.addProperty("error", failure.toString());
                write("server-result.json", result);
                write("complete", "failed");
            } catch (Exception outputFailure) {
                outputFailure.printStackTrace();
            }
            stage = 4;
        }
    }

    private void prepareNormal() throws Exception {
        checkStackLimit("vanilla spyglass", Items.SPYGLASS);
        checkStackLimit("custom reacting spyglass", Content.REACTING_SPYGLASS);
        preparePositions();
        place(furnacePos, Blocks.FURNACE);
        furnace = (AbstractFurnaceBlockEntity) level.getBlockEntity(furnacePos);
        if (furnace == null) throw new IllegalStateException("normal furnace block entity missing");
        openCase(furnace, 1, "normal-ready");
    }

    private void prepareBlast() throws Exception {
        player.closeContainer();
        place(blastFurnacePos, Blocks.BLAST_FURNACE);
        blastFurnace = (AbstractFurnaceBlockEntity) level.getBlockEntity(blastFurnacePos);
        if (blastFurnace == null) throw new IllegalStateException("blast furnace block entity missing");
        openCase(blastFurnace, 64, "blast-ready");
    }

    private void preparePositions() {
        player.teleportTo(level, player.getX(), 220, player.getZ(), java.util.Set.of(), player.getYRot(), player.getXRot(), false);
        BlockPos feet = player.blockPosition();
        furnacePos = feet.relative(player.getDirection(), 2);
        blastFurnacePos = feet.relative(player.getDirection(), 4);
    }

    private void place(BlockPos pos, Block block) {
        BlockState original = level.getBlockState(pos);
        if (!original.isAir()) throw new IllegalStateException("test position is occupied: " + pos + " by " + original);
        if (pos.equals(furnacePos)) originalFurnaceState = original;
        else originalBlastFurnaceState = original;
        level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_ALL);
        var entity = level.getBlockEntity(pos);
        if (!(entity instanceof AbstractFurnaceBlockEntity furnaceEntity))
            throw new IllegalStateException("expected furnace at " + pos + ", got " + entity);
        furnaceEntity.clearContent();
        furnaceEntity.setChanged();
    }

    private void openCase(AbstractFurnaceBlockEntity entity, int count, String readyFile) throws Exception {
        player.getInventory().clearContent();
        player.getInventory().setItem(0, new ItemStack(Items.SPYGLASS, 64));
        player.getInventory().setItem(1, new ItemStack(Content.REACTING_SPYGLASS, 64));
        player.getInventory().setItem(9, new ItemStack(Content.ORE_ITEM, count));
        player.openMenu(entity);
        player.containerMenu.broadcastFullState();
        write(readyFile, count + "");
    }

    private void checkStackLimit(String name, net.minecraft.world.item.Item item) {
        int max = new ItemStack(item).getMaxStackSize();
        boolean pass = max == 64;
        checks.add(name + " default max=" + max + (pass ? " PASS" : " FAIL"));
        if (!pass) throw new IllegalStateException(name + " default stack limit=" + max + ", expected=64");
    }

    private void validate(String name, AbstractFurnaceBlockEntity entity, int expected) throws Exception {
        int input = entity.getItem(0).getCount();
        int remaining = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(Content.ORE_ITEM)) remaining += stack.getCount();
        }
        boolean pass = input == expected && remaining == 0;
        checks.add(name + ": input=" + input + ", player=" + remaining + ", expected=" + expected
                + (pass ? " PASS" : " FAIL"));
        JsonObject result = new JsonObject();
        result.addProperty("status", pass ? "PASS" : "FAIL");
        result.addProperty("input_count", input);
        result.addProperty("player_count", remaining);
        result.addProperty("expected_count", expected);
        write(name + "-server.json", result);
        if (!pass) throw new IllegalStateException(name + " authoritative quick-move state mismatch");
    }

    private void validateBlastCooking() throws Exception {
        int input = blastFurnace.getItem(0).getCount();
        ItemStack output = blastFurnace.getItem(2);
        boolean pass = input == 0 && output.is(Content.ORB) && output.getCount() == 1;
        checks.add("blast furnace native recipe after " + cookingTicks + " world ticks: input=" + input
                + ", output=" + output + (pass ? " PASS" : " FAIL"));
        JsonObject result = new JsonObject();
        result.addProperty("status", pass ? "PASS" : "FAIL");
        result.addProperty("world_ticks", cookingTicks);
        result.addProperty("input_count", input);
        result.addProperty("output_item", net.minecraft.core.registries.BuiltInRegistries.ITEM
                .getKey(output.getItem()).toString());
        result.addProperty("output_count", output.getCount());
        write("blast-cooking-server.json", result);
        if (!pass) throw new IllegalStateException("blast furnace did not cook one native ore recipe in time");
    }

    private JsonObject report(String status) {
        JsonObject result = new JsonObject();
        result.addProperty("status", status);
        result.add("checks", JSON.create().toJsonTree(checks));
        result.addProperty("ticks", ticks);
        return result;
    }

    private boolean fresh(String name) throws Exception {
        Path path = WORK.resolve(name);
        return Files.exists(path) && Files.getLastModifiedTime(path).toMillis() >= startedAt;
    }

    private void write(String name, String content) throws Exception {
        Files.createDirectories(WORK);
        Files.writeString(WORK.resolve(name), content + "\n");
    }

    private void write(String name, JsonObject content) throws Exception {
        write(name, JSON.create().toJson(content));
    }

    private void clearOldSignals() {
        try {
            Files.createDirectories(WORK);
            for (String name : List.of("normal-ready", "normal-done", "normal-client.json", "normal-server.json",
                    "blast-ready", "blast-done", "blast-client.json", "blast-server.json",
                    "blast-cooking-server.json", "server-result.json", "client-result.json", "complete")) {
                Files.deleteIfExists(WORK.resolve(name));
            }
        } catch (Exception failure) {
            throw new IllegalStateException("cannot clear furnace probe signals", failure);
        }
    }

    private void restoreBlocks() {
        if(player!=null){player.getAbilities().invulnerable=oldInvulnerable;player.onUpdateAbilities();player.setNoGravity(oldNoGravity);player.resetFallDistance();player.getInventory().clearContent();if(oldPosition!=null)player.teleportTo(level,oldPosition.x,oldPosition.y,oldPosition.z,java.util.Set.of(),player.getYRot(),player.getXRot(),false);}
        if (level == null) return;
        if (furnacePos != null && originalFurnaceState != null)
            level.setBlock(furnacePos, originalFurnaceState, Block.UPDATE_ALL);
        if (blastFurnacePos != null && originalBlastFurnaceState != null)
            level.setBlock(blastFurnacePos, originalBlastFurnaceState, Block.UPDATE_ALL);
    }
}
