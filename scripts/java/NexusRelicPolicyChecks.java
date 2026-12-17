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
        for(var item:List.of(Items.BOW,Items.CROSSBOW,Items.TRIDENT,Items.DIAMOND_SWORD)) {
            var stack=item.getDefaultInstance();
            for(var event:List.of("smelt","mine_start","block_break","death"))
                require(!NexusRelicPolicy.allowsTrigger(stack,event),"weapon permits inappropriate event: "+event);
        }
        var stone=Identifier.withDefaultNamespace("stone");
        for(var kind:List.of(Kind.HEAL,Kind.DAMAGE,Kind.MAGIC_DAMAGE,Kind.SMELT_OUTPUT,Kind.SMELT_EXPERIENCE,Kind.SMELT_SPEED)) {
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
                require(effect.action().parameters().power()+1e-9>=NexusRelicPolicy.minimumPower(effect.action()),"generated power below policy floor");
            }
        }
        checks.add("relic policy: armor/shearing, weapon mining/smelting/death exclusions, calibration floors including healing2 and smelting0.05, 4096 seeded production programs preserve kind/trigger semantics and unconditional thematic smelting");
    }
    private static void require(boolean valid,String message) {if(!valid)throw new AssertionError(message);}
}
