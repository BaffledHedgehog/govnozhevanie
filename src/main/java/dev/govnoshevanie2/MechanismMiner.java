package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Unit;
import net.minecraft.core.component.DataComponents;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Bounded sequential mining worker for a powered miner core. */
public final class MechanismMiner {
    private static final int CELLS_PER_LAYER = 49;
    private static final int MAX_SCAN_WORK_PER_WAKE = 64;
    // The 1.65-second sample overlaps its next instance by 150 ms, with complementary fades.
    static final int AMBIENT_PERIOD = 30;
    private static final Codec<UUID> UUID_CODEC = Codec.STRING.xmap(UUID::fromString, UUID::toString);

    public static final Codec<State> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.optionalFieldOf("cursor", 0).forGetter(State::cursor),
            Codec.LONG.optionalFieldOf("last_game_tick", -1L).forGetter(State::lastGameTick),
            Codec.LONG.optionalFieldOf("next_rescan_game_time", 0L).forGetter(State::nextRescanGameTime),
            UUID_CODEC.optionalFieldOf("owner_id").forGetter(state -> java.util.Optional.ofNullable(state.ownerId)),
            Codec.STRING.optionalFieldOf("owner_name").forGetter(state -> java.util.Optional.ofNullable(state.ownerName))
    ).apply(instance, State::new));

    private MechanismMiner() {}

    /**
     * Examines at most 64 positions and performs one diamond-tool work tick.
     * A productive tick consumes energy even before the block finally breaks.
     */
    public static boolean work(ServerLevel level, BlockPos core, State state, List<Port> containers) {
        long gameTick = level.getGameTime();
        if (state.lastGameTick == gameTick) return false;

        int layers = Math.max(0, core.getY() - level.getMinY());
        int totalPositions = layers * CELLS_PER_LAYER;
        if (totalPositions == 0) {
            state.cursor = 0;
            return false;
        }
        if (state.cursor < 0) state.cursor = 0;
        if (state.cursor >= totalPositions) {
            if (gameTick < state.nextRescanGameTime) return false;
            state.cursor = 0;
            state.nextRescanGameTime = 0;
        }

        List<Port> orderedContainers = state.orderedContainers(core, containers);
        BlockPos.MutableBlockPos target = new BlockPos.MutableBlockPos();
        for (int inspected = 0; inspected < MAX_SCAN_WORK_PER_WAKE; inspected++) {
            if (MachineWorkBudget.claim(level, 1) == 0) return false;
            int cursor = state.cursor;
            int layerIndex = cursor / CELLS_PER_LAYER;
            int withinLayer = cursor % CELLS_PER_LAYER;
            int dx = withinLayer % 7 - 3;
            int dz = withinLayer / 7 - 3;
            int y = core.getY() - 1 - layerIndex;
            target.set(core.getX() + dx, y, core.getZ() + dz);

            if (level.isOutsideBuildHeight(target) || !level.getWorldBorder().isWithinBounds(target)) {
                if (state.advance(totalPositions, gameTick)) return false;
                continue;
            }
            // Pause without advancing so no target is lost while its chunk is unloaded.
            if (!level.hasChunkAt(target)) return false;

            BlockState blockState = level.getBlockState(target);
            if (blockState.isAir() || blockState.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock
                    || blockState.is(Blocks.BUBBLE_COLUMN) || blockState.is(Blocks.BEDROCK)
                    || blockState.getDestroySpeed(level, target) < 0) {
                if (state.advance(totalPositions, gameTick)) return false;
                continue;
            }

            if (MachineWorkBudget.claim(level, 8) < 8) return false;
            var chunk = level.getChunkSource().getChunkNow(target.getX() >> 4, target.getZ() >> 4);
            var progress = MiningDamage.get(chunk, target, blockState);
            state.lastGameTick = gameTick;
            state.workEffects(level, core, target, gameTick);
            if (progress.hit(level, target, blockState)) {
                // A denied native break must not trap the cursor at full damage forever.
                destroyOne(level, target, blockState, level.getBlockEntity(target), state, core,
                        orderedContainers, progress.tool);
                state.advance(totalPositions, gameTick);
            }
            return true;
        }
        return false;
    }

    private static boolean destroyOne(ServerLevel level, BlockPos pos, BlockState state, BlockEntity blockEntity,
                                      State machine, BlockPos core, List<Port> containers, ItemStack tool) {
        ItemStack miningTool = tool.copy();
        miningTool.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
        Vec3 output = new Vec3(core.getX() + 0.5, core.getY() - 0.25, core.getZ() + 0.5);
        try (MiningDrops.Scope ignored = MiningDrops.open(level, output,
                stack -> insertIntoNearest(level, containers, stack, pos))) {
            if (machine.ownerId != null && machine.ownerName != null) {
                GameProfile profile = new GameProfile(machine.ownerId, machine.ownerName);
                ServerPlayer miner = FakePlayer.get(level, profile);
                ItemStack previousTool = miner.getInventory().getSelectedItem();
                Vec3 previousPosition = miner.position();
                GameType previousGameType = miner.gameMode.getGameModeForPlayer();
                miner.getInventory().setSelectedItem(miningTool);
                miner.setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
                miner.setGameMode(GameType.SURVIVAL);
                try {
                    return miner.gameMode.destroyBlock(pos);
                } finally {
                    miner.getInventory().setSelectedItem(previousTool);
                    miner.setPos(previousPosition.x, previousPosition.y, previousPosition.z);
                    miner.setGameMode(previousGameType);
                }
            }

            // Unowned/setblock-placed machines do not invent an actor. Supply the normal
            // diamond-tool loot context explicitly after vanilla removes the block.
            if (!level.destroyBlock(pos, false, (Entity) null)) return false;
            Block.dropResources(state, level, pos, blockEntity, null, miningTool);
            return true;
        }
    }

    private static boolean insertIntoNearest(ServerLevel level, List<Port> ports, ItemStack stack, BlockPos breaking) {
        for (Port port : ports) {
            if (port.pos().equals(breaking)) continue;
            if (!level.hasChunkAt(port.pos())) continue;
            Container container = HopperBlockEntity.getContainerAt(level, port.pos());
            if (container == null) continue;
            Direction face = port.faceFromContainerToCopper();
            int[] slots;
            if (container instanceof WorldlyContainer sided && face != null) {
                slots = sided.getSlotsForFace(face);
            } else {
                slots = new int[container.getContainerSize()];
                for (int i = 0; i < slots.length; i++) slots[i] = i;
            }
            for (int slot : slots) {
                if (slot < 0 || slot >= container.getContainerSize() || !container.canPlaceItem(slot, stack)) continue;
                if (container instanceof WorldlyContainer sided && face != null
                        && !sided.canPlaceItemThroughFace(slot, stack, face)) continue;
                ItemStack existing = container.getItem(slot);
                if (!existing.isEmpty() && !ItemStack.isSameItemSameComponents(existing, stack)) continue;
                int maximum = Math.min(container.getMaxStackSize(), stack.getMaxStackSize());
                int available = maximum - existing.getCount();
                if (available <= 0) continue;
                int moved = Math.min(available, stack.getCount());
                if (existing.isEmpty()) container.setItem(slot, stack.copyWithCount(moved));
                else existing.grow(moved);
                stack.shrink(moved);
                container.setChanged();
                if (stack.isEmpty()) return true;
            }
        }
        // The capture scope places any remaining stack at the core's output position.
        return stack.isEmpty();
    }

    public record Port(BlockPos pos, Direction faceFromContainerToCopper) {
        public Port {
            pos = pos.immutable();
        }
    }

    public static final class State {
        private int cursor;
        private long lastGameTick;
        private UUID ownerId;
        private String ownerName;
        private transient List<Port> portSnapshot = List.of();
        private transient List<Port> orderedPorts = List.of();
        private transient MinerLaser laser;
        private transient long nextAmbientGameTime = Long.MIN_VALUE;

        private void workEffects(ServerLevel level, BlockPos core, BlockPos target, long gameTick) {
            if (laser == null || !laser.isAlive()) laser = new MinerLaser(level, core);
            laser.target(target);
            if (gameTick >= nextAmbientGameTime) {
                level.playSound(null, core, Content.DRILL_AMBIENT, net.minecraft.sounds.SoundSource.BLOCKS, .65F, 1F);
                nextAmbientGameTime = gameTick + AMBIENT_PERIOD;
            }
        }

        void stopLaser() {
            if (laser != null) { laser.destroy(); laser = null; }
        }

        private long nextRescanGameTime;
        public State(int cursor, long lastGameTick, long nextRescanGameTime, java.util.Optional<UUID> ownerId,
                     java.util.Optional<String> ownerName) {
            this.cursor = Math.max(0, cursor);
            this.lastGameTick = lastGameTick;
            this.nextRescanGameTime = nextRescanGameTime;
            this.ownerId = ownerId.orElse(null);
            this.ownerName = ownerName.orElse(null);
            if (this.ownerId == null || this.ownerName == null) {
                this.ownerId = null;
                this.ownerName = null;
            }
        }

        public State() {
            this(0, -1, 0, java.util.Optional.empty(), java.util.Optional.empty());
        }

        public static State owned(GameProfile profile) {
            return new State(0, -1, 0, java.util.Optional.of(profile.id()), java.util.Optional.of(profile.name()));
        }

        public int cursor() { return cursor; }
        public long lastGameTick() { return lastGameTick; }
        public long nextRescanGameTime() { return nextRescanGameTime; }
        public UUID ownerId() { return ownerId; }
        public String ownerName() { return ownerName; }

        public void setOwner(GameProfile profile) {
            if (profile == null || profile.id() == null || profile.name() == null) {
                ownerId = null;
                ownerName = null;
                return;
            }
            ownerId = profile.id();
            ownerName = profile.name();
        }

        private boolean advance(int totalPositions, long gameTick) {
            cursor++;
            if (cursor >= totalPositions) {
                cursor = totalPositions;
                nextRescanGameTime = gameTick + 600;
                return true;
            }
            return false;
        }

        private List<Port> orderedContainers(BlockPos core, List<Port> ports) {
            if (portSnapshot != ports) {
                ArrayList<Port> sorted = new ArrayList<>(ports);
                sorted.sort(Comparator.comparingDouble(port -> port.pos().distToCenterSqr(core.getX() + 0.5,
                        core.getY() + 0.5, core.getZ() + 0.5)));
                portSnapshot = ports;
                orderedPorts = List.copyOf(sorted);
            }
            return orderedPorts;
        }
    }
}
