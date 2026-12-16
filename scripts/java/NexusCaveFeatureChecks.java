package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Native placement checks in the entity probe's already loaded, reserved high-air patch. */
public final class NexusCaveFeatureChecks {
    private record Saved(BlockPos pos,BlockState state){}
    private static final int LOW=219,HIGH=246,ANCHOR=232;

    public static void run(ServerLevel level,List<String> checks){
        var spawn=level.getRespawnData().pos();int cx=spawn.getX()>>4,cz=spawn.getZ()>>4;
        LevelChunk chunk=level.getChunkSource().getChunkNow(cx,cz);
        require(chunk!=null,"cave fixture chunk already loaded");
        for(int z=cz-1;z<=cz+1;z++)for(int x=cx-1;x<=cx+1;x++)
            require(level.getChunkSource().getChunkNow(x,z)!=null,"cave fixture border already loaded");
        require(LOW>=level.getMinY()&&HIGH<level.getMaxY(),"high-air cave fixture fits native height");
        int bx=cx*16,bz=cz*16;var origin=new BlockPos(bx+8,ANCHOR,bz+8);
        var saved=new ArrayList<Saved>();var pos=new BlockPos.MutableBlockPos();
        // The extra ring includes neighboring chunks: reads cannot trigger chunk loads.
        for(int y=LOW;y<=HIGH;y++)for(int z=-1;z<=16;z++)for(int x=-1;x<=16;x++){
            pos.set(bx+x,y,bz+z);var state=level.getBlockState(pos);
            require(!state.hasBlockEntity(),"reserved cave fixture contains a block entity");
            saved.add(new Saved(pos.immutable(),state));
        }
        var masks=new HashSet<String>();int blocks=0,pools=0;
        try{
            for(int variant=0;variant<NexusCaveShapeRules.COUNT;variant++){
                var material=(variant%2==0?Blocks.ANDESITE:Blocks.TUFF).defaultBlockState();
                var fluid=(variant%2==0?Blocks.WATER:Blocks.LAVA).defaultBlockState();
                prepare(level,saved,bx,bz,variant,material);
                require(NexusCaveDecorations.placeTerrainForm(level,chunk,variant,origin,material,fluid),
                        "native cave form fits "+variant);
                var signature=new StringBuilder();
                for(var entry:saved){
                    int x=entry.pos.getX()-origin.getX(),y=entry.pos.getY()-ANCHOR,z=entry.pos.getZ()-origin.getZ();
                    int cell=NexusCaveShapeRules.cell(variant,x,y,z);
                    var expected=cell==NexusCaveShapeRules.ROCK?material:cell==NexusCaveShapeRules.FLUID?fluid:
                            fixtureState(entry,bx,bz,variant,material);
                    var actual=level.getBlockState(entry.pos);
                    require(actual==expected,"native mask/material/border mismatch variant "+variant+" at "+entry.pos);
                    require(!actual.hasBlockEntity(),"cave form creates no block entity");
                    signature.append(actual==material?'R':!actual.getFluidState().isEmpty()?'F':'A');
                    if(cell!=NexusCaveShapeRules.NONE)blocks++;
                    if(cell==NexusCaveShapeRules.FLUID){
                        pools++;
                        for(var neighbor:List.of(entry.pos.below(),entry.pos.north(),entry.pos.south(),entry.pos.east(),entry.pos.west())){
                            var state=level.getBlockState(neighbor);
                            require(state==material||state==fluid,"native pool has solid bottom/rim");
                        }
                    }
                }
                require(masks.add(signature.toString()),"native duplicate cave geometry "+variant);
            }
            var material=Blocks.ANDESITE.defaultBlockState();var fluid=Blocks.WATER.defaultBlockState();
            prepare(level,saved,bx,bz,0,material);
            // Obstruction at a late tip tests preflight atomicity rather than only the first voxel.
            var tip=origin.above(4);set(level,tip,Blocks.STONE.defaultBlockState());
            rejected(level,chunk,0,origin,material,fluid,saved,"cramped mask");
            prepare(level,saved,bx,bz,0,material);set(level,origin,Blocks.AIR.defaultBlockState());
            rejected(level,chunk,0,origin,material,fluid,saved,"missing natural support");
            prepare(level,saved,bx,bz,0,material);set(level,tip,Blocks.CHEST.defaultBlockState());
            require(level.getBlockEntity(tip)!=null,"native temporary chest exists");
            rejected(level,chunk,0,origin,material,fluid,saved,"block entity in mask");
            prepare(level,saved,bx,bz,0,material);
            require(level.getBlockEntity(tip)==null,"temporary chest cleaned");
            rejected(level,chunk,0,origin.west(2),material,fluid,saved,"chunk edge anchor");
            rejected(level,chunk,0,new BlockPos(origin.getX(),level.getMaxY()-1,origin.getZ()),material,fluid,saved,"height edge anchor");
            rejected(level,chunk,0,origin,Blocks.CHEST.defaultBlockState(),fluid,saved,"block entity material");
            // Every pool family also rejects a hole in the natural substrate before writing water.
            for(int variant=90;variant<100;variant++){
                prepare(level,saved,bx,bz,variant,material);
                set(level,origin.below(NexusCaveShapeRules.depth(variant)+1),Blocks.AIR.defaultBlockState());
                rejected(level,chunk,variant,origin,material,fluid,saved,"pool substrate hole "+variant);
            }
            checks.add("cave forms: all 100 native placements have distinct masks, retain local andesite/tuff, exact bounds and unchanged neighboring border; "+blocks+" mask cells and "+pools+" enclosed water/lava cells");
            checks.add("cave preflight: cramped space, missing support, block entities, unsafe materials, chunk/height edges and all ten pool substrate holes reject atomically");
        }finally{
            for(var entry:saved)set(level,entry.pos,entry.state);
            for(var entry:saved)require(level.getBlockState(entry.pos)==entry.state,"cave fixture restoration");
        }
    }

    private static BlockState fixtureState(Saved saved,int bx,int bz,int variant,BlockState material){
        int x=saved.pos.getX()-bx,z=saved.pos.getZ()-bz,y=saved.pos.getY();
        if(x<1||x>14||z<1||z>14)return saved.state;
        boolean foundation=y==ANCHOR||NexusCaveShapeRules.lake(variant)&&y<ANCHOR
                &&y>=ANCHOR-NexusCaveShapeRules.depth(variant)-1;
        return foundation?material:Blocks.AIR.defaultBlockState();
    }
    private static void prepare(ServerLevel level,List<Saved> saved,int bx,int bz,int variant,BlockState material){
        for(var entry:saved)set(level,entry.pos,fixtureState(entry,bx,bz,variant,material));
    }
    private static void rejected(ServerLevel level,LevelChunk chunk,int variant,BlockPos origin,
                                 BlockState material,BlockState fluid,List<Saved> saved,String detail){
        var before=new BlockState[saved.size()];
        for(int i=0;i<before.length;i++)before[i]=level.getBlockState(saved.get(i).pos);
        require(!NexusCaveDecorations.placeTerrainForm(level,chunk,variant,origin,material,fluid),"must reject "+detail);
        for(int i=0;i<before.length;i++)require(before[i]==level.getBlockState(saved.get(i).pos),"partial write after "+detail);
    }
    private static void set(ServerLevel level,BlockPos pos,BlockState state){if(level.getBlockState(pos)!=state)level.setBlock(pos,state,2);}
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
