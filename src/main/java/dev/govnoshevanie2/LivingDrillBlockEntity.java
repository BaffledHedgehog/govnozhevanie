package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;

import java.util.ArrayList;

/** Patch-level persistent production prevents multiple drills from multiplying throughput. */
public final class LivingDrillBlockEntity extends BlockEntity {
    private static final ItemStack TOOL = new ItemStack(Items.NETHERITE_PICKAXE);
    private OrePatch search;
    private boolean patchReady;
    private long previousPatch = Long.MIN_VALUE, legacyCursor = -1;
    private final DrillCracks cracks = new DrillCracks();
    private long crackLeader = Long.MIN_VALUE;
    static {
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            for (var entity : chunk.getBlockEntities().values())
                if (entity instanceof LivingDrillBlockEntity drill) drill.onChunkUnloaded(level);
        });
    }

    public LivingDrillBlockEntity(BlockPos pos, BlockState state) {
        super(Content.LIVING_DRILL_ENTITY, pos, state);
        cracks.bind(pos);
    }

    private void onChunkUnloaded(ServerLevel level) {
        cracks.reset(level);
        crackLeader = Long.MIN_VALUE;
    }

    @Override public void setRemoved() {
        if (level instanceof ServerLevel server) cracks.remove(server);
        super.setRemoved();
    }

    /** Saved native tick delays are relative. Replace only drill jobs when a chunk returns. */
    public static void loadedChunk(ServerLevel level, LevelChunk chunk) {
        boolean found = false;
        for (var entity : chunk.getBlockEntities().values()) if (entity instanceof LivingDrillBlockEntity) {
            found = true;
            break;
        }
        if (!found) return;
        var container = chunk.getBlockTicks();
        if (container instanceof LevelChunkTicks<?> ticks) {
            ticks.unpack(level.getGameTime());
            ticks.removeIf(tick -> tick.type() == Content.LIVING_DRILL);
        }
        for (var entity : chunk.getBlockEntities().values()) if (entity instanceof LivingDrillBlockEntity)
            container.schedule(level.createTick(entity.getBlockPos(), Content.LIVING_DRILL, 1));
        chunk.markUnsaved();
    }

    @Override public void setLevel(Level level) {
        super.setLevel(level);
        if (level instanceof ServerLevel server && server.getServer().isSameThread())
            server.scheduleTick(worldPosition, getBlockState().getBlock(), 1);
    }
    @Override protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        previousPatch = input.getLongOr("gv2_production_patch", Long.MIN_VALUE);
        legacyCursor = input.getLongOr("gv2_production_cursor", -1);
    }
    @Override protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        if (previousPatch != Long.MIN_VALUE) output.putLong("gv2_production_patch", previousPatch);
        if (legacyCursor >= 0) output.putLong("gv2_production_cursor", legacyCursor);
    }
    private void schedule(ServerLevel level, int delay) { level.scheduleTick(worldPosition, getBlockState().getBlock(), delay); }

    public void wake(ServerLevel level) {
        long now = level.getGameTime();
        if (search != null && patchReady) {
            var status = search.validate();
            if (status != OrePatch.Status.READY) {
                cracks.reset(level);
                crackLeader = Long.MIN_VALUE;
                LivingDrillChunks.deactivate(level, worldPosition.asLong());
                if (status == OrePatch.Status.UNLOADED) search.requestMissingChunks();
                search = null;
                patchReady = false;
                if (status == OrePatch.Status.UNLOADED) { schedule(level, 20); return; }
            }
        }
        if (search == null) {
            search = new OrePatch(level, worldPosition.below(), false, worldPosition.asLong());
            patchReady = false;
        }
        if (!patchReady) {
            int allowance = MachineWorkBudget.claim(level, 256);
            if (allowance == 0) { schedule(level, 1); return; }
            var status = search.step(allowance);
            if (status == OrePatch.Status.MORE) { schedule(level, 1); return; }
            if (status != OrePatch.Status.READY) {
                if (status == OrePatch.Status.UNLOADED) search.requestMissingChunks();
                else LivingDrillChunks.deactivate(level, worldPosition.asLong());
                search = null;
                schedule(level, status == OrePatch.Status.UNLOADED ? 20 : status == OrePatch.Status.CHANGED ? 1 : 600);
                return;
            }
            if (!LivingDrillChunks.activate(level, worldPosition.asLong(), search.observedChunks())) {
                schedule(level, 20);
                return;
            }
            patchReady = true;
        }
        if (search.drills.isEmpty()) {
            cracks.reset(level); crackLeader = Long.MIN_VALUE;
            LivingDrillChunks.deactivate(level, worldPosition.asLong());
            search = null; patchReady = false; schedule(level, 600); return;
        }

        long patchKey = search.patchKey();
        if (previousPatch != patchKey || legacyCursor >= 0) {
            DrillProductionData.adopt(level, previousPatch, patchKey, now, legacyCursor);
            previousPatch = patchKey; legacyCursor = -1; setChanged();
        }
        var production = DrillProductionData.update(level, patchKey, now, search.positions.size(), search.averageHardnessMilli());
        if (production == null) { schedule(level, 20); return; }
        long currentLeader = crackLeader(level, search);
        long formerLeader = crackLeader;
        if (crackLeader != currentLeader && cracks.hasVisual()) cracks.reset(level);
        crackLeader = currentLeader;
        boolean ownsCracks = currentLeader == worldPosition.asLong();
        if (ownsCracks && formerLeader != currentLeader) {
            for (int i = 0; i < search.drills.size(); i++) {
                long candidate = search.drills.getLong(i);
                if (candidate == currentLeader) continue;
                BlockPos candidatePos = BlockPos.of(candidate);
                var candidateChunk = level.getChunkSource().getChunkNow(candidatePos.getX() >> 4, candidatePos.getZ() >> 4);
                if (candidateChunk != null && candidateChunk.getBlockEntity(candidatePos) instanceof LivingDrillBlockEntity other)
                    other.stopCracksForLeadershipLoss(level, currentLeader);
            }
        }
        int crackDelay = ownsCracks
                ? cracks.update(level, patchKey, search.positions, production.credit(), production.remainder(),
                        production.rate(), production.hardnessMilli())
                : Integer.MAX_VALUE;
        long sequence = production.sequence();
        long due = production.due();
        if (due == 0) {
            long workDelayLong = DrillWorkRate.ticksUntilWork(DrillProductionData.WORK_PER_ROLL,
                    production.credit(), production.remainder(), production.rate(), production.hardnessMilli());
            int workDelay = (int)Math.max(1, Math.min(Integer.MAX_VALUE, workDelayLong));
            schedule(level, Math.min(workDelay, crackDelay));
            return;
        }
        // All drills on this component agree on the persisted random winner for each interval.
        if (!DrillProductionData.selected(level, patchKey, sequence, worldPosition.asLong(), search.drills, search.drillPositions, level.getRandom())) {
            schedule(level, 1);
            return;
        }
        int rolls = Math.min((int)Math.min(due, 32), MachineWorkBudget.claim(level, 256) / 8);
        if (rolls == 0) { schedule(level, 1); return; }
        var output = new ArrayList<ItemStack>();
        for (int i = 0; i < rolls; i++) {
            production = DrillProductionData.update(level, patchKey, level.getGameTime(), search.positions.size(),
                    search.averageHardnessMilli());
            sequence = production.sequence();
            if (production.due() == 0
                    || !DrillProductionData.selected(level, patchKey, sequence, worldPosition.asLong(), search.drills, search.drillPositions, level.getRandom())) break;
            var pos = BlockPos.of(search.positions.getLong(level.getRandom().nextInt(search.positions.size())));
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null) { search = null; patchReady = false; break; }
            var state = chunk.getBlockState(pos);
            if (!OreOrigins.isNatural(level, pos, state)) { search = null; patchReady = false; break; }
            for (var stack : Block.getDrops(state, level, pos, null, null, TOOL)) merge(output, stack);
            try (var scope = MiningDrops.open(level, Vec3.atCenterOf(worldPosition), ignored -> true)) {
                state.spawnAfterBreak(level, pos, TOOL, true);
            }
            if (!DrillProductionData.advance(level, patchKey, sequence)) break;
            if (ownsCracks) cracks.cycleComplete(level);
        }
        var facing = getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
        for (var stack : output) Block.popResourceFromFace(level, worldPosition, facing, stack);
        if (!output.isEmpty()) level.playSound(null, worldPosition, Content.DRILL_LOOT, SoundSource.BLOCKS, 1.0F, 1.0F);
        int nextRate = search == null ? 8 : search.positions.size();
        int nextHardness = search == null ? production.hardnessMilli() : search.averageHardnessMilli();
        var next = DrillProductionData.update(level, patchKey, level.getGameTime(), nextRate, nextHardness);
        if (next == null) { schedule(level, 20); return; }
        if (search == null) { cracks.reset(level); LivingDrillChunks.deactivate(level, worldPosition.asLong()); schedule(level, 1); }
        else if (next.due() > 0) schedule(level, 1);
        else {
            int workDelay = (int)Math.max(1, Math.min(Integer.MAX_VALUE,
                    DrillWorkRate.ticksUntilWork(DrillProductionData.WORK_PER_ROLL, next.credit(), next.remainder(),
                            next.rate(), next.hardnessMilli())));
            if (ownsCracks) crackDelay = cracks.update(level, patchKey, search.positions, next.credit(),
                    next.remainder(), next.rate(), next.hardnessMilli());
            schedule(level, Math.min(workDelay, crackDelay));
        }
    }

    private long crackLeader(ServerLevel level, OrePatch patch) {
        long leader = Long.MAX_VALUE;
        for (int i = 0; i < patch.drills.size(); i++) {
            long packed = patch.drills.getLong(i);
            if (packed >= leader) continue;
            BlockPos pos = BlockPos.of(packed);
            if (!level.isPositionEntityTicking(pos)) continue;
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk != null && chunk.getBlockEntity(pos) instanceof LivingDrillBlockEntity) leader = packed;
        }
        return leader;
    }

    private void stopCracksForLeadershipLoss(ServerLevel level, long newLeader) {
        if (cracks.hasVisual()) cracks.reset(level);
        crackLeader = newLeader;
    }

    private static void merge(ArrayList<ItemStack> output, ItemStack incoming) {
        if (incoming.isEmpty()) return;
        for (var stack : output) if (ItemStack.isSameItemSameComponents(stack, incoming)) {
            int moved = Math.min(incoming.getCount(), stack.getMaxStackSize() - stack.getCount());
            if (moved > 0) { stack.grow(moved); incoming.shrink(moved); }
            if (incoming.isEmpty()) return;
        }
        while (!incoming.isEmpty()) output.add(incoming.split(Math.min(incoming.getCount(), incoming.getMaxStackSize())));
    }
}
