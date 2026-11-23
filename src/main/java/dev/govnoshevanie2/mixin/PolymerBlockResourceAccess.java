package dev.govnoshevanie2.mixin;

import eu.pb4.polymer.blocks.api.BlockModelType;
import eu.pb4.polymer.blocks.api.BlockResourceCreator;
import eu.pb4.polymer.blocks.api.PolymerBlockResourceUtils;
import java.util.List;
import java.util.Map;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Startup-only access to Polymer's shared palette; no second allocator or reflection. */
@Mixin(PolymerBlockResourceUtils.class)
public interface PolymerBlockResourceAccess {
    @Accessor("CREATOR")
    static BlockResourceCreator govnoshevanie2$creator() { throw new AssertionError(); }

    @Mixin(BlockResourceCreator.class)
    interface States {
        @Accessor("states") Map<BlockModelType, List<BlockState>> govnoshevanie2$available();
    }
}
