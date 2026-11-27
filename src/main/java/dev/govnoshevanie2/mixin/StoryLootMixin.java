package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.StoryLoot;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(RandomizableContainer.class)
public interface StoryLootMixin {
    @WrapMethod(method = "unpackLootTable")
    private void govnoshevanie2$journalBonus(Player player, Operation<Void> original) {
        var container = (RandomizableContainer) (Object) this;
        StoryLoot.beforeUnpack(container);
        original.call(player);
        StoryLoot.afterUnpack(container, player);
    }
}
