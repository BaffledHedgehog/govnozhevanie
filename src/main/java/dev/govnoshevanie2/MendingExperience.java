package dev.govnoshevanie2;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/** Native level-scaled repair effect; a saved half-durability credit preserves small orbs. */
public final class MendingExperience {
    private static final String CREDIT="gv2_mending_xp_credit";
    private MendingExperience(){}
    public static int repair(ServerPlayer player,int xp){
        for(int attempts=0;xp>0&&attempts<64;attempts++){
            var selected=EnchantmentHelper.getRandomItemWith(EnchantmentEffectComponents.REPAIR_WITH_XP,player,
                    stack -> stack.isDamaged() && !ArtifactItems.isArtifact(stack));
            if(selected.isEmpty())return xp;
            var stack=selected.get().itemStack();
            int rate=EnchantmentHelper.modifyDurabilityToRepairFromXp(player.level(),stack,2);
            if(rate<=0)return xp;
            int credit=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getInt(CREDIT).orElse(0)==1?1:0;
            long available=(long)xp*rate+credit,needed=(long)stack.getDamageValue()*2;
            int repair=(int)Math.min(stack.getDamageValue(),available/2);
            stack.setDamageValue(stack.getDamageValue()-repair);
            if(available<needed){
                int remainder=(int)(available&1);
                CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->{if(remainder==0)tag.remove(CREDIT);else tag.putInt(CREDIT,remainder);});
                return 0;
            }
            CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->tag.remove(CREDIT));
            xp-=(int)((needed-credit+rate-1)/rate);
        }
        return xp;
    }
}
