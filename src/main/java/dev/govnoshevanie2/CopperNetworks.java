package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightningRodBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Event-driven persistent circuits: no wire scan on ordinary ticks and no simulated current packets. */
public final class CopperNetworks {
    private static final TicketType TICKET = Registry.register(BuiltInRegistries.TICKET_TYPE,
            Govnoshevanie2.id("mechanism_network"), new TicketType(TicketType.NO_TIMEOUT, TicketType.FORCED.flags()));
    private static final IdentityHashMap<ServerLevel, Network> WORLDS = new IdentityHashMap<>();
    private static final ThreadLocal<Boolean> VANILLA_SIGNAL = new ThreadLocal<>();
    private static final ScopedValue<Boolean> CRAFTER_SIGNAL = ScopedValue.newInstance();
    private static final net.fabricmc.fabric.api.attachment.v1.AttachmentType<Boolean> PISTON_PULSE =
            net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry.create(Govnoshevanie2.id("mechanism_piston_pulse"));
    private static final net.fabricmc.fabric.api.attachment.v1.AttachmentType<Long> SHOCK_UNTIL =
            net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry.create(Govnoshevanie2.id("copper_shock_until"));
    static final int HEART = 1, RESPONSIVE = 2, CONTAINER = 1, CORE = 2, ROD = 4, POWERED = 8, SCANNER = 16, CONVEYOR = 32, FURNACE = 64, SHRIEKER = 128, SAW = 256, LAMP = 512, ROOF_SENSOR = 1024;
    private CopperNetworks() {}

