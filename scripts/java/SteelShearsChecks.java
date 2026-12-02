package dev.govnoshevanie2;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.animal.cow.MushroomCow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Internal assertions for steel shears; called by the existing server fixture. */
public final class SteelShearsChecks {
    private SteelShearsChecks() { }

    public static List<String> verify(MinecraftServer server, ServerLevel level, ServerPlayer player) {
        ArrayList<String> failures = new ArrayList<>();
        if (server != level.getServer()) failures.add("shears test level belongs to another server");
        Item steel = Content.STEEL_EQUIPMENT.get("steel_shears");
        ItemStack custom = new ItemStack(steel);
        ItemStack vanilla = new ItemStack(Items.SHEARS);
        check(failures, SteelShearsAlias.isShears(vanilla, Items.SHEARS),
                "vanilla shears no longer match vanilla identity checks");
        check(failures, SteelShearsAlias.isShears(custom, Items.SHEARS),
                "steel shears do not match vanilla shears identity checks");
        check(failures, !SteelShearsAlias.isShears(custom, Items.IRON_AXE),
                "steel shears incorrectly match unrelated item identity checks");
        check(failures, custom.getMaxDamage() == vanilla.getMaxDamage() * 10,
                "steel shears durability is not ten times vanilla");
        Block wool=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("white_wool"));
        for (Block block : List.of(Blocks.OAK_LEAVES, Blocks.COBWEB, wool, Blocks.VINE, Blocks.STONE)) {
            BlockState state = block.defaultBlockState();
            float expected = vanilla.getDestroySpeed(state) * 1.5f;
            check(failures, Math.abs(custom.getDestroySpeed(state) - expected) < .001f,
                    "steel shears speed on " + block + " is " + custom.getDestroySpeed(state) + ", expected " + expected);
        }

        BlockPos lootPos = player.blockPosition();
        checkLoot(failures, level, player, lootPos, Blocks.OAK_LEAVES, Blocks.OAK_LEAVES.asItem(), steel);
        checkLoot(failures, level, player, lootPos, Blocks.MANGROVE_LEAVES, Blocks.MANGROVE_LEAVES.asItem(), steel);
        checkLoot(failures, level, player, lootPos, Blocks.COBWEB, Blocks.COBWEB.asItem(), steel);

        ItemStack originalMain = player.getMainHandItem().copy();
        Vec3 originalPosition = player.position();
        float originalYaw = player.getYRot(), originalPitch = player.getXRot();
        boolean originalShift = player.isShiftKeyDown();
        AABB cleanupArea = AABB.ofSize(originalPosition, 18, 10, 18);
        Set<UUID> initialItems = itemEntities(level, cleanupArea);
        Set<UUID> initialCows = entityIds(level.getEntitiesOfClass(Cow.class, cleanupArea));
        ArrayList<Entity> temporaryMobs = new ArrayList<>();
        ArrayList<BlockSnapshot> placedBlocks = new ArrayList<>();
        try {
            player.setShiftKeyDown(false);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(steel));
            Sheep sheep = EntityTypes.SHEEP.create(level, EntitySpawnReason.MOB_SUMMONED);
            if (sheep == null) {
                failures.add("could not create sheep for native interaction check");
            } else {
                sheep.setPos(originalPosition.x + 2, originalPosition.y, originalPosition.z);
                temporaryMobs.add(sheep);
                level.addFreshEntity(sheep);
                InteractionResult result = player.interactOn(sheep, InteractionHand.MAIN_HAND, Vec3.ZERO);
                check(failures, result.consumesAction() && sheep.isSheared(),
                        "steel shears did not use vanilla sheep shearing");
            }

            MushroomCow mushroom = EntityTypes.MOOSHROOM.create(level, EntitySpawnReason.MOB_SUMMONED);
            if (mushroom == null) {
                failures.add("could not create mushroom cow for native interaction check");
            } else {
                mushroom.setPos(originalPosition.x + 2, originalPosition.y, originalPosition.z + 2);
                temporaryMobs.add(mushroom);
                level.addFreshEntity(mushroom);
                InteractionResult result = player.interactOn(mushroom, InteractionHand.MAIN_HAND, Vec3.ZERO);
                check(failures, result.consumesAction() && !mushroom.isAlive(),
                        "steel shears did not use vanilla mushroom-cow shearing");
            }

