package dev.govnoshevanie2.coppershockprobe.mixin;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

@Mixin(SimpleRegionStorage.class)
public interface MapSurfaceStorageReadInvoker {
    @Invoker("read") CompletableFuture<Optional<CompoundTag>> gv2$read(ChunkPos position);
}
