package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.phys.Vec3;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Native enchantment helper checks for advanced armor's enchantment-only reduction. */
public final class AdvancedArmorEnchantResistanceProbe implements ModInitializer {
    private ServerLevel level; private ServerPlayer wearer, attacker; private boolean done, forced;private int ticks;
    private final List<String> checks=new ArrayList<>(), failures=new ArrayList<>();
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{
            level=server.overworld();
            long chunk=net.minecraft.world.level.ChunkPos.pack(0,0);
            forced=!level.getForceLoadedChunks().contains(chunk);if(forced)level.setChunkForced(0,0,true);level.getChunk(0,0);
            wearer=ProbeActors.create(level,new GameProfile(UUID.randomUUID(),"GV2EnchantGuard"));
            attacker=ProbeActors.create(level,new GameProfile(UUID.randomUUID(),"GV2EnchantSource"));
            wearer.setGameMode(GameType.SURVIVAL);attacker.setGameMode(GameType.SURVIVAL);
            wearer.setPos(8.5,250,8.5);attacker.setPos(9.5,250,8.5);
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{if(!done&&wearer!=null&&++ticks>=60&&level.areEntitiesLoaded(0))run();});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("server stopped before enchantment resistance probe"));});
    }
    private void run(){
        try{
            var enchantments=level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            var sharpness=enchantments.getOrThrow(Enchantments.SHARPNESS);
            var power=enchantments.getOrThrow(Enchantments.POWER);
            var knockback=enchantments.getOrThrow(Enchantments.KNOCKBACK);
            var fireAspect=enchantments.getOrThrow(Enchantments.FIRE_ASPECT);
            var flame=enchantments.getOrThrow(Enchantments.FLAME);
            var densityMace=new ItemStack(Items.MACE);densityMace.enchant(enchantments.getOrThrow(Enchantments.DENSITY),5);
            var breachMace=new ItemStack(Items.MACE);breachMace.enchant(enchantments.getOrThrow(Enchantments.BREACH),4);
            var sword=new ItemStack(Items.NETHERITE_SWORD);sword.enchant(sharpness,5);
            var powerBow=new ItemStack(Items.BOW);powerBow.enchant(power,5);
            var knockbackSword=new ItemStack(Items.NETHERITE_SWORD);knockbackSword.enchant(knockback,2);
            var fireSword=new ItemStack(Items.NETHERITE_SWORD);fireSword.enchant(fireAspect,2);
            var flameBow=new ItemStack(Items.BOW);flameBow.enchant(flame,1);
            var arrow=EntityTypes.ARROW.create(level,EntitySpawnReason.COMMAND);
            DamageSource melee=level.damageSources().playerAttack(attacker), projectile=level.damageSources().arrow(arrow,attacker);
            float base=8;
            float sharpPlain=EnchantmentHelper.modifyDamage(level,sword,wearer,melee,base);
            float powerPlain=EnchantmentHelper.modifyDamage(level,powerBow,wearer,projectile,base);
            float knockbackPlain=EnchantmentHelper.modifyKnockback(level,knockbackSword,wearer,melee,1);
            float densityPlain=EnchantmentHelper.modifyFallBasedDamage(level,densityMace,wearer,melee,base);
            float breachPlain=EnchantmentHelper.modifyArmorEffectiveness(level,breachMace,wearer,melee,1);
            require(sharpPlain>base&&powerPlain>base&&knockbackPlain>1,"native Sharpness, Power, and Knockback add positive values");
            require(densityPlain>base && breachPlain<1,"native Density and Breach have separate offensive enchantment components");
            require(EnchantmentHelper.modifyDamage(level,ItemStack.EMPTY,wearer,melee,base)==base,
                    "unenchanted incoming base damage remains unchanged");
            for(int pieces=0;pieces<=4;pieces++){
                equip(pieces);
                for(var slot:net.minecraft.world.entity.EquipmentSlotGroup.ARMOR){
                    var armor=wearer.getItemBySlot(slot);
                    if(!armor.isEmpty())armor.remove(net.minecraft.core.component.DataComponents.ENCHANTMENTS);
                }
                require(AdvancedEnchantmentResistance.scale(wearer)==1
                                && close(EnchantmentHelper.modifyDamage(level,sword,wearer,melee,base),sharpPlain)
                                && close(EnchantmentHelper.modifyDamage(level,powerBow,wearer,projectile,base),powerPlain)
                                && close(EnchantmentHelper.modifyKnockback(level,knockbackSword,wearer,melee,1),knockbackPlain),
                        "unenchanted advanced armor leaves hostile Sharpness, Power and Knockback unchanged at "+pieces+" pieces");
                equip(pieces); // Explicit Magic Protection II now supplies the 20% per piece below.
                float alreadyCriticalAndSprintScaledBase=17.5F;
                require(EnchantmentHelper.modifyDamage(level,ItemStack.EMPTY,wearer,melee,alreadyCriticalAndSprintScaledBase)==alreadyCriticalAndSprintScaledBase,
                        "unenchanted crit/sprint-scaled damage base is unchanged at "+pieces);
                require(close(EnchantmentHelper.modifyDamage(level,sword,wearer,melee,base),expected(base,sharpPlain,pieces)),
                        "Magic Protection II reduces Sharpness by 20% per piece; base remains unchanged at "+pieces);
                require(close(EnchantmentHelper.modifyDamage(level,powerBow,wearer,projectile,base),expected(base,powerPlain,pieces)),
                        "Magic Protection II reduces Power by 20% per piece at "+pieces);
                require(close(EnchantmentHelper.modifyKnockback(level,knockbackSword,wearer,melee,1),expected(1,knockbackPlain,pieces)),
                        "Magic Protection II reduces Knockback by 20% per piece at "+pieces);
                require(close(EnchantmentHelper.modifyFallBasedDamage(level,densityMace,wearer,melee,base),expected(base,densityPlain,pieces)),
                        "Density adds only its armor-scaled damage while base smash remains intact at "+pieces);
                require(close(EnchantmentHelper.modifyArmorEffectiveness(level,breachMace,wearer,melee,1),1+(breachPlain-1)*(1-.2F*pieces)),
                        "Breach loses only its armor-penetration enchantment bonus at "+pieces);
                wearer.clearFire();
                EnchantmentHelper.doPostAttackEffectsWithItemSource(level,wearer,melee,fireSword);
                int fireAspectTicks=wearer.getRemainingFireTicks();
                if(pieces==0){fireAspectBase=fireAspectTicks;require(fireAspectTicks>0,"native Fire Aspect applies fire");}
                else require(fireAspectTicks<=fireAspectBase*(1-.2*pieces)+1,
                        "Fire Aspect added duration reduced at "+pieces+" pieces (ticks="+fireAspectTicks+")");
                wearer.clearFire();wearer.igniteForSeconds(5);
                require(wearer.getRemainingFireTicks()==100,"ordinary base burning remains five seconds at "+pieces+" pieces");
                require(AdvancedEnchantmentResistance.flameArrowFire(wearer,level,flameBow,5)
                                <=5*(1-.2*pieces)+.001F,
                        "Flame-arrow fire contribution is reduced at "+pieces+" pieces");
                require(AdvancedEnchantmentResistance.flameArrowFire(wearer,level,new ItemStack(Items.BOW),5)==5,
                        "unenchanted burning arrow retains its native five-second transfer at "+pieces+" pieces");
            }
            checkNativeArrows(flameBow);
            checkCustomWands();
            arrow.discard();finish(null);
        }catch(Throwable failure){finish(failure);}
    }
    private int fireAspectBase;
    private static final class HitArrow extends net.minecraft.world.entity.projectile.arrow.Arrow {
        HitArrow(ServerLevel level,ServerPlayer shooter,ItemStack weapon){super(level,shooter,new ItemStack(Items.ARROW),weapon);}
        void hit(net.minecraft.world.entity.Entity target){super.onHitEntity(new net.minecraft.world.phys.EntityHitResult(target));}
    }
    private void checkNativeArrows(ItemStack flameBow){
        for(int count=0;count<=4;count++)for(boolean enchanted:new boolean[]{false,true}){
            var target=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);
            var shot=new HitArrow(level,attacker,enchanted?flameBow:new ItemStack(Items.BOW));
            try{
                target.setPos(8.5,250,8.5);target.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1000);target.setHealth(1000);
                var slots=new EquipmentSlot[]{EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
                for(int index=0;index<count;index++)target.setItemSlot(slots[index],protectedPiece(slots[index]));
                shot.setDeltaMovement(1,0,0);shot.igniteForSeconds(100);shot.hit(target);
                require(Math.abs(target.getRemainingFireTicks()-(enchanted?Math.floor(100*(1-.2F*count)):100))<=1,
                        "actual arrow hit transfers only resisted Flame fire, preserving natural fire: count="+count+" flame="+enchanted);
            }finally{target.discard();shot.discard();}
        }
        for(int count=0;count<=4;count++){
            var target=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);
            try{
                target.setPos(8.5,250,8.5);target.setHealth(20);
                var slots=new EquipmentSlot[]{EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
                for(int index=0;index<count;index++)target.setItemSlot(slots[index],new ItemStack(Content.ADVANCED_ARMOR.get(slots[index])));
                var shot=new HitArrow(level,attacker,new ItemStack(Items.BOW));
                try{
                    float before=target.getHealth();target.hurtServer(level,level.damageSources().arrow(shot,attacker),10);
                    require(close(before-target.getHealth(),10*(1-.1F*count)),"native hurtServer preserves advanced projectile resistance for "+count+" pieces");
                }finally{shot.discard();}
            }finally{target.discard();}
        }
    }
    private void checkCustomWands(){
        var enchantments=level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var power=enchantments.getOrThrow(Enchantments.POWER);var flame=enchantments.getOrThrow(Enchantments.FLAME);
        var knockback=enchantments.getOrThrow(Enchantments.KNOCKBACK);
        for(int pieces=0;pieces<=4;pieces++){
            ItemStack plain=new ItemStack(Content.BLOOD_WAND);
            ItemStack enchanted=plain.copy();enchanted.enchant(power,2);enchanted.enchant(flame,1);enchanted.enchant(knockback,2);
            Cow normal=cow(pieces,8.5,250,12.5);Cow enhanced=cow(pieces,14.5,250,12.5);
            try{
                DamageSource plainSource=BloodWandItem.damageSource(attacker,plain);
                DamageSource enchantedSource=BloodWandItem.damageSource(attacker,enchanted);
                float raw=AdvancedEnchantmentResistance.delta(enhanced,7,9);
                float expectedPlain=expectedCircleDamage(normal,plainSource,7);
                float expectedEnhanced=expectedCircleDamage(enhanced,enchantedSource,raw);
                float plainDamage=fireCircle(normal,plain,7,false,0);
                float enchantedDamage=fireCircle(enhanced,enchanted,9,true,2);
                require(close(plainDamage,expectedPlain),"native CrimsonCircle tick deals its unenchanted base damage with "+pieces+" armor pieces");
                require(close(enchantedDamage,expectedEnhanced),"native CrimsonCircle tick scales only Power's damage bonus at "+pieces+" armor pieces");
                require(Math.abs(enhanced.getRemainingFireTicks()-Math.floor(100*(1-.2F*pieces)))<=1,"native CrimsonCircle scales Flame's five-second transfer at "+pieces+" armor pieces");
                require(Math.abs(enhanced.getDeltaMovement().y-.75*2*(1-.2F*pieces))<.001,"native CrimsonCircle scales Knockback's added velocity at "+pieces+" armor pieces");
            }finally{normal.discard();enhanced.discard();}
        }

        var scepter=new ItemStack(Content.GOODWILL_SCEPTER);
        scepter.enchant(power,2);scepter.enchant(knockback,2);scepter.enchant(enchantments.getOrThrow(Enchantments.FORTUNE),3);
        scepter.enchant(enchantments.getOrThrow(Enchantments.EFFICIENCY),1);
        Cow farFaceTarget=null;
        try{
            var farFaceScepter=new ItemStack(Content.GOODWILL_SCEPTER);
            for(int seed=0;seed<64;seed++){
                var candidate=cow(0,8.5,250,12.5);candidate.getRandom().setSeed(seed);
                WeakPoints.apply(attacker,candidate,farFaceScepter);
                if(WeakPoints.bounds(candidate).getFirst().minZ>=candidate.getBoundingBox().getCenter().z-.00001){farFaceTarget=candidate;break;}
                candidate.discard();
            }
            if(farFaceTarget==null)throw new AssertionError("could not generate one isolated far-side weak point");
            var farMark=WeakPoints.bounds(farFaceTarget).getFirst();
            double reach=attacker.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE);
            attacker.setPos(farMark.getCenter().x,farMark.getCenter().y-attacker.getEyeHeight(),farFaceTarget.getBoundingBox().minZ-reach+.05);
            attacker.setYRot(0);attacker.setXRot(0);
            var farRayEnd=attacker.getEyePosition().add(attacker.getLookAngle().scale(reach));
            var bodyEntry=farFaceTarget.getBoundingBox().clip(attacker.getEyePosition(),farRayEnd);
            require(bodyEntry.isPresent()&&farMark.clip(attacker.getEyePosition(),farRayEnd).isEmpty(),
                    "victim is within melee reach while its isolated far-face mark is beyond that reach");
            try(var melee=WeakPoints.melee(attacker,farFaceTarget)){
                require(WeakPoints.hit(farFaceTarget,level.damageSources().playerAttack(attacker))!=null,
                        "legal melee traverses the whole victim to reach its isolated far-face mark");
                var wall=net.minecraft.core.BlockPos.containing(attacker.getEyePosition().add(attacker.getLookAngle()));
                var previous=level.getBlockState(wall);
                try{
                    level.setBlock(wall,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),2);
                    require(WeakPoints.hit(farFaceTarget,level.damageSources().playerAttack(attacker))==null,"solid wall blocks a weak-point bonus");
                }finally{level.setBlock(wall,previous,2);}
            }
        }finally{if(farFaceTarget!=null)farFaceTarget.discard();}
        long originalTime=level.getGameTime();
        try{
            for(int pieces=0;pieces<=4;pieces++){
                Cow target=cow(pieces,8.5,250,12.5);
                try{
                    float armorScale=AdvancedEnchantmentResistance.scale(target);
                    long seed=91+pieces;
                    attacker.getRandom().setSeed(seed);int expectedMarks=1;
                    for(int i=0;i<3;i++)if(armorScale==1?attacker.getRandom().nextBoolean():attacker.getRandom().nextFloat()<.5F*armorScale)expectedMarks++;
                    attacker.getRandom().setSeed(seed);
                    require(WeakPoints.apply(attacker,target,scepter),"native scepter applies its mark at "+pieces+" armor pieces");
                    require(WeakPoints.bounds(target).size()==expectedMarks,"Fortune bonus rolls use the reduced chance at cast time with "+pieces+" pieces");
                    var mark=WeakPoints.bounds(target).getFirst();aimAtMark(attacker,mark.getCenter());
                    var source=level.damageSources().playerAttack(attacker);WeakPoints.Hit active;
                    try(var melee=WeakPoints.melee(attacker,target)){active=WeakPoints.hit(target,source);}
                    if(active==null)throw new AssertionError("marked-box ray did not select a weak point at "+pieces+" armor pieces");
                    attacker.setYRot(attacker.getYRot()+90);
                    try(var melee=WeakPoints.melee(attacker,target)){require(WeakPoints.hit(target,source)==null,"scepter ray misses marks when aimed away at "+pieces+" armor pieces");}
                    aimAtMark(attacker,mark.getCenter());
                    require(active!=null&&close(active.multiplier(),2+.6F*armorScale),"actual scepter ray scales only Power's bonus above 2 at "+pieces+" pieces");
                    require(active!=null&&active.stunTicks()==40+Math.round(40*armorScale),"actual scepter ray preserves the 40-tick stun base and scales Knockback's bonus at "+pieces+" pieces");
                    long expires=originalTime+1200+Math.round(60*armorScale);
                    ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(expires-1);
                    try(var melee=WeakPoints.melee(attacker,target)){require(WeakPoints.hit(target,source)!=null,"Efficiency mark remains through its last active tick at "+pieces+" pieces");}
                    ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(expires);
                    try(var melee=WeakPoints.melee(attacker,target)){require(WeakPoints.hit(target,source)==null,"Efficiency mark expires at its armor-scaled deadline at "+pieces+" pieces");}
                    ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(originalTime);
                    float before=target.getHealth();target.damageCooldownTime=0;target.setInvulnerableTime(0);
                    float expectedDamage=CombatRules.getDamageAfterAbsorb(target,2*active.multiplier(),source,target.getArmorValue(),
                            (float)target.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
                    try(var melee=WeakPoints.melee(attacker,target)){target.hurtServer(level,source,2);}
                    require(close(before-target.getHealth(),expectedDamage)&&WeakPoints.bounds(target).size()==expectedMarks-1,
                            "native hurtServer applies the armor-scaled mark bonus and consumes the selected mark at "+pieces+" pieces");
                    require(WeakPoints.stunned(target),"native marked hit applies the armor-scaled stun at "+pieces+" pieces");
                }finally{target.discard();}
            }
        }finally{((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(originalTime);}

        checkSweepingEdge(enchantments.getOrThrow(Enchantments.SWEEPING_EDGE));
    }
    private void checkSweepingEdge(net.minecraft.core.Holder<net.minecraft.world.item.enchantment.Enchantment> sweeping){
        ItemStack weapon=new ItemStack(Items.NETHERITE_SWORD);weapon.enchant(sweeping,3);
        var ratio=attacker.getAttribute(Attributes.SWEEPING_DAMAGE_RATIO);
        var unrelated=new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                Govnoshevanie2.id("probe_sweeping_ratio"),.15,
                net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE);
        ratio.addTransientModifier(unrelated);attacker.setItemSlot(EquipmentSlot.MAINHAND,weapon);
        ((dev.govnoshevanie2.probe.mixin.AdvancedEquipmentProbeAccess)(Object)attacker).gv2$equipmentTick();
        try{
            var enchantmentModifiers=new ArrayList<net.minecraft.world.entity.ai.attributes.AttributeModifier>();
            EnchantmentHelper.forEachModifier(weapon,EquipmentSlot.MAINHAND,(attribute,modifier)->{
                if(attribute.equals(Attributes.SWEEPING_DAMAGE_RATIO))enchantmentModifiers.add(modifier);
            });
            var withoutEdge=new net.minecraft.world.entity.ai.attributes.AttributeInstance(ratio.getAttribute(),ignored->{});
            withoutEdge.replaceFrom(ratio);
            for(var modifier:enchantmentModifiers)withoutEdge.removeModifier(modifier.id());
            double baseRatio=withoutEdge.getValue(),nativeRatio=ratio.getValue();
            require(!enchantmentModifiers.isEmpty()&&nativeRatio>baseRatio,"native Sweeping Edge contributes to the sweeping damage ratio attribute");
            float attackBase=12.5F;
            for(int pieces=0;pieces<=4;pieces++){
                Cow target=cow(pieces,8.5,250,12.5);
                try{
                    float expected=(float)(1+(baseRatio+(nativeRatio-baseRatio)*AdvancedEnchantmentResistance.scale(target))*attackBase);
                    float actual=AdvancedEnchantmentResistance.sweepingDamageInput(attacker,target,attackBase);
                    require(close(actual,expected),"Sweeping Edge bonus is reduced per secondary victim while native attack base and other ratio modifiers remain at "+pieces+" pieces");
                    Cow primary=cow(0,8.5,250,10.5);
                    Vec3 previous=attacker.position();
                    try{
                        target.setPos(8.7,250,10.5);attacker.setPos(8.5,250,8.5);
                        ((dev.govnoshevanie2.probe.mixin.AdvancedEquipmentProbeAccess)(Object)target).gv2$equipmentTick();
                        var source=level.damageSources().playerAttack(attacker);
                        float expectedDamage=CombatRules.getDamageAfterAbsorb(target,expected,source,target.getArmorValue(),
                                (float)target.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
                        float health=target.getHealth();
                        ((dev.govnoshevanie2.probe.mixin.AdvancedSweepProbeAccess)(Object)attacker).gv2$sweep(primary,attackBase,source,1);
                        require(close(health-target.getHealth(),expectedDamage),
                                "actual native sweep applies only the resisted enchantment ratio against secondary target at "+pieces+" pieces");
                    }finally{primary.discard();attacker.setPos(previous);}
                }finally{target.discard();}
            }
        }finally{
            attacker.setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);ratio.removeModifier(unrelated.id());
            ((dev.govnoshevanie2.probe.mixin.AdvancedEquipmentProbeAccess)(Object)attacker).gv2$equipmentTick();
        }
    }
    private Cow cow(int pieces,double x,double y,double z){
        Cow cow=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);cow.setPos(x,y,z);cow.setNoAi(true);cow.setNoGravity(true);
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);cow.setHealth(1000);
        EquipmentSlot[] slots={EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
        for(int i=0;i<pieces;i++)cow.setItemSlot(slots[i],protectedPiece(slots[i]));
        if(!level.addFreshEntity(cow))throw new AssertionError("could not add loaded cow fixture");return cow;
    }
    private float fireCircle(Cow target,ItemStack wand,float damage,boolean flame,int knockback){
        target.clearFire();target.setDeltaMovement(Vec3.ZERO);float before=target.getHealth();
        var circle=new CrimsonCircle(attacker,target.position(),2,BloodWandItem.damageSource(attacker,wand),damage,flame,knockback);
        try{for(int tick=0;tick<CrimsonCircle.CHARGE_TICKS;tick++)circle.tick();}finally{circle.close();}
        return before-target.getHealth();
    }
    private float expectedCircleDamage(Cow target,DamageSource source,float raw){
        float armored=CombatRules.getDamageAfterAbsorb(target,raw,source,target.getArmorValue(),(float)target.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
        return SteelEquipment.projectileDamage(target,source,armored);
    }
    private void aimAtMark(ServerPlayer player,Vec3 point){
        player.setPos(point.x,point.y-player.getEyeHeight(),point.z-2);
        Vec3 direction=point.subtract(player.getEyePosition());
        player.setYRot((float)Math.toDegrees(Math.atan2(-direction.x,direction.z)));
        player.setXRot((float)-Math.toDegrees(Math.atan2(direction.y,Math.sqrt(direction.x*direction.x+direction.z*direction.z))));
    }
    private void equip(int count){
        EquipmentSlot[] slots={EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
        for(int i=0;i<slots.length;i++)wearer.setItemSlot(slots[i],i<count?protectedPiece(slots[i]):ItemStack.EMPTY);
    }
    private ItemStack protectedPiece(EquipmentSlot slot){
        var stack=new ItemStack(Content.ADVANCED_ARMOR.get(slot));
        stack.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Content.MAGIC_PROTECTION),2);
        return stack;
    }
    private float expected(float base,float enchanted,int pieces){return base+Math.max(0,enchanted-base)*(1-.2F*pieces);}
    private boolean close(float a,float b){return Math.abs(a-b)<.002F;}
    private void require(boolean valid,String message){(valid?checks:failures).add(message);}
    private void finish(Throwable failure){
        if(done)return;done=true;if(failure!=null)failures.add(failure.toString());
        if(wearer!=null){wearer.clearFire();wearer.discard();}if(attacker!=null)attacker.discard();if(forced&&level!=null)level.setChunkForced(0,0,false);
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new Gson().toJson(Map.of("status",failures.isEmpty()?"PASS":"FAIL","checks",checks,"failures",failures)));}
        catch(Exception error){throw new RuntimeException(error);}
    }
}
