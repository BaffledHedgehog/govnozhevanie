package dev.govnoshevanie2.probe;

import dev.govnoshevanie2.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.function.Supplier;

/** Supplies a lexical acquisition context without opening a native dimension. */
public final class NexusRelicExamplesContext {
    @Mixin(targets="dev.govnoshevanie2.NexusCompiler")
    public interface CompilerBatch {@Accessor("batch") NexusRegistries.Batch gv2$batch();}
    @Mixin(NexusWorlds.class)
    public static abstract class ProfileContext {
        @Inject(method="profile",at=@At("HEAD"),cancellable=true)
        private static void gv2$sampleProfile(ServerLevel level,CallbackInfoReturnable<NexusProfile> cir) {
            var context=NexusRelicExamplesProbe.CONTEXT;
            if(context.isBound()&&context.get().level()==level)cir.setReturnValue(context.get().profile());
        }
    }
    @Mixin(NexusEnchantmentDiscovery.class)
    public static abstract class AcquisitionContext {
        @Inject(method="in",at=@At("HEAD"),cancellable=true)
        private static void gv2$sampleOrigin(Level level,Supplier<?> action,CallbackInfoReturnable<Object> cir) {
            var context=NexusRelicExamplesProbe.CONTEXT;
            if(context.isBound()&&context.get().level()==level)
                cir.setReturnValue(NexusRelicExamplesProbe.inSampleDimension(level,action));
        }
    }
}
