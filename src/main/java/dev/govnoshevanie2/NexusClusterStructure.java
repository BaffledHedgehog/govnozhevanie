package dev.govnoshevanie2;

import com.mojang.serialization.*;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.*;
import java.util.*;

/** Fixed native buildings form variable complexes without rescaling doors, loot or block entities. */
public final class NexusClusterStructure extends Structure {
    public static final MapCodec<NexusClusterStructure> CODEC=RecordCodecBuilder.mapCodec(i->i.group(
        settingsCodec(i),Structure.DIRECT_CODEC.fieldOf("source").forGetter(s->s.source),
        Codec.intRange(1,4).fieldOf("buildings").forGetter(s->s.buildings)
    ).apply(i,NexusClusterStructure::new));
    public static final StructureType<NexusClusterStructure> TYPE=()->CODEC;
    private final Structure source;private final int buildings;
    public NexusClusterStructure(StructureSettings settings,Structure source,int buildings){super(settings);this.source=source;this.buildings=buildings;}
    @Override public StructureType<?> type(){return TYPE;}
    @Override protected Optional<GenerationStub> findGenerationPoint(GenerationContext context){
        return source.findValidGenerationPoint(context).map(primary->new GenerationStub(primary.position(),builder->{
            var first=primary.getPiecesBuilder().build();for(var piece:first.pieces())builder.addPiece(piece);
            if(first.pieces().isEmpty()||first.pieces().size()>128||buildings==1)return;
            int total=first.pieces().size();
            // Native structure references search an eight-chunk neighborhood. Keep every added
            // building inside that range and preserve each building's native placement checks.
            int[][] offsets={{4,0},{0,4},{-4,0}};
            for(int n=1;n<buildings;n++){
                var at=new ChunkPos(context.chunkPos().x()+offsets[n-1][0],context.chunkPos().z()+offsets[n-1][1]);
                var local=new GenerationContext(context.registryAccess(),context.chunkGenerator(),context.biomeSource(),context.climateSampler(),
                    context.randomState(),context.structureTemplateManager(),context.seed(),at,context.heightAccessor(),context.validBiome());
                var next=source.findValidGenerationPoint(local);if(next.isEmpty())continue;
                var pieces=next.get().getPiecesBuilder().build();
                if(pieces.isEmpty())continue;
                if(total+pieces.pieces().size()>256)break;
                var box=pieces.calculateBoundingBox();int x=context.chunkPos().getMinBlockX(),z=context.chunkPos().getMinBlockZ();
                if(box.minX()<x-112||box.maxX()>x+127||box.minZ()<z-112||box.maxZ()>z+127)continue;
                for(var piece:pieces.pieces())builder.addPiece(piece);total+=pieces.pieces().size();
            }
        }));
    }
    @Override public void afterPlace(WorldGenLevel world,StructureManager manager,ChunkGenerator generator,RandomSource random,BoundingBox bounds,ChunkPos chunk,PiecesContainer pieces){
        source.afterPlace(world,manager,generator,random,bounds,chunk,pieces);
    }
}
