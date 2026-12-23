package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Persistent compass slots, indexed by target and chunk. Idle links have no ticking work. */
public final class WirelessRedstone {
    record Slot(GlobalPos sender, ItemStack compass) {
        static final Codec<Slot> CODEC = RecordCodecBuilder.create(i -> i.group(
                GlobalPos.CODEC.fieldOf("sender").forGetter(Slot::sender),
                ItemStack.CODEC.fieldOf("compass").forGetter(Slot::compass)).apply(i, Slot::new));
    }

    static final class Data extends SavedData {
        static final Codec<Data> CODEC = RecordCodecBuilder.create(i -> i.group(
                GlobalPos.CODEC.listOf().fieldOf("receivers").forGetter(d -> List.copyOf(d.receivers)),
                Slot.CODEC.listOf().fieldOf("slots").forGetter(d -> d.slots.values().stream().flatMap(List::stream).toList())).apply(i, Data::new));
        static final SavedDataType<Data> TYPE = new SavedDataType<>(Govnoshevanie2.id("wireless_redstone"),
                () -> new Data(List.of(), List.of()), CODEC, DataFixTypes.LEVEL);
        final Set<GlobalPos> receivers = new HashSet<>();
        final Map<GlobalPos, List<Slot>> slots = new HashMap<>();
        Data(List<GlobalPos> receivers, List<Slot> slots) {
            this.receivers.addAll(receivers);
            for (Slot slot : slots) this.slots.computeIfAbsent(slot.sender, ignored -> new ArrayList<>()).add(new Slot(slot.sender, slot.compass.copyWithCount(1)));
        }
    }

    private record Chunk(ResourceKey<Level> dimension, long position) {
        static Chunk at(GlobalPos pos) { return new Chunk(pos.dimension(), ChunkPos.containing(pos.pos()).pack()); }
    }

    private static final Map<MinecraftServer, Runtime> SERVERS = new IdentityHashMap<>();
    private WirelessRedstone() {}

