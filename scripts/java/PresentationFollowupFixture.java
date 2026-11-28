package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Disposable native-client fixture for spyglass arm pose and bundle fullness projection. */
public final class PresentationFollowupFixture implements ModInitializer {
    private static final String ACTOR = "GV2LookTest";
    private static final int X = 64, Y = 250, Z = 64, TIMEOUT = 1300;
    private static final Path OUTPUT = Path.of("presentation-followup-server.json");
    private final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> originals = new LinkedHashMap<>();
    private final List<ItemStack> oldInventory = new ArrayList<>();
    private ServerPlayer player;
    private ServerLevel level;
    private Vec3 returnPos;
    private float returnYaw, returnPitch;
    private GameType returnMode;
    private boolean returnFlying, forcedChunk, prepared, done;
    private int age, returnSelectedSlot;

    @Override public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (!handler.player.getGameProfile().name().equals(ACTOR)) return;
            if (player != null && !done) finish("REPLACED");
            reset();
            player = handler.player;
            level = server.overworld();
            prepare();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (handler.player == player) server.execute(() -> finish("DISCONNECTED"));
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> tick());
        System.out.println("[presentation-followup-fixture] waiting for " + ACTOR);
    }

    private void reset() {
        originals.clear(); oldInventory.clear(); age = 0; prepared = false; done = false; forcedChunk = false;
    }

    private void prepare() {
        returnPos = player.position(); returnYaw = player.getYRot(); returnPitch = player.getXRot();
        returnMode = player.gameMode.getGameModeForPlayer(); returnFlying = player.getAbilities().flying;
        returnSelectedSlot = player.getInventory().getSelectedSlot();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++)
            oldInventory.add(player.getInventory().getItem(i).copy());
        player.closeContainer(); player.getInventory().clearContent(); player.setGameMode(GameType.SPECTATOR);
        var chunk = new ChunkPos(X >> 4, Z >> 4);
        if (!level.getForceLoadedChunks().contains(chunk.pack())) {
            level.setChunkForced(chunk.x(), chunk.z(), true);
            forcedChunk = true;
        }
    }

    private void tick() {
        if (done || player == null) return;
        if (++age > TIMEOUT) { finish("TIMEOUT"); return; }
        if (prepared || level.getChunkSource().getChunkNow(X >> 4, Z >> 4) == null) return;
        try {
            preparePlatform();
            var single = discBundle(1);
            var pair = discBundle(2);
            var full = discBundle(64);
            var nbtSingle = nbtDiscBundle();
            player.getInventory().setItem(0, new ItemStack(Content.REACTING_SPYGLASS));
            player.getInventory().setItem(1, single);
            player.getInventory().setItem(2, pair);
            player.getInventory().setItem(3, full);
            player.getInventory().setItem(4, nbtSingle);
            player.getInventory().setSelectedSlot(0);
            player.setGameMode(GameType.SURVIVAL);
            player.getAbilities().flying = false; player.onUpdateAbilities();
            player.teleportTo(level, X + 2.5, Y, Z + 2.5, Set.of(), 0, 0, false);
            player.inventoryMenu.broadcastFullState();
            prepared = true;
            System.out.println("[presentation-followup-fixture] prepared 1/64, 2/64, full bundle cases at " + X + "," + Y + "," + Z);
        } catch (Throwable failure) {
            failure.printStackTrace();
            finish("SETUP_FAIL");
        }
    }

    private void preparePlatform() {
        for (int x = X; x < X + 8; x++) for (int z = Z; z < Z + 8; z++) {
            put(new BlockPos(x, Y - 1, z), Blocks.STONE.defaultBlockState());
            for (int y = Y; y < Y + 4; y++) put(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
        }
    }

    private ItemStack discBundle(int count) {
        var disc = new ItemStack(Items.MUSIC_DISC_13, count);
        var template = ItemStackTemplate.fromNonEmptyStack(disc);
        int max = template.getMaxStackSize();
        Integer patchMax = template.components().get(DataComponentMap.EMPTY, DataComponents.MAX_STACK_SIZE);
        var contents = new BundleContents(List.of(template));
        if (max != 64 || !Integer.valueOf(64).equals(patchMax)
                || !contents.weight().getOrThrow().equals(org.apache.commons.lang3.math.Fraction.getReducedFraction(count, 64)))
            throw new IllegalStateException("server bundle template mismatch count=" + count + " max=" + max
                    + " patch=" + patchMax + " weight=" + contents.weight().getOrThrow());
        var bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, contents);
        return bundle;
    }

    private ItemStack nbtDiscBundle() {
        var template = new ItemStackTemplate(Items.MUSIC_DISC_13.builtInRegistryHolder(), 1,
                net.minecraft.core.component.DataComponentPatch.EMPTY);
        var contents = new BundleContents(List.of(template));
        if (template.getMaxStackSize() != 64
                || !contents.weight().getOrThrow().equals(org.apache.commons.lang3.math.Fraction.getFraction(1, 64)))
            throw new IllegalStateException("NBT-style disc template mismatch max=" + template.getMaxStackSize()
                    + " weight=" + contents.weight().getOrThrow());
        var bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, contents);
        return bundle;
    }

    private void put(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        originals.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, 3);
    }

    private void finish(String status) {
        if (done) return;
        done = true;
        String result = "{\"status\":\"" + status + "\",\"fixture\":\"native_bundle_and_spyglass\",\"prepared\":" + prepared + "}";
        if (level != null) for (var entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
        if (player != null && player.connection != null) {
            player.stopUsingItem();
            player.getInventory().clearContent();
            for (int i = 0; i < oldInventory.size(); i++) player.getInventory().setItem(i, oldInventory.get(i));
            player.getInventory().setSelectedSlot(returnSelectedSlot);
            player.inventoryMenu.broadcastFullState();
            if (returnPos != null) player.teleportTo(level, returnPos.x, returnPos.y, returnPos.z,
                    Set.of(), returnYaw, returnPitch, false);
            if (returnMode != null) player.setGameMode(returnMode);
            player.getAbilities().flying = returnFlying; player.onUpdateAbilities();
        }
        if (level != null && forcedChunk) level.setChunkForced(X >> 4, Z >> 4, false);
        try { Files.writeString(OUTPUT, result); }
        catch (Exception failure) { failure.printStackTrace(); }
        System.out.println("GV2_PRESENTATION_FOLLOWUP_SERVER " + result);
    }
}
