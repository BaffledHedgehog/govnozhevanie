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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/** One paid native velocity update per entity/tick, including turns and vertical belts. */
public final class Conveyors {
    private static final AttachmentType<Long> MOVED=AttachmentRegistry.create(Govnoshevanie2.id("conveyor_moved"));
    private static final AttachmentType<Long> BELT_POS=AttachmentRegistry.create(Govnoshevanie2.id("conveyor_belt_pos"));
    private static final AttachmentType<Long> BELT_TICK=AttachmentRegistry.create(Govnoshevanie2.id("conveyor_belt_tick"));
    private Conveyors(){}
    static boolean work(ServerLevel level,BlockPos pos,BlockState state){
        var direction=state.getValue(BlockStateProperties.FACING);
        var bounds=new AABB(pos).inflate(.03).expandTowards(0,1,0);
        BlockPos cap = risingCap(level, pos, direction);
        resumeOutputCrafters(level, pos, direction);
        boolean worked=false;
        for(var entity:level.getEntitiesOfClass(Entity.class,bounds,e->!e.isRemoved()&&!e.isSpectator()&&!e.isPassenger())){
            var marker=(AttachmentTarget)entity;
            if(marker.getAttachedOrElse(MOVED,Long.MIN_VALUE)==level.getGameTime())continue;
            if(direction.getAxis().isHorizontal()){
                boolean onTop = entity.getY()>=pos.getY()+.97 && entity.getY()<=pos.getY()+1.3
                        && BlockPos.containing(entity.getX(),pos.getY(),entity.getZ()).equals(pos);
                // A rising entity is still beside the full cube, not on its top.
                // Admit only a fresh conveyor handoff; loose neighboring items stay loose.
                if(!onTop && (cap==null || entity.getY()<pos.getY()-.03
                        || marker.getAttachedOrElse(MOVED,Long.MIN_VALUE)<level.getGameTime()-1))continue;
            }else if(entity.getY()>=pos.getY()+.99||!entity.getBoundingBox().inflate(.035).intersects(new AABB(pos)))continue;
            Vec3 lift = cap==null ? null : ontoCap(level,cap,entity);
            if(lift!=null){
                if(entity instanceof ItemEntity item){
                    boolean entering=entity.getY()>=cap.getY()+.99 && lift.horizontalDistanceSqr()>1.0E-8;
                    markResident(item,entering?cap:pos,level.getGameTime());
                    if(entering){
                        mergeForwardQueue(item,Direction.getApproximateNearest(lift),cap,level);
                        if(item.isRemoved()){marker.setAttached(MOVED,level.getGameTime());worked=true;continue;}
                        if(capEntryBlocked(item,cap,lift,level))lift=Vec3.ZERO;
                    }
                    if(!item.isNoGravity())lift=lift.add(0,item.getGravity(),0);
                }
                move(entity,lift);
                marker.setAttached(MOVED,level.getGameTime());worked=true;
                continue;
            }
            var previous = entity.getDeltaMovement();
            if (direction.getAxis().isHorizontal() && verticalHandoff(level, pos))
                previous = new Vec3(previous.x, 0, previous.z);
            var planned = velocity(direction, pos, entity.position(), previous);
            if (direction.getAxis() == Direction.Axis.Y && entity instanceof ItemEntity && !entity.isNoGravity())
                planned = planned.add(0, entity.getGravity(), 0);
            if (entity instanceof ItemEntity item) {
                markResident(item, pos, level.getGameTime());
                mergeForwardQueue(item, direction, pos, level);
                if (item.isRemoved()) continue;
                // Try the reachable input before queue spacing stops this item. A full
                // ingredient slot must not let its waiting stack starve another slot.
                BlockPos output = pos.relative(direction);
                int inserted = direction.getAxis().isVertical()
                        ? insertAtVerticalOutput(level, item, pos, direction, planned)
                        : insertAtOutput(level, item, output, direction, planned, pos.getY());
                if (inserted == -1 && direction.getAxis().isHorizontal())
                    inserted = insertAtOutput(level, item, output.above(), direction, planned, pos.getY());
                if (item.isRemoved()) {
                    marker.setAttached(MOVED, level.getGameTime());
                    worked = inserted >= 0;
                    continue;
                }
                if (inserted >= 0) {
                    waitAtOutput(level, item, pos, output, direction, planned);
                    marker.setAttached(MOVED, level.getGameTime());
                    worked = true;
                    continue;
                }
                if (direction.getAxis().isHorizontal() && queueBlocked(item, direction, pos, level)) {
                    stopForward(item, direction);
                    marker.setAttached(MOVED, level.getGameTime());
                    worked = true;
                    continue;
                }
            }
            var velocity=planned;
            if (direction.getAxis().isHorizontal() && entity instanceof LivingEntity
                    && blockedByForwardBlock(level, entity, planned)) {
                velocity = new Vec3(0, planned.y, 0);
            }
            move(entity,velocity);
            marker.setAttached(MOVED,level.getGameTime());
            worked=true;
        }
        return worked;
    }