    public static void initialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            Runtime runtime = new Runtime(server);
            SERVERS.put(server, runtime);
            for (Chunk chunk : runtime.endpoints.keySet()) runtime.pending.put(chunk, true);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(SERVERS::remove);
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> { if (!PhantomTerrainSampler.isIsolated(level)) queueChunk(level, chunk, true); });
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> { if (!PhantomTerrainSampler.isIsolated(level)) queueChunk(level, chunk, false); });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            Runtime runtime = SERVERS.get(server);
            if (runtime == null) return;
            // C2ME publishes loaded chunks after its load callback. Reconcile only indexed terminals,
            // after publication, and bound a large startup/load burst without scanning chunk blocks.
            int budget = 128;
            while (budget-- > 0 && !runtime.pending.isEmpty()) {
                var iterator = runtime.pending.entrySet().iterator();
                var next = iterator.next();
                Chunk chunk = next.getKey();
                boolean loaded = next.getValue();
                iterator.remove();
                runtime.reconcile(chunk, loaded);
            }
        });
    }

    private static void queueChunk(ServerLevel level, LevelChunk chunk, boolean loaded) {
        Runtime runtime = SERVERS.get(level.getServer());
        Chunk key = new Chunk(level.dimension(), chunk.getPos().pack());
        if (runtime != null && runtime.endpoints.containsKey(key)) runtime.pending.put(key, loaded);
    }

    /** Shares the existing post-change hook, including explosions and command replacements. */
    public static void changed(LevelChunk chunk, BlockPos pos, BlockState old, BlockState state) {
        if (old == null || old.getBlock() == state.getBlock() || !(chunk.getLevel() instanceof ServerLevel level)) return;
        if (PistonLinks.reserved(level,pos)) return;
        if (!(old.getBlock() instanceof WirelessRedstoneBlock) && !(state.getBlock() instanceof WirelessRedstoneBlock) && !old.is(Blocks.MOVING_PISTON)) return;
        Runtime runtime = SERVERS.get(level.getServer());
        if (runtime == null) return;
        GlobalPos key = GlobalPos.of(level.dimension(), pos.immutable());
        if (old.getBlock() instanceof WirelessRedstoneBlock previous) runtime.remove(key, previous.receiver(), level);
        else if(old.is(Blocks.MOVING_PISTON) && !(state.getBlock() instanceof WirelessRedstoneBlock) && !state.is(Blocks.MOVING_PISTON))runtime.remove(key,runtime.data.receivers.contains(key),level);
        if (state.getBlock() instanceof WirelessRedstoneBlock terminal) {
            if (terminal.receiver()) {
                runtime.data.receivers.add(key);
                runtime.index(key);
                runtime.data.setDirty();
            }
            level.scheduleTick(pos, terminal, 1);
        }
    }

    static void update(ServerLevel level, BlockPos pos, boolean receiver) {
        Runtime runtime = SERVERS.get(level.getServer());
        if (runtime == null) return;
        GlobalPos key = GlobalPos.of(level.dimension(), pos.immutable());
        if (receiver) runtime.refresh(key);
        else runtime.sample(key, level);
    }

    static InteractionResult use(ServerLevel level, BlockPos pos, boolean receiver, Player player, ItemStack held) {
        Runtime runtime = SERVERS.get(level.getServer());
        if (runtime == null) return InteractionResult.PASS;
        GlobalPos key = GlobalPos.of(level.dimension(), pos.immutable());
        if (receiver) {
            if (!held.is(Items.COMPASS)) return InteractionResult.PASS;
            var tracker = new LodestoneTracker(Optional.of(key), false);
            // Native compass semantics: bind one compass, preserving the rest of a held stack.
            if (!player.hasInfiniteMaterials() && held.getCount() == 1) held.set(DataComponents.LODESTONE_TRACKER, tracker);
            else {
                ItemStack bound = held.copyWithCount(1);
                held.consume(1, player);
                bound.set(DataComponents.LODESTONE_TRACKER, tracker);
                player.getInventory().placeItemBackInInventory(bound, net.minecraft.util.Prediction.SERVER_ONLY);
            }
            level.playSound(null, pos, SoundEvents.LODESTONE_COMPASS_LOCK, SoundSource.BLOCKS, 1, 1);
            level.gameEvent(player,net.minecraft.world.level.gameevent.GameEvent.ITEM_INTERACT_FINISH,pos);
            return InteractionResult.SUCCESS;
        }
        List<Slot> inserted = runtime.data.slots.get(key);
        if (held.isEmpty() && inserted != null && !inserted.isEmpty()) {
            runtime.removeOne(key, level);
            level.playSound(null, pos, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 1, 1);
            level.gameEvent(player,net.minecraft.world.level.gameevent.GameEvent.BLOCK_CHANGE,pos);
            return InteractionResult.SUCCESS;
        }
        if (!held.is(Items.COMPASS)) return InteractionResult.PASS;
        GlobalPos target = target(held);
        if (target == null || !runtime.data.receivers.contains(target)) {
            if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) serverPlayer.sendSystemMessage(
                    Component.translatable("message.govnoshevanie2.wireless_redstone.bind_first"), true);
            return InteractionResult.SUCCESS;
        }
        // Duplicate links retain the held compass and every installed slot.
        if (inserted != null && inserted.stream().anyMatch(slot -> target.equals(target(slot.compass))))
            return InteractionResult.SUCCESS;
        Slot slot = new Slot(key, held.copyWithCount(1));
        held.consume(1, player);
        runtime.data.slots.computeIfAbsent(key, ignored -> new ArrayList<>()).add(slot);
        runtime.links.computeIfAbsent(target, ignored -> new HashSet<>()).add(key);
        runtime.index(key);
        runtime.data.setDirty();
        // A newly appended receiver needs the current input even if it has not changed.
        runtime.sample(key, level);
        runtime.refresh(target);
        level.scheduleTick(pos, Content.REDSTONE_TRANSMITTER, 1);
        level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 1, 1);
        level.gameEvent(player,net.minecraft.world.level.gameevent.GameEvent.BLOCK_CHANGE,pos);
        return InteractionResult.SUCCESS;
    }

    static void moved(ServerLevel level,Map<BlockPos,BlockPos> moves) {
        Runtime runtime=SERVERS.get(level.getServer());if(runtime==null)return;
        var mapping=new HashMap<GlobalPos,GlobalPos>();
        moves.forEach((from,to)->mapping.put(GlobalPos.of(level.dimension(),from),GlobalPos.of(level.dimension(),to)));
        var receivers=new HashSet<GlobalPos>();var senders=new HashSet<GlobalPos>();
        for(var from:mapping.keySet()){
            if(runtime.data.receivers.contains(from)){receivers.add(from);senders.addAll(runtime.links.getOrDefault(from,Set.of()));}
            if(runtime.data.slots.containsKey(from))senders.add(from);
        }
        var slots=new ArrayList<Slot>();var inputs=new HashMap<GlobalPos,Integer>();var refresh=new HashSet<GlobalPos>();
        for(var sender:senders){
            var installed=runtime.data.slots.remove(sender);if(installed==null)continue;slots.addAll(installed);
            Integer input=runtime.inputs.remove(sender);if(input!=null)inputs.put(sender,input);
            runtime.unindex(sender);
            for(var slot:installed){var oldTarget=target(slot.compass);refresh.add(oldTarget);
                var linked=runtime.links.get(oldTarget);if(linked!=null&&linked.remove(sender)&&linked.isEmpty())runtime.links.remove(oldTarget);
            }
        }
        for(var receiver:receivers){runtime.data.receivers.remove(receiver);runtime.unindex(receiver);}
        for(var receiver:receivers){var to=mapping.get(receiver);runtime.data.receivers.add(to);runtime.index(to);refresh.add(to);}
        for(var slot:slots){
            var to=mapping.getOrDefault(slot.sender,slot.sender);ItemStack compass=slot.compass.copyWithCount(1);
            var oldTarget=target(compass);var toTarget=receivers.contains(oldTarget)?mapping.get(oldTarget):oldTarget;
            if(toTarget!=null&&!toTarget.equals(oldTarget))compass.set(DataComponents.LODESTONE_TRACKER,new LodestoneTracker(Optional.of(toTarget),false));
            runtime.data.slots.computeIfAbsent(to,k->new ArrayList<>()).add(new Slot(to,compass));runtime.index(to);
            if(inputs.containsKey(slot.sender))runtime.inputs.put(to,inputs.get(slot.sender));
            if(toTarget!=null){runtime.links.computeIfAbsent(toTarget,k->new HashSet<>()).add(to);refresh.add(toTarget);}
            var world=level.getServer().getLevel(to.dimension());if(world!=null)world.scheduleTick(to.pos(),Content.REDSTONE_TRANSMITTER,2);
        }
        if(!receivers.isEmpty()||!slots.isEmpty())runtime.data.setDirty();
        for(var receiver:refresh)runtime.refresh(receiver);
    }

    private static GlobalPos target(ItemStack compass) {
        LodestoneTracker tracker = compass.get(DataComponents.LODESTONE_TRACKER);
        return tracker == null ? null : tracker.target().orElse(null);
    }

    private static final class Runtime {
        final MinecraftServer server;
        final Data data;
        final Map<GlobalPos, Set<GlobalPos>> links = new HashMap<>();
        final Map<GlobalPos, Integer> inputs = new HashMap<>();
        final Map<Chunk, Set<GlobalPos>> endpoints = new HashMap<>();
        final LinkedHashMap<Chunk, Boolean> pending = new LinkedHashMap<>();

        Runtime(MinecraftServer server) {
            this.server = server;
            data = server.overworld().getDataStorage().computeIfAbsent(Data.TYPE);
            for (GlobalPos receiver : data.receivers) index(receiver);
            for (var installed : data.slots.values()) for (Slot slot : installed) {
                index(slot.sender);
                GlobalPos receiver = target(slot.compass);
                if (receiver != null) links.computeIfAbsent(receiver, ignored -> new HashSet<>()).add(slot.sender);
            }
        }

        void index(GlobalPos key) { endpoints.computeIfAbsent(Chunk.at(key), ignored -> new HashSet<>()).add(key); }

        void unindex(GlobalPos key) {
            Chunk chunk = Chunk.at(key);
            Set<GlobalPos> indexed = endpoints.get(chunk);
            if (indexed != null && indexed.remove(key) && indexed.isEmpty()) {
                endpoints.remove(chunk);
                pending.remove(chunk);
            }
        }

        void remove(GlobalPos key, boolean receiver, ServerLevel level) {
            if (receiver) {
                if (data.receivers.remove(key)) { unindex(key); data.setDirty(); }
                return;
            }
            List<Slot> installed = data.slots.remove(key);
            if (installed == null) return;
            inputs.remove(key);
            unindex(key);
            var targets = new HashSet<GlobalPos>();
            for(var slot:installed){
                GlobalPos destination=target(slot.compass);targets.add(destination);
                Set<GlobalPos> sources=links.get(destination);
                if(sources!=null&&sources.remove(key)&&sources.isEmpty())links.remove(destination);
                Block.popResource(level,key.pos(),slot.compass);
            }
            data.setDirty();
            targets.forEach(this::refresh);
        }

        void removeOne(GlobalPos key,ServerLevel level){
            var installed=data.slots.get(key);if(installed==null||installed.isEmpty())return;
            var slot=installed.removeLast();var destination=target(slot.compass);
            if(installed.isEmpty()){data.slots.remove(key);inputs.remove(key);unindex(key);}
            if(installed.stream().noneMatch(other->java.util.Objects.equals(destination,target(other.compass)))){
                var sources=links.get(destination);
                if(sources!=null&&sources.remove(key)&&sources.isEmpty())links.remove(destination);
            }
            data.setDirty();refresh(destination);Block.popResource(level,key.pos(),slot.compass);
        }

        void sample(GlobalPos key, ServerLevel level) {
            var installed=data.slots.get(key);if(installed==null)return;
            int power=level.getBestNeighborSignal(key.pos());
            Integer previous=inputs.put(key,power);
            if(previous==null||previous!=power){var targets=new HashSet<GlobalPos>();for(var slot:installed)targets.add(target(slot.compass));targets.forEach(this::refresh);}
        }

        void refresh(GlobalPos receiver) {
            if (receiver == null || !data.receivers.contains(receiver)) return;
            ServerLevel level = server.getLevel(receiver.dimension());
            if (level == null || level.getChunkSource().getChunkNow(receiver.pos().getX() >> 4, receiver.pos().getZ() >> 4) == null) return;
            BlockState state = level.getBlockState(receiver.pos());
            if (!state.is(Content.REDSTONE_RECEIVER)) return;
            int power = 0;
            Set<GlobalPos> sources = links.get(receiver);
            if (sources != null) for (GlobalPos sender : sources) power = Math.max(power, inputs.getOrDefault(sender, 0));
            if (state.getValue(BlockStateProperties.POWER) == power) return;
            level.setBlock(receiver.pos(), state.setValue(BlockStateProperties.POWER, power), Block.UPDATE_ALL);
            // Notify the far side of directly powered full cubes as well as direct dust/comparators.
            for (Direction direction : Direction.values()) level.updateNeighborsAt(receiver.pos().relative(direction), state.getBlock());
        }

        void reconcile(Chunk key, boolean loaded) {
            Set<GlobalPos> indexed = endpoints.get(key);
            if (indexed == null) return;
            ServerLevel level = server.getLevel(key.dimension);
            ChunkPos coordinates = ChunkPos.unpack(key.position);
            LevelChunk chunk = level == null ? null : level.getChunkSource().getChunkNow(coordinates.x(), coordinates.z());
            for (GlobalPos endpoint : List.copyOf(indexed)) {
                var installed = data.slots.get(endpoint);
                if (!loaded || chunk == null) {
                    if (installed != null && inputs.remove(endpoint) != null) {var targets=new HashSet<GlobalPos>();for(var slot:installed)targets.add(target(slot.compass));targets.forEach(this::refresh);}
                    continue;
                }
                BlockState state = chunk.getBlockState(endpoint.pos());
                boolean receiver = data.receivers.contains(endpoint);
                if (!PistonLinks.matches(level,endpoint.pos(),receiver ? Content.REDSTONE_RECEIVER : Content.REDSTONE_TRANSMITTER)) {
                    remove(endpoint, receiver, level);
                } else if (receiver) refresh(endpoint);
                else sample(endpoint, level);
            }
        }
    }
}
