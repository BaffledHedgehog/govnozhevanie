package dev.govnoshevanie2;

import com.mojang.serialization.JsonOps;
import java.util.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import static dev.govnoshevanie2.NexusAbility.*;
import static dev.govnoshevanie2.NexusActiveActionCatalog.*;

/** Console-only catalogue, generation and native payload counterexamples. */
final class NexusActiveActionChecks {
    static void run(ServerLevel level,List<String> checks){
        catalogue(checks);
        generation(checks);
        geometry(checks);
        payloads(level,checks);
        delivery(level,checks);
    }
    private static void catalogue(List<String> checks){
        require(all().size()==200,"active catalogue count");
        var ids=new HashSet<Identifier>();var semantics=new HashSet<String>();
        int helpful=0;
        for(var definition:all()){
            require(ids.add(definition.id()),"duplicate active ID");
            require(semantics.add(definition.payload()+"/"+definition.delivery()),"duplicate delivery/payload semantics");
            require(find(definition.id())==definition,"catalogue lookup disagrees");
            if(definition.beneficial())helpful++;
            var action=action(definition.payload(),definition.delivery(),4);
            var ability=new NexusAbility("use_air",Conditions.ALWAYS,List.of(new Effect(new PositionSpec(Position.AIM,0,0,0,12),new TargetSpec(Target.POINT,Filter.ANY),action)),20);
            var json=NexusAbility.CODEC.encodeStart(JsonOps.INSTANCE,ability).getOrThrow();
            require(NexusAbility.CODEC.parse(JsonOps.INSTANCE,json).getOrThrow().equals(ability),"active action codec round trip "+definition.id());
            double utility=NexusActiveActions.utility(action);
            require(Double.isFinite(utility)&&utility>0,"nonpositive active utility "+definition.id()+" "+utility);
        }
        require(helpful==80&&semantics.size()==200,"missing offensive/support action families");
        checks.add("active catalogue: 200 unique payload/delivery actions, 80 support/120 offensive, native codec round trips and finite positive appraisal");
    }
    private static void generation(List<String> checks){
        var seen=new HashSet<Identifier>();int rolled=0;
        var carriers=List.of(Items.STICK,Items.DIAMOND_SWORD,Items.DIAMOND_PICKAXE,Items.BOW,Items.APPLE);
        for(int i=0;i<32768;i++){
            var stack=carriers.get(i%carriers.size()).getDefaultInstance();
            var ability=NexusItemAbilityGenerator.generate(stack,RandomSource.create(i*104729L+0x414354495645L),1,1);
            for(var effect:ability.effects())if(effect.action().kind()==Kind.ACTIVE_ACTION){
                require(NexusActiveActions.isActiveTrigger(ability.trigger()),"composed active action rolled a passive-only event");
                require(effect.target().mode()==Target.POINT,"composed active action multiplied through entity delivery");
                require(find(effect.action().registryId())!=null,"unknown generated active registry ID");
                seen.add(effect.action().registryId());rolled++;
            }
        }
        require(seen.size()==200,"active generator did not reach all200 definitions: "+seen.size());
        checks.add("active generation: all200 definitions reached across32768 seeded carrier programs; "+rolled+" composed actions retained");
    }
    private static void geometry(List<String> checks){
        var origin=Vec3.ZERO;var direction=new Vec3(0,0,1);
        require(NexusActiveActions.inShape(Delivery.NOVA,origin,direction,new Vec3(0,0,-2),12,4),"nova missed rear target");
        require(!NexusActiveActions.inShape(Delivery.CONE,origin,direction,new Vec3(0,0,-2),12,4),"cone hit rear target");
        require(NexusActiveActions.inShape(Delivery.BOLT,origin,direction,new Vec3(0,0,6),12,4),"bolt missed axis");
        require(!NexusActiveActions.inShape(Delivery.BOLT,origin,direction,new Vec3(100,0,6),12,4),"bolt hit outside beam");
        require(!NexusActiveActions.inShape(Delivery.NOVA,origin,direction,new Vec3(0,0,100),12,4),"nova hit beyond radius");
        require(!NexusActiveActions.inShape(Delivery.CONE,origin,direction,new Vec3(0,0,100),12,4),"cone hit beyond range");
        checks.add("active geometry: beam axis/width, rear cone rejection, radial rear reach and range boundaries");
    }
    private static ActionSpec action(Payload payload,Delivery delivery,double power){
        return new ActionSpec(Kind.ACTIVE_ACTION,Govnoshevanie2.id("active/"+payload.name().toLowerCase(Locale.ROOT)+"_"+delivery.name().toLowerCase(Locale.ROOT)),new Parameters(power,100,6,2));
    }
    private static void payloads(ServerLevel level,List<String> checks){
        var at=Vec3.atCenterOf(level.getRespawnData().pos()).add(0,12,0);
        var actor=ProbeActors.create(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"GV2ActiveCaster"));
        actor.setPos(at);int executed=0;
        try{
            for(var payload:Payload.values()){
                var definition=all().stream().filter(d->d.payload()==payload&&d.delivery()==Delivery.NOVA).findFirst().orElseThrow();
                LivingEntity target=definition.beneficial()?ProbeActors.create(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"GV2Active"+payload.ordinal())):(payload==Payload.VENOM||payload==Payload.PURGE?EntityTypes.COW:EntityTypes.ZOMBIE).create(level,EntitySpawnReason.COMMAND);
                require(target!=null,"native active target creation");target.setPos(at.add(2,0,0));target.setHealth(definition.beneficial()?8:target.getMaxHealth());
                actor.setHealth(8);actor.setDeltaMovement(new Vec3(.5,0,0));
                float before=target.getHealth(),actorHealth=actor.getHealth();double armor=target.getAttributeValue(Attributes.ARMOR),maxHealth=target.getMaxHealth();
                var repair=new ItemStack(Items.DIAMOND_SWORD);repair.setDamageValue(20);target.setItemSlot(EquipmentSlot.MAINHAND,repair);
                double attackBefore=target.getAttribute(Attributes.ATTACK_DAMAGE)==null?0:target.getAttributeValue(Attributes.ATTACK_DAMAGE);
                double speedBefore=target.getAttribute(Attributes.ATTACK_SPEED)==null?0:target.getAttributeValue(Attributes.ATTACK_SPEED);
                try{
                    if(payload==Payload.IMMOLATION||payload==Payload.CLEANSE)target.igniteForSeconds(10);
                    if(payload==Payload.SHATTER||payload==Payload.RENEWAL)target.setTicksFrozen(200);
                    if(payload==Payload.RENEWAL)target.setAirSupply(0);
                    if(payload==Payload.PURGE||payload==Payload.CLEANSE){target.addEffect(new MobEffectInstance(MobEffects.RESISTANCE,200,0));target.addEffect(new MobEffectInstance(MobEffects.POISON,200,0));}
                    if(payload==Payload.MEND){target.addEffect(new MobEffectInstance(MobEffects.POISON,200,0));target.addEffect(new MobEffectInstance(MobEffects.WITHER,200,0));}
                    if(payload==Payload.STASIS)target.setDeltaMovement(new Vec3(1,1,1));
                    NexusActivePayloads.apply(definition,action(payload,Delivery.NOVA,4),actor,target,at,actor.getMainHandItem());
                    switch(payload){
                        case IMPACT,DOWNDRAFT,REPULSION,MOMENTUM,SKY_BREAKER,RUPTURE,EXECUTION,BOUNTY->require(target.getHealth()<before,"native damage absent: "+payload);
                        case ARCANE->require(target.getHealth()<before&&target.hasEffect(MobEffects.GLOWING),"arcane compound behavior");
                        case EMBER->require(target.isOnFire(),"ember ignition");
                        case FROST->require(target.getTicksFrozen()>0&&target.hasEffect(MobEffects.SLOWNESS),"frost compound behavior");
                        case THUNDER->require(target.hasEffect(MobEffects.WEAKNESS)&&target.getHealth()<before,"thunder behavior");
                        case VENOM->require(target.hasEffect(MobEffects.POISON),"venom status");
                        case WITHER->require(target.hasEffect(MobEffects.WITHER)&&target.hasEffect(MobEffects.WEAKNESS),"wither compound behavior");
                        case LIFE_SIPHON->require(actor.getHealth()>actorHealth&&actor.getHealth()-actorHealth<=before-target.getHealth(),"lifesteal exceeds actual damage");
                        case HUNGER_SIPHON->require(target.getHealth()<before,"hunger siphon damage fallback");
                        case GRAVITY,UPLIFT->require(target.hasEffect(MobEffects.SLOWNESS)&&target.getDeltaMovement().lengthSqr()>0,"gravity motion/status");
                        case DISARM->require(target.hasEffect(MobEffects.WEAKNESS),"disarm weakness");
                        case ARMOR_REND->require(target.getAttributeValue(Attributes.ARMOR)<armor,"armor rend not effective");
                        case IMMOLATION->require(!target.isOnFire()&&target.getHealth()<before,"immolation did not consume fire");
                        case SHATTER->require(target.getTicksFrozen()==0&&target.getHealth()<before,"shatter did not consume freeze");
                        case PURGE->require(!target.hasEffect(MobEffects.RESISTANCE)&&target.hasEffect(MobEffects.POISON),"purge removed wrong status class");
                        case STASIS->require(target.getDeltaMovement().lengthSqr()==0&&target.hasEffect(MobEffects.SLOWNESS)&&target.hasEffect(MobEffects.WEAKNESS),"stasis compound behavior");
                        case MEND->require(target.getHealth()>before&&!target.hasEffect(MobEffects.POISON)&&!target.hasEffect(MobEffects.WITHER),"mend healing/cleansing");
                        case REJUVENATE->require(target.getHealth()>before&&target.hasEffect(MobEffects.REGENERATION),"rejuvenate compound behavior");
                        case BULWARK->require(target.getAbsorptionAmount()>0&&target.hasEffect(MobEffects.RESISTANCE),"bulwark compound behavior");
                        case HASTE->require(target.hasEffect(MobEffects.HASTE)&&target.hasEffect(MobEffects.SPEED),"haste compound behavior");
                        case RESILIENCE->require(target.hasEffect(MobEffects.REGENERATION)&&target.hasEffect(MobEffects.FIRE_RESISTANCE),"resilience compound behavior");
                        case CLEANSE->require(!target.isOnFire()&&!target.hasEffect(MobEffects.POISON)&&target.hasEffect(MobEffects.RESISTANCE),"cleanse removed beneficial status");
                        case RENEWAL->require(target.getTicksFrozen()==0&&target.getAirSupply()==target.getMaxAirSupply()&&target.hasEffect(MobEffects.WATER_BREATHING),"renewal compound behavior");
                        case FEATHER->require(target.getDeltaMovement().y>0&&target.hasEffect(MobEffects.SLOW_FALLING),"feather compound behavior");
                        case VEIL->require(target.hasEffect(MobEffects.INVISIBILITY)&&target.hasEffect(MobEffects.SPEED),"veil compound behavior");
                        case VITALITY->require(target.getMaxHealth()>maxHealth&&target.getHealth()>before,"vitality compound behavior");
                        case FORTIFY->require(target.getAttributeValue(Attributes.ARMOR)>armor&&target.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE)>0,"fortify compound behavior");
                        case FURY->require(target.getAttributeValue(Attributes.ATTACK_DAMAGE)>attackBefore&&target.getAttributeValue(Attributes.ATTACK_SPEED)>speedBefore,"fury compound behavior");
                        case REFLECT->require(target.getAbsorptionAmount()>0,"reflection shield");
                        case RECALL,PHASE_STEP->require(target.hasEffect(MobEffects.SLOW_FALLING),"teleport safety status");
                        case RESUPPLY->require(target.getMainHandItem()==repair&&repair.getDamageValue()<20&&repair.getCount()==1,"resupply must repair in place without replacement or count growth");
                    }
                    for(int i=0;i<32&&NexusAbilityJobs.pending(level)>0;i++)NexusAbilityJobs.tick(level);
                    executed++;
                }finally{target.removeAllEffects();target.clearFire();target.discard();}
            }
            noFreeLifesteal(level,actor,at);
            reflection(level,actor,at);
            checks.add("active native payloads: all40 executed with state assertions; actual-damage lifesteal, beneficial/harmful cleanse distinction, fire/freeze consumption, attribute changes and in-place repair");
        }finally{actor.removeAllEffects();actor.discard();}
        require(executed==40,"active native payload coverage");
    }
    private static void noFreeLifesteal(ServerLevel level,LivingEntity actor,Vec3 at){
        var target=EntityTypes.ZOMBIE.create(level,EntitySpawnReason.COMMAND);require(target!=null,"lifesteal target");target.setPos(at.add(2,0,0));
        try{
            actor.setHealth(4);var definition=find(action(Payload.LIFE_SIPHON,Delivery.NOVA,2).registryId());
            NexusActivePayloads.apply(definition,action(Payload.LIFE_SIPHON,Delivery.NOVA,2),actor,target,at,ItemStack.EMPTY);
            float health=actor.getHealth(),targetHealth=target.getHealth();
            NexusActivePayloads.apply(definition,action(Payload.LIFE_SIPHON,Delivery.NOVA,2),actor,target,at,ItemStack.EMPTY);
            require(actor.getHealth()==health&&target.getHealth()==targetHealth,"same-tick blocked damage granted free lifesteal");
        }finally{target.discard();}
    }
    private static void reflection(ServerLevel level,LivingEntity actor,Vec3 at){
        var defender=ProbeActors.create(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"GV2Reflect"));defender.setPos(at.add(2,0,0));
        var arrow=EntityTypes.ARROW.create(level,EntitySpawnReason.COMMAND);require(arrow!=null,"reflection projectile");
        arrow.setPos(defender.position().add(0,1,1));arrow.setDeltaMovement(new Vec3(0,0,-1));
        try{
            require(level.addFreshEntity(arrow),"reflection projectile insertion");
            var action=action(Payload.REFLECT,Delivery.NOVA,4);
            NexusActivePayloads.apply(find(action.registryId()),action,actor,defender,at,ItemStack.EMPTY);
            for(int i=0;i<128&&NexusAbilityJobs.pending(level)>0;i++)NexusAbilityJobs.tick(level);
            require(arrow.getOwner()==defender&&arrow.getDeltaMovement().z>0,"reflection did not reverse/reassign existing projectile");
        }finally{arrow.discard();defender.removeAllEffects();defender.discard();}
    }
    private static void delivery(ServerLevel level,List<String> checks){
        var spawn=level.getRespawnData().pos();
        // Keep the entire fixture inside the one chunk held by the parent probe.
        var at=new Vec3((spawn.getX()>>4)*16+8,level.getMaxY()-16,(spawn.getZ()>>4)*16+8);
        var actor=ProbeActors.create(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"GV2Delivery"));actor.setPos(at);actor.setYRot(0);actor.setXRot(0);
        var targets=new ArrayList<LivingEntity>();
        try{
            for(double z:new double[]{3,5,-3}){var target=EntityTypes.ZOMBIE.create(level,EntitySpawnReason.COMMAND);target.setNoAi(true);target.setPos(at.add(0,0,z));require(level.addFreshEntity(target),"delivery fixture insertion");targets.add(target);}
            for(var mode:Delivery.values()){
                for(var target:targets){target.setHealth(20);target.setInvulnerableTime(0);target.damageCooldownTime=0;target.setDeltaMovement(Vec3.ZERO);target.removeAllEffects();}
                var spell=new ActionSpec(Kind.ACTIVE_ACTION,Govnoshevanie2.id("active/impact_"+mode.name().toLowerCase(Locale.ROOT)),new Parameters(2,100,6,2));
                Vec3 focus=mode==Delivery.NOVA||mode==Delivery.RUNE?at:at.add(0,1.5,6);
                NexusActiveActions.cast(spell,actor,focus,ItemStack.EMPTY);
                drain(level);
                if(mode==Delivery.RUNE){require(targets.stream().allMatch(t->t.getHealth()==20),"rune fired before arming");}
                NexusActiveActions.tick(level,level.getGameTime()+20);drain(level);
                NexusActiveActions.tick(level,level.getGameTime()+20);drain(level);
                require(targets.getFirst().getHealth()<20,"delivery did not reach front target: "+mode);
                if(mode==Delivery.BOLT)require(targets.get(1).getHealth()==20&&targets.get(2).getHealth()==20,"beam must hit first target only");
                if(mode==Delivery.CONE)require(targets.get(1).getHealth()<20&&targets.get(2).getHealth()==20,"cone front/rear routing");
                if(mode==Delivery.NOVA||mode==Delivery.RUNE)require(targets.get(2).getHealth()<20,"radial delivery missed rear target: "+mode+" at "+at+" health="+targets.get(2).getHealth());
                if(mode==Delivery.CHAIN)require(targets.get(1).getHealth()<20&&targets.get(2).getHealth()==20,"chain should hit two distinct closest targets");
                require(NexusActiveActions.pending(level)==0&&NexusAbilityJobs.pending(level)==0,"delivery left pending work: "+mode);
            }
            var wall=net.minecraft.core.BlockPos.containing(at.add(0,0,1.5));var old=new ArrayList<net.minecraft.world.level.block.state.BlockState>();
            for(int y=0;y<3;y++)old.add(level.getBlockState(wall.above(y)));
            try{
                for(int y=0;y<3;y++)level.setBlock(wall.above(y),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
                for(var target:targets){target.setHealth(20);target.setInvulnerableTime(0);target.damageCooldownTime=0;}
                var spell=new ActionSpec(Kind.ACTIVE_ACTION,Govnoshevanie2.id("active/impact_bolt"),new Parameters(2,100,6,1));
                NexusActiveActions.cast(spell,actor,at.add(0,1.5,6),ItemStack.EMPTY);drain(level);
                require(targets.stream().allMatch(t->t.getHealth()==20),"beam passed through solid blocker");
                var chain=new ActionSpec(Kind.ACTIVE_ACTION,Govnoshevanie2.id("active/impact_chain"),new Parameters(2,100,6,2));
                NexusActiveActions.cast(chain,actor,at,ItemStack.EMPTY);drain(level);NexusActiveActions.tick(level,level.getGameTime()+20);drain(level);
                require(targets.stream().allMatch(t->t.getHealth()==20),"blocked chain hopped through wall or continued from unreachable target");
            }finally{for(int y=0;y<3;y++)level.setBlock(wall.above(y),old.get(y),3);}
            checks.add("active deliveries: real casts use first-hit beam, directional cone, rear-reaching nova, two unique chain targets, delayed rune; solid wall blocks beam; queues fully drain");
        }finally{for(var target:targets){target.removeAllEffects();target.discard();}actor.discard();}
    }
    private static void drain(ServerLevel level){for(int i=0;i<256&&NexusAbilityJobs.pending(level)>0;i++)NexusAbilityJobs.tick(level);require(NexusAbilityJobs.pending(level)==0,"active query/visibility work did not finish in bounded fixture");}
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
