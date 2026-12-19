package dev.govnoshevanie2;

import java.util.*;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Fixed capability counterexamples plus seeded production generation, without executing effects. */
final class NexusRelicPolicyChecks {
    static void run(List<String> checks) {
        var armor=Items.DIAMOND_CHESTPLATE.getDefaultInstance();
        require(!NexusRelicPolicy.allowsKind(armor,"hurt",Kind.SHEAR),"armor permits shearing");
        require(!NexusRelicPolicy.allowsKind(armor,"tick_lava",Kind.WEBBREAK),"lava-only armor can still search for buried cobwebs");
        var overconstrained=new Conditions(.94,0,.36,0,Flag.SNEAKING);
        var usable=NexusRelicPolicy.usableConditions("hit_entity_armor_bypass",overconstrained);
        require(usable.chance()==overconstrained.chance()&&usable.minHealth()==0&&usable.maxHealth()==1&&usable.flag()==Flag.ANY,
                "damage subtype retained extra low-health/crouching restrictions");
        var haste=new ActionSpec(Kind.ACTIVE_ACTION,Govnoshevanie2.id("active/haste_rune"),new Parameters(0,17,1.599,2));
        var expanded=NexusRelicPolicy.usableParameters(haste);
        require(expanded.duration()==255&&expanded.radius()>=6&&expanded.count()==2,"short rune duration/radius not expanded");
        var speed=new ActionSpec(Kind.SPEED,Identifier.withDefaultNamespace("stone"),new Parameters(.1,33,1.8,1));
        require(NexusRelicPolicy.usableParameters(speed).duration()==495,"short speed duration not multiplied fifteenfold");
        for(var item:List.of(Items.BOW,Items.CROSSBOW,Items.TRIDENT,Items.DIAMOND_SWORD)) {
            var stack=item.getDefaultInstance();
            for(var event:List.of("smelt","mine_start","block_break","death"))
                require(!NexusRelicPolicy.allowsTrigger(stack,event),"weapon permits inappropriate event: "+event);
        }
        var stone=Identifier.withDefaultNamespace("stone");
        for(var kind:List.of(Kind.HEAL,Kind.DAMAGE,Kind.MAGIC_DAMAGE,Kind.AIR,Kind.FOOD,Kind.XP,Kind.SATURATION,Kind.LAUNCH,Kind.PUSH,Kind.PULL,Kind.DASH,Kind.VORTEX,Kind.VELOCITY_LOOK,Kind.SMELT_OUTPUT,Kind.SMELT_EXPERIENCE,Kind.SMELT_SPEED)) {
            var stack=Items.ECHO_SHARD.getDefaultInstance();boolean smelt=NexusRelicPolicy.smelting(kind);
            var action=new ActionSpec(kind,stone,new Parameters(smelt?.2:4,40,1,1));
            stack.set(Content.NEXUS_ABILITY,new NexusAbility(smelt?"smelt":"use_air",Conditions.ALWAYS,
                    List.of(new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,1),new TargetSpec(Target.SELF,Filter.PLAYER),action)),20));
            NexusRelicAppraisal.calibrate(stack,0,0);
            require(stack.get(Content.NEXUS_ABILITY).effects().getFirst().action().parameters().power()
                    >=NexusRelicPolicy.minimumPower(action),"appraisal calibration crossed policy floor for "+kind);
        }
        var carriers=List.of(Items.DIAMOND_CHESTPLATE,Items.BOW,Items.CROSSBOW,Items.TRIDENT,Items.DIAMOND_SWORD,Items.DIAMOND_AXE,Items.ECHO_SHARD,Items.FURNACE);
        for(int i=0;i<4096;i++) {
            var stack=carriers.get(i%carriers.size()).getDefaultInstance();
            var ability=NexusItemAbilityGenerator.generate(stack,RandomSource.create(0x504f4c494359L+i*7919L),1,1);
            require(NexusRelicPolicy.allowsTrigger(stack,ability.trigger()),"generated forbidden trigger at seed index "+i);
            if(ability.trigger().equals("smelt"))require(ability.conditions().equals(Conditions.ALWAYS),"generated smelting conditions are not unconditional");
            for(var effect:ability.effects()) {
                require(NexusRelicPolicy.allowsKind(stack,ability.trigger(),effect.action().kind()),"generated forbidden action at seed index "+i);
                require(effect.action().parameters().power()+1e-9>=NexusRelicPolicy.minimumPower(effect.action()),"generated power below policy floor: "+ability.trigger()+"/"+effect.action().kind()+"/"+effect.action().parameters().power());
                if(NexusRelicPolicy.timedBenefit(effect.action()))require(effect.action().parameters().duration()>=200,"generated status lasts below ten seconds");
                require(effect.position().range()>=12||ability.trigger().equals("smelt")||effect.target().mode()==Target.SELF,"generated search range below twelve blocks");
                if(effect.action().kind()==Kind.ACTIVE_ACTION)require(effect.action().parameters().radius()>=6,"active radius below six blocks");
            }
        }
        checks.add("relic policy: excludes lava/cobweb armor and compound restrictive conditions; duration x15 minimum10s, range minimum12 and active radius6; nonzero integer/saturation calibration floors; 4096 seeded production programs preserve semantics");
    }
    private static void require(boolean valid,String message) {if(!valid)throw new AssertionError(message);}
}
