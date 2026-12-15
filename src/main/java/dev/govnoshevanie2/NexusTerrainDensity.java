package dev.govnoshevanie2;

import com.mojang.serialization.*;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.Interval;
import net.minecraft.world.level.levelgen.densityfunction.*;
import java.util.Locale;

/** Native 26.3 density leaf; only the server samples it, vanilla clients receive normal chunks. */
public record NexusTerrainDensity(NexusTerrainRules.Spec spec) implements DensityFunction {
    private static <E extends Enum<E>> Codec<E> enumeration(Class<E> type){
        return Codec.STRING.comapFlatMap(s->{try{return DataResult.success(Enum.valueOf(type,s.toUpperCase(Locale.ROOT)));}
            catch(IllegalArgumentException e){return DataResult.error(()->"Unknown Nexus terrain option: "+s);}},e->e.name().toLowerCase(Locale.ROOT));
    }
    public static final MapCodec<NexusTerrainRules.Spec> SPEC=RecordCodecBuilder.mapCodec(i->i.group(
        enumeration(NexusTerrainRules.Family.class).fieldOf("family").forGetter(NexusTerrainRules.Spec::family),
        enumeration(NexusTerrainRules.Topology.class).fieldOf("topology").forGetter(NexusTerrainRules.Spec::topology),
        Codec.LONG.fieldOf("seed").forGetter(NexusTerrainRules.Spec::seed),
        Codec.INT.fieldOf("min_y").forGetter(NexusTerrainRules.Spec::minY),
        Codec.intRange(64,4064).fieldOf("height").forGetter(NexusTerrainRules.Spec::height),
        Codec.doubleRange(24,192).fieldOf("scale").forGetter(NexusTerrainRules.Spec::scale),
        Codec.doubleRange(.2,8).fieldOf("stretch").forGetter(NexusTerrainRules.Spec::stretch),
        Codec.doubleRange(.2,3).fieldOf("amplitude").forGetter(NexusTerrainRules.Spec::amplitude),
        Codec.DOUBLE.fieldOf("phase").forGetter(NexusTerrainRules.Spec::phase)
    ).apply(i,NexusTerrainRules.Spec::new));
    public static final MapCodec<NexusTerrainDensity> CODEC=SPEC.xmap(NexusTerrainDensity::new,NexusTerrainDensity::spec);
    @Override public DensitySampler compileSampler(CompileContext context){
        return new DensitySampler(){
            @Override public void sampleVolume(SamplerContext context,DensityBuffer buffer,DensityVolume volume){DensitySampler.sampleVolumeNaive(context,buffer,volume,this);}
            @Override public float sampleValue(SamplerContext context,int x,int y,int z){return (float)spec.density(x,y,z);}
        };
    }
    @Override public DensityFunction rewriteChildren(DfRewriteRule rule){return this;}
    @Override public Interval range(){return Interval.of(-12,12);}
    @Override public int domainAxes(){return ALL_AXES;}
    @Override public MapCodec<? extends DensityFunction> codec(){return CODEC;}
}
