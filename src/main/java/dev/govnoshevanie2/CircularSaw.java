package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.tags.BlockTags;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Powered circular saw: caches one connected tree, then chops it as a single job. */
public final class CircularSaw {
    private static final int SCAN_RADIUS_SQUARED = 16;
    private static final int MAX_TREE_BLOCKS = 16_384;
    private static final int SCAN_NODES_PER_TICK = 64;
    private static final int PERIOD = 130;
    private static final float VOLUME = .7F;
    private static final Codec<UUID> UUID_CODEC = Codec.STRING.xmap(UUID::fromString, UUID::toString);

    private CircularSaw() {}

    public static final class State {
        public static final Codec<State> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.LONG.listOf().optionalFieldOf("plan", List.of()).forGetter(s -> s.savedPlan()),
                Codec.LONG.listOf().optionalFieldOf("queue", List.of()).forGetter(s -> List.copyOf(s.queue)),
                Codec.LONG.listOf().optionalFieldOf("visited", List.of()).forGetter(s -> List.copyOf(s.visited)),
                Codec.INT.optionalFieldOf("scan_cursor", 0).forGetter(s -> s.scanCursor),
                Codec.INT.optionalFieldOf("work_ticks", 0).forGetter(s -> s.workTicks),
                Codec.INT.optionalFieldOf("total_ticks", 0).forGetter(s -> s.totalTicks),
                Codec.LONG.optionalFieldOf("seed", 0L).forGetter(s -> s.seed),
                Codec.LONG.optionalFieldOf("next_scan_game_time", 0L).forGetter(s -> s.nextScanGameTime),
                Codec.LONG.optionalFieldOf("last_game_tick", -1L).forGetter(s -> s.lastGameTick),
                UUID_CODEC.optionalFieldOf("owner_id").forGetter(s -> Optional.ofNullable(s.ownerId)),
                Codec.STRING.optionalFieldOf("owner_name").forGetter(s -> Optional.ofNullable(s.ownerName))
        ).apply(instance, State::new));

        final MechanismMiner.State owner = new MechanismMiner.State();
        private final ArrayList<Long> plan = new ArrayList<>(); // alternating block position and tick cost
        private final ArrayDeque<Long> queue = new ArrayDeque<>();
        private final HashSet<Long> visited = new HashSet<>();
        private int scanCursor, workTicks, totalTicks;
        private long seed, lastGameTick = -1, nextScanGameTime;
        private transient long seedProbeTick = Long.MIN_VALUE, seedProbePos;
        private transient boolean seedProbeFound;
        private UUID ownerId;
        private String ownerName;
        private DrillCracks cracks = new DrillCracks();
        private transient LongArrayList outerBlocks;

        private State(List<Long> savedPlan, List<Long> savedQueue, List<Long> savedVisited, int scanCursor,
                      int workTicks, int totalTicks, long seed, long nextScanGameTime, long lastGameTick,
                      Optional<UUID> ownerId, Optional<String> ownerName) {
            if (savedPlan.size() % 3 == 0) this.plan.addAll(savedPlan);
            this.queue.addAll(savedQueue);
            this.visited.addAll(savedVisited);
            this.scanCursor = Math.max(0, scanCursor);
            this.workTicks = Math.max(0, workTicks);
            this.totalTicks = Math.max(0, totalTicks);
            this.seed = seed;
            this.nextScanGameTime = nextScanGameTime;
            this.lastGameTick = lastGameTick;
            this.ownerId = ownerId.orElse(null);
            this.ownerName = ownerName.orElse(null);
            if (this.ownerId == null || this.ownerName == null) this.ownerId = null;
            if (this.ownerId == null) this.ownerName = null;
            if (!this.queue.isEmpty() || !this.visited.isEmpty()) this.scanCursor = 81;
            if (this.ownerId != null) owner.setOwner(new GameProfile(this.ownerId, this.ownerName));
        }

        public State() { this(List.of(), List.of(), List.of(), 0, 0, 0, 0, 0, -1, Optional.empty(), Optional.empty()); }

        private List<Long> savedPlan() { return List.copyOf(plan); }

        public void setOwner(GameProfile profile) {
            owner.setOwner(profile);
            ownerId = profile == null ? null : profile.id();
            ownerName = profile == null ? null : profile.name();
        }

        /** Needed demand for the next powered candidate tick. */
        public int energy(ServerLevel level, BlockPos saw) {
            if (contact(level, saw)) return 50;
            if (scanning()) return scanReady(level) ? 50 : 5;
            if (hasPlan()) return workTicks < totalTicks || readyToFinish(level) ? 50 : 5;
            if (level.getGameTime() < nextScanGameTime) return 5;
            long now = level.getGameTime(), packed = saw.asLong();
            if (scanCursor > 0) return 50;
            if (seedProbeTick != now || seedProbePos != packed) {
                seedProbeTick = now; seedProbePos = packed; seedProbeFound = canSeed(level, saw);
            }
            if (seedProbeFound) return 50;
            return 5;
        }

        /** Stops temporary client effects while retaining the cached plan and paid progress. */
        public void idle(ServerLevel level) {
            if (cracks.hasVisual()) { cracks.remove(level); cracks = new DrillCracks(); }
        }

        public void close(ServerLevel level) {
            idle(level);
        }

        /** Performs exactly one paid tick. Returns true if the saw did work. */
        public boolean work(ServerLevel level, BlockPos saw, List<MechanismMiner.Port> ports, int paidEnergy) {
            long now = level.getGameTime();
            if (lastGameTick == now) return false;
            if (paidEnergy < 5) { idle(level); return false; }
            if (paidEnergy < 50) { lastGameTick = now; idle(level); return true; }
            boolean livingContact = false;
            for (LivingEntity entity : entities(level, saw)) { livingContact = true; entity.hurtServer(level, level.damageSources().generic(), 4.0F); }
            if (livingContact) WorkSoundLoop.touch(level, saw, Content.STEEL_SAW, PERIOD, VOLUME);
            if (!hasPlan()) {
                if (!prepareScan(level, saw)) { lastGameTick = now; return true; }
                lastGameTick = now;
                if (!scan(level, saw)) return true; // incremental scan itself is paid work
                if (!hasPlan()) return true;
            }
            lastGameTick = now;
            workTicks = (int) Math.min((long) totalTicks, (long) workTicks + 1);
            updateCracks(level, saw);
            WorkSoundLoop.touch(level, saw, Content.STEEL_SAW, PERIOD, VOLUME);
            if (workTicks >= totalTicks) finish(level, saw, ports);
            return true;
        }

        private boolean prepareScan(ServerLevel level, BlockPos saw) {
            if (scanning()) return true;
            while (scanCursor < 81) {
                int i = scanCursor++;
                int dx = i % 9 - 4, dz = i / 9 - 4;
                if (dx * dx + dz * dz > SCAN_RADIUS_SQUARED) continue;
                BlockPos pos = saw.offset(dx, 0, dz);
                if (!level.hasChunkAt(pos)) { scanCursor--; return false; }
                if (isLog(level.getBlockState(pos))) {
                    seed = pos.asLong(); queue.add(seed); visited.add(seed); return true;
                }
            }
            scanCursor = 0;
            return false;
        }

        private boolean scan(ServerLevel level, BlockPos saw) {
            int allowance = SCAN_NODES_PER_TICK;
            while (allowance-- > 0 && !queue.isEmpty()) {
                if (MachineWorkBudget.claim(level, 1) == 0) return false;
                long packed = queue.peekFirst();
                BlockPos pos = BlockPos.of(packed);
                if (!level.hasChunkAt(pos)) return false;
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
                    if (!level.hasChunkAt(pos.offset(dx, 0, dz))) return false;
                queue.removeFirst();
                BlockState state = level.getBlockState(pos);
                if (!isTreePart(state)) continue;
                int ticks = chopTicks(level, pos, state);
                if (ticks < 1) continue;
                plan.add(packed); plan.add((long) ticks); plan.add((long) Block.getId(state));
                totalTicks = Math.min(Integer.MAX_VALUE - ticks, totalTicks) + ticks;
                if (plan.size() / 3 >= MAX_TREE_BLOCKS) { abortSnapshot(level); return true; }
                for (Direction direction : Direction.values()) enqueue(level, pos.relative(direction));
                for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++)
                    if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > 1)
                        enqueue(level, pos.offset(dx, dy, dz));
            }
            if (visited.size() >= MAX_TREE_BLOCKS * 4 && !queue.isEmpty()) { abortSnapshot(level); return true; }
            if (queue.isEmpty()) {
                if (plan.isEmpty()) { visited.clear(); scanCursor = 0; return true; }
                cracks.bind(BlockPos.of(seed));
            }
            return true;
        }

        private void enqueue(ServerLevel level, BlockPos pos) {
            long packed = pos.asLong();
            if (visited.contains(packed)) return;
            if (visited.size() >= MAX_TREE_BLOCKS * 4) return;
            if (!level.hasChunkAt(pos)) return;
            if (isTreePart(level.getBlockState(pos))) { visited.add(packed); queue.addLast(packed); }
        }

        private void updateCracks(ServerLevel level, BlockPos saw) {
            if (outerBlocks == null) {
                outerBlocks = new LongArrayList();
                HashSet<Long> tree = new HashSet<>(plan.size() / 3);
                for (int i = 0; i + 2 < plan.size(); i += 3) tree.add(plan.get(i));
                for (long block : tree) {
                    BlockPos p = BlockPos.of(block);
                    for (Direction d : Direction.values()) if (!tree.contains(p.relative(d).asLong())) { outerBlocks.add(block); break; }
                }
            }
            long credit = totalTicks <= 0 ? 0 : (long) workTicks * DrillProductionData.WORK_PER_ROLL / totalTicks;
            cracks.update(level, seed, outerBlocks, credit, 0, 1, 1000);
        }

        private void finish(ServerLevel level, BlockPos saw, List<MechanismMiner.Port> ports) {
            if (!readyToFinish(level)) return;
            List<MechanismMiner.Port> ordered = MechanismMiner.orderedContainers(level, saw, ports);
            for (int i = 0; i + 2 < plan.size(); i += 3) {
                BlockPos pos = BlockPos.of(plan.get(i));
                if (!level.hasChunkAt(pos)) continue;
                BlockState state = level.getBlockState(pos);
                if (!isTreePart(state)) continue;
                BlockEntity be = level.getBlockEntity(pos);
                MechanismMiner.harvestOne(level, pos, state, be, owner, new Vec3(pos.getX() + .5, pos.getY() + .5,
                        pos.getZ() + .5), ordered, MiningDamage.diamondTool(state), true);
            }
            replant(level);
            idle(level);
            plan.clear(); visited.clear(); queue.clear(); scanCursor = 0; workTicks = totalTicks = 0; seed = 0; outerBlocks = null;
        }

        private void replant(ServerLevel level) {
            HashSet<Long> placed = new HashSet<>();
            HashSet<Long> tree = new HashSet<>(plan.size() / 3);
            for (int i = 0; i + 2 < plan.size(); i += 3) tree.add(plan.get(i));
            for (int i = 0; i + 2 < plan.size(); i += 3) {
                BlockPos trunk = BlockPos.of(plan.get(i));
                BlockState log = Block.stateById(plan.get(i + 2).intValue());
                if (!isLog(log)) continue;
                if (tree.contains(trunk.below().asLong())) continue;
                BlockState sapling = saplingFor(log);
                if (sapling == null || !placed.add(trunk.asLong()) || !level.hasChunkAt(trunk)) continue;
                BlockState current = level.getBlockState(trunk);
                if (!current.isAir() && !current.canBeReplaced()) continue;
                if (sapling.canSurvive(level, trunk)) level.setBlock(trunk, sapling, 3);
            }
        }

        private static BlockState saplingFor(BlockState log) {
            String name = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(log.getBlock()).getPath();
            if (name.startsWith("stripped_")) name = name.substring(9);
            String plant;
            if (name.contains("mangrove")) plant = "mangrove_propagule";
            else if (name.startsWith("crimson_")) plant = "crimson_fungus";
            else if (name.startsWith("warped_")) plant = "warped_fungus";
            else if (name.endsWith("_log")) plant = name.substring(0, name.length() - 4) + "_sapling";
            else if (name.endsWith("_wood")) plant = name.substring(0, name.length() - 5) + "_sapling";
            else return null;
            var id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(log.getBlock());
            var block = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(
                    net.minecraft.resources.Identifier.fromNamespaceAndPath(id.getNamespace(), plant));
            return block == null || block == Blocks.AIR ? null : block.defaultBlockState();
        }

        private void abortSnapshot(ServerLevel level) {
            plan.clear(); queue.clear(); visited.clear(); totalTicks = workTicks = 0;
            scanCursor = 0; seed = 0; outerBlocks = null; nextScanGameTime = level.getGameTime() + 600;
        }

        private boolean scanning() { return !queue.isEmpty(); }
        private boolean hasPlan() { return queue.isEmpty() && !plan.isEmpty() && totalTicks > 0; }
        private boolean scanReady(ServerLevel level) {
            if (queue.isEmpty()) return false;
            BlockPos pos = BlockPos.of(queue.peekFirst());
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
                if (!level.hasChunkAt(pos.offset(dx, 0, dz))) return false;
            return true;
        }
        private boolean readyToFinish(ServerLevel level) {
            for (int i = 0; i + 2 < plan.size(); i += 3)
                if (!level.hasChunkAt(BlockPos.of(plan.get(i)))) return false;
            return true;
        }
        private boolean canSeed(ServerLevel level, BlockPos saw) {
            for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++)
                if (dx * dx + dz * dz <= 16 && level.hasChunkAt(saw.offset(dx, 0, dz)) && isLog(level.getBlockState(saw.offset(dx, 0, dz)))) return true;
            return false;
        }
        private static boolean isTreePart(BlockState state) {
            return isLog(state) || state.is(BlockTags.LEAVES) || state.is(Blocks.MANGROVE_ROOTS)
                    || state.is(Blocks.MUDDY_MANGROVE_ROOTS) || state.is(Blocks.CRIMSON_STEM)
                    || state.is(Blocks.CRIMSON_HYPHAE) || state.is(Blocks.WARPED_STEM) || state.is(Blocks.WARPED_HYPHAE)
                    || state.is(Blocks.NETHER_WART_BLOCK) || state.is(Blocks.WARPED_WART_BLOCK) || state.is(Blocks.SHROOMLIGHT)
                   ;
        }
        private static boolean isLog(BlockState state) {
            return state.is(BlockTags.LOGS) || state.is(Blocks.MANGROVE_ROOTS) || state.is(Blocks.MUDDY_MANGROVE_ROOTS)
                    || state.is(Blocks.CRIMSON_STEM) || state.is(Blocks.CRIMSON_HYPHAE)
                    || state.is(Blocks.WARPED_STEM) || state.is(Blocks.WARPED_HYPHAE);
        }
        private static int chopTicks(ServerLevel level, BlockPos pos, BlockState state) {
            float hardness = state.getDestroySpeed(level, pos);
            ItemStack tool = MiningDamage.diamondTool(state);
            float speed = tool.getDestroySpeed(state);
            if (hardness < 0 || speed <= 0) return -1;
            return Math.max(1, (int) Math.ceil(hardness * 30.0 / speed));
        }
        private static boolean contact(ServerLevel level, BlockPos saw) { return !entities(level, saw).isEmpty(); }
        private static List<LivingEntity> entities(ServerLevel level, BlockPos saw) {
            AABB box = new AABB(saw.getX() - 4.5, saw.getY(), saw.getZ() - 4.5,
                    saw.getX() + 5.5, saw.getY() + 1.0, saw.getZ() + 5.5);
            ArrayList<LivingEntity> result = new ArrayList<>();
            for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, box, e -> e.isAlive() && !e.isSpectator())) {
                double dx = entity.getX() - (saw.getX() + .5), dz = entity.getZ() - (saw.getZ() + .5);
                if (dx * dx + dz * dz <= 16 && entity.getY() < saw.getY() + 1 && entity.getY() + entity.getBbHeight() > saw.getY()) result.add(entity);
            }
            return result;
        }
    }
}
