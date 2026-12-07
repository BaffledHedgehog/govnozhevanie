package dev.govnoshevanie2.mixin;

import net.minecraft.world.entity.monster.warden.AngerManagement;
import net.minecraft.world.entity.monster.warden.Warden;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Warden.class)
public interface WardenAngerAccessor {
    @Accessor("angerManagement")
    void gv2$setAngerManagement(AngerManagement angerManagement);

    @Invoker("syncClientAngerLevel")
    void gv2$syncClientAngerLevel();
}
