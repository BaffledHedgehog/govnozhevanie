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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** One paid native velocity update per entity/tick, including turns and vertical belts. */
final class Conveyors {
    private static final AttachmentType<Long> MOVED=AttachmentRegistry.create(Govnoshevanie2.id("conveyor_moved"));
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
                BlockPos output = pos.relative(direction);
                boolean inserted = insertAtOutput(level, item, output, direction);
                if (!inserted && direction.getAxis().isHorizontal())
                    inserted = insertAtOutput(level, item, output.above(), direction);
                if (inserted) worked = true;
                if (item.isRemoved()) {
                    marker.setAttached(MOVED, level.getGameTime());
                    continue;
                }
            }
            var velocity=velocity(direction,pos,entity.position(),entity.getDeltaMovement());
            if(direction.getAxis()==Direction.Axis.Y&&entity instanceof net.minecraft.world.entity.item.ItemEntity&&!entity.isNoGravity())
                velocity=velocity.add(0,entity.getGravity(),0);
            entity.setDeltaMovement(velocity);entity.syncVelocity=true;
            if(entity instanceof ServerPlayer player)player.connection.send(new ClientboundSetEntityMotionPacket(player));
            marker.setAttached(MOVED,level.getGameTime());
            worked=true;
        }
        return worked;
    }
    private static boolean insertAtOutput(ServerLevel level, ItemEntity item, BlockPos output, Direction direction) {
        if (!level.hasChunkAt(output)) return false;
        var state = level.getBlockState(output);
        if (!isTouchingOutput(item, output, state, direction, level)) return false;
        var container = MachineInventory.containerAt(level, output);
        if (container == null) return false;
        ItemStack stack = item.getItem().copy();
        if (MachineInventory.insert(container, stack, direction.getOpposite()) == 0) return false;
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
}
