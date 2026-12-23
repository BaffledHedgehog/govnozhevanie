package dev.govnoshevanie2;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import java.util.*;
import java.util.function.Supplier;
/** Atomic position-indexed identities during native piston replacements. */
public final class PistonLinks {
 private record Move(Level level,Direction direction,Move parent,Map<BlockPos,BlockPos> positions,Set<BlockPos> reserved,Map<BlockPos,BlockPos> lodestones) {}
 private static final ThreadLocal<Move> ACTIVE=new ThreadLocal<>();
 private PistonLinks() {}
 public static boolean operation(Level level,Direction direction,boolean extending,Supplier<Boolean> action){
  var move=new Move(level,extending?direction:direction.getOpposite(),ACTIVE.get(),new LinkedHashMap<>(),new HashSet<>(),new LinkedHashMap<>());ACTIVE.set(move);
  try { boolean result=action.get();if(result&&level instanceof ServerLevel server&&!move.positions.isEmpty()){
   LaserExchangers.moved(server,move.positions);WirelessRedstone.moved(server,move.positions);MovingLodestones.moved(server,move.lodestones);
  }return result;}finally{if(move.parent==null)ACTIVE.remove();else ACTIVE.set(move.parent);}
 }
 public static void capture(Level level,List<BlockPos> sources){var move=ACTIVE.get();if(move==null||move.level!=level||!move.positions.isEmpty())return;
  for(var source:sources){var from=source.immutable();var to=from.relative(move.direction);move.positions.put(from,to);move.reserved.add(from);move.reserved.add(to);if(level.getBlockState(source).is(Blocks.LODESTONE))move.lodestones.put(from,to);}
 }
 public static boolean reserved(Level level,BlockPos pos){for(var move=ACTIVE.get();move!=null;move=move.parent)if(move.level==level&&move.reserved.contains(pos))return true;return false;}
 public static boolean matches(ServerLevel level,BlockPos pos,Block block){
  var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
  return chunk!=null&&matches(chunk,pos,block);
 }
 /** A load callback already owns the chunk; it may not yet be published in the level lookup. */
 public static boolean matches(net.minecraft.world.level.chunk.LevelChunk chunk,BlockPos pos,Block block){
  var state=chunk.getBlockState(pos);
  return state.is(block)||state.is(Blocks.MOVING_PISTON)&&chunk.getBlockEntity(pos) instanceof PistonMovingBlockEntity moving&&moving.getMovedState().is(block);
 }
}
