package dev.govnoshevanie2.mixin;
import dev.govnoshevanie2.*;
import net.minecraft.core.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
@Mixin(ChunkGenerator.class)
public abstract class NexusGenerationMixin {
    @Inject(method="createState",at=@At("HEAD"),cancellable=true)
    private void nexus$sets(HolderLookup<StructureSet> lookup,RandomState random,long seed,CallbackInfoReturnable<ChunkGeneratorStructureState> cir){
        var self=(ChunkGenerator)(Object)this;
        if(!(self.getBiomeSource() instanceof NexusBiomeSource source))return;
        String biome=source.possibleBiomes().iterator().next().unwrapKey().orElseThrow().identifier().getPath();
        String prefix=biome.substring(0,biome.indexOf("/biome/"))+"/set/";
        cir.setReturnValue(ChunkGeneratorStructureState.createForFlat(random,seed,self.getOrigin(random),source,
                lookup.listElements().filter(h->h.key().identifier().getNamespace().equals(Govnoshevanie2.ID)&&h.key().identifier().getPath().startsWith(prefix)).map(h->(Holder<StructureSet>)h)));
    }
    @Inject(method="applyBiomeDecoration",at=@At("RETURN"))
    private void nexus$gateways(WorldGenLevel world,ChunkAccess chunk,StructureManager structures,CallbackInfo ci){
        if(((ChunkGenerator)(Object)this).getBiomeSource() instanceof NexusBiomeSource source){NexusCaveDecorations.decorate(world,chunk,source);NexusTerrainAnchors.decorate(world,chunk,source);NexusGateways.decorate(world,chunk,source);NexusPortalRooms.decorate(world,chunk,structures,source);}
    }
}
