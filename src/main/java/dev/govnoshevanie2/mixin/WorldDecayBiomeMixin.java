package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.WorldDecayBiomeSeed;
import dev.govnoshevanie2.WorldDecayRules;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.levelgen.RandomState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Per-resolver immutable seed, with identical coordinate mapping for generation and biome locators. */
public final class WorldDecayBiomeMixin {
    @Mixin(Climate.Sampler.class)
    public static abstract class SamplerSeed implements WorldDecayBiomeSeed {
        @Unique private long gv2$seed;
        @Unique private boolean gv2$seedInitialized;
        public void gv2$biomeSeed(long seed) {
            if(gv2$seedInitialized)throw new IllegalStateException("Climate seed already initialized");
            gv2$seed=seed;gv2$seedInitialized=true;
        }
        public long gv2$biomeSeed(){return gv2$seed;}
        public boolean gv2$hasBiomeSeed(){return gv2$seedInitialized;}
    }
    @Mixin(RandomState.class)
    public static abstract class RandomSeed {
        @Shadow public abstract long seed();
        @Inject(method="createClimateSampler",at=@At("RETURN"))
        private void gv2$capture(CallbackInfoReturnable<Climate.Sampler> cir) {
            ((WorldDecayBiomeSeed)(Object)cir.getReturnValue()).gv2$biomeSeed(seed());
        }
    }
    @Mixin(MultiNoiseBiomeSource.class)
    public static abstract class OverworldSource {
        @Shadow public abstract boolean stable(net.minecraft.resources.ResourceKey<MultiNoiseBiomeSourceParameterList> preset);
        @Shadow public abstract BiomeResolver createResolver(Climate.Sampler sampler);
        @Unique private boolean gv2$enabled(Climate.Sampler sampler) {
            return stable(MultiNoiseBiomeSourceParameterLists.OVERWORLD)
                    && ((WorldDecayBiomeSeed)(Object)sampler).gv2$hasBiomeSeed();
        }
        @Inject(method="createResolver",at=@At("RETURN"),cancellable=true)
        private void gv2$resolver(Climate.Sampler sampler,CallbackInfoReturnable<BiomeResolver> cir) {
            if(!gv2$enabled(sampler))return;
            long seed=((WorldDecayBiomeSeed)(Object)sampler).gv2$biomeSeed();
            BiomeResolver nativeResolver=cir.getReturnValue();
            cir.setReturnValue((x,y,z)->{
                double bx=x*4.0,bz=z*4.0;
                int wx=(int)Math.round((bx+WorldDecayRules.biomeWarp(seed,bx,bz,true))/4);
                int wz=(int)Math.round((bz+WorldDecayRules.biomeWarp(seed,bx,bz,false))/4);
                return nativeResolver.getNoiseBiome(wx,y,wz);
            });
        }
        @Inject(method="createResolverForChunk",at=@At("HEAD"),cancellable=true)
        private void gv2$chunk(Climate.Sampler sampler,int x,int y,int z,int width,int height,int depth,CallbackInfoReturnable<BiomeResolver> cir) {
            // Native precomputed climate buffers cover only the unwarped chunk footprint.
            // The bound sampler retains its native thread-local density caches instead.
            if(gv2$enabled(sampler))cir.setReturnValue(createResolver(sampler));
        }
    }
}
