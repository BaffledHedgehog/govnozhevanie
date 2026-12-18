package dev.govnoshevanie2.lssprobe.mixin;

import dev.govnoshevanie2.LssAsyncColumns;
import java.util.concurrent.ThreadPoolExecutor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LssAsyncColumns.class)
public interface LssProbeQueueAccess {
    @Accessor("executor") ThreadPoolExecutor gv2$executor();
    @Invoker("disable") void gv2$disable(Throwable error);
}
