package dev.serenoteny;

import eu.pb4.polymer.blocks.api.PolymerTexturedBlock;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static net.minecraft.commands.Commands.literal;

/** Read-only integration checks for registered content and server-side Polymer state. */
public final class VerificationCommand {
    private static final int LOOT_SAMPLES = 256;
    private static final int SCAN_RADIUS = 4;

    private VerificationCommand() {}

    /** Register from {@link Serenoteny#onInitialize()} after content is registered. */
    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(literal("serenoteny")
                        .then(literal("verify")
                                .requires(VerificationCommand::isAdmin)
                                .executes(context -> verify(context.getSource())))
                        .then(literal("scan")
                                .requires(VerificationCommand::isAdmin)
                                .executes(context -> scanLoaded(context.getSource())))));
    }

    private static boolean isAdmin(CommandSourceStack source) {
        return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    private static int verify(CommandSourceStack source) {
        var failures = new ArrayList<String>();
        checkRegistryEntries(failures);
        checkHarvestTools(failures);
        checkLootTable(source.getServer(), source.getLevel(), failures);
        checkSmeltingRecipe(source.getServer(), failures);
        checkCraftingRecipe(source.getServer(), source.getLevel(), failures);
        checkPolymerState(failures);

        if (failures.isEmpty()) {
            source.sendSuccess(() -> Component.literal("Serenoteny verify: PASS - registry, loot (" + LOOT_SAMPLES
                    + " samples per tool mode), harvest tools, smelting + nine-shard crafting recipes, and Polymer client state."), false);
            return 1;
        }

        source.sendFailure(Component.literal("Serenoteny verify: FAIL - " + String.join("; ", failures)));
        return 0;
    }

    private static void checkRegistryEntries(List<String> failures) {
        if (BuiltInRegistries.BLOCK.getOptional(Serenoteny.id("serenotenous_ore")).orElse(null) != Content.ORE) {
            failures.add("ore block registry entry missing/mismatched");
        }
        if (BuiltInRegistries.ITEM.getOptional(Serenoteny.id("serenotenous_ore")).orElse(null) != Content.ORE_ITEM) {
            failures.add("ore item registry entry missing/mismatched");
        }
        if (BuiltInRegistries.ITEM.getOptional(Serenoteny.id("serenotenous_shard")).orElse(null) != Content.SHARD) {
            failures.add("shard item registry entry missing/mismatched");
        }
        if (BuiltInRegistries.ITEM.getOptional(Serenoteny.id("serenotenous_orb")).orElse(null) != Content.ORB) {
            failures.add("orb item registry entry missing/mismatched");
        }
    }

    private static void checkHarvestTools(List<String> failures) {
        var state = Content.ORE.defaultBlockState();
        if (!new ItemStack(Items.STONE_PICKAXE).isCorrectToolForDrops(state)
                || !new ItemStack(Items.IRON_PICKAXE).isCorrectToolForDrops(state)
                || new ItemStack(Items.WOODEN_PICKAXE).isCorrectToolForDrops(state)
                || new ItemStack(Items.DIAMOND_AXE).isCorrectToolForDrops(state)) {
            failures.add("ore must require a stone-or-better pickaxe");
        }
        if (!Content.ORE_ITEM.getDescriptionId().equals(Content.ORE.getDescriptionId())) {
            failures.add("ore item must use the localized block name");
        }
    }

    private static void checkLootTable(MinecraftServer server, ServerLevel level, List<String> failures) {
        ResourceKey<LootTable> key = ResourceKey.create(Registries.LOOT_TABLE,
                Serenoteny.id("blocks/serenotenous_ore"));
        LootTable table = server.reloadableRegistries().getLootTable(key);
        if (table == LootTable.EMPTY) {
            failures.add("block loot table missing");
            return;
        }

        BlockPos origin = BlockPos.containing(0, 64, 0);
        BlockState state = Content.ORE.defaultBlockState();
        ItemStack noTool = ItemStack.EMPTY;
        LootParams normalParams = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(origin))
                .withParameter(LootContextParams.BLOCK_STATE, state)
                .withParameter(LootContextParams.TOOL, noTool)
                .create(LootContextParamSets.BLOCK);

        ItemStack silkPick = new ItemStack(Items.DIAMOND_PICKAXE);
        var silkTouch = server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(Enchantments.SILK_TOUCH);
        ItemEnchantments.Mutable enchantments = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        enchantments.set(silkTouch, 1);
        silkPick.set(DataComponents.ENCHANTMENTS, enchantments.toImmutable());
        LootParams silkParams = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(origin))
                .withParameter(LootContextParams.BLOCK_STATE, state)
                .withParameter(LootContextParams.TOOL, silkPick)
                .create(LootContextParamSets.BLOCK);

        for (int i = 1; i <= LOOT_SAMPLES; i++) {
            var normalDrops = table.getRandomItems(normalParams, i * 31L);
            int shardCount = 0;
            boolean onlyShards = true;
            for (ItemStack drop : normalDrops) {
                shardCount += drop.getCount();
                onlyShards &= drop.getItem() == Content.SHARD;
            }
            if (!onlyShards || shardCount < 1 || shardCount > 3) {
                failures.add("no-tool loot sample " + i + " was not 1-3 shards only");
                break;
            }

            var silkDrops = table.getRandomItems(silkParams, i * 47L);
            boolean onlyOre = !silkDrops.isEmpty();
            int oreCount = 0;
            for (ItemStack drop : silkDrops) {
                onlyOre &= drop.getItem() == Content.ORE_ITEM;
                oreCount += drop.getCount();
            }
            if (!onlyOre || oreCount != 1) {
                failures.add("silk-touch loot sample " + i + " was not exactly one ore item only");
                break;
            }
        }
    }

    private static void checkSmeltingRecipe(MinecraftServer server, List<String> failures) {
        ResourceKey<net.minecraft.world.item.crafting.Recipe<?>> key = ResourceKey.create(Registries.RECIPE,
                Serenoteny.id("serenotenous_ore_smelting"));
        RecipeHolder<?> holder = server.getRecipeManager().byKey(key).orElse(null);
        if (holder == null || !(holder.value() instanceof AbstractCookingRecipe recipe)) {
            failures.add("smelting recipe missing or not a cooking recipe");
            return;
        }
        ItemStack result = recipe.assemble(new SingleRecipeInput(new ItemStack(Content.ORE_ITEM)));
        if (result.isEmpty() || result.getItem() != Content.ORB || result.getCount() != 1) {
            failures.add("smelting recipe result is not one Serenotenous Orb");
        }
    }

    private static void checkCraftingRecipe(MinecraftServer server, ServerLevel level, List<String> failures) {
        ResourceKey<net.minecraft.world.item.crafting.Recipe<?>> key = ResourceKey.create(Registries.RECIPE,
                Serenoteny.id("serenotenous_orb_from_shards"));
        RecipeHolder<?> holder = server.getRecipeManager().byKey(key).orElse(null);
        if (holder == null || !(holder.value() instanceof ShapedRecipe recipe)) {
            failures.add("shard orb crafting recipe missing or not shaped");
            return;
        }
        var ingredients = new ArrayList<ItemStack>(9);
        for (int i = 0; i < 9; i++) ingredients.add(new ItemStack(Content.SHARD));
        CraftingInput input = CraftingInput.of(3, 3, ingredients);
        if (recipe.getWidth() != 3 || recipe.getHeight() != 3 || !recipe.matches(input, level)) {
            failures.add("shard orb recipe does not accept a full 3x3 shard grid");
            return;
        }
        ItemStack result = recipe.assemble(input);
        if (result.isEmpty() || result.getItem() != Content.ORB || result.getCount() != 1) {
            failures.add("nine-shard crafting result is not one Serenotenous Orb");
        }
    }

    private static int scanLoaded(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        BlockPos center = BlockPos.containing(source.getPosition());
        int centerChunkX = center.getX() >> 4;
        int centerChunkZ = center.getZ() >> 4;
        int chunksScanned = 0;
        int oreCount = 0;
        int oreChunks = 0;
        int invalidBiomeCount = 0;
        int invalidDepthCount = 0;
        int invalidChunkCount = 0;
        int minDepth = Integer.MAX_VALUE;
        int maxDepth = Integer.MIN_VALUE;
        int minChunkOreCount = Integer.MAX_VALUE;
        int maxChunkOreCount = Integer.MIN_VALUE;
        MutableBlockPos pos = new MutableBlockPos();

        // Fixed 9x9 chunk square. hasChunk + getChunkNow avoid loading/generating anything.
        for (int dx = -SCAN_RADIUS; dx <= SCAN_RADIUS; dx++) {
            for (int dz = -SCAN_RADIUS; dz <= SCAN_RADIUS; dz++) {
                int cx = centerChunkX + dx;
                int cz = centerChunkZ + dz;
                if (!level.hasChunk(cx, cz)) continue;
                var chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                chunksScanned++;
                int chunkOreCount = 0;
                int[] surfaceHeights = SurfaceProfile.capture(chunk);
                var sections = chunk.getSections();
                for (int sectionIndex = 0; sectionIndex < sections.length; sectionIndex++) {
                    var section = sections[sectionIndex];
                    if (!section.maybeHas(state -> state.is(Content.ORE))) continue;
                    int sectionMinY = chunk.getMinY() + (sectionIndex << 4);
                    for (int localX = 0; localX < 16; localX++) {
                        int worldX = cx * 16 + localX;
                        for (int localZ = 0; localZ < 16; localZ++) {
                            int worldZ = cz * 16 + localZ;
                            int surfaceY = surfaceHeights[localX * 16 + localZ];
                            for (int sectionY = 0; sectionY < 16; sectionY++) {
                                int y = sectionMinY + sectionY;
                                if (!section.getBlockState(localX, sectionY, localZ).is(Content.ORE)) continue;
                                chunkOreCount++;
                                oreCount++;
                                int depth = surfaceY - y;
                                minDepth = Math.min(minDepth, depth);
                                maxDepth = Math.max(maxDepth, depth);
                                if (depth < 0 || depth > 10) invalidDepthCount++;
                                pos.set(worldX, y, worldZ);
                                if (!level.getBiome(pos).is(OreGeneration.BIOMES)) invalidBiomeCount++;
                            }
                        }
                    }
                }
                if (chunkOreCount > 0) {
                    oreChunks++;
                    minChunkOreCount = Math.min(minChunkOreCount, chunkOreCount);
                    maxChunkOreCount = Math.max(maxChunkOreCount, chunkOreCount);
                    if (chunkOreCount < 15 || chunkOreCount > 30) invalidChunkCount++;
                }
            }
        }

        String depthSummary = oreCount == 0 ? "no ore found" : "depth=" + minDepth + ".." + maxDepth;
        String chunkSummary = oreChunks == 0 ? "no ore-bearing chunks"
                : "ore-bearing chunk count=" + oreChunks + ", per-chunk ore=" + minChunkOreCount + ".." + maxChunkOreCount;
        String message = "Serenoteny scan: radius=" + SCAN_RADIUS + " chunks, loaded chunks=" + chunksScanned
                + ", ore blocks=" + oreCount + ", invalid biome=" + invalidBiomeCount + ", invalid depth="
                + invalidDepthCount + ", invalid per-chunk size=" + invalidChunkCount + ", " + depthSummary
                + ", " + chunkSummary
                + ". No chunks were loaded or generated by this scan.";
        if (invalidBiomeCount == 0 && invalidDepthCount == 0 && invalidChunkCount == 0) {
            source.sendSuccess(() -> Component.literal(message), false);
            return 1;
        }
        source.sendFailure(Component.literal(message));
        return 0;
    }

    private static void checkPolymerState(List<String> failures) {
        if (!(Content.ORE instanceof PolymerTexturedBlock polymerBlock)) {
            failures.add("ore block is not registered as a Polymer textured block");
            return;
        }
        BlockState clientState = polymerBlock.getPolymerBlockState(Content.ORE.defaultBlockState(), null);
        if (clientState == null || clientState.isAir()
                || !"minecraft".equals(BuiltInRegistries.BLOCK.getKey(clientState.getBlock()).getNamespace())) {
            failures.add("Polymer client block state is missing or not vanilla-compatible");
        }
    }
}