    /** Bounded redrive for a conveyor's output crafter after its power returns. */
    private static void resumeOutputCrafters(ServerLevel level, BlockPos belt, Direction direction) {
        BlockPos output = belt.relative(direction);
        if (direction.getAxis().isVertical()) {
            // A vertical item can sweep across at most a 2x2 footprint at the output height.
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++)
                resumeCrafterAt(level, output.offset(x, 0, z));
            return;
        }
        resumeCrafterAt(level, output);
        resumeCrafterAt(level, output.above());
    }

    private static void resumeCrafterAt(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return;
        if (level.getBlockEntity(pos) instanceof CrafterBlockEntity crafter)
            MachineInventory.resumeCrafter(crafter, level);
    }

    private static void move(Entity entity,Vec3 velocity){
        entity.setDeltaMovement(velocity);entity.syncVelocity=true;
        if(entity instanceof ServerPlayer player)player.connection.send(new ClientboundSetEntityMotionPacket(player));
    }

    private static boolean capEntryBlocked(ItemEntity item,BlockPos cap,Vec3 velocity,ServerLevel level){
        AABB swept=item.getBoundingBox().expandTowards(velocity).inflate(.02,0,.02);
        for(var other:level.getEntitiesOfClass(ItemEntity.class,swept,e->e!=item&&!e.isRemoved())){
            if(!Long.valueOf(cap.asLong()).equals(residentBelt(other)))continue;
            if(BlockPos.containing(other.getX(),cap.getY(),other.getZ()).equals(cap)
                    && Math.abs(other.getY()-item.getY())<.3)return true;
        }
        return false;
    }

    /** Clear the lip vertically before crossing it; all motion still uses native collision. */
    private static Vec3 ontoCap(ServerLevel level,BlockPos cap,Entity entity){
        double rise=cap.getY()+1-entity.getY();
        if(rise>1.0E-6){
            double step=Math.min(1,rise);
            AABB box=entity.getBoundingBox();
            if(!clear(level,entity,box.expandTowards(0,step,0))){
                // The outgoing belt may overhang the climbing side. Slide around
                // the column's nearest free corner, rather than into its underside.
                Vec3 escape=null;double best=Double.POSITIVE_INFINITY;
                double margin=entity.getBbWidth()/2+.001;
                for(int x=0;x<2;x++)for(int z=0;z<2;z++){
                    Vec3 offset=new Vec3(cap.getX()+(x==0?-margin:1+margin)-entity.getX(),0,
                            cap.getZ()+(z==0?-margin:1+margin)-entity.getZ());
                    double distance=offset.lengthSqr();
                    if(distance<1.0E-8 || distance>=best || !clear(level,entity,box.expandTowards(offset))
                            || !clear(level,entity,box.move(offset).expandTowards(0,step,0)))continue;
                    escape=offset;best=distance;
                }
                if(escape!=null)return escape.scale(1/Math.max(1,escape.length()));
            }
            return new Vec3(0,step,0);
        }
        if(!BlockPos.containing(entity.getX(),cap.getY(),entity.getZ()).equals(cap)){
            Vec3 inward=new Vec3(cap.getX()+.5-entity.getX(),0,cap.getZ()+.5-entity.getZ());
            return inward.scale(1/Math.max(1,inward.length()));
        }
        // An inherited vertical impulse can put the feet above the pickup band.
        if(rise<-.3)return new Vec3(0,Math.max(-.5,rise),0);
        return null;
    }

    private static boolean clear(ServerLevel level,Entity entity,AABB box){
        for(int x=((int)Math.floor(box.minX))>>4;x<=((int)Math.floor(box.maxX))>>4;x++)
            for(int z=((int)Math.floor(box.minZ))>>4;z<=((int)Math.floor(box.maxZ))>>4;z++)
                if(level.getChunkSource().getChunkNow(x,z)==null)return false;
        return level.noCollision(entity,box);
    }

    private static BlockPos risingCap(ServerLevel level,BlockPos pos,Direction direction){
        if(direction==Direction.DOWN)return null;
        BlockPos neighbor=direction==Direction.UP?pos.above():pos.below();
        if(!level.hasChunkAt(neighbor))return null;
        BlockState next=level.getBlockState(neighbor);
        if(!next.is(Content.MECHANICAL_CONVEYOR))return null;
        Direction facing=next.getValue(BlockStateProperties.FACING);
        return direction==Direction.UP ? (facing.getAxis().isHorizontal()?neighbor:null)
                : (facing==Direction.UP?pos:null);
    }

    static void markResident(ItemEntity item, BlockPos pos, long tick) {
        var data = (AttachmentTarget) item;
        data.setAttached(BELT_POS, pos.asLong());
        data.setAttached(BELT_TICK, tick);
    }

    public static boolean isResident(ItemEntity item) {
        return residentBelt(item) != null;
    }

    private static Long residentBelt(ItemEntity item) {
        var data = (AttachmentTarget) item;
        Long tick = data.getAttached(BELT_TICK);
        Long belt = data.getAttached(BELT_POS);
        if (tick != null && tick >= item.level().getGameTime() - 1 && belt != null) return belt;
        if (!(item.level() instanceof ServerLevel level)) return null;
        BlockPos support = item.getBlockPosBelowThatAffectsMyMovement();
        if (level.hasChunkAt(support) && level.getBlockState(support).is(Content.MECHANICAL_CONVEYOR))
            return support.asLong();
        BlockPos occupied = item.blockPosition();
        return level.hasChunkAt(occupied) && level.getBlockState(occupied).is(Content.MECHANICAL_CONVEYOR)
                && item.getBoundingBox().intersects(new AABB(occupied)) ? occupied.asLong() : null;
    }

    /** Keep vanilla merging for items resident on the same lane only. */
    public static boolean mayUseNativeItemMerge(ItemEntity first, ItemEntity second) {
        Long firstBelt = residentBelt(first);
        Long secondBelt = residentBelt(second);
        return firstBelt == null && secondBelt == null
                || firstBelt != null && firstBelt.equals(secondBelt);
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
    private static int insertAtOutput(ServerLevel level, ItemEntity item, BlockPos output, Direction direction,
                                      Vec3 plannedVelocity, int beltY) {
        if (!level.hasChunkAt(output)) return -1;
        var state = level.getBlockState(output);
        var container = MachineInventory.containerAt(level, output);
        if (container == null || !isTouchingOutput(item, output, state, direction, level, plannedVelocity, beltY)) return -1;
        ItemStack stack = item.getItem().copy();
        Direction inputFace = direction.getAxis().isHorizontal() && output.getY() == beltY
                ? Direction.UP : direction.getOpposite();
        int inserted = container instanceof CrafterBlockEntity crafter
                ? MachineInventory.insertCrafter(crafter, stack, level, inputFace)
                : MachineInventory.insert(container, stack, inputFace);
        if (inserted == 0) return 0;
        level.updateNeighbourForOutputSignal(output, state.getBlock());
        if (stack.isEmpty()) item.discard();
        else item.setItem(stack);
        return inserted;
    }

    /**
     * Vertical belts may contact a container in any XZ cell actually crossed by the
     * item's swept footprint. The item footprint spans at most four cells, so this
     * bounded check never scans or loads chunks.
     */
    private static int insertAtVerticalOutput(ServerLevel level, ItemEntity item, BlockPos belt,
                                              Direction direction, Vec3 plannedVelocity) {
        AABB swept = item.getBoundingBox().expandTowards(plannedVelocity);
        int minX = (int) Math.floor(swept.minX);
        int maxX = (int) Math.floor(Math.nextDown(swept.maxX));
        int minZ = (int) Math.floor(swept.minZ);
        int maxZ = (int) Math.floor(Math.nextDown(swept.maxZ));
        if (maxX - minX > 1 || maxZ - minZ > 1) return -1;

        BlockPos direct = belt.relative(direction);
        boolean directChecked = direct.getX() >= minX && direct.getX() <= maxX
                && direct.getZ() >= minZ && direct.getZ() <= maxZ;
        if (directChecked) {
            int inserted = insertAtOutput(level, item, direct, direction, plannedVelocity, belt.getY());
            if (inserted >= 0) return inserted;
        }
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
            if (directChecked && x == direct.getX() && z == direct.getZ()) continue;
            int inserted = insertAtOutput(level, item, new BlockPos(x, direct.getY(), z), direction,
                    plannedVelocity, belt.getY());
            if (inserted >= 0) return inserted;
        }
        return -1;
    }

    private static boolean isTouchingOutput(ItemEntity item, BlockPos output, BlockState state,
                                            Direction direction, ServerLevel level, Vec3 plannedVelocity, int beltY) {
        var shape = state.getCollisionShape(level, output);
        if (shape.isEmpty()) return false;
        AABB local = shape.bounds();
        double minX = output.getX() + local.minX, minY = output.getY() + local.minY;
        double minZ = output.getZ() + local.minZ, maxX = output.getX() + local.maxX;
        double maxY = output.getY() + local.maxY, maxZ = output.getZ() + local.maxZ;
        AABB box = item.getBoundingBox();
        AABB swept = box.expandTowards(plannedVelocity);
        if (direction.getAxis().isHorizontal()) swept = swept.inflate(.002);
        for (AABB collision : shape.toAabbs())
            if (swept.intersects(collision.move(output))) return true;

        // A belt-level container can sit just below the item riding at y = belt + 1.
        // Its opening is the top-facing port band; a target one block above still uses
        // the ordinary physical collision-shape test above.
        if (direction.getAxis().isHorizontal() && output.getY() == beltY
                && box.minY <= maxY + .20 && box.maxY > maxY - .02) {
            return swept.maxX > minX && swept.minX < maxX && swept.maxZ > minZ && swept.minZ < maxZ;
        }
        return false;
    }
    private static void stopForward(ItemEntity item, Direction direction) {
        var stopped = item.getDeltaMovement();
        item.setDeltaMovement(switch (direction.getAxis()) {
            case X -> new Vec3(0, stopped.y, 0);
            case Y -> new Vec3(stopped.x, 0, stopped.z);
            case Z -> new Vec3(0, stopped.y, 0);
        });
        item.syncVelocity = true;
    }

    /** A full input holds the queue at its lip, leaving room for the next belt to deliver another ingredient. */
    private static void waitAtOutput(ServerLevel level, ItemEntity item, BlockPos belt, BlockPos output,
                                      Direction direction, Vec3 planned) {
        stopForward(item, direction);
        if (direction.getAxis().isVertical() || queueBlocked(item, direction, belt, level)) return;
        AABB box = item.getBoundingBox();
        double gap = switch (direction) {
            case EAST -> output.getX() - box.maxX;
            case WEST -> box.minX - (output.getX() + 1);
            case SOUTH -> output.getZ() - box.maxZ;
            case NORTH -> box.minZ - (output.getZ() + 1);
            default -> 0;
        };
        double speed = direction.getAxis() == Direction.Axis.X ? Math.abs(planned.x) : Math.abs(planned.z);
        double step = Math.min(speed, Math.max(0, gap - .001));
        if (step > 1.0E-6)
            move(item, new Vec3(direction.getStepX() * step, item.getDeltaMovement().y, direction.getStepZ() * step));
    }
    private static boolean blockedByForwardBlock(ServerLevel level, Entity entity, Vec3 planned) {
        Vec3 horizontal = new Vec3(planned.x, 0, planned.z);
        if (horizontal.horizontalDistanceSqr() < 1.0E-8) return false;
        AABB box = entity.getBoundingBox();
        AABB sweep = box.expandTowards(horizontal).inflate(.02, 0, .02);
        for (int chunkX = ((int) Math.floor(sweep.minX)) >> 4; chunkX <= ((int) Math.floor(sweep.maxX)) >> 4; chunkX++)
            for (int chunkZ = ((int) Math.floor(sweep.minZ)) >> 4; chunkZ <= ((int) Math.floor(sweep.maxZ)) >> 4; chunkZ++)
                if (level.getChunkSource().getChunkNow(chunkX, chunkZ) == null) return true;

        java.util.ArrayList<VoxelShape> collisions = new java.util.ArrayList<>();
        for (VoxelShape collision : level.getBlockCollisions(entity, sweep)) collisions.add(collision);
        Vec3 resolved = Entity.collideBoundingBox(entity, horizontal, box, level, collisions);
        return Math.abs(resolved.x) + 1.0E-5 < Math.abs(horizontal.x)
                || Math.abs(resolved.z) + 1.0E-5 < Math.abs(horizontal.z);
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
