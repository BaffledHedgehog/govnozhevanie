package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.ArtifactUtility;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.RandomizableContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Native touch points for artifact pickup, crops, animal recovery, loot and restocks. */
public final class ArtifactUtilityMixins {
    private ArtifactUtilityMixins() {}

    @Mixin(ServerPlayer.class)
    public static abstract class PlayerTick {
        @Inject(method="doTick", at=@At("TAIL"))
        private void gv2$utilityPickup(CallbackInfo ci) { ArtifactUtility.tick((ServerPlayer)(Object)this); }
    }

    @Mixin(RandomizableContainer.class)
    public interface ContainerOpen {
        @WrapMethod(method="unpackLootTable")
        private void gv2$chestLoot(Player player, Operation<Void> original) {
            var previous=ArtifactUtility.beginContainerOpen(player);
            try { original.call(player); }
            finally { ArtifactUtility.endContainerOpen(previous); }
        }
    }

    @Mixin(LootPool.class)
    public static abstract class ChestRolls {
        @WrapOperation(method="addRandomItems", at=@At(value="INVOKE", target="Lnet/minecraft/world/level/storage/loot/providers/number/ints/ContextIntProvider;getInt(Lnet/minecraft/world/level/storage/loot/LootContext;)I"))
        private int gv2$additionalRolls(net.minecraft.world.level.storage.loot.providers.number.ints.ContextIntProvider provider,
                LootContext context, Operation<Integer> original) {
            return ArtifactUtility.addChestRolls(context,original.call(provider,context));
        }
    }

    @Mixin(CropBlock.class)
    public static abstract class CropGrowth {
        @WrapOperation(method="randomTick", at=@At(value="INVOKE", target="Lnet/minecraft/util/RandomSource;nextInt(I)I"))
        private int gv2$cropChance(net.minecraft.util.RandomSource random,int chance,Operation<Integer> original,
                @Local(argsOnly=true) ServerLevel level,@Local(argsOnly=true) net.minecraft.core.BlockPos pos) {
            return ArtifactUtility.cropRoll(original.call(random,chance),chance,level,pos,random);
        }
    }

    @Mixin(AgeableMob.class)
    public static abstract class AnimalCooldown {
        @Inject(method="aiStep", at=@At("TAIL"))
        private void gv2$breedRecovery(CallbackInfo ci) {
            var self=(AgeableMob)(Object)this;
            if(!(self instanceof Animal animal) || animal.level().isClientSide() || animal.getAge()<=0) return;
            var level=(ServerLevel)animal.level();
            int age=ArtifactUtility.acceleratedAge(animal.getAge(),ArtifactUtility.nearbyValue(level,animal.position(),"animal_breeding_recovery"),animal.getRandom());
            if(age!=animal.getAge())animal.setAge(age);
        }
    }

    @Mixin(Villager.class)
    public static abstract class RestockTiming {
        @ModifyConstant(method="shouldRestock", constant=@Constant(longValue=12000L))
        private long gv2$restockInterval(long interval) {
            var villager=(Villager)(Object)this;
            double speed=ArtifactUtility.nearbyValue((ServerLevel)villager.level(),villager.position(),"villager_restock");
            return (long)Math.max(1,interval/(1+speed));
        }
        @ModifyConstant(method="allowedToRestock", constant=@Constant(longValue=2400L))
        private long gv2$restockSpacing(long interval) {
            var villager=(Villager)(Object)this;
            double speed=ArtifactUtility.nearbyValue((ServerLevel)villager.level(),villager.position(),"villager_restock");
            return (long)Math.max(1,interval/(1+speed));
        }
    }
}
