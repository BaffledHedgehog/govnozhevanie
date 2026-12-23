package dev.govnoshevanie2;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantment;

/** Native extra shots carry their own cooldown exception; their ordinary primary does not. */
public final class ArtifactExtraProjectiles {
    public static final String TAG="govnoshevanie2_extra_projectile";
    private static final ThreadLocal<Draw> DRAW=new ThreadLocal<>();
    private static final class Draw {boolean generated;int extras;}
    private ArtifactExtraProjectiles(){}

    public static List<ItemStack> drawing(Supplier<List<ItemStack>> action){
        var previous=DRAW.get();var draw=new Draw();DRAW.set(draw);
        try{
            var ammunition=action.get();
            if(draw.extras<=0)return ammunition;
            var marked=new ArrayList<ItemStack>(ammunition);
            for(int index=1;index<marked.size()&&index<=draw.extras;index++){
                var copy=marked.get(index).copy();
                CustomData.update(DataComponents.CUSTOM_DATA,copy,data->data.putBoolean(TAG,true));
                marked.set(index,copy);
            }
            return marked;
        }finally{if(previous==null)DRAW.remove();else DRAW.set(previous);}
    }
    public static void generatedCount(Holder<Enchantment> enchantment,float before,float after){
        var draw=DRAW.get();if(draw==null||before==after||after<=1)return;
        enchantment.unwrapKey().ifPresent(key->{var id=key.identifier();
            if(id.getNamespace().equals(Govnoshevanie2.ID)&&id.getPath().startsWith("nexus/"))draw.generated=true;
        });
    }
    public static void count(int count,boolean artifactProc){
        var draw=DRAW.get();if(draw!=null&&(artifactProc||draw.generated))draw.extras=Math.max(0,count-1);
    }
    public static boolean markedAmmunition(ItemStack ammunition){
        return ammunition.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getBoolean(TAG).orElse(false);
    }
    /** A recovered arrow must never carry a reusable damage-cooldown exception. */
    public static ItemStack cleanAmmunition(ItemStack ammunition){
        if(!markedAmmunition(ammunition))return ammunition;
        var copy=ammunition.copy();var data=copy.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();data.remove(TAG);
        if(data.isEmpty())copy.remove(DataComponents.CUSTOM_DATA);else copy.set(DataComponents.CUSTOM_DATA,CustomData.of(data));
        return copy;
    }
    public static boolean bypassesCooldown(DamageSource source){
        return source.getDirectEntity() instanceof Projectile projectile&&projectile.entityTags().contains(TAG);
    }
}
