package dev.govnoshevanie2.coppershockprobe.mixin;

import dev.govnoshevanie2.MapSurfaceStorageReadGate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

@Mixin(SimpleRegionStorage.class)
abstract class MapSurfaceStorageReadGateMixin {
    @Inject(method = "read", at = @At("HEAD"), cancellable = true)
    private void gv2$holdConfiguredRead(ChunkPos position,
            CallbackInfoReturnable<CompletableFuture<Optional<CompoundTag>>> cir) {
        MapSurfaceStorageReadGate.intercept((SimpleRegionStorage) (Object) this, position, cir);
    }
}
