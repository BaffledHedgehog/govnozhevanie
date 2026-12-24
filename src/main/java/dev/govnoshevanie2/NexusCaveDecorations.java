package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.block.state.BlockState;
import static dev.govnoshevanie2.NexusCaveDecorationRules.MaterialSlot.*;

/** Local cave ecosystems, ponds and small ruins. Runs once during owning-chunk decoration. */
public final class NexusCaveDecorations {
    private static BlockState material(long seed,long caveSeed,int biome,NexusCaveDecorationRules.MaterialSlot slot){
        var materials=NexusPalette.featureMaterials();
        return materials.get(NexusCaveDecorationRules.materialIndex(seed,caveSeed,biome,slot,materials.size()));
    }
    private NexusCaveDecorations(){}
    public static void decorate(WorldGenLevel world,ChunkAccess chunk,NexusBiomeSource source){
        if(source.atlas.isEmpty()||!source.legacyGeometry)return;var s=source.atlas.get();var c=chunk.getPos();var p=new BlockPos.MutableBlockPos();
        for(int layer=0;layer<s.caves().size();layer++){
            var cave=s.caves().get(layer);long h=NexusTerrainRules.mix(cave.seed()^c.pack());
            terrainForm(world,chunk,s,cave,h);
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
            int biome=s.biome(x,floor+1,z);
            if(style==0||style==5){
                if(!NexusCaveDecorationRules.columnsEnabled(s.seed(),cave.seed(),biome)
                        ||!NexusCaveDecorationRules.columnInChunk(cave.seed(),c.pack()))continue;
                var base=material(s.seed(),cave.seed(),biome,COLUMN_BASE);
                var cap=material(s.seed(),cave.seed(),biome,COLUMN_CAP);
                int height=2+(int)Math.floorMod(h>>>16,4);
                for(int y=1;y<=height;y++){p.set(x,floor+y,z);if(!chunk.getBlockState(p).isAir())break;
                    world.setBlock(p,y==height?cap:base,2);}
            }else if(style==1||style==4){
                var base=material(s.seed(),cave.seed(),biome,PATCH_BASE);
                var accent=material(s.seed(),cave.seed(),biome,PATCH_ACCENT);
                for(int dz=-2;dz<=2;dz++)for(int dx=-2;dx<=2;dx++){
                    p.set(x+dx,floor,z+dz);if(chunk.getBlockState(p).isAir()||!chunk.getBlockState(p.above()).isAir())continue;
                    world.setBlock(p,base,2);
                    if(((h+dx*3+dz)&3)==0)world.setBlock(p.above(),accent,2);
                }
            }else if(style==2||style==6){
                var fill=material(s.seed(),cave.seed(),biome,BASIN);
                boolean basin=true;
                for(int dz=-2;dz<=2;dz++)for(int dx=-2;dx<=2;dx++){
                    p.set(x+dx,floor,z+dz);if(!chunk.getBlockState(p).isSolid())basin=false;
                }
                if(basin)for(int dz=-1;dz<=1;dz++)for(int dx=-1;dx<=1;dx++){
                    p.set(x+dx,floor,z+dz);world.setBlock(p,fill,2);
                }
            }else if((h&7)==0){
                var base=material(s.seed(),cave.seed(),biome,RUIN_BASE);
                var pillar=material(s.seed(),cave.seed(),biome,RUIN_PILLAR);
                for(int dz=-1;dz<=1;dz++)for(int dx=-1;dx<=1;dx++){
                    p.set(x+dx,floor,z+dz);if(chunk.getBlockState(p).isAir())continue;
                    world.setBlock(p,base,2);
                    if(Math.abs(dx)==1&&Math.abs(dz)==1)for(int y=1;y<=3;y++){
                        p.set(x+dx,floor+y,z+dz);if(!chunk.getBlockState(p).isAir())break;
                        world.setBlock(p,pillar,2);
                    }
                }
            }
        }
    }

