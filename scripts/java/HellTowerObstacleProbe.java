package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Console-only checks of individual rod segments against a rising roof. */
final class HellTowerObstacleProbe {
    static void check(ServerLevel level, HellTower.State state, Consumer<String> record) {
        Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
        int x=1501,z=1501;
        try {
            for(int y=198;y<=209;y++) for(int dx=0;dx<3;dx++) {
                var pos=new BlockPos(x+dx,y,z);
                saved.put(pos,level.getBlockState(pos));
                level.setBlock(pos,Blocks.AIR.defaultBlockState(),18);
            }
            var before=new Vec3(x+.5,200,z+.5);
            var after=new Vec3(x+2.5,200,z+.5);
            check(HellTower.clearRodPath(level,before,after).equals(after),"open rod path retains its exact trajectory",record);
            for(int y=198;y<=204;y++)level.setBlock(new BlockPos(x+1,y,z),Blocks.BEDROCK.defaultBlockState(),18);
            var lifted=HellTower.clearRodPath(level,before,after);
            check(lifted!=null&&Math.abs(lifted.y-205.8)<1e-6&&lifted.x==after.x&&lifted.z==after.z,
                    "rod swept step clears an intervening bedrock spike by 0.8 above its surface",record);
            var same=new Vec3(x+1.5,200,z+.5);
            var wave=HellTower.clearRodPath(level,same,same);
            check(wave!=null&&Math.abs(wave.y-205.8)<1e-6,
                    "a wave covering a stationary rod immediately raises that individual segment",record);
            var neighbor=new Vec3(x+.5,200,z+.5);
            check(HellTower.clearRodPath(level,neighbor,neighbor).equals(neighbor),
                    "clear neighboring ring segments are not lifted with the covered segment",record);
            level.setBlock(new BlockPos(x+1,204,z),Blocks.AIR.defaultBlockState(),18);
            check(Math.abs(HellTower.clearRodPath(level,same,same).y-204.8)<1e-6,
                    "rod clearance follows a falling roof instead of a stale planned height",record);
            int cx=1000000>>4,cz=1000000>>4;
            boolean loaded=level.getChunkSource().getChunkNow(cx,cz)!=null;
            if(!loaded)check(HellTower.clearRodPath(level,new Vec3(1000000,200,1000000),new Vec3(1000000,200,1000000))==null
                            &&level.getChunkSource().getChunkNow(cx,cz)==null,
                    "rod obstacle queries never load missing chunks",record);
        } finally {for(var entry:saved.entrySet())level.setBlock(entry.getKey(),entry.getValue(),18);}
    }
    private static void check(boolean valid,String text,Consumer<String> record){if(!valid)throw new AssertionError(text);record.accept(text);}
}
