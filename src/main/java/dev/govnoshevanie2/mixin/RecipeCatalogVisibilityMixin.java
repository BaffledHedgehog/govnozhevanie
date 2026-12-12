package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.RecipeCatalog;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.server.PlayerAdvancements;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import java.util.function.Predicate;

@Mixin(PlayerAdvancements.class)
abstract class RecipeCatalogVisibilityMixin {
    @ModifyArg(method = "updateTreeVisibility", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/server/advancements/AdvancementVisibilityEvaluator;evaluateVisibility(Lnet/minecraft/advancements/AdvancementNode;Ljava/util/function/Predicate;Lnet/minecraft/server/advancements/AdvancementVisibilityEvaluator$Output;)V"), index = 1)
    private Predicate<AdvancementNode> gv2$showAllRecipes(Predicate<AdvancementNode> completed) {
        // This predicate only controls inclusion in the packet, never criterion completion.
        return node -> RecipeCatalog.isCatalog(node) || completed.test(node);
    }
}
