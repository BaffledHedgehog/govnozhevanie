package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.chunk.ChunkAccess;

/** Local cave ecosystems, ponds and small ruins. Runs once during owning-chunk decoration. */
public final class NexusCaveDecorations {
    private NexusCaveDecorations(){}
    public static void decorate(WorldGenLevel world,ChunkAccess chunk,NexusBiomeSource source){
        if(source.atlas.isEmpty())return;var s=source.atlas.get();var c=chunk.getPos();var p=new BlockPos.MutableBlockPos();
        for(int layer=0;layer<s.caves().size();layer++){
            var cave=s.caves().get(layer);long h=NexusTerrainRules.mix(cave.seed()^c.pack());
            int x=c.getMinBlockX()+3+(int)Math.floorMod(h,10),z=c.getMinBlockZ()+3+(int)Math.floorMod(h>>>8,10);
            int center=(int)cave.center(),radius=(int)Math.ceil(cave.radius()*1.5);
            int floor=Integer.MIN_VALUE;
            for(int y=center+radius;y>=center-radius;y--){
                p.set(x,y,z);var state=chunk.getBlockState(p);
                if(state.getFluidState().isEmpty()&&state.isCollisionShapeFullBlock(world,p)
                        &&chunk.getBlockState(p.above()).isAir()&&chunk.getBlockState(p.above(2)).isAir()){floor=y;break;}
            }
            if(floor==Integer.MIN_VALUE)continue;
            // All footprints stay at least one block inside this chunk; no neighbor reads/writes.
            int style=cave.style();
            if(style==0||style==5){
                int height=2+(int)Math.floorMod(h>>>16,4);
                for(int y=1;y<=height;y++){p.set(x,floor+y,z);if(!chunk.getBlockState(p).isAir())break;
                    world.setBlock(p,(y==height?Blocks.SHROOMLIGHT:Blocks.CALCITE).defaultBlockState(),2);}
            }else if(style==1||style==4){
                for(int dz=-2;dz<=2;dz++)for(int dx=-2;dx<=2;dx++){
                    p.set(x+dx,floor,z+dz);if(chunk.getBlockState(p).isAir()||!chunk.getBlockState(p.above()).isAir())continue;
                    world.setBlock(p,Blocks.MOSS_BLOCK.defaultBlockState(),2);
                    if(((h+dx*3+dz)&3)==0)world.setBlock(p.above(),Blocks.AZALEA.defaultBlockState(),2);
                }
            }else if(style==2||style==6){
                boolean basin=true;
                for(int dz=-2;dz<=2;dz++)for(int dx=-2;dx<=2;dx++){
                    p.set(x+dx,floor,z+dz);if(!chunk.getBlockState(p).isSolid())basin=false;
                }
                if(basin)for(int dz=-1;dz<=1;dz++)for(int dx=-1;dx<=1;dx++){
                    p.set(x+dx,floor,z+dz);world.setBlock(p,(style==6&&layer%3==0?Blocks.LAVA:Blocks.WATER).defaultBlockState(),2);
                }
            }else if((h&7)==0){
                for(int dz=-1;dz<=1;dz++)for(int dx=-1;dx<=1;dx++){
                    p.set(x+dx,floor,z+dz);if(chunk.getBlockState(p).isAir())continue;
                    world.setBlock(p,Blocks.MOSSY_STONE_BRICKS.defaultBlockState(),2);
                    if(Math.abs(dx)==1&&Math.abs(dz)==1)for(int y=1;y<=3;y++){
                        p.set(x+dx,floor+y,z+dz);if(!chunk.getBlockState(p).isAir())break;
                        world.setBlock(p,Blocks.CRACKED_STONE_BRICKS.defaultBlockState(),2);
                    }
                }
            }
        }
    }
}
