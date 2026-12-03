package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WeatheringCopper;
import net.minecraft.world.level.block.WeatheringCopperCollection;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** Copper circuit membership and exact, face-adjacent contact geometry. */
final class CopperContacts {
    private static final double CONTACT_EPSILON = .005;
    private static final double CONTACT_AREA_EPSILON = 1.0e-5;
    private static final TagKey<Block> CONDUCTORS = TagKey.create(Registries.BLOCK,
            Govnoshevanie2.id("copper_conductors"));
    private static final TagKey<Block> INSULATED = TagKey.create(Registries.BLOCK,
            Govnoshevanie2.id("insulated_mechanisms"));
    private static final Set<Block> OXIDIZED = oxidizedBlocks();
    private static final Set<Block> WAXED = waxedBlocks();
    private static final Set<Block> EXCLUDED = excludedBlocks();
    private static final Set<Block> GRATINGS = blocks(Blocks.COPPER_GRATE);
    private static final Set<Block> COPPER_ACTUATORS = copperActuators();
    private static final IdentityHashMap<BlockState, long[]> FACES = new IdentityHashMap<>();
    private static final IdentityHashMap<BlockState, java.util.List<AABB>> BOXES = new IdentityHashMap<>();
    private static final long[] FULL_CUBE = fullCubeFaces();

    private CopperContacts() {}

    static boolean isConductor(BlockState state) {
        if (state.is(Content.MECHANISM_HEART) || state.is(Content.MINER_CORE) || state.is(Content.LIVING_DRILL)) return true;
        if (!state.is(CONDUCTORS)) return false;
        Block block = state.getBlock();
        if (EXCLUDED.contains(block)) return false;
        if (OXIDIZED.contains(block)) return false;
        return !(block instanceof WeatheringCopper copper
                && copper.getAge() == WeatheringCopper.WeatherState.OXIDIZED);
    }

    /** Only vanilla copper blocks are redstone outputs; custom members carry mechanical energy only. */
    static boolean isRedstoneSource(BlockState state) {
        return isConductor(state)
                && BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("minecraft");
    }

    static boolean isMechanicalConductor(BlockState state) {
        return state != null && isConductor(state) && !isRedstoneSource(state);
    }

    /** Crafters cannot consume power carried by copper, including waxed/oxidized forms and machines. */
    static boolean blocksCrafterPower(BlockState state) {
        Block block = state.getBlock();
        return state.is(CONDUCTORS) || block instanceof WeatheringCopper
                || WAXED.contains(block) || OXIDIZED.contains(block);
    }

    static boolean isInsulated(BlockState state) {
        return state.is(INSULATED) || WAXED.contains(state.getBlock());
    }

    static boolean isCopperActuator(BlockState state) {
        return COPPER_ACTUATORS.contains(state.getBlock());
    }

