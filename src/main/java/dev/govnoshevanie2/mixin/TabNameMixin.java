package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.govnoshevanie2.TabStats;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerPlayer.class)
abstract class TabNameMixin {
    @ModifyReturnValue(method="getTabListDisplayName",at=@At("RETURN"))
    private Component gv2$dimensionNameColor(Component original){
        return TabStats.playerName((ServerPlayer)(Object)this,original);
    }
}
