package dev.govnoshevanie2.mixin;
import net.minecraft.world.ticks.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import java.util.Queue;
@Mixin(LevelTicks.class)
public interface PistonLevelTicksAccess<T> {
    @Accessor("toRunThisTick") Queue<ScheduledTick<T>> gv2$toRun();
}
