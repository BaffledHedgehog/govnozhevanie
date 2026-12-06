package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.component.CustomModelData;
import java.util.List;

/** Native hurt/death timing for articulated display meshes, without changing their lighting. */
final class MobHurtOverlay {
    private static final CustomModelData HURT = new CustomModelData(List.of(),List.of(true),List.of(),List.of());
    private boolean applied;

    void update(LivingEntity owner,ItemDisplayElement[] parts){
        boolean hurt=owner.hurtTime>0||owner.deathTime>0;
        if(hurt==applied)return;
        applied=hurt;
        for(var part:parts){
            var stack=part.getItem().copy();
            if(hurt)stack.set(DataComponents.CUSTOM_MODEL_DATA,HURT);
            else stack.remove(DataComponents.CUSTOM_MODEL_DATA);
            part.setItem(stack);
        }
    }
}
