package dev.govnoshevanie2;

import com.mojang.serialization.*;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.rule.*;
import java.util.List;

/** Tilted geology inside the native material pass, without block scans. */
public record NexusStrataRule(int version,long seed,double tiltX,double tiltZ,int width,List<BlockState> palette) implements MaterialRule {
    public NexusStrataRule{palette=List.copyOf(palette);if(version<1||version>2||width<3||palette.isEmpty()||palette.size()>100)throw new IllegalArgumentException("Invalid strata palette");}
    public NexusStrataRule(long seed,double tiltX,double tiltZ,int width,List<BlockState> palette){this(1,seed,tiltX,tiltZ,width,palette);}
    public static final MapCodec<NexusStrataRule> CODEC=RecordCodecBuilder.mapCodec(i->i.group(
        Codec.intRange(1,2).optionalFieldOf("version",1).forGetter(NexusStrataRule::version),
        Codec.LONG.fieldOf("seed").forGetter(NexusStrataRule::seed),
        Codec.doubleRange(-.5,.5).fieldOf("tilt_x").forGetter(NexusStrataRule::tiltX),
        Codec.doubleRange(-.5,.5).fieldOf("tilt_z").forGetter(NexusStrataRule::tiltZ),
        Codec.intRange(3,96).fieldOf("width").forGetter(NexusStrataRule::width),
        BlockState.CODEC.listOf().fieldOf("palette").forGetter(NexusStrataRule::palette)
    ).apply(i,NexusStrataRule::new));
    @Override public RuleEvaluator compile(MaterialRuleContext context){return (x,y,z)->{
        if(version>=2)return palette.get(NexusGeologyRules.index(seed,width,palette.size(),x,y,z));
        double p=(seed>>>11)*0x1.0p-53*Math.PI*2;
        double coordinate=y+x*tiltX+z*tiltZ+7*Math.sin(x/173.+p)*Math.cos(z/211.);
        int band=(int)Math.floor(coordinate/width);
        return palette.get((int)Math.floorMod(NexusTerrainRules.mix(seed+band),palette.size()));
    };}
    @Override public MapCodec<? extends MaterialRule> codec(){return CODEC;}
}