    public static void initialize() {
        ServerLevelEvents.LOAD.register((server, level) -> WORLDS.put(level, new Network(level)));
        ServerLevelEvents.UNLOAD.register((server, level) -> WORLDS.remove(level));
        ServerTickEvents.END_LEVEL_TICK.register(level -> { var network = WORLDS.get(level); if (network != null) network.tick(); });
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> { var network = WORLDS.get(level); if (network != null) network.loaded(chunk); });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> WORLDS.clear());
    }

    static Network get(ServerLevel level) { return WORLDS.get(level); }

    /** -1 lets vanilla handle blocks outside an established heart circuit. */
    public static int signal(ServerLevel level, BlockPos pos) {
        if (VANILLA_SIGNAL.get() != null) return -1;
        var network = WORLDS.get(level);
        if (network == null) return -1;
        // Mechanical blocks participate in network voltage and comparator terminals,
        // but never expose that voltage through vanilla redstone queries.
        if (!CopperContacts.isRedstoneSource(level.getBlockState(pos))) return -1;
        var component = network.members.get(pos.asLong());
        if (component == null || component.hearts == 0 || !network.data.nodes.containsKey(pos.asLong())) return -1;
        return !component.dirty && powerAt(component, pos.asLong()) > 0 ? 15 : 0;
    }
    public static int signal(ServerLevel level, BlockPos pos, Direction towardSource) {
        // This must precede the <= 0 fallback: even uncharged/oxidized copper must not
        // forward native strong power into a crafter. Keep normal redstone queries unchanged.
        if (CRAFTER_SIGNAL.isBound() && CopperContacts.blocksCrafterPower(level.getBlockState(pos))) return 0;
        int power = signal(level, pos);
        // A zero/dirty mechanism network must not mask ordinary redstone conduction
        // through its copper blocks while vanilla is powering a piston or repeater.
        if (power <= 0) return -1;
        var network = WORLDS.get(level);
        Direction face = towardSource.getOpposite();
        BlockPos receiver = pos.relative(face);
        BlockState receiverState = network.stateAt(receiver);
        // Copper output terminates at an actual redstone input. Feeding arbitrary
        // full cubes lets vanilla strong-power forwarding relay it through lodestone,
        // stone, or a moving piston head into a piston (including quasi-connectivity).
        // Return -1 for other neighbors so native redstone behavior remains in charge.
        if (receiverState == null || !CopperContacts.isRedstoneReceiver(receiverState)) return -1;
        if (CopperContacts.isCopperActuator(receiverState)) return 0;
        return network.contact(pos.asLong(), receiver.asLong(), face) ? power : 0;
    }
    public static int voltage(ServerLevel level, BlockPos pos) {
        var network = WORLDS.get(level);
        var component = network == null ? null : network.members.get(pos.asLong());
        return component == null || component.dirty ? 0 : powerAt(component, pos.asLong());
    }
    static int comparatorOutput(ServerLevel level, BlockPos pos) {
        if (!CopperContacts.isConductor(level.getBlockState(pos))) return 0;
        return comparatorOutput(voltage(level, pos));
    }
    /** Native comparator context; -1 preserves ordinary behavior outside a heart circuit. */
    public static int comparatorVoltage(ServerLevel level, BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null || !CopperContacts.isConductor(chunk.getBlockState(pos))) return -1;
        var network = WORLDS.get(level);
        var component = network == null ? null : network.members.get(pos.asLong());
        if (component == null || component.hearts == 0) return -1;
        return component.dirty ? 0 : comparatorOutput(powerAt(component, pos.asLong()));
    }
    static int comparatorOutput(int voltage) {
        return (int)Math.max(0, Math.min(15, Math.max(0L, (long)voltage) * 15L / 1000L));
    }
    /** A source can touch several faces of the same network, but contributes only once to it. */
    static boolean absorbExplosion(ServerLevel level, BlockPos source, float strength) {
        var network = WORLDS.get(level);if (network == null || !Float.isFinite(strength) || strength <= 0) return false;
        int power = (int)Math.min(Integer.MAX_VALUE, Math.max(1L, Math.round((double)strength * 100)));
        var seen = Collections.newSetFromMap(new IdentityHashMap<Component, Boolean>());
        for (Direction side : Direction.values()) {
            BlockPos conductor = source.relative(side);
            var component = network.members.get(conductor.asLong());
            if (component == null || component.hearts == 0 || !network.contact(conductor.asLong(), source.asLong(), side.getOpposite())
                    || !seen.add(component)) continue;
            var pulse = new CopperData.Pulse(conductor.asLong(), level.getGameTime() + 20, power);
            network.data.pulses.add(pulse);component.pulses.add(pulse);network.active.add(component);network.data.setDirty();
        }
        return !seen.isEmpty();
    }
    public static boolean passiveActuator(ServerLevel level, BlockPos pos) {
        return VANILLA_SIGNAL.get() == null && CopperContacts.isCopperActuator(level.getBlockState(pos));
    }
    public static boolean crafterSignal(java.util.function.BooleanSupplier query) {
        return ScopedValue.where(CRAFTER_SIGNAL, Boolean.TRUE).call(query::getAsBoolean);
    }
    public static void beginVanillaSignal() { VANILLA_SIGNAL.set(Boolean.TRUE); }
    public static void endVanillaSignal() { VANILLA_SIGNAL.remove(); }
    private static int powerAt(Component component, long pos) {
        return component.power == null ? component.voltage : component.power.voltage(pos);
    }
    private static int contactPowerAt(Component component, long pos) {
        return component.power == null ? component.contactVoltage : component.power.contactVoltage(pos);
    }
    public static void setMinerOwner(ServerLevel level, BlockPos pos, GameProfile owner) {
        var network = WORLDS.get(level);
        if (network == null) return;
        network.data.miners.computeIfAbsent(pos.asLong(), ignored -> new MechanismMiner.State()).setOwner(owner);
        network.data.setDirty();
    }
    public static void setSawOwner(ServerLevel level, BlockPos pos, GameProfile owner) {
        var network = WORLDS.get(level);
        if (network == null) return;
        network.data.saws.computeIfAbsent(pos.asLong(), ignored -> new CircularSaw.State()).setOwner(owner);
        network.data.setDirty();
    }
    public static void changed(LevelChunk chunk, BlockPos pos, BlockState oldState, BlockState state) {
        if (oldState == null || oldState == state || !(chunk.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) return;
        if ((oldState.is(Content.CONVEYOR_ROUTER) || oldState.is(Content.CONVEYOR_SORTER)
                || oldState.is(Content.INVERTED_CONVEYOR_SORTER)) && oldState.getBlock() != state.getBlock())
            Conveyors.forgetRouter(chunk, pos);
        var network = WORLDS.get(level);
        if (network != null) network.changed(pos, oldState, state);
    }
    public static void finishedPiston(PistonMovingBlockEntity moving) {
        if (!(moving.getLevel() instanceof ServerLevel level) || !moving.getMovedState().is(Blocks.LODESTONE)) return;
        var chunk = level.getChunkSource().getChunkNow(moving.getBlockPos().getX() >> 4, moving.getBlockPos().getZ() >> 4);
        if (chunk == null || !chunk.getBlockState(moving.getBlockPos()).is(Blocks.LODESTONE)) return;
        var target = (net.fabricmc.fabric.api.attachment.v1.AttachmentTarget)moving;
        if (Boolean.TRUE.equals(target.getAttached(PISTON_PULSE))) return;
        target.setAttached(PISTON_PULSE, true);
        var network = WORLDS.get(level); if (network != null) network.pulse(moving.getBlockPos());
    }
    static float contactDamage(int voltage) { return .1f + (voltage - 10) * .012f; }
    public static boolean isShockImmune(Entity entity) {
        if (entity instanceof net.minecraft.world.entity.LivingEntity living
                && ShoeCoversItem.isPair(living.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET))) return true;
        var type = entity.getType();
        return type == net.minecraft.world.entity.EntityTypes.IRON_GOLEM
                || type == net.minecraft.world.entity.EntityTypes.COPPER_GOLEM
                || type == net.minecraft.world.entity.EntityTypes.SNOW_GOLEM;
    }
    public static boolean dangerousForPathfinding(net.minecraft.world.level.CollisionGetter view, BlockPos candidate,
                                                   net.minecraft.world.entity.Mob mob) {
        if (!(view instanceof net.minecraft.world.level.PathNavigationRegion region)
                || !(((dev.govnoshevanie2.mixin.PathNavigationRegionAccess) region).gv2Level() instanceof ServerLevel level)) return false;
        var network = WORLDS.get(level);
        if (network == null) return false;
        var box = mob.getBoundingBox().move(candidate.getX() + 0.5 - mob.getX(),
                candidate.getY() - mob.getY(), candidate.getZ() + 0.5 - mob.getZ());
        var broadPhase = box.inflate(0.005);
        int minX = net.minecraft.util.Mth.floor(broadPhase.minX);
        int minY = net.minecraft.util.Mth.floor(broadPhase.minY);
        int minZ = net.minecraft.util.Mth.floor(broadPhase.minZ);
        int maxX = net.minecraft.util.Mth.floor(broadPhase.maxX);
        int maxY = net.minecraft.util.Mth.floor(broadPhase.maxY);
        int maxZ = net.minecraft.util.Mth.floor(broadPhase.maxZ);
        var pos = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x++)
            for (int y = minY; y <= maxY; y++)
                for (int z = minZ; z <= maxZ; z++) {
                    long packed = BlockPos.asLong(x, y, z);
                    var component = network.members.get(packed);
                    if (component == null || component.dirty || contactPowerAt(component, packed) <= 10) continue;
                    pos.set(x, y, z);
                    var state = region.getBlockState(pos);
                    if (state != null && !CopperContacts.isInsulated(state)
                            && CopperContacts.touches(state, x, y, z, box)) return true;
                }
        return false;
    }
    private static int nodeFlags(BlockState state) {
        if (state.is(Content.MECHANISM_HEART)) return HEART;
        if (state.is(Content.MINER_CORE) || state.is(Content.PHANTOM_MINER_CORE) || state.is(Content.CARTOGRAPHIC_SCANNER)
                || Conveyors.isConveyor(state) || state.getBlock() instanceof SteelFurnaceBlock
                || state.is(Content.CIRCULAR_SAW) || state.is(Content.ELECTRIC_LAMP)
                || state.is(Content.DIMENSIONAL_VULNERABILITY_SENSOR)) return RESPONSIVE;
        if (!CopperContacts.isConductor(state)) return -1;
        return state.hasProperty(BlockStateProperties.POWERED) ? RESPONSIVE : 0;
    }
    private static long chunkKey(long packed) {
        var pos = BlockPos.of(packed); return ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4);
    }

    static final class Component {
        final LongOpenHashSet nodes = new LongOpenHashSet();
        final LongOpenHashSet chunks = new LongOpenHashSet();
        final Long2IntOpenHashMap endpoints = new Long2IntOpenHashMap();
        final Long2IntOpenHashMap comparatorOutputs = new Long2IntOpenHashMap();
        final LongOpenHashSet cores = new LongOpenHashSet();
        final Long2ObjectOpenHashMap<LongArrayList> links = new Long2ObjectOpenHashMap<>();
        CopperPower power;
        final ArrayList<CopperData.Pulse> pulses = new ArrayList<>();
        List<MechanismMiner.Port> containers = List.of();
        long[] corePositions = new long[0];
        ContactArea[] contactAreas = new ContactArea[0];
        int hearts, rods, voltage, contactVoltage, rotation;
        boolean dirty;
    }

    private record ContactArea(long chunkKey, AABB bounds) {}

    /** Mutable only while a rebuild commits; one finalized query box per occupied section. */
    private static final class ContactAreaBuilder {
        double minX, minY, minZ, maxX, maxY, maxZ;
        ContactAreaBuilder(BlockPos pos) {
            minX = pos.getX(); minY = pos.getY(); minZ = pos.getZ();
            maxX = minX + 1; maxY = minY + 1; maxZ = minZ + 1;
        }
        void include(BlockPos pos) {
            minX = Math.min(minX, pos.getX()); minY = Math.min(minY, pos.getY()); minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX() + 1); maxY = Math.max(maxY, pos.getY() + 1); maxZ = Math.max(maxZ, pos.getZ() + 1);
        }
        AABB finish() { return new AABB(minX - .02, minY - .02, minZ - .02, maxX + .02, maxY + .02, maxZ + .02); }
    }

    static final class Network {
        final ServerLevel level;
        final CopperData data;
        final Long2ObjectOpenHashMap<Component> members = new Long2ObjectOpenHashMap<>();
        final LinkedHashSet<Component> components = new LinkedHashSet<>(), active = new LinkedHashSet<>();
        final Long2ObjectOpenHashMap<LongOpenHashSet> indexedChunks = new Long2ObjectOpenHashMap<>();
        final Long2ObjectOpenHashMap<LongOpenHashSet> waiting = new Long2ObjectOpenHashMap<>();
        final LongLinkedOpenHashSet seeds = new LongLinkedOpenHashSet(), notifications = new LongLinkedOpenHashSet();
        final LongOpenHashSet desiredTickets = new LongOpenHashSet(), installedTickets = new LongOpenHashSet();
        final LongOpenHashSet pendingPorts = new LongOpenHashSet();
        final LongOpenHashSet paidSaws = new LongOpenHashSet();
        final LongOpenHashSet spinningSaws = new LongOpenHashSet();
        final IntOpenHashSet shockSeen = new IntOpenHashSet();
        final ArrayList<Entity> shockTargets = new ArrayList<>();
        final it.unimi.dsi.fastutil.ints.IntArrayList shockLimits = new it.unimi.dsi.fastutil.ints.IntArrayList();
        final LongLinkedOpenHashSet addTickets = new LongLinkedOpenHashSet(), removeTickets = new LongLinkedOpenHashSet();
        final LongLinkedOpenHashSet restoreTickets = new LongLinkedOpenHashSet(), restoreTicketLoads = new LongLinkedOpenHashSet();
        final java.util.ArrayDeque<long[]> heartSections = new java.util.ArrayDeque<>();
        Rebuild rebuild;
        long revision;
        boolean ticketsDirty, startupValidationPending = true;
        CopperSavedTopology savedTopology;

        Network(ServerLevel level) {
            this.level = level;
            CopperSavedDataRecovery.prepare(level);
            data = level.getDataStorage().computeIfAbsent(CopperData.TYPE);
            savedTopology = new CopperSavedTopology(data, pos -> LaserExchangers.peer(level, pos), pos -> {
                index(pos);
                addStartupRestoreTicket(chunkKey(pos));
            });
            seeds.addAll(data.heartNodes);
            ticketsDirty = data.nodes.isEmpty();
        }
        private void addStartupRestoreTicket(long key) {
            if (desiredTickets.add(key)) { data.tickets.add(key); data.setDirty(); }
            restoreTickets.add(key);
        }
        private void index(long pos) { indexedChunks.computeIfAbsent(chunkKey(pos), ignored -> new LongOpenHashSet()).add(pos); }
        private void unindex(long pos) {
            if (data.nodes.containsKey(pos) || data.terminals.containsKey(pos)) return;
            long key = chunkKey(pos); var positions = indexedChunks.get(key);
            if (positions != null && positions.remove(pos) && positions.isEmpty()) indexedChunks.remove(key);
        }
        private LevelChunk chunk(BlockPos pos) { return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4); }
        BlockState stateAt(BlockPos pos) {
            var loaded = chunk(pos);
            if (loaded != null) return loaded.getBlockState(pos);
            var node = data.nodes.get(pos.asLong());
            if (node != null) return node.state();
            var port = data.terminals.get(pos.asLong());
            return port == null ? null : port.state();
        }
        boolean contact(long conductor, long other, Direction direction) {
            var first = stateAt(BlockPos.of(conductor)); var second = stateAt(BlockPos.of(other));
            if (first == null || second == null) return false;
            var port = data.terminals.get(other);
            boolean container = port != null ? (port.flags() & CONTAINER) != 0
                    : second.hasBlockEntity() && !second.is(Content.LIVING_DRILL) && !second.is(Blocks.MOVING_PISTON);
            // Thin native inputs (including dust) expose a full receiving port, but
            // the conductor still needs an actual contact face toward that port.
            boolean fullReceiver = container || !CopperContacts.isConductor(second);
            return CopperContacts.faceContact(first, direction, false, second, direction.getOpposite(), fullReceiver);
        }
        private void putNode(long pos, int flags) {
            var state = stateAt(BlockPos.of(pos));
            var old = data.nodes.put(pos, new CopperData.Node(pos, flags, state));
            if (savedTopology != null) savedTopology.changed(pos, data.nodes.get(pos));
            if ((flags & HEART) != 0) {
                data.heartNodes.add(pos);
                if (savedTopology != null) savedTopology.seed(pos);
            } else data.heartNodes.remove(pos);
            if (old == null) index(pos);
            if (old == null || old.flags() != flags || old.state() != state) data.setDirty();
        }
        private void removeNode(long pos) { if (data.nodes.remove(pos) != null) { if (savedTopology != null) savedTopology.changed(pos, null); data.heartNodes.remove(pos); unindex(pos); data.setDirty(); } }
        private int terminal(BlockPos pos) {
            var chunk = chunk(pos);
            if (chunk == null) { var cached = data.terminals.get(pos.asLong()); return cached == null ? -1 : cached.flags(); }
            var state = chunk.getBlockState(pos);
            if (state.isAir()) return -1;
            int flags = 0;
            if (state.is(Content.MINER_CORE) || state.is(Content.PHANTOM_MINER_CORE)) flags |= CORE;
            if (state.is(Content.CARTOGRAPHIC_SCANNER)) flags |= SCANNER;
            if (Conveyors.isConveyor(state)) flags |= CONVEYOR;
            if (state.getBlock() instanceof SteelFurnaceBlock) flags |= FURNACE;
            if (state.is(Content.CIRCULAR_SAW)) flags |= SAW;
            if (state.is(Content.ELECTRIC_LAMP)) flags |= LAMP;
            if (state.is(Content.DIMENSIONAL_VULNERABILITY_SENSOR)) flags |= ROOF_SENSOR;
            if (state.is(Blocks.SCULK_SHRIEKER)) flags |= SHRIEKER;
            if (state.getBlock() instanceof LightningRodBlock) flags |= ROD | (state.getValue(BlockStateProperties.POWERED) ? POWERED : 0);
            var entity = chunk.getBlockEntity(pos);
            if (entity instanceof Container || entity == null && state.hasBlockEntity() && !state.is(Blocks.MOVING_PISTON)) flags |= CONTAINER;
            return flags;
        }
        private void rememberTerminal(long pos, int flags) {
            if (flags < 0) { if (data.terminals.remove(pos) != null) { unindex(pos); data.setDirty(); } return; }
            var state = stateAt(BlockPos.of(pos));
            var old = data.terminals.put(pos, new CopperData.Terminal(pos, flags, state));
            index(pos);
            if (old == null || old.flags() != flags || old.state() != state) data.setDirty();
        }
        private void invalidate(Component component) {
            if (component == null || component.dirty) return;
            component.dirty = true;
            if (component.voltage > 0) {
                notifications.addAll(component.endpoints.keySet());
            }
            component.voltage = 0; seeds.addAll(component.nodes); active.remove(component);
        }
        private void scheduleAround(BlockPos pos) {
            invalidate(members.get(pos.asLong()));
            for (var direction : Direction.values()) invalidate(members.get(pos.relative(direction).asLong()));
            if (data.nodes.containsKey(pos.asLong())) seeds.add(pos.asLong());
            revision++;
        }
        void remoteChanged(BlockPos pos) {
            var state=stateAt(pos);
            if(state!=null&&nodeFlags(state)>=0)putNode(pos.asLong(),nodeFlags(state));
            scheduleAround(pos);
        }
        void changed(BlockPos pos, BlockState old, BlockState state) {
            if (old.is(Content.CIRCULAR_SAW) && !state.is(Content.CIRCULAR_SAW)) {
                var saw = data.saws.remove(pos.asLong());
                if (saw != null) saw.close(level);
                data.setDirty();
            }
            if ((old.is(Content.LASER_EXCHANGER) || old.is(Blocks.MOVING_PISTON) && LaserExchangers.peer(level,pos.asLong())!=Long.MIN_VALUE)
                    && !state.is(Content.LASER_EXCHANGER) && !state.is(Blocks.MOVING_PISTON)) LaserExchangers.removed(level,pos);
            int before = nodeFlags(old), after = nodeFlags(state);
            if ((old.is(Content.MINER_CORE) || old.is(Content.PHANTOM_MINER_CORE))
                    && !state.is(Content.MINER_CORE) && !state.is(Content.PHANTOM_MINER_CORE)) {
                var miner = data.miners.remove(pos.asLong());
                if (miner != null) miner.stopLaser();
                data.setDirty();
            }
            if (old.is(Content.CARTOGRAPHIC_SCANNER) && !state.is(Content.CARTOGRAPHIC_SCANNER)) {
                var scanner = data.scanners.remove(pos.asLong());
                if (scanner != null) scanner.close(level);
                data.setDirty();
            }
            if (before == after && after >= 0 && CopperContacts.sameTopology(old, state)) {
                // Oxidation/property changes in unconnected copper terrain must not
                // create a persistent network (and forced tickets on the next load).
                boolean relevant = data.nodes.containsKey(pos.asLong()) || after == HEART;
                for (var direction : Direction.values()) relevant |= members.containsKey(pos.relative(direction).asLong());
                if (!relevant) return;
                putNode(pos.asLong(), after);
                if (state.getBlock() instanceof LightningRodBlock) updatePort(pos);
            } else if (before != after || after >= 0) {
                boolean relevant = data.nodes.containsKey(pos.asLong()) || after == HEART;
                for (var direction : Direction.values()) relevant |= members.containsKey(pos.relative(direction).asLong());
                if (!relevant) return;
                if (after < 0) removeNode(pos.asLong()); else putNode(pos.asLong(), after);
                scheduleAround(pos);
            } else if (before < 0 && old != state) {
                updatePort(pos);
                if (state.hasBlockEntity() && data.terminals.containsKey(pos.asLong())) pendingPorts.add(pos.asLong());
            }
        }
        private void updatePort(BlockPos pos) {
            var touching = new LinkedHashSet<Component>();
            var own = members.get(pos.asLong());
            if (own != null) touching.add(own);
            for (var direction : Direction.values()) { var c = members.get(pos.relative(direction).asLong()); if (c != null) touching.add(c); }
            if (touching.isEmpty()) return;
            var previousState = data.terminals.get(pos.asLong());
            int flags = terminal(pos); rememberTerminal(pos.asLong(), flags);
            if (rebuild != null) pendingPorts.add(pos.asLong());
            for (var component : touching) {
                BlockState portState = stateAt(pos);
                boolean analogComparator = portState != null && portState.is(Blocks.COMPARATOR);
                // Analog sampling does not transfer energy or require touching shapes.
                // A horizontal chain can be read despite floating above the comparator.
                boolean sampledNode = analogComparator && component.nodes.contains(
                        pos.relative(portState.getValue(BlockStateProperties.HORIZONTAL_FACING)).asLong());
                boolean attached = sampledNode || component.nodes.contains(pos.asLong());
                for (var direction : Direction.values()) {
                    long wire = pos.relative(direction).asLong();
                    if (component.nodes.contains(wire)
                            && contact(wire, pos.asLong(), direction.getOpposite())) attached = true;
                }
                int attachedFlags = attached ? flags : -1;
                int previous = component.endpoints.containsKey(pos.asLong()) ? component.endpoints.get(pos.asLong()) : -1;
                if (analogComparator && attachedFlags >= 0) {
                    if (!component.comparatorOutputs.containsKey(pos.asLong()))
                        component.comparatorOutputs.put(pos.asLong(), -1);
                } else component.comparatorOutputs.remove(pos.asLong());
                boolean geometryChanged = previousState != null && previousState.state() != null
                        && stateAt(pos) != null && !CopperContacts.sameTopology(previousState.state(), stateAt(pos));
                boolean storagePriorityChanged = previousState != null && previousState.state() != null
                        && portState != null && previousState.state().is(net.minecraft.tags.BlockTags.COPPER_CHESTS)
                        != portState.is(net.minecraft.tags.BlockTags.COPPER_CHESTS);
                // A newly attached receiver may have been placed while its cell was
                // still air and therefore observed no circuit output. Publish the
                // attachment even when the circuit's voltage has not changed.
                if (previous != attachedFlags || geometryChanged) notifications.add(pos.asLong());
                if (previous == attachedFlags && !geometryChanged && !storagePriorityChanged) continue;
                if ((previous & ROD) != 0 && previous >= 0 && (previous & POWERED) != 0) component.rods--;
                if ((attachedFlags & ROD) != 0 && attachedFlags >= 0 && (attachedFlags & POWERED) != 0) component.rods++;
                if (attachedFlags < 0) component.endpoints.remove(pos.asLong()); else component.endpoints.put(pos.asLong(), attachedFlags);
                int previousEffective = previous < 0 ? 0 : previous;
                int currentEffective = attachedFlags < 0 ? 0 : attachedFlags;
                int changedFlags = previousEffective ^ currentEffective;
                if ((changedFlags & (CONTAINER | CORE | ROD | POWERED | SCANNER | CONVEYOR | FURNACE | SHRIEKER | SAW | LAMP | ROOF_SENSOR)) != 0
                        || (geometryChanged || storagePriorityChanged) && (currentEffective & CONTAINER) != 0)
                    refreshPorts(component, (changedFlags & (ROD | POWERED)) != 0);
                if (component.rods > 0 || component.voltage > 0 || !component.pulses.isEmpty()) active.add(component);
            }
        }
        private void refreshPorts(Component component, boolean powerSourcesChanged) {
            var ports = new ArrayList<MechanismMiner.Port>();
            var oldCores = new LongOpenHashSet(component.cores); component.cores.clear();
            for (var entry : component.endpoints.long2IntEntrySet()) {
                long packed = entry.getLongKey(); int flags = entry.getIntValue();
                if ((flags & (CORE | SCANNER | CONVEYOR | FURNACE | SAW | LAMP | ROOF_SENSOR)) != 0) component.cores.add(packed);
                if ((flags & CONTAINER) != 0) {
                    var pos = BlockPos.of(packed);
                    for (var direction : Direction.values()) if (component.nodes.contains(pos.relative(direction).asLong())
                            && contact(pos.relative(direction).asLong(), packed, direction.getOpposite()))
                        ports.add(new MechanismMiner.Port(pos, direction));
                }
            }
            component.containers = List.copyOf(ports);
            component.corePositions = component.cores.toLongArray();
            if (!oldCores.equals(component.cores)) ticketsDirty = true;
            if (powerSourcesChanged || component.power == null) {
                boolean limited = false;
                for (long node : component.nodes) {
                    var state = stateAt(BlockPos.of(node));
                    if (state != null && CopperContacts.capacity(state) == 1) { limited = true; break; }
                }
                boolean remote = false;
                for (long pos : component.nodes) if (LaserExchangers.peer(level, pos) != Long.MIN_VALUE) { remote = true; break; }
                component.power = limited || remote ? new CopperPower(this, component) : null;
            }
        }
        void pulse(BlockPos lodestone) {
            var seen = new LinkedHashSet<Component>();
            for (var direction : Direction.values()) {
                long anchor = lodestone.relative(direction).asLong(); var component = members.get(anchor);
                var state = stateAt(BlockPos.of(anchor));
                if (component == null || component.hearts == 0 || state == null
                        || !CopperContacts.supportsFace(state, direction.getOpposite()) || !seen.add(component)) continue;
                var pulse = new CopperData.Pulse(anchor, level.getGameTime() + 5);
                data.pulses.add(pulse); component.pulses.add(pulse); active.add(component); data.setDirty();
            }
        }
        void loaded(LevelChunk chunk) {
            long key = chunk.getPos().pack();
            var known = indexedChunks.get(key);
            if (known != null) for (long packed : known.toLongArray()) {
                var pos = BlockPos.of(packed); var node = data.nodes.get(packed);
                if (chunk.getBlockState(pos).is(Content.ELECTRIC_LAMP)) ElectricLamps.found(level, pos);
                if (node != null && (node.flags() != nodeFlags(chunk.getBlockState(pos)) || node.state() != chunk.getBlockState(pos))) {
                    int flags = nodeFlags(chunk.getBlockState(pos));
                    if (flags < 0) removeNode(packed); else putNode(packed, flags);
                    if (node.state() == null || flags != node.flags() || !CopperContacts.sameTopology(node.state(), chunk.getBlockState(pos))) scheduleAround(pos);
                }
                if (data.terminals.containsKey(packed)) updatePort(pos);
            }
            var frontier = waiting.remove(key);
            if (frontier != null) for (long packed : frontier) {
                var pos = BlockPos.of(packed); int flags = nodeFlags(chunk.getBlockState(pos));
                if (flags >= 0) putNode(packed, flags);
                scheduleAround(pos);
            }
            if (frontier != null) ticketsDirty = true;
            for (int section = 0; section < chunk.getSections().length; section++) {
                if (chunk.getSections()[section].maybeHas(state -> state.is(Content.MECHANISM_HEART) || state.is(Content.ELECTRIC_LAMP)))
                    heartSections.addLast(new long[]{key, section});
            }
        }

        private void scanHearts() {
            for (int count = 0; count < 2 && !heartSections.isEmpty(); count++) {
                var scan = heartSections.removeFirst();
                var chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(scan[0]), ChunkPos.getZ(scan[0]));
                if (chunk == null) continue;
                int index = (int)scan[1], sy = chunk.getMinY() + index * 16;
                var section = chunk.getSections()[index];
                for (int y=0;y<16;y++) for (int z=0;z<16;z++) for (int x=0;x<16;x++)
                    if (section.getBlockState(x,y,z).is(Content.MECHANISM_HEART)) {
                        var pos = new BlockPos(chunk.getPos().getMinBlockX()+x,sy+y,chunk.getPos().getMinBlockZ()+z);
                        if (!data.nodes.containsKey(pos.asLong())) { putNode(pos.asLong(),HEART); scheduleAround(pos); }
                    } else if (section.getBlockState(x,y,z).is(Content.ELECTRIC_LAMP)) {
                        ElectricLamps.found(level, new BlockPos(chunk.getPos().getMinBlockX()+x,sy+y,chunk.getPos().getMinBlockZ()+z));
                    }
            }
        }
        private void explore(BlockPos pos) {
            long key = ChunkPos.pack(pos.getX()>>4,pos.getZ()>>4);
            waiting.computeIfAbsent(key, ignored -> new LongOpenHashSet()).add(pos.asLong());
            if (desiredTickets.add(key)) { addTickets.add(key); removeTickets.remove(key); }
        }
        private void refreshTickets() {
            var next = new LongOpenHashSet();
            for (var component : components) if (component.hearts > 0) {
                for (long packed : component.nodes) {
                    var pos = BlockPos.of(packed); next.add(chunkKey(packed));
                    // Adjacent I/O cells at a chunk border must tick too.
                    for (var d : Direction.Plane.HORIZONTAL) next.add(chunkKey(pos.relative(d).asLong()));
                }
                for (long packed : component.cores) {
                    var terminal = component.endpoints.get(packed);
                    if ((terminal & (CORE | SAW)) == 0) continue;
                    var core = BlockPos.of(packed);
                    int radius = (terminal & SAW) != 0 ? 4 : 3;
                    for (int x=(core.getX()-radius)>>4;x<=(core.getX()+radius)>>4;x++)
                        for (int z=(core.getZ()-radius)>>4;z<=(core.getZ()+radius)>>4;z++) next.add(ChunkPos.pack(x,z));
                }
            }
            var iterator = waiting.long2ObjectEntrySet().iterator();
            while (iterator.hasNext()) {
                var entry = iterator.next();
                entry.getValue().removeIf((long packed) -> {
                    var pos = BlockPos.of(packed);
                    for (var d : Direction.values()) if (members.containsKey(pos.relative(d).asLong())) return false;
                    return true;
                });
                if (entry.getValue().isEmpty()) iterator.remove(); else next.add(entry.getLongKey());
            }
            for (long key : installedTickets) if (!next.contains(key)) removeTickets.add(key);
            addTickets.removeIf((long key) -> !next.contains(key));
            for (long key : next) if (!installedTickets.contains(key)) addTickets.add(key);
            desiredTickets.clear(); desiredTickets.addAll(next); ticketsDirty = false;
        }
        private void processTickets() {
            for (int work=0,count=Math.min(4,restoreTickets.size());work<count;work++) {
                long key=restoreTickets.removeFirstLong();
                if (!installedTickets.contains(key)) {
                    level.getChunkSource().addTicketWithRadius(TICKET,ChunkPos.unpack(key),2);
                    installedTickets.add(key);
                }
                restoreTicketLoads.add(key);
            }
            for (int work=0,count=Math.min(4,restoreTicketLoads.size());work<count;work++) {
                long key=restoreTicketLoads.removeFirstLong();
                var pos=ChunkPos.unpack(key);
                if (level.getChunkSource().getChunkNow(pos.x(),pos.z())==null) restoreTicketLoads.add(key);
            }
            for (int work=0;work<4 && !removeTickets.isEmpty();work++) {
                long key=removeTickets.removeFirstLong();
                if (desiredTickets.contains(key)) continue;
                level.getChunkSource().removeTicketWithRadius(TICKET,ChunkPos.unpack(key),2);
                installedTickets.remove(key); data.tickets.remove(key); data.setDirty();
            }
            for (int work=0;work<4 && !addTickets.isEmpty();work++) {
                long key=addTickets.removeFirstLong();
                if (!desiredTickets.contains(key) || installedTickets.contains(key)) continue;
                level.getChunkSource().addTicketWithRadius(TICKET,ChunkPos.unpack(key),2);
                installedTickets.add(key);
                data.tickets.add(key); data.setDirty();
            }
        }
        void tick() {
            paidSaws.clear();
            scanHearts();
            if (savedTopology != null) {
                if (!savedTopology.step(2048)) return;
                savedTopology = null;
            }
            boolean restoringSavedChunks = !restoreTickets.isEmpty() || !restoreTicketLoads.isEmpty();
            if (!restoringSavedChunks) {
                if (rebuild != null && rebuild.revisionAtStart != revision) {
                    seeds.addAll(rebuild.visited); seeds.addAll(rebuild.workSeeds);
                    while (!rebuild.frontier.isEmpty()) seeds.add(rebuild.frontier.dequeueLong());
                    rebuild=null;
                }
                if (rebuild == null && !seeds.isEmpty()) { rebuild=new Rebuild(); seeds.clear(); }
                if (rebuild != null && rebuild.step(2048)) { rebuild.commit(); rebuild=null; }
            }
            if (rebuild == null) {
                for (int count=0;count<128 && !pendingPorts.isEmpty();count++) {
                    long pos=pendingPorts.iterator().nextLong(); pendingPorts.remove(pos); updatePort(BlockPos.of(pos));
                }
                if (startupValidationPending && restoreTickets.isEmpty() && restoreTicketLoads.isEmpty()
                        && seeds.isEmpty() && rebuild == null && heartSections.isEmpty() && waiting.isEmpty()
                        && pendingPorts.isEmpty() && addTickets.isEmpty()) {
                    startupValidationPending=false;
                    ticketsDirty=true;
                }
                if (ticketsDirty && !startupValidationPending) refreshTickets();
            }
            processTickets();
            long now=level.getGameTime();
            for (var component : active.toArray(Component[]::new)) {
                if (component.dirty || component.hearts==0) continue;
                int before=component.voltage;
                component.pulses.removeIf(pulse -> pulse.until()<=now);
                long supplied=(long)component.rods*1000;
                for (var pulse : component.pulses) supplied = Math.min(Integer.MAX_VALUE, supplied + pulse.power());
                int available=(int)Math.min(Integer.MAX_VALUE,supplied);
                component.contactVoltage=available;
                if (component.power != null) component.power.begin(component);
                // Contact takes the component's whole energy budget before any machine can reserve it.
                // Redstone continues to read the untouched circuit flow below.
                boolean contactPriority = supplied > 0
                        && shock(component, available, now);
                if (contactPriority) available = 0;
                long[] cores=component.corePositions;
                for (int i=0;i<cores.length;i++) {
                    long packed=cores[(i+component.rotation)%cores.length];
                    var pos=BlockPos.of(packed); var chunk=chunk(pos);
                    if (chunk==null) {
                        // The lamp index survives unloads. Keep charging its normal
                        // per-tick price without loading the chunk or reading its blocks.
                        if (!ElectricLamps.known(level, packed) || contactPriority || available < 20) continue;
                        if (component.power != null && !component.power.reserve(packed, 20)) continue;
                        available -= 20;
                        if (component.power != null) component.power.consumed(packed, 20);
                        // The grace clock advances only after this tick's full price is consumed.
                        ElectricLamps.paid(level, pos);
                        continue;
                    }
                    var blockState = chunk.getBlockState(pos);
                    boolean scanner = blockState.is(Content.CARTOGRAPHIC_SCANNER), conveyor = Conveyors.isConveyor(blockState);
                    boolean furnace = blockState.getBlock() instanceof SteelFurnaceBlock;
                    boolean saw = blockState.is(Content.CIRCULAR_SAW);
                    boolean lamp = blockState.is(Content.ELECTRIC_LAMP);
                    boolean roofSensor = blockState.is(Content.DIMENSIONAL_VULNERABILITY_SENSOR);
                    boolean miner = blockState.is(Content.MINER_CORE) || blockState.is(Content.PHANTOM_MINER_CORE);
                    if (!scanner && !conveyor && !furnace && !saw && !miner && !lamp && !roofSensor) continue;
                    if (roofSensor && !level.dimension().equals(net.minecraft.world.level.Level.NETHER)) continue;
                    // Belts need an energized connection but reserve no energy. Evaluate
                    // the shared source snapshot so consumer ordering cannot flicker them.
                    if (conveyor) {
                        if (contactPowerAt(component, packed) >= 1) Conveyors.work(level, pos, blockState);
                        continue;
                    }
                    if (contactPriority) continue;
                    CircularSaw.State sawState = saw ? data.saws.computeIfAbsent(packed, ignored -> new CircularSaw.State()) : null;
                    if (saw && available < 5) continue;
                    SteelFurnaceBlockEntity factory = furnace && chunk.getBlockEntity(pos) instanceof SteelFurnaceBlockEntity machine ? machine : null;
                    int price = saw ? sawState.energy(level, pos)
                            : roofSensor ? 1488 : lamp ? 20 : furnace ? factory == null ? 0 : factory.requestedEnergy(available)
                            : scanner ? 10 : blockState.is(Content.PHANTOM_MINER_CORE) ? 500 : 50;
                    if (price <= 0) continue;
                    if (saw && available < price) price = 5;
                    if (available < price) continue;
                    if (component.power != null && !component.power.reserve(packed, price)) {
                        if (!saw || price == 5 || !component.power.reserve(packed, 5)) continue;
                        price = 5;
                    }
                    boolean worked;
                    if (roofSensor) {
                        worked = DimensionalVulnerabilitySensors.work(level, pos);
                    } else if (lamp) {
                        worked = true;
                    } else if (saw) {
                        worked = sawState.work(level, pos, component.containers, price);
                        if (worked) { paidSaws.add(packed); CircularSawBlock.powered(level, pos, true); }
                    } else if (furnace) {
                        worked = factory != null && factory.work(level);
                    } else if (scanner) {
                        var state = data.scanners.computeIfAbsent(packed, ignored -> new CartographicScanner.State());
                        worked = CartographicScanner.work(level, pos, state);
                    } else if (blockState.is(Content.PHANTOM_MINER_CORE)) {
                        var state = data.miners.computeIfAbsent(packed, ignored -> new MechanismMiner.State());
                        worked = PhantomMiner.work(level, pos, state, component.containers);
                    } else {
                        var state=data.miners.computeIfAbsent(packed, ignored -> new MechanismMiner.State());
                        worked = MechanismMiner.work(level,pos,state,component.containers);
                    }
                    if (worked) {
                        available-=price;
                        if (component.power != null) component.power.consumed(packed, price);
                        // The grace clock advances only after this tick's full price is consumed.
                        if (lamp) ElectricLamps.paid(level, pos);
                    } else if (component.power != null) component.power.cancel();
                    if (!lamp && !roofSensor) data.setDirty();
                    if (component.dirty) break;
                }
                // Laser loss is charged only for links carrying committed ordinary
                // consumer flow, and only from energy left after every consumer ran.
                if (!component.dirty && component.power != null) {
                    int bridgeCount = component.power.bridgeCount();
                    boolean[] activeBridges = component.power.snapshotBridgeUsage();
                    for (int i=0;i<bridgeCount;i++) {
                        if (!activeBridges[i]) continue;
                        long first = component.power.bridgeFirst(i), second = component.power.bridgeSecond(i);
                        int due = LaserExchangers.accrueLoss(level, first, second);
                        // Keep one unit of residual voltage when ordinary work left
                        // any power, so loss alone cannot shut off the whole network.
                        if (due <= 0 || available <= 1) continue;
                        int firstReachable = component.power.available(first);
                        int secondReachable = component.power.available(second);
                        long sink = firstReachable >= secondReachable ? first : second;
                        int payment = Math.min(due, Math.min(available - 1, Math.max(firstReachable, secondReachable)));
                        if (payment <= 0 || !component.power.reserve(sink, payment)) continue;
                        component.power.consumed(sink, payment);
                        available -= payment;
                    }
                }
                if (cores.length>0) component.rotation=(component.rotation+1)%cores.length;
                component.voltage=component.dirty ? 0 : available;
                boolean localChanged = component.power != null && component.power.finish();
                boolean outputChanged = refreshComparatorOutputs(component);
                if (localChanged || (before>0)!=(component.voltage>0)) notifications.addAll(component.endpoints.keySet());
                else if (outputChanged) notifications.addAll(component.comparatorOutputs.keySet());
                if (supplied==0) active.remove(component);
            }
            for (var iterator = spinningSaws.iterator(); iterator.hasNext();) {
                long packed = iterator.nextLong();
                if (paidSaws.contains(packed)) continue;
                var sawState = data.saws.get(packed);
                if (sawState != null) sawState.idle(level);
                CircularSawBlock.powered(level, BlockPos.of(packed), false);
                iterator.remove();
            }
            spinningSaws.addAll(paidSaws);
            if (data.pulses.removeIf(pulse -> pulse.until()<=now)) data.setDirty();
            for (int count=0;count<256 && !notifications.isEmpty();count++) {
                long packed=notifications.removeFirstLong(); var pos=BlockPos.of(packed);
                if (chunk(pos)!=null) {
                    level.neighborChanged(pos,Content.MECHANISM_HEART,null);
                    level.updateNeighborsAt(pos,Content.MECHANISM_HEART);
                }
            }
        }
        private boolean refreshComparatorOutputs(Component component) {
            boolean changed = false;
            for (long comparator : component.comparatorOutputs.keySet()) {
                int output = comparatorInputOutput(comparator);
                if (component.comparatorOutputs.get(comparator) != output) {
                    component.comparatorOutputs.put(comparator, output);
                    changed = true;
                }
            }
            return changed;
        }
        private int comparatorInputOutput(long packed) {
            BlockPos pos = BlockPos.of(packed);
            BlockState comparator = stateAt(pos);
            if (comparator == null || !comparator.is(Blocks.COMPARATOR)) return 0;
            Direction input = comparator.getValue(BlockStateProperties.HORIZONTAL_FACING);
            BlockPos source = pos.relative(input);
            BlockState sourceState = stateAt(source);
            return sourceState != null && CopperContacts.isConductor(sourceState)
                    ? CopperNetworks.comparatorOutput(level, source) : 0;
        }
        boolean shock(Component component, int energy, long now) {
            shockSeen.clear();
            shockTargets.clear();
            shockLimits.clear();
            for (var area:component.contactAreas) {
                int x=ChunkPos.getX(area.chunkKey), z=ChunkPos.getZ(area.chunkKey);
                if (level.getChunkSource().getChunkNow(x,z)==null) continue;
                for (var entity:level.getEntitiesOfClass(Entity.class,area.bounds,e -> e.isAlive() && !e.isSpectator()
                        && !isShockImmune(e)
                        && (e instanceof net.minecraft.world.entity.Mob || e instanceof net.minecraft.world.entity.player.Player))) {
                    if (!shockSeen.add(entity.getId())) continue;
                    int limit=0; var box=entity.getBoundingBox(); var broadPhase=box.inflate(.005);
                    for (int bx=(int)Math.floor(broadPhase.minX);bx<=Math.floor(broadPhase.maxX);bx++)
                        for (int by=(int)Math.floor(broadPhase.minY);by<=Math.floor(broadPhase.maxY);by++)
                            for (int bz=(int)Math.floor(broadPhase.minZ);bz<=Math.floor(broadPhase.maxZ);bz++) {
                                long packed = BlockPos.asLong(bx,by,bz);
                                var c=members.get(packed);
                                if(c!=component||c.dirty)continue;
                                var state=stateAt(new BlockPos(bx,by,bz));
                                if (state!=null && !CopperContacts.isInsulated(state)
                                        && CopperContacts.touches(state,bx,by,bz,box))
                                    limit=Math.max(limit,component.power==null?energy:component.power.available(packed));
                            }
                    if (limit>0){shockTargets.add(entity);shockLimits.add(limit);}
                }
            }
            if (shockTargets.isEmpty()) return false;
            for (int i=0;i<shockTargets.size();i++) {
                var entity = shockTargets.get(i);
                if (energy<=10||shockLimits.getInt(i)<=10) continue;
                float damage=Math.min(contactDamage(energy)/shockTargets.size(),contactDamage(shockLimits.getInt(i)));
                var target = (net.fabricmc.fabric.api.attachment.v1.AttachmentTarget) entity;
                long until = target.getAttachedOrElse(SHOCK_UNTIL, 0L);
                if (now < until) continue;
                target.setAttached(SHOCK_UNTIL, now + 10);
                entity.hurtServer(level,level.damageSources().lightningBolt(),damage);
            }
            return true;
        }

        final class Rebuild {
            final long revisionAtStart=revision;
            final LongLinkedOpenHashSet workSeeds=new LongLinkedOpenHashSet(seeds);
            final LongArrayFIFOQueue frontier=new LongArrayFIFOQueue();
            final LongOpenHashSet queued=new LongOpenHashSet(),visited=new LongOpenHashSet();
            final LinkedHashSet<Component> retired=new LinkedHashSet<>();
            final ArrayList<Component> built=new ArrayList<>();
            Component current;
            private int kind(BlockPos pos) {
                if (level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)) return -1;
                var chunk=chunk(pos);
                if (chunk!=null) return nodeFlags(chunk.getBlockState(pos));
                var node=data.nodes.get(pos.asLong());
                if (node!=null && node.state()==null) explore(pos);
                return node==null || node.state()==null ? -1 : node.flags();
            }
            private void retire(Component old) {
                if (old==null || !retired.add(old)) return;
                old.dirty=true;
                if (old.voltage>0) notifications.addAll(old.endpoints.keySet());
                old.voltage=0; active.remove(old); workSeeds.addAll(old.nodes);
            }
            boolean step(int allowance) {
                while (allowance-->0) {
                    if (frontier.isEmpty()) {
                        current=null;
                        if (workSeeds.isEmpty()) return true;
                        long seed=workSeeds.removeFirstLong();
                        if (visited.contains(seed) || kind(BlockPos.of(seed))<0) { retire(members.get(seed)); continue; }
                        current=new Component(); built.add(current); frontier.enqueue(seed); queued.add(seed);
                    }
                    long packed=frontier.dequeueLong();
                    if (!visited.add(packed)) continue;
                    var pos=BlockPos.of(packed); int flags=kind(pos);
                    if (flags<0) { retire(members.get(packed)); continue; }
                    retire(members.get(packed)); putNode(packed,flags); current.nodes.add(packed); current.chunks.add(chunkKey(packed));
                    if ((flags&HEART)!=0) current.hearts++;
                    if ((flags&RESPONSIVE)!=0) {
                        int portFlags = Math.max(0, terminal(pos));
                        current.endpoints.put(packed, portFlags);
                        rememberTerminal(packed, portFlags);
                    }
                    for (var direction:Direction.values()) {
                        var neighbor=pos.relative(direction);
                        if (level.isOutsideBuildHeight(neighbor) || !level.getWorldBorder().isWithinBounds(neighbor)) continue;
                        long next=neighbor.asLong();
                        if (kind(neighbor)>=0) {
                            if (!contact(packed,next,direction)) continue;
                            current.links.computeIfAbsent(packed, ignored -> new LongArrayList()).add(next);
                            if (queued.add(next)) frontier.enqueue(next);
                        } else {
                            int terminal=terminal(neighbor);
                            var neighborState=stateAt(neighbor);
                            boolean redstoneWire = neighborState != null && neighborState.is(Blocks.REDSTONE_WIRE);
                            boolean analogComparator = neighborState != null && neighborState.is(Blocks.COMPARATOR);
                            boolean sampledNode = analogComparator && neighbor.relative(
                                    neighborState.getValue(BlockStateProperties.HORIZONTAL_FACING)).asLong() == packed;
                            boolean receiver = redstoneWire
                                    || neighborState != null && CopperContacts.isRedstoneReceiver(neighborState);
                            if (terminal>=0 && (terminal!=0 || receiver || analogComparator)
                                    && (sampledNode || contact(packed,next,direction))) {
                                current.endpoints.put(next,terminal);
                                if (analogComparator) current.comparatorOutputs.put(next, -1);
                                rememberTerminal(next,terminal);
                            }
                            else if (chunk(neighbor)==null && !data.terminals.containsKey(next)) explore(neighbor);
                        }
                    }
                    long peer = LaserExchangers.peer(level,packed);
                    if (peer != Long.MIN_VALUE) {
                        var remote = BlockPos.of(peer);
                        if (kind(remote)>=0) {
                            current.links.computeIfAbsent(packed,ignored->new LongArrayList()).add(peer);
                            if (queued.add(peer)) frontier.enqueue(peer);
                        } else if (chunk(remote)==null) explore(remote);
                    }
                }
                return false;
            }
            void commit() {
                for (var old:retired) {
                    components.remove(old); active.remove(old);
                    for (long packed:old.nodes) if (members.get(packed)==old) members.remove(packed);
                }
                for (var component:built) {
                    if (component.hearts==0) { for (long packed:component.nodes) removeNode(packed); continue; }
                    var sections = new Long2ObjectOpenHashMap<ContactAreaBuilder>();
                    for (long packed : component.nodes) {
                        var pos = BlockPos.of(packed);
                        int sx = pos.getX() >> 4, sy = pos.getY() >> 4, sz = pos.getZ() >> 4;
                        long section = net.minecraft.core.SectionPos.asLong(sx, sy, sz);
                        var bounds = sections.get(section);
                        if (bounds == null) sections.put(section, new ContactAreaBuilder(pos));
                        else bounds.include(pos);
                    }
                    component.contactAreas = new ContactArea[sections.size()];
                    int areaIndex = 0;
                    for (var entry : sections.long2ObjectEntrySet()) {
                        long section = entry.getLongKey();
                        component.contactAreas[areaIndex++] = new ContactArea(
                                ChunkPos.pack(net.minecraft.core.SectionPos.x(section), net.minecraft.core.SectionPos.z(section)),
                                entry.getValue().finish());
                    }
                    components.add(component);
                    for (long packed:component.nodes) members.put(packed,component);
                    for (int flags:component.endpoints.values()) if ((flags&(ROD|POWERED))==(ROD|POWERED)) component.rods++;
                    refreshPorts(component, true); notifications.addAll(component.endpoints.keySet());
                }
                for (var component:components) component.pulses.clear();
                for (var pulse:data.pulses) {
                    var component=members.get(pulse.anchor()); if (component!=null) component.pulses.add(pulse);
                }
                for (var component:components) if (component.rods>0 || !component.pulses.isEmpty()) active.add(component);
                var used=new LongOpenHashSet();
                for (var component:components) used.addAll(component.endpoints.keySet());
                for (long pos : data.terminals.keySet().toLongArray()) if (!used.contains(pos)) rememberTerminal(pos, -1);
                ticketsDirty=true; data.setDirty();
            }
        }
    }
}
