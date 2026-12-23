package dev.govnoshevanie2;

import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.ticks.*;
import dev.govnoshevanie2.mixin.PistonLevelTicksAccess;
import java.util.*;
import java.util.function.Supplier;

/** Atomic main-thread handoff: source BE -> saved piston cargo -> fully loaded destination BE. */
public final class PistonBlockEntities {
    public static final int PUSH_LIMIT = 256;
    public static final String KEY = "govnoshevanie2_carried_block_entity";
    private static final ThreadLocal<Move> MOVE = new ThreadLocal<>();
    private static final ThreadLocal<Restore> RESTORE = new ThreadLocal<>();
    private record Entry(BlockState state, CompoundTag cargo) {}
    private static final class Move {
        final Level level; final Move parent; final Map<BlockPos,Entry> pending = new LinkedHashMap<>();
        final Map<BlockPos,BlockState> reserved = new HashMap<>();
        final Set<BlockPos> detached = new HashSet<>();
        Move(Level level, Move parent) { this.level=level; this.parent=parent; }
    }
    private record Restore(ServerLevel level, BlockPos pos, BlockEntity entity, Restore parent) {}
    private PistonBlockEntities() {}

    public static boolean single(BlockState state) {
        return state.hasBlockEntity() && !(state.getBlock() instanceof ChestBlock)
                && !(state.getBlock() instanceof ShulkerBoxBlock)
                && !(state.getBlock() instanceof BedBlock) && !state.is(Blocks.MOVING_PISTON)
                && !state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF);
    }
    public static boolean reserved(Level level, BlockPos pos) {
        for(var move=MOVE.get(); move!=null; move=move.parent)
            if(move.level==level && move.reserved.containsKey(pos))return true;
        return false;
    }
    public static boolean canMove(BlockState state, Level level, BlockPos pos, Direction direction) {
        return single(state) && PistonChunkGuard.isLoaded(level,pos) && !reserved(level,pos)
                && pos.getY()>=level.getMinY() && pos.getY()<=level.getMaxY()
                && level.getWorldBorder().isWithinBounds(pos)
                && !(direction==Direction.DOWN && pos.getY()==level.getMinY())
                && !(direction==Direction.UP && pos.getY()==level.getMaxY())
                && level.getBlockEntity(pos)!=null;
    }
    public static boolean operation(Level level, Supplier<Boolean> action) {
        var move=new Move(level,MOVE.get());MOVE.set(move);
        try { return action.get(); }
        finally {
            try {
                // Resolution failure never detaches anything. A partially interrupted native
                // operation returns only unclaimed snapshots, never cargo already handed off.
                if(level instanceof ServerLevel world)for(var entry:move.pending.entrySet()) {
                    var pos=entry.getKey();var saved=entry.getValue();
                    if(!move.detached.contains(pos))continue;
                    if(world.getBlockState(pos).getBlock()!=saved.state.getBlock())
                        throw new IllegalStateException("Unclaimed piston cargo cannot return to "+pos);
                    world.setBlockEntity(decode(world,pos,saved.state,saved.cargo));
                    schedule(world,pos,saved.state,saved.cargo);
                }
            } finally { if(move.parent==null)MOVE.remove();else MOVE.set(move.parent); }
        }
    }
    public static void capture(Level level, List<BlockPos> sources) {
        var move=MOVE.get();
        if(!(level instanceof ServerLevel world)||move==null||move.level!=level)return;
        for(var source:sources){var state=level.getBlockState(source);if(single(state))move.reserved.put(source.immutable(),state);}
        // Serialize and validate the entire group before detaching its first entity.
        for(var source:sources){
            var state=level.getBlockState(source);if(!single(state))continue;
            var entity=level.getBlockEntity(source);if(entity==null)throw new IllegalStateException("Missing moved BE at "+source);
            for(var player:world.getServer().getPlayerList().getPlayers())
                if(player.level()==world && player.containerMenu!=player.inventoryMenu
                        && player.containerMenu.slots.stream().anyMatch(slot->slot.container==entity))player.closeContainer();
            if(entity instanceof ElapsedMachine machine)machine.catchUpBeforeInteraction();
            var cargo=new CompoundTag();cargo.put("data",entity.saveWithFullMetadata(world.registryAccess()));
            var ticks=new ListTag();
            for(var tick:pendingTicks(world,source))if(tick.type()==state.getBlock()){
                var saved=new CompoundTag();saved.putLong("due",tick.triggerTick());saved.putInt("priority",tick.priority().getValue());saved.putLong("order",tick.subTickOrder());ticks.add(saved);
            }
            cargo.put("ticks",ticks);decode(world,source,state,cargo);
            move.pending.put(source.immutable(),new Entry(state,cargo));
        }
        for(var source:move.pending.keySet()){
            clearTicks(world,source);
            move.detached.add(source.immutable());
            world.removeBlockEntity(source);
        }
        // Wrapped containers (e.g. lecterns) need identity-based stillValid too.
        if(!move.pending.isEmpty())for(var player:world.getServer().getPlayerList().getPlayers())
            if(player.level()==world && player.containerMenu!=player.inventoryMenu && !player.containerMenu.stillValid(player))player.closeContainer();
    }
    public static void attach(Level level, BlockEntity entity) {
        if(!(entity instanceof PistonMovingBlockEntity moving))return;
        var move=MOVE.get();if(move==null||move.level!=level)return;
        var source=moving.getBlockPos().relative(moving.getPushDirection().getOpposite());
        var entry=move.pending.remove(source);
        if(entry!=null)((PistonCargo)moving).gv2$cargo(entry.cargo);
    }
    /** Called at every native BE factory path, before its onPlace caller can use the container. */
    public static BlockEntity create(Level level, BlockPos pos, BlockState state, Supplier<BlockEntity> original) {
        var restore=RESTORE.get();
        if(restore!=null && restore.level==level && restore.pos.equals(pos) && restore.entity.getType().isValid(state))return restore.entity;
        for(var move=MOVE.get();move!=null;move=move.parent)
            if(move.level==level && state.equals(move.reserved.get(pos)))return null;
        return original.get();
    }
    public static boolean arriving(BlockEntity entity, BlockPos pos) {
        var restore=RESTORE.get();return restore!=null && restore.entity==entity && restore.pos.equals(pos);
    }
    public static boolean place(PistonMovingBlockEntity moving, BlockState state, Supplier<Boolean> original) {
        var carrier=(PistonCargo)moving;var cargo=carrier.gv2$cargo();
        if(cargo==null || !(moving.getLevel() instanceof ServerLevel world))return original.get();
        var pos=moving.getBlockPos();var moved=moving.getMovedState();
        var entity=decode(world,pos,moved,cargo);
        carrier.gv2$cargo(null); // Before native callbacks: reentrant finalTick cannot spend it twice.
        if(state.isAir()) {
            withRestore(world,pos,entity,()->world.setBlock(pos,moved,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE|Block.UPDATE_MOVE_BY_PISTON));
            Block.updateOrDestroy(moved,state,world,pos,Block.UPDATE_ALL);
            return true;
        }
        boolean placed=withRestore(world,pos,entity,original);
        if(world.getBlockEntity(pos)==entity){
            entity.setChanged();schedule(world,pos,state,cargo);
            world.sendBlockUpdated(pos,state,state,Block.UPDATE_CLIENTS);
        }else if(world.getBlockState(pos).is(Blocks.MOVING_PISTON))carrier.gv2$cargo(cargo);
        else if(!entity.isRemoved()) {
            // An onPlace callback can replace the arriving state before its factory
            // runs. No world BE owned this snapshot, so perform native break drops once.
            Block.dropResources(moved,world,pos,entity);
            entity.preRemoveSideEffects(pos,moved);
            entity.setRemoved();
        }
        return placed;
    }
    static boolean withRestore(ServerLevel world, BlockPos pos, BlockEntity entity, Supplier<Boolean> action) {
        var old=RESTORE.get();RESTORE.set(new Restore(world,pos,entity,old));
        try{return action.get();}finally{if(old==null)RESTORE.remove();else RESTORE.set(old);}
    }
    public static BlockEntity decode(ServerLevel world, BlockPos pos, BlockState state, CompoundTag cargo) {
        var data=cargo.getCompoundOrEmpty("data").copy();data.putInt("x",pos.getX());data.putInt("y",pos.getY());data.putInt("z",pos.getZ());
        var entity=BlockEntity.loadStatic(pos,state,data,world.registryAccess());
        if(entity==null || !entity.getType().isValid(state))throw new IllegalStateException("Invalid piston cargo at "+pos);
        entity.setLevel(world);return entity;
    }
    /** Removal with a different world state is a break/replacement, not normal completion. */
    public static boolean removed(PistonMovingBlockEntity moving, BlockPos pos, BlockState replacement) {
        var carrier=(PistonCargo)moving;var cargo=carrier.gv2$cargo();
        if(cargo==null || !(moving.getLevel() instanceof ServerLevel world) || world.getBlockState(pos).is(Blocks.MOVING_PISTON))return false;
        carrier.gv2$cargo(null);
        decode(world,pos,moving.getMovedState(),cargo).preRemoveSideEffects(pos,moving.getMovedState());
        return true;
    }
    static List<ScheduledTick<Block>> pendingTicks(ServerLevel world, BlockPos pos) {
        var ticks=world.getBlockTicks();
        var result=new ArrayList<ScheduledTick<Block>>();
        var container=world.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4).getBlockTicks();
        if(container instanceof LevelChunkTicks<Block> scheduled){
            scheduled.unpack(world.getGameTime());
            scheduled.getAll().filter(tick->tick.pos().equals(pos)).forEach(result::add);
        }
        else throw new IllegalStateException("No loaded tick container at "+pos);
        for(var tick:((PistonLevelTicksAccess<Block>)ticks).gv2$toRun())if(tick.pos().equals(pos))result.add(tick);
        return result;
    }
    private static void schedule(ServerLevel world, BlockPos pos, BlockState state, CompoundTag cargo) {
        var saved=cargo.getListOrEmpty("ticks");if(saved.isEmpty())return;
        var pending=pendingTicks(world,pos);clearTicks(world,pos);
        for(var entry:saved)if(entry instanceof CompoundTag tag)
            pending.add(new ScheduledTick<>(state.getBlock(),pos,Math.max(world.getGameTime()+1,tag.getLongOr("due",world.getGameTime()+1)),TickPriority.byValue(tag.getIntOr("priority",0)),tag.getLongOr("order",0)));
        pending.sort(ScheduledTick.DRAIN_ORDER);
        for(var tick:pending)world.getBlockTicks().schedule(tick);
    }
    static void clearTicks(ServerLevel world,BlockPos pos){
        world.getBlockTicks().clearArea(new BoundingBox(pos));
        // A loaded border chunk may not yet be registered with LevelTicks. Its
        // local queue still owns saved ticks and must not retain an old-source copy.
        var local=world.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4).getBlockTicks();
        if(local instanceof LevelChunkTicks<Block> ticks)ticks.removeIf(tick->tick.pos().equals(pos));
    }
}
