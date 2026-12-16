package dev.govnoshevanie2.probe;

import java.util.List;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(EnchantmentMenu.class)
public interface NexusEnchantmentMenuProbeAccess {
    @Invoker("getEnchantmentList")
    List<EnchantmentInstance> nexus$offers(RegistryAccess registries, ItemStack item, int slot, int power);

    @Accessor("enchantmentSeed")
    DataSlot nexus$seed();
}
