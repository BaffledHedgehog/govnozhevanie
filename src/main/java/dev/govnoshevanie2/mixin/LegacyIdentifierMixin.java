package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.LegacyNamespace;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Identifier.CODEC uses parse: this covers old saved block states and item stacks. */
@Mixin(Identifier.class)
public abstract class LegacyIdentifierMixin {
    @ModifyVariable(method = {
            "parse(Ljava/lang/String;)Lnet/minecraft/resources/Identifier;",
            "tryParse(Ljava/lang/String;)Lnet/minecraft/resources/Identifier;"
    }, at = @At("HEAD"), argsOnly = true)
    private static String govnoshevanie2LegacyId(String id) { return LegacyNamespace.upgrade(id); }
}