    /** Additional terrain forms use their anchor's actual rock, not the independent ornament palette. */
    private static void terrainForm(WorldGenLevel world,ChunkAccess chunk,NexusAtlasRules.Spec atlas,
                                    NexusAtlasRules.Cave cave,long hash){
        var chunkPos=chunk.getPos();
        int x=chunkPos.getMinBlockX()+7+(int)(hash&1),z=chunkPos.getMinBlockZ()+7+(int)((hash>>>1)&1);
        int biome=atlas.biome(x,(int)cave.center(),z);
        int variant=NexusCaveShapeRules.select(atlas.seed(),cave.seed(),biome,chunkPos.pack());
        if(variant<0)return;
        boolean ceiling=NexusCaveShapeRules.ceiling(variant);
        int range=Math.min(192,(int)Math.ceil(cave.radius()*1.5));
        int low=Math.max(world.getMinY()+NexusCaveShapeRules.VERTICAL+1,(int)cave.center()-range);
        int high=Math.min(world.getMaxY()-NexusCaveShapeRules.VERTICAL-2,(int)cave.center()+range);
        var pos=new BlockPos.MutableBlockPos();
        int anchor=Integer.MIN_VALUE;
        for(int y=ceiling?low:high;ceiling?y<=high:y>=low;y+=ceiling?1:-1){
            pos.set(x,y,z);var state=chunk.getBlockState(pos);
            if(!state.hasBlockEntity()&&state.getFluidState().isEmpty()&&state.isCollisionShapeFullBlock(world,pos)
                    &&chunk.getBlockState(ceiling?pos.below():pos.above()).isAir()
                    &&chunk.getBlockState(ceiling?pos.below(2):pos.above(2)).isAir()){anchor=y;break;}
        }
        if(anchor==Integer.MIN_VALUE)return;
        pos.set(x,anchor,z);var material=chunk.getBlockState(pos);
        var fluid=((NexusTerrainRules.mix(atlas.seed()^cave.seed()^biome)&7)==0
                ?net.minecraft.world.level.block.Blocks.LAVA:net.minecraft.world.level.block.Blocks.WATER).defaultBlockState();
        placeTerrainForm(world,chunk,variant,pos.immutable(),material,fluid);
    }

    /** Shared generation path; rejects the entire form before any write if its fixture does not fit. */
    static boolean placeTerrainForm(WorldGenLevel world,ChunkAccess chunk,int variant,BlockPos origin,
                                    BlockState material,BlockState fluid){
        int x=origin.getX(),z=origin.getZ(),anchor=origin.getY();
        int localX=x-chunk.getPos().getMinBlockX(),localZ=z-chunk.getPos().getMinBlockZ();
        if(localX<7||localX>8||localZ<7||localZ>8||anchor-12<world.getMinY()||anchor+12>=world.getMaxY())return false;
        if(material.hasBlockEntity()||material.isAir()||!material.getFluidState().isEmpty()
                ||!material.isCollisionShapeFullBlock(world,origin)||fluid.hasBlockEntity())return false;
        boolean ceiling=NexusCaveShapeRules.ceiling(variant);
        boolean lake=NexusCaveShapeRules.lake(variant);
        if(lake&&fluid.getFluidState().isEmpty())return false;
        var pos=new BlockPos.MutableBlockPos();
        int direction=ceiling?-1:1;
        // Validate supports and block entity avoidance before making the first write.
        for(int dz=-6;dz<=6;dz++)for(int dx=-6;dx<=6;dx++){
            if(lake){
                if(NexusCaveShapeRules.cell(variant,dx,0,dz)==NexusCaveShapeRules.NONE)continue;
                pos.set(x+dx,anchor-NexusCaveShapeRules.depth(variant)-1,z+dz);
                var below=chunk.getBlockState(pos);
                if(below.hasBlockEntity()||!below.getFluidState().isEmpty()||!below.isCollisionShapeFullBlock(world,pos))return false;
            }else if(NexusCaveShapeRules.cell(variant,dx,direction,dz)!=NexusCaveShapeRules.NONE){
                pos.set(x+dx,anchor,z+dz);var support=chunk.getBlockState(pos);
                if(support.hasBlockEntity()||!support.getFluidState().isEmpty()||!support.isCollisionShapeFullBlock(world,pos))return false;
            }
            for(int dy=-NexusCaveShapeRules.VERTICAL;dy<=NexusCaveShapeRules.VERTICAL;dy++){
                if(NexusCaveShapeRules.cell(variant,dx,dy,dz)==NexusCaveShapeRules.NONE)continue;
                pos.set(x+dx,anchor+dy,z+dz);
                var existing=chunk.getBlockState(pos);
                if(existing.hasBlockEntity()||!lake&&!existing.isAir())return false;
            }
        }
        for(int dz=-6;dz<=6;dz++)for(int dx=-6;dx<=6;dx++)
            for(int dy=-NexusCaveShapeRules.VERTICAL;dy<=NexusCaveShapeRules.VERTICAL;dy++){
                int cell=NexusCaveShapeRules.cell(variant,dx,dy,dz);
                if(cell==NexusCaveShapeRules.NONE)continue;
                pos.set(x+dx,anchor+dy,z+dz);
                if(lake||chunk.getBlockState(pos).isAir())world.setBlock(pos,cell==NexusCaveShapeRules.FLUID?fluid:material,2);
            }
        return true;
    }
}
