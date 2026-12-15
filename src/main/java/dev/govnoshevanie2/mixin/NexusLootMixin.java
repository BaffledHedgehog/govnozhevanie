package dev.govnoshevanie2.mixin;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.govnoshevanie2.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
public final class NexusLootMixin {
    @Mixin(RandomizableContainerBlockEntity.class) public static abstract class Containers {
        @ModifyReturnValue(method="getLootTable",at=@At("RETURN"))
        private ResourceKey<LootTable> nexus$loot(ResourceKey<LootTable> original){
            var self=(RandomizableContainerBlockEntity)(Object)this;
            if(original==null||!original.identifier().getNamespace().equals("minecraft")||!(self.getLevel() instanceof ServerLevel level)||NexusWorlds.profile(level)==null)return original;
            var table=NexusLoot.table(level,self.getBlockPos(),false);return table==null?original:table;
        }
    }
    @Mixin(net.minecraft.world.entity.Mob.class) public static abstract class Entities {
        @ModifyReturnValue(method="getLootTable",at=@At("RETURN"))
        private java.util.Optional<ResourceKey<LootTable>> nexus$loot(java.util.Optional<ResourceKey<LootTable>> original){
            var self=(LivingEntity)(Object)this;
            if(original.isEmpty()||!original.get().identifier().getNamespace().equals("minecraft")||!(self.level() instanceof ServerLevel level)||NexusWorlds.profile(level)==null)return original;
            return java.util.Optional.ofNullable(NexusLoot.table(level,self.blockPosition(),true)).or(()->original);
        }
    }
}
