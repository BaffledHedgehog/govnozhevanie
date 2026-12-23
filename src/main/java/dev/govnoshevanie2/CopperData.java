package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/** Dimension-local durable topology. Unloaded wire remains part of the same graph. */
final class CopperData extends SavedData {
    record Node(long pos, int flags, BlockState state) {
        Node(long pos, int flags) { this(pos, flags, null); }
        static final Codec<Node> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("pos").forGetter(Node::pos), Codec.INT.fieldOf("flags").forGetter(Node::flags),
                BlockState.CODEC.optionalFieldOf("state").forGetter(n -> java.util.Optional.ofNullable(n.state)))
                .apply(i, (pos, flags, state) -> new Node(pos, flags, state.orElse(null))));
    }
    record Terminal(long pos, int flags, BlockState state) {
        Terminal(long pos, int flags) { this(pos, flags, null); }
        static final Codec<Terminal> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("pos").forGetter(Terminal::pos), Codec.INT.fieldOf("flags").forGetter(Terminal::flags),
                BlockState.CODEC.optionalFieldOf("state").forGetter(n -> java.util.Optional.ofNullable(n.state)))
                .apply(i, (pos, flags, state) -> new Terminal(pos, flags, state.orElse(null))));
    }
    record Pulse(long anchor, long until, int power) {
        Pulse(long anchor, long until) { this(anchor, until, 25); }
        static final Codec<Pulse> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("anchor").forGetter(Pulse::anchor), Codec.LONG.fieldOf("until").forGetter(Pulse::until),
                Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("power", 25).forGetter(Pulse::power)).apply(i, Pulse::new));
    }
    record Miner(long pos, MechanismMiner.State state) {
        static final Codec<Miner> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("pos").forGetter(Miner::pos), MechanismMiner.CODEC.fieldOf("state").forGetter(Miner::state)).apply(i, Miner::new));
    }
    record Scanner(long pos, CartographicScanner.State state) {
        static final Codec<Scanner> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("pos").forGetter(Scanner::pos), CartographicScanner.State.CODEC.fieldOf("state").forGetter(Scanner::state)
        ).apply(i, Scanner::new));
    }
    record Saw(long pos, CircularSaw.State state) {
        static final Codec<Saw> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("pos").forGetter(Saw::pos), CircularSaw.State.CODEC.fieldOf("state").forGetter(Saw::state)
        ).apply(i, Saw::new));
    }
    static final Codec<CopperData> CODEC = RecordCodecBuilder.create(i -> i.group(
            Node.CODEC.listOf().optionalFieldOf("nodes", List.of()).forGetter(d -> List.copyOf(d.nodes.values())),
            Terminal.CODEC.listOf().optionalFieldOf("terminals", List.of()).forGetter(d -> List.copyOf(d.terminals.values())),
            Pulse.CODEC.listOf().optionalFieldOf("pulses", List.of()).forGetter(d -> List.copyOf(d.pulses)),
            Miner.CODEC.listOf().optionalFieldOf("miners", List.of()).forGetter(d -> {
                var out = new ArrayList<Miner>(d.miners.size());
                for (var e : d.miners.long2ObjectEntrySet()) out.add(new Miner(e.getLongKey(), e.getValue()));
                return out;
            }),
            Codec.LONG.listOf().optionalFieldOf("tickets", List.of()).forGetter(d -> new ArrayList<>(d.tickets)),
            Scanner.CODEC.listOf().optionalFieldOf("scanners", List.of()).forGetter(d -> {
                var out = new ArrayList<Scanner>(d.scanners.size());
                for (var entry : d.scanners.long2ObjectEntrySet()) out.add(new Scanner(entry.getLongKey(), entry.getValue()));
                return out;
            }),
            Saw.CODEC.listOf().optionalFieldOf("saws", List.of()).forGetter(d -> {
                var out = new ArrayList<Saw>(d.saws.size());
                for (var entry : d.saws.long2ObjectEntrySet()) out.add(new Saw(entry.getLongKey(), entry.getValue()));
                return out;
            })
    ).apply(i, CopperData::new));
    static final SavedDataType<CopperData> TYPE = new SavedDataType<>(Govnoshevanie2.id("copper_networks"), CopperData::new, CODEC, DataFixTypes.LEVEL);

    Long2ObjectOpenHashMap<Node> nodes = new Long2ObjectOpenHashMap<>();
    final LongOpenHashSet heartNodes = new LongOpenHashSet();
    final Long2ObjectOpenHashMap<Terminal> terminals = new Long2ObjectOpenHashMap<>();
    final ArrayList<Pulse> pulses = new ArrayList<>();
    final Long2ObjectOpenHashMap<MechanismMiner.State> miners = new Long2ObjectOpenHashMap<>();
    final Long2ObjectOpenHashMap<CartographicScanner.State> scanners = new Long2ObjectOpenHashMap<>();
    final Long2ObjectOpenHashMap<CircularSaw.State> saws = new Long2ObjectOpenHashMap<>();
    final LongOpenHashSet tickets = new LongOpenHashSet();

    private CopperData() {}
    private CopperData(List<Node> nodes, List<Terminal> terminals, List<Pulse> pulses, List<Miner> miners, List<Long> tickets, List<Scanner> scanners, List<Saw> saws) {
        for (var node : nodes) if ((node.flags & CopperNetworks.HEART) != 0) heartNodes.add(node.pos);
        // A conductor without a heart has no persistent electrical state. Old versions
        // accidentally remembered isolated terrain changes; do not restore those as tickets.
        if (!heartNodes.isEmpty()) for (var node : nodes) this.nodes.put(node.pos, node);
        for (var terminal : terminals) this.terminals.put(terminal.pos, terminal);
        this.pulses.addAll(pulses);
        for (var miner : miners) this.miners.put(miner.pos, miner.state);
        for (var scanner : scanners) this.scanners.put(scanner.pos, scanner.state);
        for (var saw : saws) this.saws.put(saw.pos, saw.state);
        if (!heartNodes.isEmpty()) this.tickets.addAll(tickets);
        else if (!nodes.isEmpty() || !tickets.isEmpty()) setDirty();
    }
}
