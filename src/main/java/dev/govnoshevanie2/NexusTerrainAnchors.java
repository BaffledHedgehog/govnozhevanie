package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;

/** Small walkable cores inside the density-generated landforms survive native carvers/features.
 * Generation-only, absolute coordinates, and every write is clipped to the owning chunk. */
public final class NexusTerrainAnchors {
    private NexusTerrainAnchors(){}
    public static void decorate(WorldGenLevel world,ChunkAccess chunk,NexusBiomeSource source){
        if(source.atlas.isPresent()||source.terrain.isEmpty())return;var s=source.terrain.get();var c=chunk.getPos();
        int ax=s.anchorX(),az=s.anchorZ(),floor=s.anchorTop();
        if(!s.badApple()){
            ax+=Math.round((c.getMiddleBlockX()-ax)/192f)*192;
            az+=Math.round((c.getMiddleBlockZ()-az)/192f)*192;
        }
        if(ax+2<c.getMinBlockX()||ax-2>c.getMaxBlockX()||az+2<c.getMinBlockZ()||az-2>c.getMaxBlockZ())return;
        var pos=new BlockPos.MutableBlockPos();
        for(int z=Math.max(az-2,c.getMinBlockZ());z<=Math.min(az+2,c.getMaxBlockZ());z++)
            for(int x=Math.max(ax-2,c.getMinBlockX());x<=Math.min(ax+2,c.getMaxBlockX());x++)
                for(int y=floor-4;y<=floor+3;y++){
                    pos.set(x,y,z);world.setBlock(pos,(y<=floor?Blocks.STONE:Blocks.AIR).defaultBlockState(),2);
                }
    }
}
