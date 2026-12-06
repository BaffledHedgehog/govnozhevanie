package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.*;
import net.minecraft.world.Container;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.parameters.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;

public final class WorldDecayLootMixin {
    @Mixin(LootTable.class)
    public static abstract class Table {
        @WrapMethod(method="fill")
        private void gv2$bonus(Container container,LootParams params,long seed,Operation<Void> original){
            var origin=params.contextMap().get(LootContextParams.ORIGIN);
            int bonus=origin!=null && WorldDecay.applies(params.getLevel())
                    ?WorldDecayRules.bonusLootRolls(WorldDecay.distance(params.getLevel(),origin.x,origin.z)):0;
            ScopedValue.where(WorldDecayLoot.BONUS,bonus).run(()->original.call(container,params,seed));
        }
        @WrapMethod(method="getRandomItemsRaw(Lnet/minecraft/world/level/storage/loot/LootContext;Ljava/util/function/Consumer;)V")
        private void gv2$nested(LootContext context,java.util.function.Consumer<net.minecraft.world.item.ItemStack> consumer,Operation<Void> original){
            int depth=WorldDecayLoot.TABLE_DEPTH.isBound()?WorldDecayLoot.TABLE_DEPTH.get():0;
            ScopedValue.where(WorldDecayLoot.TABLE_DEPTH,depth+1).run(()->original.call(context,consumer));
        }
    }
    @Mixin(LootPool.class)
    public static abstract class Pool {
        @ModifyExpressionValue(method="addRandomItems",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/storage/loot/providers/number/ints/ContextIntProvider;getInt(Lnet/minecraft/world/level/storage/loot/LootContext;)I"))
        private int gv2$rolls(int rolls){return Math.addExact(rolls,WorldDecayLoot.bonus());}
    }
}
