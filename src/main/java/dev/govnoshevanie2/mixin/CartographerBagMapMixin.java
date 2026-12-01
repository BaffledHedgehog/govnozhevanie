package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.CartographerBagItem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Reuse native map drawing, but never load/generate terrain for an inventory bag. */
@Mixin(MapItem.class)
abstract class CartographerBagMapMixin {
    @WrapOperation(method = "update", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getChunk(II)Lnet/minecraft/world/level/chunk/LevelChunk;"))
    private LevelChunk gv2$loadedBagTerrain(Level level, int x, int z, Operation<LevelChunk> original) {
        if ((Object) this instanceof CartographerBagItem && level instanceof ServerLevel serverLevel) {
            return serverLevel.getChunkSource().getChunkNow(x, z);
        }
        return original.call(level, x, z);
    }

    @WrapOperation(method = "update", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunk;isEmpty()Z"))
    private boolean gv2$skipUnloadedBagTerrain(LevelChunk chunk, Operation<Boolean> original) {
        // A missing loaded chunk follows the same native branch as an empty chunk.
        return chunk == null || original.call(chunk);
    }
}
