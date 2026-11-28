package dev.govnoshevanie2;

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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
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

    /** Register from {@link Govnoshevanie2#onInitialize()} after content is registered. */
    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(literal("govnoshevanie2")
                        .requires(VerificationCommand::isConsole)
                        .then(literal("verify")
                                .executes(context -> verify(context.getSource())))
                        .then(literal("scan")
                                .executes(context -> scanLoaded(context.getSource())))));
    }

    private static boolean isConsole(CommandSourceStack source) {
        return source.getEntity() == null && "Server".equals(source.getTextName());
    }

    private static int verify(CommandSourceStack source) {
        var failures = new ArrayList<Component>();
        checkRegistryEntries(failures);
        checkHarvestTools(failures);
        checkOreMovement(failures);
        checkLootTable(source.getServer(), source.getLevel(), failures);
        checkSmeltingRecipe(source.getServer(), source.getLevel(), failures);
        checkCraftingRecipe(source.getServer(), source.getLevel(), failures);
        checkMachineRecipes(source.getServer(), source.getLevel(), failures);
        checkPolymerState(failures);

        if (failures.isEmpty()) {
            source.sendSuccess(() -> Diagnostics.message("govnoshevanie2.command.verify.pass", LOOT_SAMPLES), false);
            return 1;
        }

        var details = Component.empty();
        for (int i = 0; i < failures.size(); i++) {
            if (i > 0) details.append(Component.literal("; "));
            details.append(failures.get(i));
        }
        source.sendFailure(Diagnostics.message("govnoshevanie2.command.verify.fail", details));
        return 0;
    }

    private static void checkRegistryEntries(List<Component> failures) {
        if (BuiltInRegistries.BLOCK.getOptional(Govnoshevanie2.id("serenotenous_ore")).orElse(null) != Content.ORE) {
            failures.add(Diagnostics.message("govnoshevanie2.verify.registry_ore_block"));
        }
        if (BuiltInRegistries.ITEM.getOptional(Govnoshevanie2.id("serenotenous_ore")).orElse(null) != Content.ORE_ITEM) {
            failures.add(Diagnostics.message("govnoshevanie2.verify.registry_ore_item"));
        }
        if (BuiltInRegistries.ITEM.getOptional(Govnoshevanie2.id("serenotenous_shard")).orElse(null) != Content.SHARD) {
            failures.add(Diagnostics.message("govnoshevanie2.verify.registry_shard"));
        }
        if (BuiltInRegistries.ITEM.getOptional(Govnoshevanie2.id("serenotenous_orb")).orElse(null) != Content.ORB) {
            failures.add(Diagnostics.message("govnoshevanie2.verify.registry_orb"));
        }
    }

    private static void checkHarvestTools(List<Component> failures) {
        var state = Content.ORE.defaultBlockState();
        if (!new ItemStack(Items.STONE_PICKAXE).isCorrectToolForDrops(state)
                || !new ItemStack(Items.IRON_PICKAXE).isCorrectToolForDrops(state)
                || new ItemStack(Items.WOODEN_PICKAXE).isCorrectToolForDrops(state)
                || new ItemStack(Items.DIAMOND_AXE).isCorrectToolForDrops(state)) {
            failures.add(Diagnostics.message("govnoshevanie2.verify.harvest_tools"));
        }
        if (!Content.ORE_ITEM.getDescriptionId().equals(Content.ORE.getDescriptionId())) {
            failures.add(Diagnostics.message("govnoshevanie2.verify.ore_item_name"));
        }
    }

    private static void checkOreMovement(List<Component> failures) {
        if (!Content.ORE.defaultBlockState().isRandomlyTicking()) {
            failures.add(Diagnostics.message("govnoshevanie2.verify.ore_random_ticks"));
        }
        Block[] hosts = {Blocks.STONE, Blocks.DEEPSLATE, Blocks.GRANITE, Blocks.DIORITE, Blocks.ANDESITE, Blocks.TUFF};
        for (Block host : hosts) {
            if (!OreMovement.isHost(host.defaultBlockState())) {
                failures.add(Diagnostics.message("govnoshevanie2.verify.ore_host_missing", host.getName()));
                break;
            }
        }
        Block[] rejected = {Blocks.AIR, Blocks.WATER, Blocks.CHEST, Content.ORE};
        for (Block block : rejected) {
            if (OreMovement.isHost(block.defaultBlockState())) {
                failures.add(Diagnostics.message("govnoshevanie2.verify.ore_host_rejected", block.getName()));
                break;
            }
        }
    }

    private static void checkLootTable(MinecraftServer server, ServerLevel level, List<Component> failures) {
        ResourceKey<LootTable> key = ResourceKey.create(Registries.LOOT_TABLE,
                Govnoshevanie2.id("blocks/serenotenous_ore"));
        LootTable table = server.reloadableRegistries().getLootTable(key);
        if (table == LootTable.EMPTY) {
            failures.add(Diagnostics.message("govnoshevanie2.verify.loot_missing"));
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
                failures.add(Diagnostics.message("govnoshevanie2.verify.loot_normal_sample", i));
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
                failures.add(Diagnostics.message("govnoshevanie2.verify.loot_silk_sample", i));
                break;
            }
        }
    }

    private static void checkSmeltingRecipe(MinecraftServer server, ServerLevel level, List<Component> failures) {
        ResourceKey<net.minecraft.world.item.crafting.Recipe<?>> key = ResourceKey.create(Registries.RECIPE,
                Govnoshevanie2.id("serenotenous_ore_smelting"));
        RecipeHolder<?> holder = server.getRecipeManager().byKey(key).orElse(null);
        if (holder == null || !(holder.value() instanceof AbstractCookingRecipe recipe)) {
            failures.add(Diagnostics.message("govnoshevanie2.verify.smelting_missing"));
            return;
        }
        SingleRecipeInput input = new SingleRecipeInput(new ItemStack(Content.ORE_ITEM));
        if (!recipe.matches(input, level)) {
            failures.add(Diagnostics.message("govnoshevanie2.verify.smelting_ingredient"));
            return;
        }
        ItemStack result = recipe.assemble(input);
        if (result.isEmpty() || result.getItem() != Content.ORB || result.getCount() != 1) {
            failures.add(Diagnostics.message("govnoshevanie2.verify.smelting_result"));
        }
    }

    private static void checkCraftingRecipe(MinecraftServer server, ServerLevel level, List<Component> failures) {
        ResourceKey<net.minecraft.world.item.crafting.Recipe<?>> key = ResourceKey.create(Registries.RECIPE,
                Govnoshevanie2.id("serenotenous_orb_from_shards"));
        RecipeHolder<?> holder = server.getRecipeManager().byKey(key).orElse(null);
        if (holder == null || !(holder.value() instanceof ShapedRecipe recipe)) {
            failures.add(Diagnostics.message("govnoshevanie2.verify.crafting_missing"));
            return;
        }
        var ingredients = new ArrayList<ItemStack>(9);
        for (int i = 0; i < 9; i++) ingredients.add(new ItemStack(Content.SHARD));
        CraftingInput input = CraftingInput.of(3, 3, ingredients);
        if (recipe.getWidth() != 3 || recipe.getHeight() != 3 || !recipe.matches(input, level)) {
            failures.add(Diagnostics.message("govnoshevanie2.verify.crafting_ingredient"));
            return;
        }
        ItemStack result = recipe.assemble(input);
        if (result.isEmpty() || result.getItem() != Content.ORB || result.getCount() != 1) {
            failures.add(Diagnostics.message("govnoshevanie2.verify.crafting_result"));
        }
    }

    private static void checkMachineRecipes(MinecraftServer server, ServerLevel level, List<Component> failures) {
        checkShaped(server, level, "mechanism_heart", Content.MECHANISM_HEART_ITEM, null, failures);
        checkShaped(server, level, "miner_core", Content.MINER_CORE_ITEM, new net.minecraft.world.item.Item[]{
                Items.COPPER_INGOT, Items.IRON_PICKAXE, Items.COPPER_INGOT,
                Items.IRON_PICKAXE, Content.MECHANISM_HEART_ITEM, Items.IRON_PICKAXE,
                Items.COPPER_INGOT, Items.IRON_PICKAXE, Items.COPPER_INGOT}, failures);
        checkShaped(server, level, "living_drill", Content.LIVING_DRILL_ITEM, new net.minecraft.world.item.Item[]{
                Items.COBBLESTONE, Content.ORB, Items.COBBLESTONE,
                Items.COBBLESTONE, Content.MINER_CORE_ITEM, Items.COBBLESTONE,
                Items.IRON_INGOT, Content.PHANTOM_ENDER_PEARL, Items.IRON_INGOT}, failures);
    }

    private static void checkShaped(MinecraftServer server, ServerLevel level, String id,
            net.minecraft.world.item.Item expected, net.minecraft.world.item.Item[] items, List<Component> failures) {
        var key = ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id(id));
        var holder = server.getRecipeManager().byKey(key).orElse(null);
        if (items == null && holder != null && holder.value() instanceof ShapedRecipe recipe) {
            items = new net.minecraft.world.item.Item[9];
            java.util.Arrays.fill(items, Items.AIR);
            for (int y = 0; y < recipe.getHeight(); y++) for (int x = 0; x < recipe.getWidth(); x++) {
                int index = y * recipe.getWidth() + x;
                items[y * 3 + x] = recipe.getIngredients().get(index)
                        .flatMap(ingredient -> ingredient.items().findFirst())
                        .map(net.minecraft.core.Holder::value).orElse(Items.AIR);
            }
        }
        var input = CraftingInput.of(3, 3, items == null ? java.util.Collections.nCopies(9, ItemStack.EMPTY)
                : java.util.Arrays.stream(items).map(ItemStack::new).toList());
        if (holder == null || !(holder.value() instanceof ShapedRecipe recipe)
                || !recipe.matches(input, level) || !recipe.assemble(input).is(expected)
                || recipe.assemble(input).getCount() != 1) {
            failures.add(Diagnostics.message("govnoshevanie2.verify.machine_recipe", id));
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
        int outsideNaturalSize = 0;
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
                    if (chunkOreCount < 15 || chunkOreCount > 30) outsideNaturalSize++;
                }
            }
        }

        Component depthSummary = oreCount == 0 ? Diagnostics.message("govnoshevanie2.scan.no_ore")
                : Diagnostics.message("govnoshevanie2.scan.depth", minDepth, maxDepth);
        Component chunkSummary = oreChunks == 0 ? Diagnostics.message("govnoshevanie2.scan.no_ore_chunks")
                : Diagnostics.message("govnoshevanie2.scan.ore_chunks", oreChunks, minChunkOreCount, maxChunkOreCount);
        Component summary = Diagnostics.message("govnoshevanie2.scan.summary", SCAN_RADIUS, chunksScanned,
                oreCount, invalidBiomeCount, invalidDepthCount, outsideNaturalSize, depthSummary, chunkSummary);
        source.sendSuccess(() -> summary, false);
        return 1;
    }

    private static void checkPolymerState(List<Component> failures) {
        if (!(Content.ORE instanceof PolymerTexturedBlock polymerBlock)) {
            failures.add(Diagnostics.message("govnoshevanie2.verify.polymer_type"));
            return;
        }
        BlockState clientState = polymerBlock.getPolymerBlockState(Content.ORE.defaultBlockState(), null);
        if (clientState == null || clientState.isAir()
                || !"minecraft".equals(BuiltInRegistries.BLOCK.getKey(clientState.getBlock()).getNamespace())) {
            failures.add(Diagnostics.message("govnoshevanie2.verify.polymer_state"));
        }
    }
}
