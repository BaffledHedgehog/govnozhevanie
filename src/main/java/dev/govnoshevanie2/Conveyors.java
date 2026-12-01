package dev.govnoshevanie2;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** One paid native velocity update per entity/tick, including turns and vertical belts. */
public final class Conveyors {
    private static final AttachmentType<Long> MOVED=AttachmentRegistry.create(Govnoshevanie2.id("conveyor_moved"));
    private static final AttachmentType<Long> BELT_POS=AttachmentRegistry.create(Govnoshevanie2.id("conveyor_belt_pos"));
    private static final AttachmentType<Long> BELT_TICK=AttachmentRegistry.create(Govnoshevanie2.id("conveyor_belt_tick"));
    private Conveyors(){}
    static boolean work(ServerLevel level,BlockPos pos,BlockState state){
        var direction=state.getValue(BlockStateProperties.FACING);
        var bounds=new AABB(pos).inflate(.03).expandTowards(0,1,0);
        boolean worked=false;
        for(var entity:level.getEntitiesOfClass(Entity.class,bounds,e->!e.isRemoved()&&!e.isSpectator()&&!e.isPassenger())){
            var marker=(AttachmentTarget)entity;
            if(marker.getAttachedOrElse(MOVED,Long.MIN_VALUE)==level.getGameTime())continue;
            if(direction.getAxis().isHorizontal()){
                if(entity.getY()<pos.getY()+.97||entity.getY()>pos.getY()+1.3
                        ||BlockPos.containing(entity.getX(),pos.getY(),entity.getZ()).asLong()!=pos.asLong())continue;
            }else if(entity.getY()>=pos.getY()+.99||!entity.getBoundingBox().inflate(.035).intersects(new AABB(pos)))continue;
            if (entity instanceof ItemEntity item) {
                markResident(item, pos, level.getGameTime());
                mergeForwardQueue(item, direction, pos, level);
                if (item.isRemoved()) continue;
                BlockPos output = pos.relative(direction);
                boolean inserted = insertAtOutput(level, item, output, direction);
                if (!inserted && direction.getAxis().isHorizontal())
                    inserted = insertAtOutput(level, item, output.above(), direction);
                if (inserted) worked = true;
                if (item.isRemoved()) {
                    marker.setAttached(MOVED, level.getGameTime());
                    continue;
                }
                if (direction.getAxis().isHorizontal() && queueBlocked(item, direction, pos, level)) {
                    var stopped = item.getDeltaMovement();
                    item.setDeltaMovement(direction.getAxis() == Direction.Axis.X ? new Vec3(0, stopped.y, stopped.z)
                            : new Vec3(stopped.x, stopped.y, 0));
                    item.syncVelocity = true;
                    marker.setAttached(MOVED, level.getGameTime());
                    worked = true;
                    continue;
                }
            }
            var previous = entity.getDeltaMovement();
            if (direction.getAxis().isHorizontal() && verticalHandoff(level, pos)) {
                // A vertical belt can deliver an entity onto this belt with its old
                // vertical speed still set. Keep the native position and cancel that
                // speed as the horizontal belt takes over, so it travels across the
                // surface instead of being launched away from it.
                previous = new Vec3(previous.x, 0, previous.z);
            }
            var velocity=velocity(direction,pos,entity.position(),previous);
            if(direction.getAxis()==Direction.Axis.Y&&entity instanceof net.minecraft.world.entity.item.ItemEntity&&!entity.isNoGravity())
                velocity=velocity.add(0,entity.getGravity(),0);
            entity.setDeltaMovement(velocity);entity.syncVelocity=true;
            if(entity instanceof ServerPlayer player)player.connection.send(new ClientboundSetEntityMotionPacket(player));
            marker.setAttached(MOVED,level.getGameTime());
            worked=true;
        }
        return worked;
    }

    static void markResident(ItemEntity item, BlockPos pos, long tick) {
        var data = (AttachmentTarget) item;
        data.setAttached(BELT_POS, pos.asLong());
        data.setAttached(BELT_TICK, tick);
    }

    public static boolean isResident(ItemEntity item) {
        var data = (AttachmentTarget) item;
        Long tick = data.getAttached(BELT_TICK);
        if (tick != null && tick >= item.level().getGameTime() - 1) return true;
        if (!(item.level() instanceof ServerLevel level)) return false;
        BlockPos support = item.getBlockPosBelowThatAffectsMyMovement();
        if (level.hasChunkAt(support) && level.getBlockState(support).is(Content.MECHANICAL_CONVEYOR)) return true;
        BlockPos occupied = item.blockPosition();
        return level.hasChunkAt(occupied) && level.getBlockState(occupied).is(Content.MECHANICAL_CONVEYOR)
                && item.getBoundingBox().intersects(new AABB(occupied));
    }

    private static void mergeForwardQueue(ItemEntity rear, Direction direction, BlockPos belt, ServerLevel level) {
        if (rear.isRemoved() || direction.getAxis().isVertical()) return;
        AABB near = new AABB(belt).inflate(.5).expandTowards(direction.getStepX(), 0, direction.getStepZ());
        var rearStack = rear.getItem();
        if (rearStack.isEmpty()) return;
        for (ItemEntity front : level.getEntitiesOfClass(ItemEntity.class, near, other -> other != rear && !other.isRemoved())) {
            var data = (AttachmentTarget) front;
            if (!Long.valueOf(belt.asLong()).equals(data.getAttached(BELT_POS))
                    || !isResident(front)) continue;
            double ahead = (front.getX() - rear.getX()) * direction.getStepX()
                    + (front.getZ() - rear.getZ()) * direction.getStepZ();
            if (ahead < -.02 || (Math.abs(ahead) <= .02 && rear.getId() > front.getId())
                    || !ItemStack.isSameItemSameComponents(front.getItem(), rearStack)) continue;
            ItemStack frontStack = front.getItem();
            int moved = Math.min(rearStack.getCount(), frontStack.getMaxStackSize() - frontStack.getCount());
            if (moved <= 0) continue;
            frontStack.grow(moved);
            rearStack.shrink(moved);
            front.setItem(frontStack);
            if (rearStack.isEmpty()) rear.discard();
            else rear.setItem(rearStack);
            return;
        }
    }

