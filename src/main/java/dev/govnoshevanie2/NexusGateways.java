package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.placement.*;

/** Rare native End gateways. The complete footprint is inside its generating chunk. */
public final class NexusGateways {
    private NexusGateways(){}
    public static void decorate(WorldGenLevel level,ChunkAccess chunk,NexusBiomeSource source) {
        var c=chunk.getPos();var placement=new RandomSpreadStructurePlacement(source.gatewaySpacing,source.gatewaySpacing/3,RandomSpreadType.LINEAR,source.gatewaySalt);
        var candidate=placement.getPotentialStructureChunk(level.getSeed(),c.x(),c.z());
        if(!candidate.equals(c))return;
        int x=c.getMinBlockX()+8,z=c.getMinBlockZ()+8;
        int y=Math.max(level.getMinY()+8,Math.min(level.getMaxY()-6,chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG,8,8)+3));
        var center=new BlockPos(x,y,z);
        for(int dy=-2;dy<=2;dy++)for(int dz=-1;dz<=1;dz++)for(int dx=-1;dx<=1;dx++){
            var pos=center.offset(dx,dy,dz);
            boolean frame=dy!=0&&(Math.abs(dy)==2?dx==0&&dz==0:dx==0||dz==0);
            level.setBlock(pos,frame?Content.DAY_SKY_BLOCK.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
        }
        level.setBlock(center,Blocks.END_GATEWAY.defaultBlockState(),2);
    }
}