    /** Native receiver families include inputs without a POWERED state, such as pistons and TNT. */
    static boolean isRedstoneReceiver(BlockState state) {
        var block = state.getBlock();
        return state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED)
                || state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWER)
                || state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.TRIGGERED)
                || state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.ENABLED)
                || block instanceof net.minecraft.world.level.block.piston.PistonBaseBlock
                || block instanceof net.minecraft.world.level.block.AbstractSkullBlock
                || block instanceof net.minecraft.world.level.block.BigDripleafBlock
                || block instanceof net.minecraft.world.level.block.RedstoneLampBlock
                || block instanceof net.minecraft.world.level.block.RedstoneTorchBlock
                || block instanceof net.minecraft.world.level.block.GameMasterBlock
                || block instanceof net.minecraft.world.level.block.ShelfBlock
                || block instanceof net.minecraft.world.level.block.TestBlock
                || block instanceof net.minecraft.world.level.block.TntBlock
                || block instanceof net.minecraft.world.level.block.BaseRailBlock;
    }

    static boolean sameTopology(BlockState first, BlockState second) {
        return capacity(first) == capacity(second) && isInsulated(first) == isInsulated(second)
                && java.util.Arrays.equals(faces(first), faces(second));
    }

    /** Ordinary copper has no flow limit; a grate contributes one unit of capacity. */
    static int capacity(BlockState state) {
        return GRATINGS.contains(state.getBlock()) ? 1 : Integer.MAX_VALUE;
    }

    static boolean connects(BlockState first, BlockState second, Direction fromFirstToSecond) {
        return faceContact(first, fromFirstToSecond, second, fromFirstToSecond.getOpposite());
    }

    static boolean supportsFace(BlockState state, Direction face) {
        long[] masks = faces(state);
        int offset = face.ordinal() * 4;
        return (masks[offset] | masks[offset + 1] | masks[offset + 2] | masks[offset + 3]) != 0;
    }

    static boolean touches(BlockState state, int x, int y, int z, AABB entity) {
        java.util.List<AABB> boxes;
        synchronized (FACES) {
            boxes = BOXES.computeIfAbsent(state, value -> value.getShape(
                    EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty()).toAabbs());
        }
        for (AABB box : boxes) {
            double minX = box.minX + x, maxX = box.maxX + x;
            double minY = box.minY + y, maxY = box.maxY + y;
            double minZ = box.minZ + z, maxZ = box.maxZ + z;
            int faceGaps = 0;
            if (Math.min(entity.maxX, maxX) - Math.max(entity.minX, minX) <= CONTACT_AREA_EPSILON) {
                if (!near(entity.maxX, minX) && !near(maxX, entity.minX)) continue;
                faceGaps++;
            }
            if (Math.min(entity.maxY, maxY) - Math.max(entity.minY, minY) <= CONTACT_AREA_EPSILON) {
                if (!near(entity.maxY, minY) && !near(maxY, entity.minY)) continue;
                faceGaps++;
            }
            if (Math.min(entity.maxZ, maxZ) - Math.max(entity.minZ, minZ) <= CONTACT_AREA_EPSILON) {
                if (!near(entity.maxZ, minZ) && !near(maxZ, entity.minZ)) continue;
                faceGaps++;
            }
            // Permit a small gap on the contact face (including standing on top),
            // but require positive overlap on both tangential axes.
            if (faceGaps <= 1) return true;
        }
        return false;
    }

    private static boolean near(double first, double second) {
        return Math.abs(first - second) <= CONTACT_EPSILON;
    }

    static boolean faceContact(BlockState first, Direction firstFace, BlockState second, Direction secondFace) {
        return faceContact(first, firstFace, false, second, secondFace, false);
    }

    /** Full-cube overrides let container terminals expose conceptual ports despite inset collision shapes. */
    static boolean faceContact(BlockState first, Direction firstFace, boolean firstFullCube,
                               BlockState second, Direction secondFace, boolean secondFullCube) {
        long[] a = firstFullCube ? FULL_CUBE : faces(first);
        long[] b = secondFullCube ? FULL_CUBE : faces(second);
        int aOffset = firstFace.ordinal() * 4, bOffset = secondFace.ordinal() * 4;
        return (a[aOffset] & b[bOffset]) != 0 || (a[aOffset + 1] & b[bOffset + 1]) != 0
                || (a[aOffset + 2] & b[bOffset + 2]) != 0 || (a[aOffset + 3] & b[bOffset + 3]) != 0;
    }

    private static long[] faces(BlockState state) {
        synchronized (FACES) {
            long[] known = FACES.get(state);
            if (known != null) return known;
            long[] computed = computeFaces(state);
            FACES.put(state, computed);
            return computed;
        }
    }

    private static long[] computeFaces(BlockState state) {
        long[] result = new long[24];
        VoxelShape shape = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
        for (Direction direction : Direction.values()) {
            VoxelShape face = shape.getFaceShape(direction);
            int offset = direction.ordinal() * 4;
            for (AABB box : face.toAabbs()) {
                int uAxis = direction.getAxis() == Direction.Axis.X ? 1 : 0;
                int vAxis = direction.getAxis() == Direction.Axis.Z ? 1 : 2;
                int uStart = cellStart(coord(box, uAxis));
                int uEnd = cellEnd(coordMax(box, uAxis));
                int vStart = cellStart(coord(box, vAxis));
                int vEnd = cellEnd(coordMax(box, vAxis));
                for (int u = uStart; u <= uEnd; u++) for (int v = vStart; v <= vEnd; v++) {
                    int bit = u * 16 + v;
                    result[offset + (bit >>> 6)] |= 1L << (bit & 63);
                }
            }
        }
        return result;
    }

    private static double coord(AABB box, int axis) {
        return axis == 0 ? box.minX : axis == 1 ? box.minY : box.minZ;
    }

    private static double coordMax(AABB box, int axis) {
        return axis == 0 ? box.maxX : axis == 1 ? box.maxY : box.maxZ;
    }

    private static int cellStart(double min) { return Math.max(0, Math.min(15, (int) Math.floor(min * 16 + 1.0e-9))); }
    private static int cellEnd(double max) { return Math.max(-1, Math.min(15, (int) Math.ceil(max * 16 - 1.0e-9) - 1)); }

    private static long[] fullCubeFaces() {
        long[] cube = new long[24];
        for (int face = 0; face < 6; face++) java.util.Arrays.fill(cube, face * 4, face * 4 + 4, -1L);
        return cube;
    }

    private static Set<Block> oxidizedBlocks() {
        Set<Block> blocks = Collections.newSetFromMap(new IdentityHashMap<>());
        addOxidized(blocks, Blocks.COPPER_BARS);
        addOxidized(blocks, Blocks.COPPER_CHAIN);
        addOxidized(blocks, Blocks.COPPER_LANTERN);
        addOxidized(blocks, Blocks.COPPER_BLOCK);
        addOxidized(blocks, Blocks.CUT_COPPER);
        addOxidized(blocks, Blocks.CHISELED_COPPER);
        addOxidized(blocks, Blocks.CUT_COPPER_STAIRS);
        addOxidized(blocks, Blocks.CUT_COPPER_SLAB);
        addOxidized(blocks, Blocks.COPPER_DOOR);
        addOxidized(blocks, Blocks.COPPER_TRAPDOOR);
        addOxidized(blocks, Blocks.COPPER_GRATE);
        addOxidized(blocks, Blocks.COPPER_BULB);
        addOxidized(blocks, Blocks.COPPER_CHEST);
        addOxidized(blocks, Blocks.COPPER_GOLEM_STATUE);
        addOxidized(blocks, Blocks.LIGHTNING_ROD);
        return Collections.unmodifiableSet(blocks);
    }

    private static Set<Block> waxedBlocks() {
        Set<Block> blocks = Collections.newSetFromMap(new IdentityHashMap<>());
        addWaxed(blocks, Blocks.COPPER_BARS);
        addWaxed(blocks, Blocks.COPPER_CHAIN);
        addWaxed(blocks, Blocks.COPPER_LANTERN);
        addWaxed(blocks, Blocks.COPPER_BLOCK);
        addWaxed(blocks, Blocks.CUT_COPPER);
        addWaxed(blocks, Blocks.CHISELED_COPPER);
        addWaxed(blocks, Blocks.CUT_COPPER_STAIRS);
        addWaxed(blocks, Blocks.CUT_COPPER_SLAB);
        addWaxed(blocks, Blocks.COPPER_DOOR);
        addWaxed(blocks, Blocks.COPPER_TRAPDOOR);
        addWaxed(blocks, Blocks.COPPER_GRATE);
        addWaxed(blocks, Blocks.COPPER_BULB);
        addWaxed(blocks, Blocks.COPPER_CHEST);
        addWaxed(blocks, Blocks.COPPER_GOLEM_STATUE);
        addWaxed(blocks, Blocks.LIGHTNING_ROD);
        return Collections.unmodifiableSet(blocks);
    }

    private static Set<Block> excludedBlocks() {
        Set<Block> blocks = Collections.newSetFromMap(new IdentityHashMap<>());
        blocks.add(Blocks.COPPER_TORCH);
        blocks.add(Blocks.COPPER_WALL_TORCH);
        blocks.addAll(blocks(Blocks.COPPER_CHEST));
        blocks.addAll(blocks(Blocks.COPPER_LANTERN));
        return Collections.unmodifiableSet(blocks);
    }

    private static Set<Block> copperActuators() {
        Set<Block> blocks = Collections.newSetFromMap(new IdentityHashMap<>());
        addActuators(blocks, Blocks.COPPER_DOOR);
        addActuators(blocks, Blocks.COPPER_TRAPDOOR);
        return Collections.unmodifiableSet(blocks);
    }

    private static void addActuators(Set<Block> blocks, WeatheringCopperCollection<Block> collection) {
        blocks.addAll(collection.asList());
        collection.waxed().forEach(blocks::add);
    }

    private static Set<Block> blocks(WeatheringCopperCollection<Block> collection) {
        Set<Block> blocks = Collections.newSetFromMap(new IdentityHashMap<>());
        blocks.addAll(collection.asList());
        return Collections.unmodifiableSet(blocks);
    }

    private static void addOxidized(Set<Block> blocks, WeatheringCopperCollection<Block> collection) {
        blocks.add(collection.weathering().oxidized());
        blocks.add(collection.waxed().oxidized());
    }

    private static void addWaxed(Set<Block> blocks, WeatheringCopperCollection<Block> collection) {
        collection.waxed().forEach(blocks::add);
    }
}
