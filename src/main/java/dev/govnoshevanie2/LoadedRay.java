package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Chunk DDA and short entity queries: no distance cutoff, chunk loads or enormous query boxes. */
final class LoadedRay {
    private LoadedRay() {}
    static Vec3 aim(ServerPlayer player) {
        var level = player.level(); var start = player.getEyePosition(); var look = player.getLookAngle();
        double distance = loadedDistance(level,start,look);
        var end = start.add(look.scale(distance));
        var hit = level.clip(new ClipContext(start,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
        double closest = start.distanceTo(hit.getLocation());
        Vec3 result = hit.getLocation();
        // One short query per sixteen blocks, rather than every entity in the loaded world.
        for (double at=0;at<closest;at+=16) {
            var a = start.add(look.scale(at)); var b = start.add(look.scale(Math.min(at+16,closest)));
            for (var mob:level.getEntities(player,new AABB(a,b).inflate(1),
                    e->CrimsonCircle.isCombatTarget(e)&&e.isAlive()&&!e.isSpectator())) {
                var intersection = mob.getBoundingBox().inflate(.15).clip(start,end);
                if (intersection.isPresent()) {
                    double next = start.distanceTo(intersection.get());
                    if (next<closest) { closest=next; result=intersection.get(); }
                }
            }
        }
        return result;
    }
    static double loadedDistance(ServerLevel level,Vec3 eye,Vec3 direction) {
        return loadedDistance(level, eye, direction, 60_000_000);
    }
    static double loadedDistance(ServerLevel level,Vec3 eye,Vec3 direction,double maximum) {
        double limit = Math.max(0, Math.min(60_000_000, maximum));
        if (direction.y>1e-10) limit=Math.min(limit,(level.getMaxY()-eye.y)/direction.y);
        else if (direction.y< -1e-10) limit=Math.min(limit,(level.getMinY()-eye.y)/direction.y);
        var border=level.getWorldBorder();
        if(direction.x>1e-10)limit=Math.min(limit,(border.getMaxX()-eye.x)/direction.x);
        if(direction.x< -1e-10)limit=Math.min(limit,(border.getMinX()-eye.x)/direction.x);
        if(direction.z>1e-10)limit=Math.min(limit,(border.getMaxZ()-eye.z)/direction.z);
        if(direction.z< -1e-10)limit=Math.min(limit,(border.getMinZ()-eye.z)/direction.z);
        int x=BlockPos.containing(eye).getX()>>4,z=BlockPos.containing(eye).getZ()>>4;
        int sx=direction.x>=0?1:-1,sz=direction.z>=0?1:-1;
        double dx=Math.abs(direction.x)<1e-10?Double.POSITIVE_INFINITY:16/Math.abs(direction.x);
        double dz=Math.abs(direction.z)<1e-10?Double.POSITIVE_INFINITY:16/Math.abs(direction.z);
        double tx=Double.isInfinite(dx)?dx:(((sx>0?x+1:x)*16)-eye.x)/direction.x;
        double tz=Double.isInfinite(dz)?dz:(((sz>0?z+1:z)*16)-eye.z)/direction.z;
        double entered=0;
        while(entered<limit) {
            if(level.getChunkSource().getChunkNow(x,z)==null)return Math.max(0,entered-.0001);
            if(tx<tz){entered=tx;tx+=dx;x+=sx;}else{entered=tz;tz+=dz;z+=sz;}
        }
        return Math.max(0,limit-.0001);
    }
}
