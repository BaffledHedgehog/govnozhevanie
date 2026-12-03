package dev.govnoshevanie2.mixin;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import dev.govnoshevanie2.AdvancedArmor;
import net.minecraft.core.Holder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.*;
import java.util.List;
import java.util.stream.Stream;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
@Mixin(EnchantmentHelper.class)
abstract class AdvancedArmorEnchantmentMixin {
    @Unique private static final ScopedValue<Boolean> gv2$advanced=ScopedValue.newInstance();
    @WrapMethod(method="getAvailableEnchantmentResults")
    private static List<EnchantmentInstance> gv2$context(int power,ItemStack stack,Stream<Holder<Enchantment>> pool,Operation<List<EnchantmentInstance>> original){
        return AdvancedArmor.isPiece(stack)?ScopedValue.where(gv2$advanced,Boolean.TRUE).call(()->original.call(power,stack,pool)):original.call(power,stack,pool);
    }
    @WrapOperation(method="lambda$getAvailableEnchantmentResults$1",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/enchantment/Enchantment;getMaxLevel()I"))
    private static int gv2$advancedLimit(Enchantment enchantment,Operation<Integer> original){return gv2$advanced.isBound()?Math.multiplyExact(original.call(enchantment),2):original.call(enchantment);}
}
