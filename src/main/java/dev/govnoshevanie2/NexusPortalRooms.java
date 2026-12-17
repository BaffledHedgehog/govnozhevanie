package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.NexusPieceAccess;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.structures.StrongholdPieces;

/** Final generation pass protects the guaranteed forward ring from randomized features/structure overlaps. */
public final class NexusPortalRooms {
    private NexusPortalRooms(){}
    public static void decorate(WorldGenLevel world,ChunkAccess chunk,StructureManager manager,NexusBiomeSource source){
        var biome=source.possibleBiomes().iterator().next().unwrapKey().orElseThrow().identifier();
        String prefix=biome.getPath().substring(0,biome.getPath().indexOf("/biome/"));
        var structure=world.registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(ResourceKey.create(Registries.STRUCTURE,Govnoshevanie2.id(prefix+"/stronghold"))).value();
        var c=chunk.getPos();var clip=new BoundingBox(c.getMinBlockX(),world.getMinY(),c.getMinBlockZ(),c.getMaxBlockX(),world.getMaxY(),c.getMaxBlockZ());
        for(var start:manager.startsForStructure(c.x(),c.z(),structure))for(var piece:start.getPieces())
            if(piece instanceof StrongholdPieces.PortalRoom)restore(world,(NexusPieceAccess)(Object)piece,clip);
    }
    private static void restore(WorldGenLevel world,NexusPieceAccess room,BoundingBox clip){
        var spawnerPos=room.nexus$pos(5,3,6).immutable();
        if(clip.isInside(spawnerPos)&&world.getBlockEntity(spawnerPos) instanceof net.minecraft.world.level.block.entity.SpawnerBlockEntity spawner){
            ((NexusSpawnerAccess)spawner.getSpawner()).gv2$preserveSilverfish(world.getLevel(),spawnerPos);
            // Generation already owns this newly placed block entity and dirty chunk.
            // setChanged would call ServerLevel neighbor/chunk access from FEATURES.
        }
        var center=room.nexus$pos(5,3,10).immutable();
        for(int z=8;z<=12;z++)for(int x=3;x<=7;x++){
            var floor=room.nexus$pos(x,2,z);if(clip.isInside(floor))world.setBlock(floor,Blocks.STONE_BRICKS.defaultBlockState(),2);
        }
        for(int y=3;y<=6;y++)for(int z=9;z<=11;z++)for(int x=4;x<=6;x++){
            var pos=room.nexus$pos(x,y,z);if(clip.isInside(pos))world.setBlock(pos,Blocks.AIR.defaultBlockState(),2);
        }
        int[][] coords={{4,8},{5,8},{6,8},{4,12},{5,12},{6,12},{3,9},{3,10},{3,11},{7,9},{7,10},{7,11}};
        for(int i=0;i<coords.length;i++){
            var pos=room.nexus$pos(coords[i][0],3,coords[i][1]);if(!clip.isInside(pos))continue;
            int dx=center.getX()-pos.getX(),dz=center.getZ()-pos.getZ();
            var facing=Math.abs(dx)>Math.abs(dz)?dx>0?Direction.EAST:Direction.WEST:dz>0?Direction.SOUTH:Direction.NORTH;
            long hash=pos.asLong()^world.getSeed();hash=(hash^(hash>>>30))*0xbf58476d1ce4e5b9L;hash=(hash^(hash>>>27))*0x94d049bb133111ebL;hash^=hash>>>31;
            world.setBlock(pos,Content.NEXUS_PORTAL_FRAME.defaultBlockState().setValue(EndPortalFrameBlock.FACING,facing).setValue(EndPortalFrameBlock.HAS_EYE,i==1||i!=0&&(hash&3)==0),2);
        }
    }
}