            BlockPos pumpkinPos = findSupportedAir(level, player.blockPosition(), Set.of());
            if (pumpkinPos == null) {
                failures.add("could not find a loaded supported air block for pumpkin check");
            } else {
                placeTestBlock(level, pumpkinPos, Blocks.PUMPKIN.defaultBlockState(), placedBlocks);
                ItemStack held = new ItemStack(steel);
                player.setItemInHand(InteractionHand.MAIN_HAND, held);
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pumpkinPos), net.minecraft.core.Direction.UP,
                        pumpkinPos, false);
                InteractionResult result = player.gameMode.useItemOn(player, level, held, InteractionHand.MAIN_HAND, hit);
                check(failures, result.consumesAction() && level.getBlockState(pumpkinPos).is(Blocks.CARVED_PUMPKIN),
                        "steel shears did not carve a pumpkin");
            }

            Set<BlockPos> reserved = new HashSet<>();
            placedBlocks.forEach(snapshot -> reserved.add(snapshot.pos));
            BlockPos hivePos = findSupportedAir(level, player.blockPosition(), reserved);
            if (hivePos == null) {
                failures.add("could not find a loaded supported air block for beehive check");
            } else {
                BlockState hive = Blocks.BEEHIVE.defaultBlockState().setValue(BeehiveBlock.HONEY_LEVEL, 5);
                placeTestBlock(level, hivePos, hive, placedBlocks);
                ItemStack held = new ItemStack(steel);
                player.setItemInHand(InteractionHand.MAIN_HAND, held);
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(hivePos), net.minecraft.core.Direction.UP,
                        hivePos, false);
                InteractionResult result = player.gameMode.useItemOn(player, level, held, InteractionHand.MAIN_HAND, hit);
                check(failures, result.consumesAction()
                                && level.getBlockState(hivePos).getValue(BeehiveBlock.HONEY_LEVEL) == 0
                                && containsItem(level, cleanupArea, Items.HONEYCOMB, initialItems),
                        "steel shears did not harvest honeycomb from a full hive");
            }
        } catch (Throwable failure) {
            failures.add("native steel shears interaction check threw " + failure);
        } finally {
            temporaryMobs.forEach(Entity::discard);
            for (Cow cow : level.getEntitiesOfClass(Cow.class, cleanupArea))
                if (!initialCows.contains(cow.getUUID())) cow.discard();
            for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, cleanupArea))
                if (!initialItems.contains(item.getUUID())) item.discard();
            for (int i = placedBlocks.size() - 1; i >= 0; i--) {
                BlockSnapshot snapshot = placedBlocks.get(i);
                level.setBlock(snapshot.pos, snapshot.state, 3);
            }
            player.setItemInHand(InteractionHand.MAIN_HAND, originalMain);
            player.setShiftKeyDown(originalShift);
            player.teleportTo(level, originalPosition.x, originalPosition.y, originalPosition.z, Set.of(),
                    originalYaw, originalPitch, false);
        }
        if (!failures.isEmpty()) throw new AssertionError(String.join("; ", failures));
        return List.of("durability and mining speed", "native shears loot", "sheep/mooshroom/pumpkin/beehive interactions");
    }

    private static void checkLoot(List<String> failures, ServerLevel level, ServerPlayer player, BlockPos pos,
                                  Block block, Item expectedDrop, Item steel) {
        List<ItemStack> vanillaDrops = Block.getDrops(block.defaultBlockState(), level, pos, null, player,
                new ItemStack(Items.SHEARS));
        List<ItemStack> steelDrops = Block.getDrops(block.defaultBlockState(), level, pos, null, player,
                new ItemStack(steel));
        check(failures, contains(vanillaDrops, expectedDrop), "vanilla shears loot baseline missing " + expectedDrop);
        check(failures, contains(steelDrops, expectedDrop), "steel shears failed native match_tool loot for " + expectedDrop);
    }

    private static boolean contains(List<ItemStack> stacks, Item item) {
        return stacks.stream().anyMatch(stack -> stack.is(item));
    }

    private static Set<UUID> itemEntities(ServerLevel level, AABB area) {
        return entityIds(level.getEntitiesOfClass(ItemEntity.class, area));
    }

    private static Set<UUID> entityIds(List<? extends Entity> entities) {
        HashSet<UUID> ids = new HashSet<>();
        entities.forEach(entity -> ids.add(entity.getUUID()));
        return ids;
    }

    private static boolean containsItem(ServerLevel level, AABB area, Item item, Set<UUID> initial) {
        return level.getEntitiesOfClass(ItemEntity.class, area).stream()
                .anyMatch(entity -> !initial.contains(entity.getUUID()) && entity.getItem().is(item));
    }

    private static BlockPos findSupportedAir(ServerLevel level, BlockPos origin, Set<BlockPos> reserved) {
        for (int radius = 2; radius <= 6; radius++) {
            for (int x : new int[]{radius, -radius}) {
                BlockPos pos = origin.offset(x, 0, 0);
                if (!reserved.contains(pos) && level.hasChunkAt(pos) && level.isEmptyBlock(pos)
                        && level.getBlockEntity(pos) == null && !level.isEmptyBlock(pos.below())) return pos;
            }
            for (int z : new int[]{radius, -radius}) {
                BlockPos pos = origin.offset(0, 0, z);
                if (!reserved.contains(pos) && level.hasChunkAt(pos) && level.isEmptyBlock(pos)
                        && level.getBlockEntity(pos) == null && !level.isEmptyBlock(pos.below())) return pos;
            }
        }
        return null;
    }

    private static void placeTestBlock(ServerLevel level, BlockPos pos, BlockState state,
                                       List<BlockSnapshot> snapshots) {
        snapshots.add(new BlockSnapshot(pos, level.getBlockState(pos)));
        level.setBlock(pos, state, 3);
    }

    private static void check(List<String> failures, boolean condition, String reason) {
        if (!condition) failures.add(reason);
    }

    private record BlockSnapshot(BlockPos pos, BlockState state) { }
}
