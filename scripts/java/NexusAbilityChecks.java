package dev.govnoshevanie2;

import com.mojang.serialization.JsonOps;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Items;
import java.util.*;

/** Console-only codec/generator checks; does not execute world-changing programs. */
public final class NexusAbilityChecks {
    public static void run(List<String> checks){
        int singles=0,doubles=0;var kinds=new HashSet<NexusAbility.Kind>();
        for(int i=0;i<4096;i++){
            var stack=(i%2==0?Items.DIAMOND_SWORD:Items.APPLE).getDefaultInstance();
            var ability=NexusItemAbilityGenerator.generate(stack,RandomSource.create(i*7919L+17),i%50,1);
            require(NexusAbilityTriggers.compatible(ability.trigger(),stack),"invalid trigger capability");
            if(ability.effects().size()==1)singles++;if(ability.effects().size()==2)doubles++;
            require(ability.effects().size()>=1&&ability.effects().stream().allMatch(NexusAbility.Effect::compatible),"invalid typed targets");
            for(var effect:ability.effects())kinds.add(effect.action().kind());
            if(i<64){var json=NexusAbility.CODEC.encodeStart(JsonOps.INSTANCE,ability).getOrThrow();require(NexusAbility.CODEC.parse(JsonOps.INSTANCE,json).getOrThrow().equals(ability),"ability codec round trip");}
            require(Double.isFinite(NexusItemAbilityGenerator.utility(ability,stack)),"nonfinite utility");
        }
        require(singles>3000&&singles<3500&&doubles>450&&doubles<800,"effect count weights");
        var seedAbility=NexusItemAbilityGenerator.generate(Items.APPLE.getDefaultInstance(),RandomSource.create(7),1,1);
        var longProgram=new NexusAbility(seedAbility.trigger(),seedAbility.conditions(),Collections.nCopies(64,seedAbility.effects().getFirst()),Integer.MAX_VALUE);
        require(NexusAbility.CODEC.parse(JsonOps.INSTANCE,NexusAbility.CODEC.encodeStart(JsonOps.INSTANCE,longProgram).getOrThrow()).getOrThrow().effects().size()==64,"no fixed ten-effect codec ceiling");
        require(kinds.size()>=48,"action family reachability "+kinds.size());
        checks.add("abilities: 4096 compatible typed programs, weighted unbounded effect count, 48+ native families, codec round trips");
    }
    public static void run(net.minecraft.server.level.ServerLevel level,net.minecraft.world.phys.Vec3 at,List<String> checks){
        run(checks);
        var actor=net.minecraft.world.entity.EntityTypes.COW.create(level,net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
        var target=net.minecraft.world.entity.EntityTypes.ZOMBIE.create(level,net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
        require(actor!=null&&target!=null,"native ability fixture actors");actor.setPos(at);target.setPos(at.add(2,0,0));
        try{
            var params=new NexusAbility.Parameters(1,40,2,1);
            var heal=new NexusAbility.ActionSpec(NexusAbility.Kind.HEAL,net.minecraft.resources.Identifier.withDefaultNamespace("stone"),params);
            var effect=new NexusAbility.Effect(new NexusAbility.PositionSpec(NexusAbility.Position.SELF_FEET,0,0,0,6),new NexusAbility.TargetSpec(NexusAbility.Target.SELF,NexusAbility.Filter.LIVING),heal);
            var ability=new NexusAbility("use_air",NexusAbility.Conditions.ALWAYS,List.of(effect),100);
            var stack=Items.AMETHYST_SHARD.getDefaultInstance();stack.set(Content.NEXUS_ABILITY,ability);
            actor.setHealth(actor.getMaxHealth()-4);float before=actor.getHealth();NexusAbilityRuntime.fire("use_air",actor,null,at,stack);require(actor.getHealth()>before,"actual heal activation");
            actor.setHealth(before);NexusAbilityRuntime.fire("use_air",actor,null,at,stack);require(actor.getHealth()==before,"per-ability cooldown");
            float hp=target.getHealth();NexusAbilityEffects.apply(new NexusAbility.ActionSpec(NexusAbility.Kind.MAGIC_DAMAGE,net.minecraft.resources.Identifier.withDefaultNamespace("stone"),params),actor,target,target.position(),stack);require(target.getHealth()<hp,"actual magic damage");
            NexusMobAbilities.attach(actor,List.of(ability),1);
            var output=net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess());actor.saveWithoutId(output);
            var copy=net.minecraft.world.entity.EntityTypes.COW.create(level,net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);copy.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess(),output.buildResult()));
            require(NexusMobAbilities.abilities(copy).equals(List.of(ability)),"native attachment ability persistence");copy.discard();
            var projectile=new NexusAbility.ActionSpec(NexusAbility.Kind.PROJECTILE,net.minecraft.resources.Identifier.withDefaultNamespace("arrow"),params);
            NexusAbilityEffects.apply(projectile,actor,null,actor.getEyePosition(),stack);
            boolean direction=false;
            for(var entity:level.getEntities(null,net.minecraft.world.phys.AABB.ofSize(actor.getEyePosition(),8,8,8)))if(entity instanceof net.minecraft.world.entity.projectile.Projectile arrow&&arrow.getOwner()==actor){direction=arrow.getDeltaMovement().normalize().dot(actor.getLookAngle())>.99;arrow.discard();}
            require(direction,"native projectile owner and look direction");
            var crowd=new ArrayList<net.minecraft.world.entity.Mob>();
            try{
                for(int n=0;n<81;n++){
                    var cow=net.minecraft.world.entity.EntityTypes.COW.create(level,net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
                    cow.setNoAi(true);cow.setPos(at.add(n==80?.5:4,0,n==80?0:(n%9)*.01));crowd.add(cow);
                    require(level.addFreshEntity(cow),"dense target native insertion");
                }
                var damage=new NexusAbility.ActionSpec(NexusAbility.Kind.DAMAGE,net.minecraft.resources.Identifier.withDefaultNamespace("stone"),params);
                var nearest=new NexusAbility.Effect(effect.position(),new NexusAbility.TargetSpec(NexusAbility.Target.NEAREST,NexusAbility.Filter.MOB),damage);
                var weapon=Items.AMETHYST_SHARD.getDefaultInstance();weapon.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",NexusAbility.Conditions.ALWAYS,List.of(nearest),100));
                var closest=crowd.getLast();float health=closest.getHealth();NexusAbilityRuntime.fire("use_air",actor,null,at,weapon);
                require(closest.getHealth()<health,"closest last-inserted target survives crowd collection cap");
                require(crowd.subList(0,80).stream().allMatch(cow->cow.getHealth()==cow.getMaxHealth()),"nearest program hits only closest mob");
                checks.add("abilities crowd: nearest of 81 native mobs is selected after filtering with bounded retained targets");
            }finally{crowd.forEach(net.minecraft.world.entity.Entity::discard);}
            checks.add("abilities runtime: healing, cooldown, credited magic damage, projectile direction/owner, native mob attachment round trip");
        }finally{actor.discard();target.discard();}
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
