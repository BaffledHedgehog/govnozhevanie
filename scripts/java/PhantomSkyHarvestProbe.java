package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Console-only native survival harvesting and drop-conservation check for celestial blocks. */
public final class PhantomSkyHarvestProbe implements ModInitializer {
    private static final BlockPos BASE = new BlockPos(4, 250, 4);
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    private final List<ItemEntity> drops = new ArrayList<>();
    private ServerLevel level;
    private ServerPlayer player;
    private boolean forced, done;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            int cx = BASE.getX() >> 4, cz = BASE.getZ() >> 4;
            forced = !level.getForceLoadedChunks().contains(ChunkPos.pack(cx, cz));
            if (forced) level.setChunkForced(cx, cz, true);
            level.getChunk(cx, cz);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null) return;
            var chunk = ChunkPos.containing(BASE);
            if (!level.areEntitiesLoaded(chunk.pack()) || !level.areEntitiesActuallyLoadedAndTicking(chunk)) return;
            try { run(server); finish(server, null); }
            catch (Throwable failure) { finish(server, failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done) finish(server, new AssertionError("server stopped before sky harvest probe"));
        });
    }

    private void run(MinecraftServer server) {
        var profile = new GameProfile(UUID.randomUUID(), "GV2SkyHarvest");
        player = ProbeActors.create(level, profile);
        new ProbePackets(player);
        player.initInventoryMenu();
        player.setGameMode(GameType.SURVIVAL);

        List<HarvestCase> cases = new ArrayList<>();
        for (var test : List.of(
                new HarvestBlock("day sky", Content.DAY_SKY_BLOCK, Content.DAY_SKY_BLOCK_ITEM, false),
                new HarvestBlock("night sky", Content.NIGHT_SKY_BLOCK, Content.NIGHT_SKY_BLOCK_ITEM, false),
                new HarvestBlock("current sky", Content.SKY_BLOCK, Content.SKY_BLOCK_ITEM, false),
                new HarvestBlock("End sky", Content.END_SKY_BLOCK, Content.END_SKY_BLOCK_ITEM, false))) {
            for (Item tool : new Item[]{Items.AIR, Items.STICK, Items.WOODEN_PICKAXE})
                cases.add(new HarvestCase(test, tool));
        }
        for (var test : List.of(
                new HarvestBlock("sun", Content.SUN_BLOCK, Content.SUN_BLOCK_ITEM, true),
                new HarvestBlock("moon", Content.MOON_BLOCK, Content.MOON_BLOCK_ITEM, true))) {
            for (Item tool : new Item[]{Items.WOODEN_PICKAXE, Items.IRON_PICKAXE})
                cases.add(new HarvestCase(test, tool));
        }

        for (int i = 0; i < cases.size(); i++) {
            var test = cases.get(i);
            BlockPos pos = BASE.offset((i % 4) * 3, 0, (i / 4) * 3);
            AABB area = new AABB(pos).inflate(1.0);
            require(level.getBlockState(pos).isAir(), "probe position is empty: " + pos);
            require(level.getEntitiesOfClass(ItemEntity.class, area).isEmpty(), "no pre-existing item entities at " + pos);
            originals.putIfAbsent(pos, level.getBlockState(pos));
            level.setBlock(pos, test.block.block().defaultBlockState(), 3);
            BlockState state = level.getBlockState(pos);
            if (test.block.requiresPickaxe()) {
                require(state.is(BlockTags.MINEABLE_WITH_PICKAXE), test.block.label() + " has the native pickaxe mineable tag");
            } else {
                require(!state.requiresCorrectToolForDrops(), test.block.label() + " drops without a correct-tool requirement");
            }
            player.setPos(pos.getX() + .5, pos.getY() + .5, pos.getZ() + 2.5);
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                    test.tool == Items.AIR ? ItemStack.EMPTY : new ItemStack(test.tool));
            if (test.block.requiresPickaxe()) {
                require(player.getMainHandItem().isCorrectToolForDrops(state),
                        label(test.tool) + " is a correct tool for " + test.block.label());
            }
            var predicted=Block.getDrops(state,level,pos,null,player,player.getMainHandItem());
            require(predicted.size()==1&&predicted.getFirst().is(test.block.item())&&predicted.getFirst().getCount()==1,
                    "native loot table returns exactly its own block: " + test.block.label() + " = " + predicted);
            require(player.gameMode.destroyBlock(pos), "survival destroy succeeds: " + test.block.label() + " with " + label(test.tool));

            List<ItemEntity> foundAll = level.getEntitiesOfClass(ItemEntity.class, area);
            drops.addAll(foundAll);
            List<ItemEntity> found = foundAll.stream().filter(entity -> entity.getItem().is(test.block.item())).toList();
            require(foundAll.size() == 1 && found.size() == 1 && found.getFirst().getItem().getCount() == 1,
                    "one matching block item drops: " + test.block.label() + " with " + label(test.tool)
                            + ", entities=" + found.size());
            player.gameMode.destroyBlock(pos);
            require(level.getBlockState(pos).isAir(), "repeat break leaves air: " + test.block.label());
            List<ItemEntity> afterRepeatedBreakAll = level.getEntitiesOfClass(ItemEntity.class, area);
            drops.addAll(afterRepeatedBreakAll);
            List<ItemEntity> afterRepeatedBreak = afterRepeatedBreakAll.stream()
                    .filter(entity -> entity.getItem().is(test.block.item())).toList();
            require(afterRepeatedBreakAll.size() == 1 && afterRepeatedBreak.size() == 1
                            && afterRepeatedBreak.getFirst().getItem().getCount() == 1,
                    "repeat break does not duplicate drop: " + test.block.label() + " with " + label(test.tool));
            afterRepeatedBreak.forEach(ItemEntity::discard);
            drops.removeAll(afterRepeatedBreak);
            level.setBlock(pos, originals.get(pos), 3);
        }
    }

    private static String label(Item tool) { return tool == Items.AIR ? "empty hand" : tool.toString(); }
    private void require(boolean valid, String message) {
        (valid ? checks : failures).add(message);
        if (!valid) throw new AssertionError(message);
    }

    private void finish(MinecraftServer server, Throwable error) {
        if (done) return;
        done = true;
        if (error != null) failures.add(error.toString());
        try {
            drops.forEach(ItemEntity::discard);
            originals.forEach((pos, state) -> level.setBlock(pos, state, 3));
            if (player != null) player.discard();
            if (forced) level.setChunkForced(BASE.getX() >> 4, BASE.getZ() >> 4, false);
            var report = Map.of("status", failures.isEmpty() ? "PASS" : "FAIL", "checks", checks, "failures", failures);
            String json = new GsonBuilder().setPrettyPrinting().create().toJson(report);
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), json);
            System.out.println("PHANTOM_SKY_HARVEST_PROBE " + json);
        } catch (Exception failure) {
            throw new RuntimeException(failure);
        }
    }

    private record HarvestBlock(String label, Block block, Item item, boolean requiresPickaxe) { }
    private record HarvestCase(HarvestBlock block, Item tool) { }
}
