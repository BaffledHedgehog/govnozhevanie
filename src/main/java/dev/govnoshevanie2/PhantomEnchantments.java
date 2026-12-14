package dev.govnoshevanie2;

import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;

final class PhantomEnchantments {
    private PhantomEnchantments(){}
    static int duration(ServerPlayer player,int base){
        var efficiency=player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.EFFICIENCY);
        int level=EnchantmentHelper.getItemEnchantmentLevel(efficiency,player.getMainHandItem());
        // Match a wooden pickaxe's native base speed 2 and Efficiency's n²+1.
        double bonus=level>0?(double)level*level+1:0;
        return Math.max(1,(int)Math.ceil(base/(1+bonus/2)));
    }
    static int dropCount(ServerPlayer player){
        var fortune=player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.FORTUNE);
        int level=EnchantmentHelper.getItemEnchantmentLevel(fortune,player.getMainHandItem());
        // Native Fortune ore distribution. Silk Touch intentionally changes no drop.
        return level<=0?1:Math.max(1,player.getRandom().nextInt(level+2));
    }
    static boolean drop(ServerPlayer player,net.minecraft.world.phys.Vec3 at,ItemStack template){
        return drop(player,template,stack->{
            var entity=new net.minecraft.world.entity.item.ItemEntity(player.level(),at.x,at.y,at.z,stack);
            entity.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            entity.setDefaultPickUpDelay();
            return entity;
        });
    }
    static boolean dropThrownBy(ServerPlayer miner,ServerPlayer thrower,ItemStack template){
        return drop(miner,template,stack->thrower.createItemStackToDrop(stack,false,false));
    }
    private static boolean drop(ServerPlayer player,ItemStack template,
                               java.util.function.Function<ItemStack,net.minecraft.world.entity.item.ItemEntity> create){
        int remaining=dropCount(player);
        var added=new java.util.ArrayList<net.minecraft.world.entity.item.ItemEntity>();
        while(remaining>0){
            int count=Math.min(remaining,template.getMaxStackSize());
            var entity=create.apply(template.copyWithCount(count));
            if(entity==null){added.forEach(net.minecraft.world.entity.Entity::discard);return false;}
            if(!player.level().addFreshEntity(entity)){added.forEach(net.minecraft.world.entity.Entity::discard);return false;}
            added.add(entity);remaining-=count;
        }
        return true;
    }
}
