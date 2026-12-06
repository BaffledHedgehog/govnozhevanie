package dev.govnoshevanie2.probe.mixin;

import dev.govnoshevanie2.WorldDecay;
import dev.govnoshevanie2.WorldDecayProbe;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(Level.class)
abstract class WorldDecayMigrationProbeMixin {
    @Inject(method="setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",at=@At("HEAD"))
    private void gv2$reentrant(CallbackInfoReturnable<Boolean> ci){
        if(WorldDecay.MIGRATING.isBound() && WorldDecay.MIGRATING.get())WorldDecayProbe.reenterMigration();
    }
    @Pseudo
    @Mixin(targets="com.github.quiltservertools.ledger.listeners.BlockEventListenerKt",remap=false)
    static abstract class Ledger {
        @Inject(method="onBlockChange",at=@At("TAIL"),remap=false)
        private static void gv2$record(CallbackInfo ci){
            if(WorldDecay.MIGRATING.isBound() && WorldDecay.MIGRATING.get())WorldDecayProbe.migrationLogs++;
            else WorldDecayProbe.normalLogs++;
        }
    }
}
