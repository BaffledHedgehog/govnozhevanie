package dev.govnoshevanie2;

import com.mojang.serialization.*;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.Interval;
import net.minecraft.world.level.levelgen.densityfunction.*;

/** Atlas definitions are saved explicitly; legacy densities remain unchanged. */
public record NexusAtlasDensity(NexusAtlasRules.Spec spec) implements DensityFunction {
    private static final Codec<NexusAtlasRules.Cave> CAVE=RecordCodecBuilder.create(i->i.group(
        Codec.DOUBLE.fieldOf("center").forGetter(NexusAtlasRules.Cave::center),
        Codec.DOUBLE.fieldOf("radius").forGetter(NexusAtlasRules.Cave::radius),
        Codec.intRange(0,7).fieldOf("style").forGetter(NexusAtlasRules.Cave::style),
        Codec.LONG.fieldOf("seed").forGetter(NexusAtlasRules.Cave::seed),
        Codec.intRange(1,99).fieldOf("biome_offset").forGetter(NexusAtlasRules.Cave::biomeOffset)
    ).apply(i,NexusAtlasRules.Cave::new));
    public static final MapCodec<NexusAtlasRules.Spec> SPEC=RecordCodecBuilder.mapCodec(i->i.group(
        Codec.intRange(1,2).fieldOf("version").forGetter(NexusAtlasRules.Spec::version),
        Codec.LONG.fieldOf("seed").forGetter(NexusAtlasRules.Spec::seed),
        Codec.INT.fieldOf("min_y").forGetter(NexusAtlasRules.Spec::minY),
        Codec.intRange(128,4064).fieldOf("height").forGetter(NexusAtlasRules.Spec::height),
        Codec.BOOL.fieldOf("fork").forGetter(NexusAtlasRules.Spec::fork),
        Codec.doubleRange(96,4096).fieldOf("biome_scale").forGetter(NexusAtlasRules.Spec::biomeScale),
        Codec.doubleRange(-.5,.5).fieldOf("tilt_x").forGetter(NexusAtlasRules.Spec::tiltX),
        Codec.doubleRange(-.5,.5).fieldOf("tilt_z").forGetter(NexusAtlasRules.Spec::tiltZ),
        Codec.doubleRange(256,8192).fieldOf("anomaly_scale").forGetter(NexusAtlasRules.Spec::anomalyScale),
        Codec.doubleRange(.02,.3).fieldOf("anomaly_amount").forGetter(NexusAtlasRules.Spec::anomalyAmount),
        NexusTerrainDensity.SPEC.codec().listOf().fieldOf("landforms").forGetter(NexusAtlasRules.Spec::landforms),
        CAVE.listOf().fieldOf("caves").forGetter(NexusAtlasRules.Spec::caves)
    ).apply(i,NexusAtlasRules.Spec::new));
    public static final MapCodec<NexusAtlasDensity> CODEC=SPEC.xmap(NexusAtlasDensity::new,NexusAtlasDensity::spec);
    @Override public DensitySampler compileSampler(CompileContext context){return new DensitySampler(){
        @Override public void sampleVolume(SamplerContext context,DensityBuffer buffer,DensityVolume volume){DensitySampler.sampleVolumeNaive(context,buffer,volume,this);}
        @Override public float sampleValue(SamplerContext context,int x,int y,int z){return (float)spec.density(x,y,z);}
    };}
    @Override public DensityFunction rewriteChildren(DfRewriteRule rule){return this;}
    @Override public Interval range(){return Interval.of(-12,12);}
    @Override public int domainAxes(){return ALL_AXES;}
    @Override public MapCodec<? extends DensityFunction> codec(){return CODEC;}
}
