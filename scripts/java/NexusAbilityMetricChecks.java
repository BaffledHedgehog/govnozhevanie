package dev.govnoshevanie2;

import java.util.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.util.RandomSource;
import static dev.govnoshevanie2.NexusAbility.*;

/** Counterexamples, not an implementation mirror: recipient, ordering, uptime and actual native actions. */
final class NexusAbilityMetricChecks {
    static void run(ServerLevel level,List<String> checks){
        var heal=effect(Kind.HEAL,Target.SELF,4,200);
        var healEnemy=effect(Kind.HEAL,Target.DIRECT,4,200);
        var damage=effect(Kind.DAMAGE,Target.DIRECT,4,200);
        var selfDamage=effect(Kind.DAMAGE,Target.SELF,4,200);
        require(score(heal)>0&&score(healEnemy)==0,"healing enemy rated as a player bonus");
        require(score(damage)>0&&score(selfDamage)==0,"self damage rated as a player bonus");
        require(score(effect(Kind.SET_HEALTH,Target.DIRECT,1,200))>score(effect(Kind.SET_HEALTH,Target.DIRECT,100,200)),"high enemy SET_HEALTH should not be a stronger attack");
        var buff=effect(Kind.SPEED,Target.SELF,1,200);
        equal(score(buff,buff),score(buff),"identical status counted twice");
        equal(score(effect(Kind.SPEED,Target.SELF,1,100000)),score(buff),"duration above full uptime inflated quality");
        equal(score(effect(Kind.FIRE,Target.DIRECT,1,200),effect(Kind.EXTINGUISH,Target.DIRECT,1,200)),0,"fire removed in same activation still counted");
        var clear=withRegistry(effect(Kind.CLEAR_EFFECT,Target.SELF,1,200),"speed");
        equal(score(buff,clear),0,"clear did not remove prior native status score");
        equal(score(buff,effect(Kind.CLEAR_ALL_EFFECTS,Target.SELF,1,200)),0,"clear all did not remove prior native status score");
        var stop=effect(Kind.STOP_MOTION,Target.DIRECT,1,200);
        equal(score(effect(Kind.PUSH,Target.DIRECT,10,200),stop),score(stop),"stop did not replace impulse benefit");
        require(score(heal,selfDamage)==0,"opposite health changes summed as separate benefits");
        equal(score(damage,damage),score(damage),"same-tick damage ignores native hurt delay");
        require(score(effect(Kind.PUSH,Target.SELF,100,20))==0,"self radial impulse is a zero direction");
        equal(score(effect(Kind.SATURATION,Target.SELF,20,200)),score(effect(Kind.SATURATION,Target.SELF,1e100,200)),"saturation overflow inflated utility");
        var poison=withRegistry(effect(Kind.MOB_EFFECT,Target.DIRECT,0,200),"poison");
        require(score(poison)>0&&score(withRegistry(effect(Kind.MOB_EFFECT,Target.SELF,0,200),"poison"))==0,"poison polarity");
        var a=ability("tick",Conditions.ALWAYS,List.of(buff),20);
        var rare=ability("tick",new Conditions(.1,0,1,0,Flag.ANY),List.of(buff),20);
        require(value(rare)<value(a),"chance ignored");
        require(value(ability("tick_full_health",new Conditions(1,0,.5,0,Flag.ANY),List.of(buff),20))==0,"impossible health window");
        require(value(ability("tick_ground",new Conditions(1,0,1,0,Flag.AIRBORNE),List.of(buff),20))==0,"impossible state intersection");
        require(value(ability("death",new Conditions(1,.1,1,0,Flag.ANY),List.of(damage),20))==0,"dead actor cannot meet a positive-health condition");
        var death=NexusAbilityMetrics.prepare(ability("death",new Conditions(1,.1,1,0,Flag.ANY),List.of(damage),20),new ItemStack(Items.STICK),false);
        require(death.conditions().minHealth()==0&&value(death)==0
                &&!NexusAbilityTriggers.candidates(new ItemStack(Items.STICK)).contains("death"),
                "excluded death trigger still earns quality or enters the generation pool");
        require(value(ability("login",Conditions.ALWAYS,List.of(heal),20))<score(heal),"rare event rated as spam use");
        require(value(ability("use_air",Conditions.ALWAYS,List.of(effect(Kind.DAMAGE,Target.DIRECT,1e30,20)),20))>1e25,"numeric tail was capped by quality metric");
        equal(score(effect(Kind.DAMAGE,Target.DIRECT,Float.MAX_VALUE,20)),score(effect(Kind.DAMAGE,Target.DIRECT,1e100,20)),"native float overflow must not inflate damage quality");
        require(NexusAbilityMetrics.attribute(Identifier.withDefaultNamespace("movement_speed"),.2,AttributeModifier.Operation.ADD_MULTIPLIED_BASE)>0,"attribute operation");
        equal(NexusAbilityMetrics.attribute(Identifier.withDefaultNamespace("knockback_resistance"),1,AttributeModifier.Operation.ADD_MULTIPLIED_BASE),0,"multiplying zero base inflated attribute");
        require(NexusAbilityMetrics.attribute(Identifier.withDefaultNamespace("burning_time"),1,AttributeModifier.Operation.ADD_VALUE)<0,"harmful attribute valued positively");
        require(NexusAbilityMetrics.attribute(Identifier.withDefaultNamespace("sneaking_speed"),.5,AttributeModifier.Operation.ADD_MULTIPLIED_BASE)>0,"native sneak base lost");
        require(NexusAbilityMetrics.potion(Identifier.withDefaultNamespace("wither"),256)<NexusAbilityMetrics.potion(Identifier.withDefaultNamespace("wither"),255),"high native periodic damage power lost");
        var multA=withRegistry(effect(Kind.ATTR_MULTIPLY_TOTAL,Target.SELF,1,200),"attack_damage");
        var multB=withRegistry(effect(Kind.ATTR_MULTIPLY_TOTAL,Target.SELF,2,200),"attack_damage");
        require(score(multA,multB)>score(multA)+score(multB),"temporary total attribute multipliers lost synergy");

        var prepared=NexusAbilityMetrics.prepare(ability("use_air",Conditions.ALWAYS,List.of(buff,clear,buff),20),new ItemStack(Items.STICK),false);
        require(prepared.effects().size()==1&&prepared.effects().getFirst().action().kind()==Kind.SPEED,"new generation retains self-cancelling/duplicate status");
        int positive=0;var kinds=EnumSet.noneOf(Kind.class);
        for(int i=0;i<4096;i++){
            var stack=new ItemStack(i%3==0?Items.DIAMOND_PICKAXE:i%3==1?Items.BOW:Items.APPLE);
            var generated=NexusItemAbilityGenerator.generate(stack,RandomSource.create(i*7919L+17),1,i%12/3.0);
            require(value(generated,stack)>0,"dead generated program seed="+i+" "+generated);
            require(NexusAbility.CODEC.encodeStart(com.mojang.serialization.JsonOps.INSTANCE,generated).result().isPresent(),"generated target codec invalid");
            positive++;for(var e:generated.effects())kinds.add(e.action().kind());
        }
        checks.add("typed utility: recipient/order/uptime/native-cap/condition/tail/attribute-synergy counterexamples; "+positive+" positive generated programs, "+kinds.size()+" action kinds");

        double shallow=0,deep=0;
        var items=List.of(Items.DIAMOND_SWORD,Items.DIAMOND_PICKAXE,Items.DIAMOND_HELMET,Items.APPLE,Items.BOW,Items.ENDER_PEARL);
        for(int i=0;i<192;i++){
            double unit=(i+.5)/192;
            shallow+=NexusArtifacts.storedQuality(NexusArtifacts.rollLoot(items.get(i%items.size()).getDefaultInstance(),level.getServer(),1,unit,0));
            deep+=NexusArtifacts.storedQuality(NexusArtifacts.rollLoot(items.get(i%items.size()).getDefaultInstance(),level.getServer(),20,unit,0));
        }
        require(deep>shallow,"actual artifact appraisal does not improve on average by Nexus20: "+deep+" / "+shallow);
        checks.add("actual item population: 192 paired rolls across six carriers, mean quality Nexus1="+shallow/192+", Nexus20="+deep/192);

        var player=ProbeActors.create(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"GV2Utility"));
        try{
            player.setPos(net.minecraft.world.phys.Vec3.atCenterOf(level.getRespawnData().pos()));
            player.getFoodData().setFoodLevel(20);player.getFoodData().setSaturation(0);
            NexusAbilityEffects.apply(effect(Kind.SATURATION,Target.SELF,4,200).action(),player,player,player.position(),new ItemStack(Items.STICK));
            require(player.getFoodData().getSaturationLevel()==4&&player.getFoodData().getFoodLevel()==20,"native saturation action did not restore saturation");
            NexusAbilityEffects.apply(buff.action(),player,player,player.position(),new ItemStack(Items.STICK));
            require(player.hasEffect(MobEffects.SPEED),"native buff not applied");
            NexusAbilityEffects.apply(clear.action(),player,player,player.position(),new ItemStack(Items.STICK));
            require(!player.hasEffect(MobEffects.SPEED),"native clear did not cancel status");
            player.igniteForSeconds(10);NexusAbilityEffects.apply(effect(Kind.EXTINGUISH,Target.SELF,1,200).action(),player,player,player.position(),new ItemStack(Items.STICK));
            require(!player.isOnFire(),"native extinguish did not cancel fire");
            checks.add("native metrics fixtures: player saturation works without adding hunger; status and fire cancellation match estimates");
        }finally{player.removeAllEffects();player.discard();}
    }
    private static Effect withRegistry(Effect e,String id){return new Effect(e.position(),e.target(),new ActionSpec(e.action().kind(),Identifier.withDefaultNamespace(id),e.action().parameters()));}
    private static Effect effect(Kind k,Target t,double p,int duration){return new Effect(new PositionSpec(t==Target.SELF?Position.SELF_FEET:Position.TARGET,0,0,0,8),new TargetSpec(t,Filter.LIVING),new ActionSpec(k,Identifier.withDefaultNamespace("stone"),new Parameters(p,duration,3,1)));}
    private static NexusAbility ability(String trigger,Conditions c,List<Effect> effects,int cooldown){return new NexusAbility(trigger,c,effects,cooldown);}
    private static double score(Effect...e){return value(ability("use_air",Conditions.ALWAYS,List.of(e),20));}
    private static double value(NexusAbility a){return value(a,new ItemStack(Items.STICK));}
    private static double value(NexusAbility a,ItemStack stack){return NexusItemAbilityGenerator.utility(a,stack);}
    private static void equal(double actual,double expected,String message){require(Math.abs(actual-expected)<1e-8,message+": "+actual+" != "+expected);}
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
