package dev.govnoshevanie2.endprobe.mixin;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import java.util.List;
@Mixin(EnderDragon.class)
public interface EndDragonContactAccess {
    @Invoker("knockBack") void gv2$knockBack(ServerLevel level, List<Entity> targets);
}
