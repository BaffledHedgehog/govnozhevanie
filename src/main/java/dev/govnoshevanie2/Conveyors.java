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
        for(var entity:level.getEntitiesOfClass(Entity.class,bounds,e->!e.isRemoved()&&!e.isSpectator()&&!e.isPassenger())){
            var marker=(AttachmentTarget)entity;
            if(marker.getAttachedOrElse(MOVED,Long.MIN_VALUE)==level.getGameTime())continue;
            if(direction.getAxis().isHorizontal()){
                if(entity.getY()<pos.getY()+.97||entity.getY()>pos.getY()+1.3
                        ||BlockPos.containing(entity.getX(),pos.getY(),entity.getZ()).asLong()!=pos.asLong())continue;
            }else if(entity.getY()>=pos.getY()+.99||!entity.getBoundingBox().inflate(.035).intersects(new AABB(pos)))continue;
            var velocity=velocity(direction,pos,entity.position(),entity.getDeltaMovement());
            if(direction.getAxis()==Direction.Axis.Y&&entity instanceof net.minecraft.world.entity.item.ItemEntity&&!entity.isNoGravity())
                velocity=velocity.add(0,entity.getGravity(),0);
            entity.setDeltaMovement(velocity);entity.syncVelocity=true;
            if(entity instanceof ServerPlayer player)player.connection.send(new ClientboundSetEntityMotionPacket(player));
            marker.setAttached(MOVED,level.getGameTime());
        }
        return true;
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
