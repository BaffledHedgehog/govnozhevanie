package dev.govnoshevanie2;

import dev.govnoshevanie2.coppershockprobe.mixin.MapSurfaceStorageReadInvoker;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** One-read asynchronous gate for the isolated map scanner fixture. */
public final class MapSurfaceStorageReadGate {
    private static long target = Long.MIN_VALUE;
    private static Read pending;

    private record Read(SimpleRegionStorage storage, ChunkPos position,
                        CompletableFuture<Optional<CompoundTag>> future) {}

    private MapSurfaceStorageReadGate() {}

    public static synchronized void hold(long chunkKey) {
        if (pending != null) throw new IllegalStateException("map cache read gate already holds a read");
        target = chunkKey;
    }

    public static synchronized boolean isHolding() { return pending != null; }

    public static synchronized void intercept(SimpleRegionStorage storage, ChunkPos position,
                                       CallbackInfoReturnable<CompletableFuture<Optional<CompoundTag>>> cir) {
        if (pending != null || position.pack() != target) return;
        var future = new CompletableFuture<Optional<CompoundTag>>();
        pending = new Read(storage, position, future);
        target = Long.MIN_VALUE;
        cir.setReturnValue(future);
    }

    public static void release() {
        Read read;
        synchronized (MapSurfaceStorageReadGate.class) {
            read = pending;
            pending = null;
        }
        if (read == null) throw new IllegalStateException("map cache read gate has no held read");
        ((MapSurfaceStorageReadInvoker) (Object) read.storage).gv2$read(read.position)
                .whenComplete((value, failure) -> {
                    if (failure != null) read.future.completeExceptionally(failure);
                    else read.future.complete(value);
                });
    }
}
