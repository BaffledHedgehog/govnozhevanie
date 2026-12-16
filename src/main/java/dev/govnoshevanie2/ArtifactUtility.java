package dev.govnoshevanie2;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.entity.EntityTypeTest;
import java.util.ArrayList;
import java.util.WeakHashMap;
import java.util.Map;

/** Hooks and bounded native operations for artifact utility passives. */
public final class ArtifactUtility {
    private static final ThreadLocal<ServerPlayer> OPENING_PLAYER = new ThreadLocal<>();
    private static final Map<ServerPlayer, PickupCursor> PICKUP = new WeakHashMap<>();
    private static final int CELL = 4;
    private static final int CELLS_PER_TICK = 32;
    private static final class PickupCursor {
        int centerX, centerY, centerZ, radiusCells, x, y, z;
        boolean initialized;
        boolean finished;
        void reset(ServerPlayer player, int radius) {
            centerX=Math.floorDiv(player.blockPosition().getX(),CELL);
            centerY=Math.floorDiv(player.blockPosition().getY(),CELL);
            centerZ=Math.floorDiv(player.blockPosition().getZ(),CELL);
            radiusCells=radius; x=-radius; y=-radius; z=-radius; initialized=true; finished=false;
        }
        void advance() {
            if(++z>radiusCells){z=-radiusCells;if(++y>radiusCells){y=-radiusCells;x++;}}
            if(x>radiusCells){x=-radiusCells;y=-radiusCells;z=-radiusCells;finished=true;}
        }
    }
    private ArtifactUtility() {}

    public static double value(LivingEntity entity, String id) {
        return ArtifactPassives.value(entity, id);
    }

    /** Highest eligible nearby rating; searching only loaded entities in a fixed local box. */
    public static double nearbyValue(ServerLevel level, Vec3 position, String id) {
        double best = 0;
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator() || player.distanceToSqr(position) > 256) continue;
            best = Math.max(best, ArtifactPassives.value(player, id));
        }
        return best;
    }

    public static double pickupDistance(ServerPlayer player, String stat) {
        return 1 + Math.max(0, ArtifactPassives.value(player, stat));
    }

    /** Process 32 loaded spatial cells per tick; native pickup retains delays and ownership. */
    public static void tick(ServerPlayer player) {
        if (player.isSpectator() || !player.isAlive()) return;
        double itemDistance = pickupDistance(player, "pickup_radius");
        double xpDistance = pickupDistance(player, "experience_pickup_radius");
        double radius = Math.max(itemDistance, xpDistance);
        if (radius <= 1) return;
        int radiusCells = (int)Math.min(Integer.MAX_VALUE - 1.0, Math.ceil(radius / CELL));
        var cursor=PICKUP.computeIfAbsent(player,ignored->new PickupCursor());
        if(!cursor.initialized || cursor.finished || cursor.radiusCells!=radiusCells)
            cursor.reset(player,radiusCells);
        var level = player.level();
        // Native player contact gets first chance at the ordinary close range.
        var close = new ArrayList<Entity>(32);
        level.getEntities(EntityTypeTest.forClass(Entity.class),player.getBoundingBox().inflate(2),
                e -> e != player && (e instanceof ItemEntity || e instanceof ExperienceOrb),close,32);
        touch(player,close,itemDistance,xpDistance);
        for(int visited=0;visited<CELLS_PER_TICK;){
            int dx=cursor.x,dy=cursor.y,dz=cursor.z;
            cursor.advance(); visited++;
            double minX=((long)cursor.centerX+dx)*(double)CELL, minY=((long)cursor.centerY+dy)*(double)CELL, minZ=((long)cursor.centerZ+dz)*(double)CELL;
            if(minX<Integer.MIN_VALUE||minY<Integer.MIN_VALUE||minZ<Integer.MIN_VALUE
                    ||minX+CELL>Integer.MAX_VALUE||minY+CELL>Integer.MAX_VALUE||minZ+CELL>Integer.MAX_VALUE)continue;
            double nearestX=Math.max(minX,Math.min(player.getX(),minX+CELL));
            double nearestY=Math.max(minY,Math.min(player.getY(),minY+CELL));
            double nearestZ=Math.max(minZ,Math.min(player.getZ(),minZ+CELL));
            if(player.distanceToSqr(nearestX,nearestY,nearestZ)>radius*radius)continue;
            var pos=new net.minecraft.core.BlockPos((int)minX,(int)minY,(int)minZ);
            if(!level.hasChunkAt(pos))continue;
            var cell=new AABB(minX,minY,minZ,minX+CELL,minY+CELL,minZ+CELL);
            var found=new ArrayList<Entity>(32);
            level.getEntities(EntityTypeTest.forClass(Entity.class),cell,e->e!=player&&(e instanceof ItemEntity||e instanceof ExperienceOrb),found,32);
            touch(player,found,itemDistance,xpDistance);
        }
    }

    private static void touch(ServerPlayer player, java.util.List<Entity> entities,double itemDistance,double xpDistance){
        for(Entity entity:entities){
            double distance=player.distanceToSqr(entity);
            if(entity instanceof ItemEntity item&&distance<=itemDistance*itemDistance)item.playerTouch(player);
            else if(entity instanceof ExperienceOrb orb&&distance<=xpDistance*xpDistance&&player.takeXpDelay==0)orb.playerTouch(player);
        }
    }

    public static ServerPlayer beginContainerOpen(net.minecraft.world.entity.player.Player player) {
        ServerPlayer previous=OPENING_PLAYER.get();
        OPENING_PLAYER.set(player instanceof ServerPlayer serverPlayer ? serverPlayer : null);
        return previous;
    }

    public static void endContainerOpen(ServerPlayer previous) { if(previous==null)OPENING_PLAYER.remove();else OPENING_PLAYER.set(previous); }

    /** Add flat loot rolls only while a player opens an unopened randomizable container. */
    public static int addChestRolls(LootContext context, int rolls) {
        ServerPlayer player = OPENING_PLAYER.get();
        if (player == null) return rolls;
        double bonus = ArtifactPassives.value(player, "chest_loot");
        if (!(bonus > 0) || !Double.isFinite(bonus)) return rolls;
        return chestRolls(rolls,bonus,context.getRandom().nextFloat());
    }

    public static int chestRolls(int rolls,double bonus,float random){
        if(!(bonus>0)||!Double.isFinite(bonus))return rolls;
        long whole=(long)Math.floor(bonus);
        if(whole>=Integer.MAX_VALUE-(long)rolls)return Integer.MAX_VALUE;
        int result=rolls+(int)whole;
        if(bonus-whole>random&&result<Integer.MAX_VALUE)result++;
        return result;
    }

    public static int acceleratedAge(int age, double recovery, net.minecraft.util.RandomSource random) {
        if (age <= 0 || !(recovery > 0)) return age;
        double floor = Math.floor(recovery);
        int decrement = (int)Math.min(age, Math.min(Integer.MAX_VALUE, floor));
        double fraction = recovery - floor;
        if (decrement < age && random.nextDouble() < fraction) decrement++;
        return age - decrement;
    }

    public static int cropRoll(int vanillaRoll,int bound,ServerLevel level,net.minecraft.core.BlockPos pos,net.minecraft.util.RandomSource random) {
        if(vanillaRoll==0||bound<=1)return vanillaRoll;
        double growth=nearbyValue(level,Vec3.atCenterOf(pos),"crop_growth");
        return growth>0&&random.nextDouble()<Math.min(1,growth/(bound-1d))?0:vanillaRoll;
    }
}
