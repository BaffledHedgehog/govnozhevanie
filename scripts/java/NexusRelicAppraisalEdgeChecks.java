package dev.govnoshevanie2;

import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Price edge cases are tied to the actual native effect, not only a score snapshot. */
public final class NexusRelicAppraisalEdgeChecks {
    private NexusRelicAppraisalEdgeChecks(){}
    public static void run(MinecraftServer server,List<String> checks){
        var level=server.overworld();level.getChunk(0,0);
        var actor=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);
        var enemy=EntityTypes.ZOMBIE.create(level,EntitySpawnReason.COMMAND);
        if(actor==null||enemy==null)throw new AssertionError("native appraisal fixture creation");
        actor.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20);actor.setHealth(20);
        actor.setPos(.5,100,.5);enemy.setPos(2.5,100,.5);
        try{
            carrier(level,actor,enemy,checks);
            healingAndDamage(level,actor,enemy,checks);
            equipmentHealing(actor,checks);
            attributePrices(level,actor,enemy,checks);
            oxygenPrices(server,checks);
            compoundAttributePrices(level,actor,enemy,checks);
            levitation(level,enemy,checks);
            resistance(level,actor,checks);
            undeadHealing(level,actor,enemy,checks);
        }finally{actor.removeAllEffects();enemy.removeAllEffects();actor.discard();enemy.discard();}
    }
    private static void oxygenPrices(MinecraftServer server,List<String> checks){
        var oxygen=Identifier.withDefaultNamespace("oxygen_bonus");
        double expected=Math.log(43)/Math.log(5);
        var stack=Content.ADVANCED_ARMOR.get(EquipmentSlot.LEGS).getDefaultInstance();
        var original=stack.copy();
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS,stack.get(DataComponents.ATTRIBUTE_MODIFIERS).withModifierAdded(
                Attributes.OXYGEN_BONUS,new AttributeModifier(Govnoshevanie2.id("artifact/oxygen_regression"),42,AttributeModifier.Operation.ADD_VALUE),EquipmentSlotGroup.LEGS));
        require(close(NexusItemComponentGenerator.practicalQuality(stack),expected),"reported advanced leggings oxygen42 must not create a linear42 quality floor");
        double itemQuality=NexusArtifacts.appraisedQuality(stack,server);
        require(itemQuality>0&&itemQuality<4,"reported oxygen42 leggings remain useful without quality43: "+itemQuality);
        require(original.getMaxDamage()==stack.getMaxDamage()&&stack.get(DataComponents.ATTRIBUTE_MODIFIERS).modifiers().size()==original.get(DataComponents.ATTRIBUTE_MODIFIERS).modifiers().size()+1,
                "oxygen reappraisal preserves native advanced armor and its generated attribute");
        var split=NexusJson.array(
                NexusJson.object("id","test:first","attribute",oxygen.toString(),"operation","add_value","amount",21),
                NexusJson.object("id","test:second","attribute",oxygen.toString(),"operation","add_value","amount",21));
        require(close(NexusEnchantmentUtility.attributeScore(split),expected),"oxygen enchantment modifiers compose before diminishing appraisal");
        require(close(NexusAbilityMetrics.practicalAttribute(oxygen,0,42),expected),"oxygen component/enchantment/temporary practical paths share the same scale");
        double temporary=quality(Items.STICK.getDefaultInstance(),effect(Kind.ATTR_ADD,"oxygen_bonus",42,Target.SELF,Filter.LIVING));
        require(temporary>0&&temporary<4,"temporary oxygen42 cannot recreate the linear42 quality floor: "+temporary);
        require(close(NexusAbilityMetrics.practicalAttribute(oxygen,42,214),1),"a further fivefold dive-time multiplier contributes one quality point");
        double previous=0;
        for(double value:new double[]{1,3,42,1024,1e6,1e12,Double.MAX_VALUE}){
            double score=NexusAbilityMetrics.practicalAttribute(oxygen,0,value);
            require(Double.isFinite(score)&&score>previous,"oxygen utility remains strictly increasing without a quality cap: "+value);previous=score;
        }
        var actor=new OxygenProbe(server.overworld());
        try{
            for(double value:new double[]{0,3,42}){
                actor.getAttribute(Attributes.OXYGEN_BONUS).setBaseValue(value);actor.getRandom().setSeed(42003);
                int used=0,trials=43000;
                for(int trial=0;trial<trials;trial++)used+=300-actor.drain(300);
                double ratio=used*(1+value)/trials;
                require(Math.abs(ratio-1)<.1,"actual native oxygen"+value+" air-loss probability must remain1/(1+bonus): "+ratio);
            }
        }finally{actor.discard();}
        checks.add("Oxygen overvaluation regression: advanced leggings+42, composed native enchantment modifiers and temporary bonuses use diminishing unbounded quality (~2.337, not42); actual native air loss at0/3/42 verified without changing item stats");
    }
    private static final class OxygenProbe extends net.minecraft.world.entity.animal.cow.Cow {
        OxygenProbe(ServerLevel level){super(EntityTypes.COW,level);}
        int drain(int air){return decreaseAirSupply(air);}
    }
    private static void compoundAttributePrices(ServerLevel level,LivingEntity actor,LivingEntity enemy,List<String> checks){
        var item=Items.STICK.getDefaultInstance();
        var attack=enemy.getAttribute(Attributes.ATTACK_DAMAGE);double originalAttack=attack.getBaseValue();
        var armor=actor.getAttribute(Attributes.ARMOR);double originalArmor=armor.getBaseValue();
        var enemyArmor=enemy.getAttribute(Attributes.ARMOR);double originalEnemyArmor=enemyArmor.getBaseValue();
        try{
            attack.setBaseValue(8);armor.setBaseValue(0);enemyArmor.setBaseValue(15);
            for(double power:new double[]{4,40,800}){
                var definition=NexusActiveActionCatalog.find(Govnoshevanie2.id("active/fury_nova"));
                var action=new ActionSpec(Kind.ACTIVE_ACTION,definition.id(),new Parameters(power,200,6,1));
                var effect=new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,8),new TargetSpec(Target.POINT,Filter.ANY),action);
                double floor=power+power*.05/.4;
                require(close(NexusAbilityMetrics.activeAttributeQuality(definition,action.parameters()),floor),"FURY uses exact melee and attack-speed native amounts at power "+power);
                require(quality(item,effect)>=floor,"compound FURY cannot bypass linear melee appraisal at power "+power);
                NexusActivePayloads.apply(definition,action,actor,enemy,enemy.position(),item);
                NexusActivePayloads.apply(definition,action,actor,enemy,enemy.position(),item);
                require(close(attack.getValue(),8+power),"actual repeated FURY pulses replace their fixed native modifier instead of stacking: "+power);
                attack.removeModifier(Govnoshevanie2.id("ability/active/fury/attack_damage"));
                var attackSpeed=enemy.getAttribute(Attributes.ATTACK_SPEED);if(attackSpeed!=null)attackSpeed.removeModifier(Govnoshevanie2.id("ability/active/fury/attack_speed"));
                var other=NexusActiveActionCatalog.find(Govnoshevanie2.id("active/fury_bolt"));
                var repeated=new Effect(effect.position(),effect.target(),new ActionSpec(Kind.ACTIVE_ACTION,other.id(),action.parameters()));
                require(close(quality(item,effect),quality(item,effect,repeated)),"same FURY native modifier across deliveries cannot count its practical floor twice");
            }
            var fortify=NexusActiveActionCatalog.find(Govnoshevanie2.id("active/fortify_nova"));
            var fortifyAction=new ActionSpec(Kind.ACTIVE_ACTION,fortify.id(),new Parameters(109600,200,6,1));
            require(NexusAbilityMetrics.activeAttributeQuality(fortify,fortifyAction.parameters())>=9000,"FORTIFY109600 armor must receive the native immunity premium");
            NexusActivePayloads.apply(fortify,fortifyAction,actor,actor,actor.position(),item);
            require(actor.getArmorValue()>=109600&&net.minecraft.world.damagesource.CombatRules.getDamageAfterAbsorb(actor,1_000_000,level.damageSources().generic(),actor.getArmorValue(),(float)actor.getAttributeValue(Attributes.ARMOR_TOUGHNESS))<=0,
                    "actual FORTIFY grants the extreme native armor priced by the practical floor");
            var disarm=NexusActiveActionCatalog.find(Govnoshevanie2.id("active/disarm_nova"));
            var disarmAction=new ActionSpec(Kind.ACTIVE_ACTION,disarm.id(),new Parameters(.5,200,6,1));
            enemy.removeAllEffects();NexusActivePayloads.apply(disarm,disarmAction,actor,enemy,enemy.position(),item);
            double reduction=8-attack.getValue();
            require(reduction>4&&close(NexusAbilityMetrics.activeAttributeQuality(disarm,disarmAction.parameters()),reduction),
                    "DISARM native Weakness flat modifier composes before its negative total multiplier in appraisal");
            enemy.removeAllEffects();attack.removeModifier(Govnoshevanie2.id("ability/active/disarm/attack_damage"));
            var rend=NexusActiveActionCatalog.find(Govnoshevanie2.id("active/armor_rend_nova"));
            var rendAction=new ActionSpec(Kind.ACTIVE_ACTION,rend.id(),new Parameters(4,200,6,1));
            enemy.damageCooldownTime=0;NexusActivePayloads.apply(rend,rendAction,actor,enemy,enemy.position(),item);
            require(close(enemyArmor.getValue(),11)&&NexusAbilityMetrics.activeAttributeQuality(rend,rendAction.parameters())>0,
                    "ARMOR_REND actual negative armor modifier retains a positive hostile practical cost");
            for(var payload:List.of("thunder","wither","stasis","haste")){
                var definition=NexusActiveActionCatalog.find(Govnoshevanie2.id("active/"+payload+"_nova"));
                var parameters=new Parameters(4,200,6,1);
                require(NexusAbilityMetrics.activeAttributeQuality(definition,parameters)>0,"native effect attribute payload has practical cost: "+payload);
            }
        }finally{
            enemy.removeAllEffects();actor.removeAllEffects();
            attack.removeModifier(Govnoshevanie2.id("ability/active/fury/attack_damage"));
            var attackSpeed=enemy.getAttribute(Attributes.ATTACK_SPEED);if(attackSpeed!=null)attackSpeed.removeModifier(Govnoshevanie2.id("ability/active/fury/attack_speed"));
            attack.removeModifier(Govnoshevanie2.id("ability/active/disarm/attack_damage"));
            enemyArmor.removeModifier(Govnoshevanie2.id("ability/active/armor_rend/armor"));
            armor.removeModifier(Govnoshevanie2.id("ability/active/fortify/armor"));
            actor.getAttribute(Attributes.KNOCKBACK_RESISTANCE).removeModifier(Govnoshevanie2.id("ability/active/fortify/knockback_resistance"));
            attack.setBaseValue(originalAttack);armor.setBaseValue(originalArmor);enemyArmor.setBaseValue(originalEnemyArmor);
            enemy.damageCooldownTime=0;
        }
        checks.add("Compound attribute appraisal: actual FURY4/40/800 fixed-ID replacement and cross-delivery dedup, FORTIFY109600 native immunity, DISARM Weakness+total-operation composition, ARMOR_REND and native effect attribute costs");
    }
    private static void attributePrices(ServerLevel level,LivingEntity actor,LivingEntity enemy,List<String> checks){
        var id=Identifier.withDefaultNamespace("attack_damage");
        for(double bonus:new double[]{4,40,800}){
            var flat=NexusJson.array(NexusJson.object("id","govnoshevanie2:artifact/appraisal_attack","attribute",id.toString(),"operation","add_value","amount",bonus));
            require(close(NexusEnchantmentUtility.attributeScore(flat),bonus),"permanent native attack damage prices every bonusHP linearly: "+bonus);
            var item=Items.STICK.getDefaultInstance();
            item.set(DataComponents.ATTRIBUTE_MODIFIERS,net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY.withModifierAdded(Attributes.ATTACK_DAMAGE,
                    new AttributeModifier(Govnoshevanie2.id("artifact/appraisal_attack"),bonus,AttributeModifier.Operation.ADD_VALUE),EquipmentSlotGroup.MAINHAND));
            require(NexusRelicAppraisal.quality(item,0)>=bonus,"native component attack damage cannot be log-compressed: "+bonus);
            require(quality(Items.STICK.getDefaultInstance(),effect(Kind.ATTR_ADD,"attack_damage",bonus,Target.SELF,Filter.LIVING))>=bonus,
                    "renewable temporary attack damage cannot be log-compressed: "+bonus);
        }
        var percent=NexusJson.array(NexusJson.object("id","govnoshevanie2:artifact/appraisal_attack_percent","attribute",id.toString(),"operation","add_multiplied_base","amount",.5));
        require(close(NexusEnchantmentUtility.attributeScore(percent),4),"native fifty-percent melee bonus prices the actual4HP above reference8HP");
        var add=effect(Kind.ATTR_ADD,"attack_damage",4,Target.SELF,Filter.LIVING);
        var base=effect(Kind.ATTRIBUTE,"attack_damage",.5,Target.SELF,Filter.LIVING);
        var total=effect(Kind.ATTR_MULTIPLY_TOTAL,"attack_damage",.25,Target.SELF,Filter.LIVING);
        var combo=program(add,base,total);double expected=(8+4)*1.5*1.25-8;
        double composed=NexusAbilityMetrics.practicalTimedAttributes(combo,Items.STICK.getDefaultInstance());
        require(close(composed,expected),"timed attribute operations compose natively instead of summing isolated deltas");
        require(close(composed,NexusAbilityMetrics.practicalTimedAttributes(program(add,add,base,total),Items.STICK.getDefaultInstance())),"identical native modifier ID cannot count its temporary bonus twice");
        double intermittent=NexusAbilityMetrics.practicalTimedAttributes(new NexusAbility("use_air",new Conditions(.01,0,1,0,Flag.ANY),List.of(add),200),Items.STICK.getDefaultInstance());
        require(intermittent>0&&intermittent<4,"temporary generic attributes price actual chance/cooldown coverage instead of assuming permanent uptime");
        var attack=enemy.getAttribute(Attributes.ATTACK_DAMAGE);double old=attack.getBaseValue();
        try{
            attack.setBaseValue(8);
            for(var effect:List.of(add,base,total,add))NexusAbilityEffects.apply(effect.action(),enemy,enemy,enemy.position(),Items.STICK.getDefaultInstance());
            require(close(attack.getValue()-8,expected),"actual native flat/base/total operations and repeated same-ID application match practical composition");
        }finally{for(var effect:List.of(add,base,total))attack.removeModifier(Govnoshevanie2.id("ability/"+Integer.toUnsignedString(effect.action().hashCode(),36)));attack.setBaseValue(old);}
        var replacement=NexusJson.array(
                NexusJson.object("id","govnoshevanie2:artifact/replaced","attribute",id.toString(),"operation","add_value","amount",800),
                NexusJson.object("id","govnoshevanie2:artifact/replaced","attribute",id.toString(),"operation","add_value","amount",4));
        require(close(NexusEnchantmentUtility.attributeScore(replacement),4),"native same-ID replacement prices the final4HP rather than stale800HP or804HP");
        var nativeReplacement=new net.minecraft.world.entity.ai.attributes.AttributeInstance(Attributes.ATTACK_DAMAGE,ignored->{});
        nativeReplacement.setBaseValue(8);var replacementId=Govnoshevanie2.id("artifact/replaced");
        nativeReplacement.addTransientModifier(new AttributeModifier(replacementId,800,AttributeModifier.Operation.ADD_VALUE));
        nativeReplacement.removeModifier(replacementId);nativeReplacement.addTransientModifier(new AttributeModifier(replacementId,4,AttributeModifier.Operation.ADD_VALUE));
        require(close(nativeReplacement.getValue()-8,NexusEnchantmentUtility.attributeScore(replacement)),"practical same-ID replacement matches a real native attribute instance");

        var helmet=Items.CHAINMAIL_HELMET.getDefaultInstance();
        helmet.set(DataComponents.ATTRIBUTE_MODIFIERS,net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY.withModifierAdded(Attributes.JUMP_STRENGTH,
                new AttributeModifier(Govnoshevanie2.id("artifact/appraisal_jump"),25.19,AttributeModifier.Operation.ADD_MULTIPLIED_BASE),EquipmentSlotGroup.HEAD));
        double jump=NexusItemComponentGenerator.practicalQuality(helmet);
        require(jump>=105,"native2519-percent jump bonus must price its actual10.5798 absolute delta");
        var armor=effect(Kind.ATTR_ADD,"armor",109600,Target.SELF,Filter.LIVING);
        armor=new Effect(armor.position(),armor.target(),new ActionSpec(armor.action().kind(),armor.action().registryId(),new Parameters(109600,1020,0,1)));
        var original=new NexusAbility("tick_full_hunger",new Conditions(.98,0,1,0,Flag.ANY),List.of(armor),20);
        require(NexusAbilityTriggers.compatible(original.trigger(),helmet),"reported hunger-timer fixture must use a real compatible native trigger");
        helmet.set(Content.NEXUS_ABILITY,original);double huge=NexusRelicAppraisal.quality(helmet,0);
        require(huge>=9000,"reported109600 armor51seconds/chance98percent plus2519percentjump cannot retain quality6.758: "+huge);
        var liveArmor=actor.getAttribute(Attributes.ARMOR);var modifier=Govnoshevanie2.id("ability/probe/appraisal_armor");
        try{
            liveArmor.addTransientModifier(new AttributeModifier(modifier,109600,AttributeModifier.Operation.ADD_VALUE));
            float nativeResult=net.minecraft.world.damagesource.CombatRules.getDamageAfterAbsorb(actor,1_000_000,level.damageSources().generic(),(float)liveArmor.getValue(),(float)actor.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
            require(nativeResult<=0,"procedural armor range lifting really grants native nonpositive million-hit damage; appraisal must not assume30armor cap");
        }finally{liveArmor.removeModifier(modifier);}
        require(NexusAbilityMetrics.practicalAttribute(Identifier.withDefaultNamespace("armor"),15,30)<1000,"ordinary armor remains finite protection rather than being mispriced as unconditional immunity");
        require(NexusAbilityMetrics.practicalAttribute(Identifier.withDefaultNamespace("armor"),15,1e12)
                >=NexusAbilityMetrics.practicalAttribute(Identifier.withDefaultNamespace("armor"),15,109615),
                "increasing extreme armor cannot evade its immunity premium by exceeding a fixed reference hit");
        calibration(helmet,original,6.758,"reported temporary109600 armor plus native2519percentjump");
        checks.add("Appraisal edge: attack4/40/800 costs one point perbonusHP across permanent/timed native operations, percentage and same-ID composition; actual109600armor defeats millionHP hit and gets premium>=9000, native2519percentjump costs>=105");
    }
    private static void equipmentHealing(LivingEntity actor,List<String> checks){
        var helmet=Items.CHAINMAIL_HELMET.getDefaultInstance();
        var conditions=new Conditions(.9077,0,1,0,Flag.AIRBORNE);
        var heal=effect(Kind.HEAL,"stone",26510,Target.SELF,Filter.LIVING);
        var original=new NexusAbility("equip",conditions,List.of(heal),4);
        helmet.set(Content.NEXUS_ABILITY,original);
        double huge=NexusRelicAppraisal.quality(helmet,0);
        require(huge>=25000,"airborne helmet equip heal26510HP cannot retain displayed quality7.115: "+huge);
        helmet.set(Content.NEXUS_ABILITY,new NexusAbility("equip",conditions,List.of(effect(Kind.HEAL,"stone",20,Target.SELF,Filter.LIVING)),4));
        double ordinary=NexusRelicAppraisal.quality(helmet,0);
        require(huge>ordinary*100,"raw equipment healing26510HP must be much more expensive than20HP instead of sharing a healing cap");
        var maximum=actor.getAttribute(Attributes.MAX_HEALTH);
        var modifier=Govnoshevanie2.id("ability/probe/appraisal_equip_healing_health");float oldHealth=actor.getHealth();
        try{
            maximum.addTransientModifier(new AttributeModifier(modifier,100_000,AttributeModifier.Operation.ADD_VALUE));
            actor.setHealth(5);NexusAbilityEffects.apply(heal.action(),actor,actor,actor.position(),helmet);
            require(Math.abs(actor.getHealth()-26515)<.01,"native equipment HEAL restores the full26510HP without a twenty-HP cap");
        }finally{maximum.removeModifier(modifier);actor.setHealth(Math.min(oldHealth,actor.getMaxHealth()));}
        calibration(helmet,original,7.115,"reported airborne chainmail helmet26510HP equip heal");
        checks.add("Appraisal edge: reported airborne equip/chance.9077/cooldown4 helmet HEAL26510 has quality>=25000, costs much more thanHEAL20 and really restores26510HP; calibration cannot preserve cheap healing");
    }
    private static void healingAndDamage(ServerLevel level,LivingEntity actor,LivingEntity enemy,List<String> checks){
        var item=Items.STICK.getDefaultInstance();
        var heal=effect(Kind.HEAL,"stone",8.202,Target.SELF,Filter.LIVING);
        var conditions=new Conditions(.9887,0,1,0,Flag.ANY);
        var program=new NexusAbility("tick_inventory",conditions,List.of(heal),8);
        item.set(Content.NEXUS_ABILITY,program);double price=NexusRelicAppraisal.quality(item,0);
        require(price>=35,"renewable8.202HP inventory heal per second cannot retain quality around four: "+price);
        actor.setHealth(5);NexusAbilityEffects.apply(heal.action(),actor,actor,actor.position(),item);
        require(Math.abs(actor.getHealth()-13.202)<.001,"native HEAL action must restore the reported8.202HP");
        item.set(Content.NEXUS_ABILITY,new NexusAbility("tick_inventory",new Conditions(.2,0,1,0,Flag.ANY),List.of(heal),8));
        double rare=NexusRelicAppraisal.quality(item,0);
        item.set(Content.NEXUS_ABILITY,new NexusAbility("tick_inventory",conditions,List.of(heal),200));
        double slow=NexusRelicAppraisal.quality(item,0);
        require(rare<price&&slow<price,"real lower proc chance and longer cooldown must lower healing-throughput price");
        calibration(item,program,.5,"8.202HP inventory heal each second");
        checks.add("Appraisal edge: actual HEAL restores8.202HP; inventory cadence20ticks/chance.9887/cooldown8 has price>=35, lowerchance/longercooldown lower price, low-budget calibration weakens or retains honest floor");

        var maximum=enemy.getAttribute(Attributes.MAX_HEALTH);var armor=enemy.getAttribute(Attributes.ARMOR);
        double oldArmor=armor.getBaseValue();var modifier=Govnoshevanie2.id("ability/probe/appraisal_damage_health");
        try{
            armor.setBaseValue(0);maximum.addTransientModifier(new AttributeModifier(modifier,10_000_000,AttributeModifier.Operation.ADD_VALUE));
            for(var kind:List.of(Kind.DAMAGE,Kind.MAGIC_DAMAGE)){
                var attack=effect(kind,"stone",1_000_000,Target.DIRECT,Filter.HOSTILE);
                require(quality(item,attack)>=10000,"million-HP primitive damage cannot be cheap: "+kind);
                enemy.removeAllEffects();enemy.setAbsorptionAmount(0);enemy.setHealth(enemy.getMaxHealth());enemy.damageCooldownTime=0;
                float before=enemy.getHealth();NexusAbilityEffects.apply(attack.action(),actor,enemy,enemy.position(),item);
                require(Math.abs((before-enemy.getHealth())-1_000_000)<2,"native primitive "+kind+" must apply its real million damage before appraisal calibration");
                calibration(item,program(attack),.5,"million damage "+kind);
            }
        }finally{maximum.removeModifier(modifier);armor.setBaseValue(oldArmor);enemy.setHealth(Math.min(enemy.getHealth(),enemy.getMaxHealth()));enemy.damageCooldownTime=0;}
        checks.add("Appraisal edge: raw DAMAGE and MAGIC_DAMAGE million-power actions each deal native millionHP and price>=10000; low-budget calibration cannot retain their lethality cheaply");
    }
    private static void carrier(ServerLevel level,LivingEntity actor,LivingEntity enemy,List<String> checks){
        var item=Items.DIAMOND_SWORD.getDefaultInstance();
        var repairSelf=effect(Kind.REPAIR,"stone",item.getMaxDamage(),Target.SELF,Filter.LIVING);
        var repairEnemy=effect(Kind.REPAIR,"stone",item.getMaxDamage(),Target.DIRECT,Filter.HOSTILE);
        double self=NexusAbilityMetrics.signedUtility(program(repairSelf),item),hostile=NexusAbilityMetrics.signedUtility(program(repairEnemy),item);
        require(self>0&&close(self,hostile),"repair utility must follow its carrier and ignore the selected target");
        item.setDamageValue(item.getMaxDamage()-1);float enemyHealth=enemy.getHealth();
        NexusAbilityEffects.apply(repairEnemy.action(),actor,enemy,enemy.position(),item);
        require(item.getDamageValue()==0&&enemy.getHealth()==enemyHealth,"repair aimed at an enemy actually repairs only its own carrier");
        var shield=effect(Kind.ABSORPTION,"stone",40,Target.SELF,Filter.LIVING);
        double shieldAlone=quality(item,shield),withRepair=quality(item,shield,repairEnemy);
        require(withRepair+1e-6>=shieldAlone,"a beneficial carrier repair cannot discount a renewable forty-HP shield");
        var wear=effect(Kind.DAMAGE_ITEM,"stone",item.getMaxDamage(),Target.SELF,Filter.LIVING);
        item.setDamageValue(item.getMaxDamage()-1);
        double worn=quality(item,shield,wear);
        require(worn+1e-6>=shieldAlone,"already saturated nonbreaking durability damage cannot discount renewable defense");
        int saturated=item.getDamageValue();
        for(int tick=0;tick<4;tick++)NexusAbilityEffects.apply(wear.action(),actor,actor,actor.position(),item);
        require(!item.isEmpty()&&item.getDamageValue()==saturated,"repeated DAMAGE_ITEM at maxDamage-1 has no further native cost and never breaks the carrier");
        checks.add("Appraisal edge: native repair affects only carrier regardless of target; repair and exhausted nonbreaking wear cannot lower renewable shield price");
        calibration(item,program(shield,repairEnemy),.5,"carrier repair plus shield");
    }
    private static void levitation(ServerLevel level,LivingEntity enemy,List<String> checks){
        var item=Items.STICK.getDefaultInstance();double previousQuality=-1,previousVelocity=-1;
        NexusAbility strongest=null;
        for(int amp:new int[]{0,4,1000}){
            var effect=effect(Kind.MOB_EFFECT,"levitation",amp,Target.DIRECT,Filter.HOSTILE);
            double quality=quality(item,effect);
            enemy.removeEffect(MobEffects.LEVITATION);enemy.setDeltaMovement(Vec3.ZERO);enemy.setOnGround(false);
            enemy.addEffect(new MobEffectInstance(MobEffects.LEVITATION,200,amp));
            double velocity;
            try{enemy.travel(Vec3.ZERO);velocity=enemy.getDeltaMovement().y;}
            finally{enemy.removeEffect(MobEffects.LEVITATION);}
            require(quality>previousQuality&&velocity>previousVelocity,"levitation native velocity and practical offensive cost must grow with amplifier "+amp);
            previousQuality=quality;previousVelocity=velocity;strongest=program(effect);
        }
        require(previousQuality>10&&previousVelocity>1,"levitation1000 cannot remain a low-quality ordinary debuff");
        calibration(item,strongest,.5,"levitation1000");
        var calibrated=item.get(Content.NEXUS_ABILITY).effects().getFirst().action().parameters().power();
        require(calibrated<1000||NexusRelicAppraisal.quality(item,0)>10,"low-budget calibration cannot retain levitation1000 at a cheap displayed price");
        enemy.setDeltaMovement(Vec3.ZERO);
        checks.add("Appraisal edge: actual native levitation amp0/4/1000 increases vertical impulse and price; low-budget calibration weakens the launch or retains an honest expensive floor");
    }
    private static void resistance(ServerLevel level,LivingEntity actor,List<String> checks){
        var item=Items.STICK.getDefaultInstance();double previousQuality=-1;
        var maximum=actor.getAttribute(Attributes.MAX_HEALTH);double original=maximum.getBaseValue();maximum.setBaseValue(100);
        try{
            for(int amp:new int[]{0,3,4}){
                actor.removeAllEffects();actor.setHealth(100);actor.damageCooldownTime=0;
                var effect=effect(Kind.SHIELD,"stone",amp,Target.SELF,Filter.LIVING);
                NexusAbilityEffects.apply(effect.action(),actor,actor,actor.position(),item);
                float before=actor.getHealth();actor.hurtServer(level,level.damageSources().generic(),10);float damage=before-actor.getHealth();
                float expected=amp==0?8:amp==3?2:0;
                require(Math.abs(damage-expected)<.001,"native resistance damage reduction differs at amplifier "+amp+": "+damage);
                double quality=quality(item,effect);require(quality>previousQuality,"renewable resistance cost must grow toward immunity");
                double minimum=amp==0?4.9:amp==3?79:9999;
                require(quality>=minimum,"renewable resistance"+(amp+1)+" practical price is too low: "+quality);
                previousQuality=quality;
            }
            var immunity=program(effect(Kind.SHIELD,"stone",4,Target.SELF,Filter.LIVING));
            calibration(item,immunity,.5,"renewable resistanceV");
            double power=item.get(Content.NEXUS_ABILITY).effects().getFirst().action().parameters().power();
            require(power<4||NexusRelicAppraisal.quality(item,0)>=9999,"low-budget calibration cannot preserve cheap native immunity");
        }finally{actor.removeAllEffects();maximum.setBaseValue(original);actor.setHealth(Math.min(actor.getHealth(),actor.getMaxHealth()));actor.damageCooldownTime=0;}
        checks.add("Appraisal edge: real native resistance I/IV/V yields8/2/0 damage from ten; renewable protection gets inverse effective-health price, including expensive immunity");
    }
    private static void undeadHealing(ServerLevel level,LivingEntity actor,LivingEntity enemy,List<String> checks){
        require(enemy.isInvertedHealAndHarm(),"native zombie must invert healing");
        var item=Items.STICK.getDefaultInstance();double previousQuality=-1,previousDamage=-1;NexusAbility strongest=null;
        var maximum=enemy.getAttribute(Attributes.MAX_HEALTH);double original=maximum.getBaseValue();
        var modifier=Govnoshevanie2.id("ability/probe/appraisal_health");
        try{
            for(int amp:new int[]{0,5,29}){
                maximum.removeModifier(modifier);maximum.setBaseValue(1000);
                if(amp==29)maximum.addTransientModifier(new AttributeModifier(modifier,10_000_000_000d,AttributeModifier.Operation.ADD_VALUE));
                enemy.removeAllEffects();enemy.setAbsorptionAmount(0);enemy.setHealth(enemy.getMaxHealth());enemy.damageCooldownTime=0;
                double before=enemy.getHealth();MobEffects.INSTANT_HEALTH.value().applyInstantaneousEffect(level,actor,actor,enemy,amp,1);double damage=before-enemy.getHealth();
                double expected=Math.scalb(6d,amp);
                require(Math.abs(damage-expected)<=Math.max(.001,expected*1e-6),"native healing-to-undead damage must be6*2^amp, amp="+amp+" actual="+damage);
                var effect=effect(Kind.MOB_EFFECT,"instant_health",amp,Target.DIRECT,Filter.UNDEAD);
                double quality=quality(item,effect);
                require(quality>previousQuality&&damage>previousDamage,"undead healing lethality and cost must grow with amplifier "+amp);
                previousQuality=quality;previousDamage=damage;strongest=program(effect);
            }
            require(previousDamage>1e9&&previousQuality>1000,"multi-billion native undead damage cannot be appraised as a small capped heal");
            calibration(item,strongest,.5,"instant_health29 versus undead");
            double power=item.get(Content.NEXUS_ABILITY).effects().getFirst().action().parameters().power();
            require(power<29||NexusRelicAppraisal.quality(item,0)>1000,"calibration cannot retain cheap multi-billion undead damage");
        }finally{maximum.removeModifier(modifier);maximum.setBaseValue(original);enemy.setHealth(Math.min(enemy.getHealth(),enemy.getMaxHealth()));enemy.damageCooldownTime=0;}
        checks.add("Appraisal edge: native healing potion on zombie deals6,192,and3.22billion damage at amp0/5/29; cost and calibration follow damage instead of capped healing");
    }
    private static void calibration(ItemStack item,NexusAbility original,double target,String label){
        item.set(Content.NEXUS_ABILITY,original);
        var result=NexusRelicAppraisal.calibrate(item,target,0);double actual=NexusRelicAppraisal.quality(item,0);
        require(actual<=target+1e-4||result.floorQuality()>=target&&actual+1e-4>=result.floorQuality(),"calibration must meet budget or report its true irreducible floor: "+label+" actual="+actual+" floor="+result.floorQuality());
        var repaired=item.get(Content.NEXUS_ABILITY);
        require(repaired.trigger().equals(original.trigger())&&repaired.conditions().equals(original.conditions())
                &&repaired.cooldownTicks()==original.cooldownTicks(),"calibration cannot hide power by changing trigger/chance/cooldown: "+label);
        require(repaired.effects().size()==original.effects().size(),"calibration cannot silently reroll the effect count: "+label);
        for(int i=0;i<original.effects().size();i++){
            var before=original.effects().get(i);var after=repaired.effects().get(i);
            require(before.position().equals(after.position())&&before.target().equals(after.target())
                    &&before.action().kind()==after.action().kind()&&before.action().registryId().equals(after.action().registryId())
                    &&before.action().parameters().duration()==after.action().parameters().duration()
                    &&before.action().parameters().radius()==after.action().parameters().radius()
                    &&before.action().parameters().count()==after.action().parameters().count(),
                    "calibration changes only the effect's intended power parameter: "+label);
        }
    }
    private static Effect effect(Kind kind,String id,double power,Target target,Filter filter){
        return new Effect(new PositionSpec(target==Target.SELF?Position.SELF_FEET:Position.TARGET,0,0,0,8),new TargetSpec(target,filter),
                new ActionSpec(kind,Identifier.withDefaultNamespace(id),new Parameters(power,200,0,1)));
    }
    private static NexusAbility program(Effect... effects){return new NexusAbility("use_air",Conditions.ALWAYS,List.of(effects),20);}
    private static double quality(ItemStack item,Effect... effects){item.set(Content.NEXUS_ABILITY,program(effects));return NexusRelicAppraisal.quality(item,0);}
    private static boolean close(double first,double second){return Math.abs(first-second)<1e-8*Math.max(1,Math.max(Math.abs(first),Math.abs(second)));}
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
