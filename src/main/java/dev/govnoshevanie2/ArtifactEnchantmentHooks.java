package dev.govnoshevanie2;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/** Ordinary runtime helpers, callable from transformed vanilla classes. */
public final class ArtifactEnchantmentHooks {
    private ArtifactEnchantmentHooks() {}
    public static ServerPlayer owner(Entity entity) {
        if(entity instanceof ServerPlayer player)return player;
        return entity instanceof Projectile projectile && projectile.getOwner() instanceof ServerPlayer player?player:null;
    }
    public static boolean proc(ServerPlayer player,String stat) {
        return player!=null && player.getRandom().nextDouble()<ArtifactPassives.probability(ArtifactPassives.value(player,stat));
    }
    public static ItemStack enchanted(ServerPlayer player,ItemStack original,ResourceKey<Enchantment> key) {
        ItemStack copy=original.copy();
        var enchantment=player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
        if(EnchantmentHelper.getItemEnchantmentLevel(enchantment,copy)<1)
            EnchantmentHelper.updateEnchantments(copy,values -> values.set(enchantment,1));
        return copy;
    }
}
