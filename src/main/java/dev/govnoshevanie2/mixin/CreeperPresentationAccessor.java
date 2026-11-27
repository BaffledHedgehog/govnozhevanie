package dev.govnoshevanie2.mixin;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.monster.Creeper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Creeper.class)
public interface CreeperPresentationAccessor {
    @Accessor("DATA_SWELL_DIR")
    static EntityDataAccessor<Integer> govnoshevanie2$swellDir() { throw new AssertionError(); }

    @Accessor("DATA_IS_POWERED")
    static EntityDataAccessor<Boolean> govnoshevanie2$powered() { throw new AssertionError(); }

    @Accessor("DATA_IS_IGNITED")
    static EntityDataAccessor<Boolean> govnoshevanie2$ignited() { throw new AssertionError(); }
}
