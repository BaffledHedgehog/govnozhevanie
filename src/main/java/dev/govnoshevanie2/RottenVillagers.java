package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.monster.zombie.ZombieVillager;
import net.minecraft.world.entity.npc.villager.Villager;

/** Vanilla village template inhabitants with persistent, idempotent attribute modifiers. */
public final class RottenVillagers {
    private static final AttachmentType<Boolean> MARKER=AttachmentRegistry.createPersistent(Govnoshevanie2.id("rotten_villager"),Codec.BOOL);
    private static final Identifier MODIFIER=Govnoshevanie2.id("rotten_villager");
    private RottenVillagers() {}
    public static boolean isRotten(Entity entity){return entity instanceof ZombieVillager && Boolean.TRUE.equals(((AttachmentTarget)entity).getAttached(MARKER));}
    public static void prepareSummon(CompoundTag data){
        var attachments=data.getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY);
        attachments.putBoolean(MARKER.identifier().toString(),true);data.put(AttachmentTarget.NBT_ATTACHMENT_KEY,attachments);
    }
    public static void initialize(){
        ServerEntityEvents.ENTITY_LOAD.register((entity,level)->{if(isRotten(entity))prepare((ZombieVillager)entity,false);});
    }
    private static void multiplier(ZombieVillager mob,net.minecraft.core.Holder<Attribute> attribute,double amount){
        var instance=mob.getAttribute(attribute);
        if(instance!=null && !instance.hasModifier(MODIFIER))instance.addPermanentModifier(new AttributeModifier(MODIFIER,amount,AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
    }
    public static void prepare(ZombieVillager mob,boolean heal){
        ((AttachmentTarget)mob).setAttached(MARKER,true);
        heal|=mob.getAttribute(Attributes.MAX_HEALTH).getBaseValue()!=150;
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(150);
        multiplier(mob,Attributes.MOVEMENT_SPEED,1);multiplier(mob,Attributes.ATTACK_DAMAGE,2);multiplier(mob,Attributes.JUMP_STRENGTH,2);
        var burning=mob.getAttribute(Attributes.BURNING_TIME);if(burning!=null)burning.setBaseValue(0);
        mob.clearFire();mob.setPersistenceRequired();if(heal)mob.setHealth(150);
        if(!mob.hasCustomName())mob.setCustomName(Component.translatable("entity.govnoshevanie2.rotten_villager"));
    }
    public static Entity replace(ServerLevelAccessor region,Entity entity){
        if(!(entity instanceof Villager) && !(entity instanceof ZombieVillager) || LostEngineer.isEngineer(entity) || isRotten(entity))return entity;
        var context=WorldDecay.context((LevelAccessor)region);
        if(!context.enabled() || !WorldDecayRules.zombieVillage(context.distance(entity.getX(),entity.getZ())))return entity;
        if(entity instanceof ZombieVillager old){prepare(old,true);return old;}
        var villager=(Villager)entity;
        var zombie=EntityTypes.ZOMBIE_VILLAGER.create(region.getLevel(),EntitySpawnReason.STRUCTURE);
        if(zombie==null)return entity;
        zombie.snapTo(entity.getX(),entity.getY(),entity.getZ(),entity.getYRot(),entity.getXRot());
        zombie.finalizeSpawn(region,region.getCurrentDifficultyAt(zombie.blockPosition()),EntitySpawnReason.STRUCTURE,null);
        zombie.setVillagerData(villager.getVillagerData());zombie.setBaby(villager.isBaby());
        if(entity.hasCustomName())zombie.setCustomName(entity.getCustomName());
        prepare(zombie,true);return zombie;
    }
}
