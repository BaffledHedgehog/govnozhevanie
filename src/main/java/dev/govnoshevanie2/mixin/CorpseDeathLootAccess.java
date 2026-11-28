package dev.govnoshevanie2.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LivingEntity.class)
public interface CorpseDeathLootAccess {
    @Invoker("dropAllDeathLoot") void gv2DropDeathLoot(ServerLevel level, DamageSource source);
}