    private static boolean queueBlocked(ItemEntity item, Direction direction, BlockPos belt, ServerLevel level) {
        AABB near = new AABB(belt).inflate(.4).expandTowards(direction.getStepX() * 1.2, 0, direction.getStepZ() * 1.2);
        for (ItemEntity other : level.getEntitiesOfClass(ItemEntity.class, near, e -> e != item && !e.isRemoved())) {
            var data = (AttachmentTarget) other;
            Long attachedBelt = data.getAttached(BELT_POS);
            if (attachedBelt == null || !isResident(other)) continue;
            BlockPos otherBelt = BlockPos.of(attachedBelt);
            if (!otherBelt.equals(belt) && !otherBelt.equals(belt.relative(direction))) continue;
            if (!level.hasChunkAt(otherBelt)) continue;
            BlockState otherBeltState = level.getBlockState(otherBelt);
            if (!otherBeltState.is(Content.MECHANICAL_CONVEYOR)
                    || otherBeltState.getValue(BlockStateProperties.FACING) != direction) continue;
            double ahead = (other.getX() - item.getX()) * direction.getStepX()
                    + (other.getZ() - item.getZ()) * direction.getStepZ();
            if ((ahead > .02 && ahead < 1.05) || (Math.abs(ahead) <= .02 && other.getId() < item.getId())) return true;
        }
        return false;
    }
    private static boolean insertAtOutput(ServerLevel level, ItemEntity item, BlockPos output, Direction direction) {
        if (!level.hasChunkAt(output)) return false;
        var state = level.getBlockState(output);
        if (!isTouchingOutput(item, output, state, direction, level)) return false;
        var container = MachineInventory.containerAt(level, output);
        if (container == null) return false;
        ItemStack stack = item.getItem().copy();
        int inserted = container instanceof CrafterBlockEntity crafter
                ? MachineInventory.insertCrafter(crafter, stack, level, direction.getOpposite())
                : MachineInventory.insert(container, stack, direction.getOpposite());
        if (inserted == 0) return false;
        level.updateNeighbourForOutputSignal(output, state.getBlock());
        if (stack.isEmpty()) item.discard();
        else item.setItem(stack);
        return true;
    }
    private static boolean isTouchingOutput(ItemEntity item, BlockPos output, BlockState state,
                                            Direction direction, ServerLevel level) {
        var shape = state.getCollisionShape(level, output);
        if (shape.isEmpty()) return false;
        AABB local = shape.bounds();
        double minX = output.getX() + local.minX, minY = output.getY() + local.minY;
        double minZ = output.getZ() + local.minZ, maxX = output.getX() + local.maxX;
        double maxY = output.getY() + local.maxY, maxZ = output.getZ() + local.maxZ;
        AABB box = item.getBoundingBox();
        double epsilon = .002;
        if (direction.getAxis() == Direction.Axis.X) {
            double face = direction == Direction.EAST ? minX : maxX;
            double leading = direction == Direction.EAST ? box.maxX : box.minX;
            return Math.abs(leading - face) <= epsilon
                    && box.maxY > minY && box.minY < maxY && box.maxZ > minZ && box.minZ < maxZ;
        }
        if (direction.getAxis() == Direction.Axis.Z) {
            double face = direction == Direction.SOUTH ? minZ : maxZ;
            double leading = direction == Direction.SOUTH ? box.maxZ : box.minZ;
            return Math.abs(leading - face) <= epsilon
                    && box.maxX > minX && box.minX < maxX && box.maxY > minY && box.minY < maxY;
        }
        double face = direction == Direction.UP ? minY : maxY;
        double leading = direction == Direction.UP ? box.maxY : box.minY;
        return Math.abs(leading - face) <= epsilon
                && box.maxX > minX && box.minX < maxX && box.maxZ > minZ && box.minZ < maxZ;
    }
    static Vec3 velocity(Direction direction,BlockPos conveyor,Vec3 position,Vec3 previous){
        if(direction.getAxis()==Direction.Axis.Y)return new Vec3(0,direction.getStepY(),0);
        double cross=direction.getAxis()==Direction.Axis.X?conveyor.getZ()+.5-position.z:conveyor.getX()+.5-position.x;
        cross=Math.clamp(cross,-.25,.25);
        double forward=Math.sqrt(1-cross*cross);
        return direction.getAxis()==Direction.Axis.X?new Vec3(direction.getStepX()*forward,previous.y,cross)
                :new Vec3(cross,previous.y,direction.getStepZ()*forward);
    }

    private static boolean verticalHandoff(ServerLevel level, BlockPos horizontal) {
        BlockPos below = horizontal.below();
        if (level.hasChunkAt(below)) {
            BlockState state = level.getBlockState(below);
            if (state.is(Content.MECHANICAL_CONVEYOR)
                    && state.getValue(BlockStateProperties.FACING) == Direction.UP) return true;
        }
        BlockPos above = horizontal.above();
        if (!level.hasChunkAt(above)) return false;
        BlockState state = level.getBlockState(above);
        return state.is(Content.MECHANICAL_CONVEYOR)
                && state.getValue(BlockStateProperties.FACING) == Direction.DOWN;
    }
}
