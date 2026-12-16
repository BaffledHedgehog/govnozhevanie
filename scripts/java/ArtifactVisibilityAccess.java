package dev.govnoshevanie2.fixture;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.Visibility;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(PersistentEntitySectionManager.class)
public interface ArtifactVisibilityAccess {
    @Accessor("chunkVisibility") Long2ObjectMap<Visibility> gv2$visibility();
}
