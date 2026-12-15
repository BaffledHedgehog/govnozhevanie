package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.*;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.function.Supplier;

/** Each cave floor has its own water table; a high surface sea cannot flood all lower floors. */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class NexusAtlasFluidMixin {
    @Shadow @Final @Mutable private Supplier<Aquifer.FluidPicker> globalFluidPicker;
    @Inject(method="<init>",at=@At("RETURN"))
    private void nexus$layerWater(BiomeSource source,Holder<NoiseGeneratorSettings> settings,CallbackInfo ci){
        if(!(source instanceof NexusBiomeSource biomes)||biomes.atlasSpec().isEmpty())return;
        var s=biomes.atlasSpec().get();
        var dry=new Aquifer.FluidStatus(s.minY()-1,Blocks.AIR.defaultBlockState());
        var ocean=new Aquifer.FluidStatus(settings.value().seaLevel(),Blocks.WATER.defaultBlockState());
        var bottom=new Aquifer.FluidStatus(s.minY()+7,Blocks.LAVA.defaultBlockState());
        var floors=new Aquifer.FluidStatus[s.caves().size()];
        for(int i=0;i<floors.length;i++){
            var cave=s.caves().get(i);boolean wet=cave.style()==2||cave.style()==6;
            floors[i]=wet?new Aquifer.FluidStatus((int)(cave.center()-cave.radius()*.35),
                (cave.style()==6&&i%3==0?Blocks.LAVA:Blocks.WATER).defaultBlockState()):dry;
        }
        Aquifer.FluidPicker picker=(x,y,z)->{
            if(s.version()>=3){
                // A fixed shallow basin bed must be actual solid terrain.
                // Domain boundaries never switch a column from water to air.
                int sea=settings.value().seaLevel();
                if(y<sea-7||y>=sea)return dry;
                return s.supportedSurfaceWater(x,z,sea)?ocean:dry;
            }
            if(y<s.minY()+7)return bottom;
            if(y>s.caveRoof()+12){
                // Forks preserve palettes, not a global ocean over every shape.
                boolean flooded=s.version()==1?s.fork():s.landforms().get(s.surfaceBiome(x,z)).flooded();
                return flooded?ocean:dry;
            }
            return floors[s.nearestLayer(y)];
        };
        globalFluidPicker=()->picker;
    }
}
