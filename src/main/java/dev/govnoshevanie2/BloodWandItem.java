package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.IdentityHashMap;

public final class BloodWandItem extends SimplePolymerItem {
    private static final IdentityHashMap<ServerLevel,ArrayList<CrimsonCircle>> CIRCLES=new IdentityHashMap<>();
    private static final IdentityHashMap<ServerPlayer, Double> LINE_ANGLES = new IdentityHashMap<>();
    public BloodWandItem(Properties properties){
        super(properties.component(net.minecraft.core.component.DataComponents.CONSUMABLE,
                net.minecraft.world.item.component.Consumable.builder().consumeSeconds(3600)
                        .animation(ItemUseAnimation.BOW).sound(net.minecraft.core.Holder.direct(net.minecraft.sounds.SoundEvents.EMPTY))
                        .hasConsumeParticles(false).build()),Items.AMETHYST_SHARD,true);
    }
    public static void initialize(){
        ServerTickEvents.END_LEVEL_TICK.register(level->{
            var circles=CIRCLES.get(level);if(circles==null)return;
            for(int i=circles.size()-1;i>=0;i--)if(circles.get(i).tick())circles.remove(i).close();
            if(circles.isEmpty())CIRCLES.remove(level);
        });
        ServerLevelEvents.UNLOAD.register((server,level)->{var circles=CIRCLES.remove(level);if(circles!=null)circles.forEach(CrimsonCircle::close);});
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->LINE_ANGLES.remove(handler.player));
    }
    @Override public InteractionResult use(Level level,Player player,InteractionHand hand){return ItemUtils.startUsingInstantly(level,player,hand);}
    @Override public int getUseDuration(ItemStack stack,LivingEntity entity){return 72000;}
    @Override public ItemUseAnimation getUseAnimation(ItemStack stack){return ItemUseAnimation.BOW;}
    @Override public ItemStack finishUsingItem(ItemStack stack,Level level,LivingEntity entity){return stack;}
    @Override public boolean releaseUsing(ItemStack stack,Level level,LivingEntity entity,int remaining){
        if(entity instanceof ServerPlayer player)LINE_ANGLES.remove(player);
        return super.releaseUsing(stack,level,entity,remaining);
    }
    @Override public void onUseTick(Level level,LivingEntity entity,ItemStack stack,int remaining){
        if(!(entity instanceof ServerPlayer player))return;
        int elapsed=getUseDuration(stack,entity)-remaining;
        int circleInLine = circleInLine(elapsed);
        if(circleInLine<0)return;
        ServerLevel serverLevel = player.level();
        var aim=LoadedRay.aim(player);LivingEntity target=null;double best=25;
        for(var candidate:serverLevel.getEntities(player,new AABB(aim,aim).inflate(5),
                e->CrimsonCircle.isCombatTarget(e)&&e.isAlive()&&!e.isSpectator())){
            LivingEntity mob=(LivingEntity)candidate;
            var box=mob.getBoundingBox();
            double dx=Math.max(box.minX-aim.x,Math.max(0,aim.x-box.maxX));
            double dy=Math.max(box.minY-aim.y,Math.max(0,aim.y-box.maxY));
            double dz=Math.max(box.minZ-aim.z,Math.max(0,aim.z-box.maxZ));
            double distance=dx*dx+dy*dy+dz*dz;
            if(distance<=best){best=distance;target=mob;}
        }
        Vec3 center;
        if (target != null) {
            center = target.position();
        } else {
            center = AttackSurface.find(serverLevel, aim);
            if (center == null) return;
        }
        double angle;
        if (circleInLine == 0) {
            angle = level.getRandom().nextDouble() * Math.PI * 2;
            LINE_ANGLES.put(player, angle);
        } else {
            angle = LINE_ANGLES.getOrDefault(player, 0.0);
        }
        var source=damageSource(player,stack);
        int power=enchantment(stack,player,Enchantments.POWER),flame=enchantment(stack,player,Enchantments.FLAME),kb=enchantment(stack,player,Enchantments.KNOCKBACK);
        int offset = circleInLine - 1;
        var at=center.add(Math.cos(angle)*offset*3,0,Math.sin(angle)*offset*3);
        var surface=AttackSurface.find(serverLevel,at);
        if(surface==null||(target!=null&&(surface.y<target.getY()-5||surface.y>target.getY()+.5)))
            surface=at.add(0,.0001,0);
        CIRCLES.computeIfAbsent(player.level(),ignored->new ArrayList<>()).add(new CrimsonCircle(player,surface,2,source,7+power,flame>0,kb));
        stack.hurtAndBreak(1,player,player.getUsedItemHand()==InteractionHand.MAIN_HAND?EquipmentSlot.MAINHAND:EquipmentSlot.OFFHAND);
    }
    static int circleInLine(int elapsed){return elapsed<20||(elapsed-20)%2!=0?-1:((elapsed-20)/2)%3;}
    static int enchantment(ItemStack stack,ServerPlayer player,ResourceKey<net.minecraft.world.item.enchantment.Enchantment> key){
        return EnchantmentHelper.getItemEnchantmentLevel(player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key),stack);
    }
    static DamageSource damageSource(ServerPlayer player,ItemStack wand){return new WandDamage(player,wand.copy());}
    public static float incomingMultiplier(LivingEntity entity){
        if(!(entity instanceof ServerPlayer player)||!player.isUsingItem()||!player.getUseItem().is(Content.BLOOD_WAND))return 1;
        return Math.max(1,5-.5f*enchantment(player.getUseItem(),player,Enchantments.EFFICIENCY));
    }
    public static int lootLevel(net.minecraft.core.Holder<net.minecraft.world.item.enchantment.Enchantment> enchantment,
            LivingEntity attacker,net.minecraft.world.level.storage.loot.LootContext context,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<Integer> original){
        var source=context.getOptional(net.minecraft.world.level.storage.loot.parameters.LootContextParams.DAMAGE_SOURCE);
        return source instanceof WandDamage captured?EnchantmentHelper.getItemEnchantmentLevel(enchantment,captured.wand)
                :original.call(enchantment,attacker);
    }
    private static final class WandDamage extends DamageSource {
        private final ItemStack wand;
        WandDamage(ServerPlayer player,ItemStack wand){
            super(player.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(ResourceKey.create(Registries.DAMAGE_TYPE,Govnoshevanie2.id("crimson_blood_arrow"))),player,player);
            this.wand=wand;
        }
        @Override public ItemStack getWeaponItem(){return wand;}
    }
}
