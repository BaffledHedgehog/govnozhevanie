package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.levelgen.structure.placement.*;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** Continuous seeded biome regions with a guaranteed portal biome at every candidate stronghold. */
public final class NexusBiomeSource extends BiomeSource {
    public static final MapCodec<NexusBiomeSource> CODEC=RecordCodecBuilder.mapCodec(i->i.group(
            Biome.CODEC.listOf().fieldOf("biomes").forGetter(s->s.biomes),
            Codec.LONG.fieldOf("seed").forGetter(s->s.seed),Codec.INT.fieldOf("spacing").forGetter(s->s.spacing),
            Codec.INT.fieldOf("separation").forGetter(s->s.separation),Codec.INT.fieldOf("salt").forGetter(s->s.salt),
            Codec.INT.fieldOf("portal_biome").forGetter(s->s.portalBiome),
            Codec.INT.optionalFieldOf("gateway_spacing",64).forGetter(s->s.gatewaySpacing),
            Codec.INT.optionalFieldOf("gateway_salt",0x4e585547).forGetter(s->s.gatewaySalt),
            NexusTerrainDensity.SPEC.codec().optionalFieldOf("terrain").forGetter(s->s.terrain),
            NexusAtlasDensity.SPEC.codec().optionalFieldOf("atlas").forGetter(s->s.atlas),
            Codec.BOOL.optionalFieldOf("legacy_geometry",true).forGetter(s->s.legacyGeometry)
    ).apply(i,NexusBiomeSource::new));
    final List<Holder<Biome>> biomes; final long seed; final int spacing,separation,salt,portalBiome,gatewaySpacing,gatewaySalt;
    final Optional<NexusTerrainRules.Spec> terrain;
    final Optional<NexusAtlasRules.Spec> atlas;
    final boolean legacyGeometry;
    public NexusBiomeSource(List<Holder<Biome>> biomes,long seed,int spacing,int separation,int salt,int portalBiome,int gatewaySpacing,int gatewaySalt) {
        this(biomes,seed,spacing,separation,salt,portalBiome,gatewaySpacing,gatewaySalt,Optional.empty());
    }
    public NexusBiomeSource(List<Holder<Biome>> biomes,long seed,int spacing,int separation,int salt,int portalBiome,int gatewaySpacing,int gatewaySalt,Optional<NexusTerrainRules.Spec> terrain) {
        this(biomes,seed,spacing,separation,salt,portalBiome,gatewaySpacing,gatewaySalt,terrain,Optional.empty());
    }
    public NexusBiomeSource(List<Holder<Biome>> biomes,long seed,int spacing,int separation,int salt,int portalBiome,int gatewaySpacing,int gatewaySalt,Optional<NexusTerrainRules.Spec> terrain,Optional<NexusAtlasRules.Spec> atlas) {
        this(biomes,seed,spacing,separation,salt,portalBiome,gatewaySpacing,gatewaySalt,terrain,atlas,true);
    }
    public NexusBiomeSource(List<Holder<Biome>> biomes,long seed,int spacing,int separation,int salt,int portalBiome,int gatewaySpacing,int gatewaySalt,Optional<NexusTerrainRules.Spec> terrain,Optional<NexusAtlasRules.Spec> atlas,boolean legacyGeometry) {
        this.biomes=List.copyOf(biomes);this.seed=seed;this.spacing=spacing;this.separation=separation;this.salt=salt;this.portalBiome=portalBiome;this.gatewaySpacing=gatewaySpacing;this.gatewaySalt=gatewaySalt;
        this.terrain=terrain;
        this.atlas=atlas;
        this.legacyGeometry=legacyGeometry;
        if(atlas.isPresent()&&atlas.get().biomeCount()!=biomes.size())throw new IllegalArgumentException("Atlas biome count mismatch");
        if(biomes.isEmpty()||portalBiome<0||portalBiome>=biomes.size()||spacing<4||spacing>256||separation<0||separation>=spacing||gatewaySpacing<32||gatewaySpacing>256)throw new IllegalArgumentException("Invalid Nexus biome palette or placement");
    }
    @Override protected MapCodec<? extends BiomeSource> codec(){return CODEC;}
    public Optional<NexusAtlasRules.Spec> atlasSpec(){return atlas;}
    @Override protected Stream<Holder<Biome>> collectPossibleBiomes(){return biomes.stream();}
    @Override public BiomeResolver createResolver(Climate.Sampler sampler){return this::biome;}
    private Holder<Biome> biome(int qx,int qy,int qz) {
        int cx=Math.floorDiv(qx,4),cz=Math.floorDiv(qz,4),gx=Math.floorDiv(cx,spacing),gz=Math.floorDiv(cz,spacing);
        for(int z=gz-1;z<=gz+1;z++)for(int x=gx-1;x<=gx+1;x++){
            long p=candidate(seed,spacing,separation,salt,x,z);
            if(Math.abs(cx-(int)p)<=2&&Math.abs(cz-(int)(p>>>32))<=2)return biomes.get(portalBiome);
        }
        if(atlas.isPresent())return biomes.get(atlas.get().biome(qx*4,qy*4,qz*4));
        // Smooth value-noise climate, not independent random cells or seams.
        double t=valueNoise(seed,qx/96.,qz/96.)*.65+valueNoise(seed+7,qx/31.,qz/31.)*.25+valueNoise(seed+19,qy/48.,qx/180.)*.1;
        return biomes.get(Math.min(biomes.size()-1,(int)(Math.max(0,Math.min(.999999,(t+1)/2))*biomes.size())));
    }
    /** Exact native LINEAR random-spread coordinates, with a local 48-bit LCG and no per-sample objects. */
    static long candidate(long seed,int spacing,int separation,int salt,int gridX,int gridZ){
        long state=((seed+gridX*341873128712L+gridZ*132897987541L+salt)^0x5deece66dL)&0xffffffffffffL;
        long step=bounded(state,spacing-separation);int x=gridX*spacing+(int)(step&255);
        step=bounded(step>>>8,spacing-separation);int z=gridZ*spacing+(int)(step&255);
        return (x&0xffffffffL)|((z&0xffffffffL)<<32);
    }
    private static long bounded(long state,int bound){
        int bits,value;
        do{state=(state*0x5deece66dL+11)&0xffffffffffffL;bits=(int)(state>>>17);
            value=(bound&(bound-1))==0?(int)((bound*(long)bits)>>31):bits%bound;
        }while((bound&(bound-1))!=0&&bits-value+(bound-1)<0);
        return (state<<8)|value;
    }
    private static double valueNoise(long seed,double x,double z) {
        int a=(int)Math.floor(x),b=(int)Math.floor(z);double u=x-a,v=z-b;u=u*u*u*(u*(u*6-15)+10);v=v*v*v*(v*(v*6-15)+10);
        double lo=hash(seed,a,b)*(1-u)+hash(seed,a+1,b)*u,hi=hash(seed,a,b+1)*(1-u)+hash(seed,a+1,b+1)*u;return lo*(1-v)+hi*v;
    }
    private static double hash(long s,int x,int z){long n=s+x*0x9e3779b97f4a7c15L+z*0xc2b2ae3d27d4eb4fL;n=(n^(n>>>30))*0xbf58476d1ce4e5b9L;n=(n^(n>>>27))*0x94d049bb133111ebL;return ((n^(n>>>31))>>>11)*0x1.0p-52-1;}
}
