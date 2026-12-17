package dev.govnoshevanie2;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Native regressions for discarded replacement loot, counted lightning and zero air. */
final class NexusRelicUsabilityChecks {
    static void run(ServerLevel level,List<String> checks){
        var spawn=level.getRespawnData().pos();
        var pos=new BlockPos((spawn.getX()>>4)*16+8,spawn.getY()+12,(spawn.getZ()>>4)*16+8);
        require(level.hasChunkAt(pos),"usability fixture chunk not loaded");
        var old=level.getBlockState(pos);
        require(level.getBlockEntity(pos)==null,"usability fixture must preserve existing block entities");
        var box=new AABB(pos).inflate(3);var before=new HashSet<UUID>();
        for(var entity:level.getEntitiesOfClass(Entity.class,box))before.add(entity.getUUID());
        var actor=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);
        require(actor!=null,"native usability actor");actor.setPos(Vec3.atCenterOf(pos).add(0,2,0));
        var tool=new ItemStack(Items.SHEARS);
        try{
            var at=Vec3.atCenterOf(pos);
            level.setBlock(pos,Blocks.BEDROCK.defaultBlockState(),3);
            for(var kind:List.of(Kind.PLACE_BLOCK,Kind.TRANSMUTE_BLOCK,Kind.FILL_LIQUID)){
                apply(kind,kind==Kind.FILL_LIQUID?"water":"dark_oak_planks",actor,at,tool,1);
                require(level.getBlockState(pos).is(Blocks.BEDROCK),"unbreakable block changed: "+kind);
            }
            for(var kind:List.of(Kind.PLACE_BLOCK,Kind.TRANSMUTE_BLOCK,Kind.FILL_LIQUID)){
                level.setBlock(pos,Blocks.SHORT_GRASS.defaultBlockState(),3);
                int count=poppies(level,box,before);
                apply(kind,kind==Kind.FILL_LIQUID?"water":"dark_oak_planks",actor,at,tool,1);
                require(level.getBlockState(pos).is(kind==Kind.FILL_LIQUID?Blocks.WATER:Blocks.DARK_OAK_PLANKS),"replaceable block was not replaced: "+kind);
                require(poppies(level,box,before)==count+1,"replaced grass lost or duplicated native shears loot: "+kind);
            }
            level.setBlock(pos,Blocks.DARK_OAK_PLANKS.defaultBlockState(),3);
            int drops=items(level,box,before);
            apply(Kind.TRANSMUTE_BLOCK,"dark_oak_planks",actor,at,tool,1);
            require(items(level,box,before)==drops,"same-state replacement minted drops");
            level.setBlock(pos,Blocks.CHEST.defaultBlockState(),3);
            var chest=(net.minecraft.world.level.block.entity.ChestBlockEntity)level.getBlockEntity(pos);
            chest.setItem(0,new ItemStack(Items.DIAMOND,7));
            apply(Kind.TRANSMUTE_BLOCK,"dark_oak_planks",actor,at,tool,1);
            require(level.getBlockEntity(pos)==chest&&chest.getItem(0).getCount()==7,"replacement lost container inventory");
            chest.clearContent();level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);
            int bolts=level.getEntitiesOfClass(LightningBolt.class,box).size();
            apply(Kind.LIGHTNING,"stone",actor,at,tool,2);
            require(level.getEntitiesOfClass(LightningBolt.class,box).size()==bolts+2,"count2 did not create exactly two lightning bolts");
            actor.setAirSupply(0);
            var shard=new ItemStack(Items.ECHO_SHARD);
            var air=new ActionSpec(Kind.AIR,Identifier.withDefaultNamespace("stone"),new Parameters(60,40,1,1));
            shard.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(new Effect(
                    new PositionSpec(Position.SELF_FEET,0,0,0,12),new TargetSpec(Target.SELF,Filter.LIVING),air)),20));
            NexusRelicAppraisal.calibrate(shard,0,0);
            var finalAir=shard.get(Content.NEXUS_ABILITY).effects().getFirst().action();
            NexusAbilityEffects.apply(finalAir,actor,actor,actor.position(),shard);
            require(actor.getAirSupply()==60,"zero-budget calibrated air failed to add sixty native air ticks");
            var launch=new ActionSpec(Kind.LAUNCH,Identifier.withDefaultNamespace("stone"),new Parameters(1,40,1,1));
            shard.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(new Effect(
                    new PositionSpec(Position.TARGET,0,0,0,12),new TargetSpec(Target.DIRECT,Filter.LIVING),launch)),20));
            NexusRelicAppraisal.calibrate(shard,0,0);
            var finalLaunch=shard.get(Content.NEXUS_ABILITY).effects().getFirst().action();
            actor.setDeltaMovement(Vec3.ZERO);
            NexusAbilityEffects.apply(finalLaunch,actor,actor,actor.position(),shard);
            require(finalLaunch.parameters().power()>=.5&&Math.abs(actor.getDeltaMovement().y-.5)<1e-8,
                    "zero-budget launch did not preserve actual half-block-per-tick upward velocity");
            var speed=new ActionSpec(Kind.SPEED,Identifier.withDefaultNamespace("stone"),new Parameters(0,33,1,1));
            var expanded=new ActionSpec(speed.kind(),speed.registryId(),NexusRelicPolicy.usableParameters(speed));
            NexusAbilityEffects.apply(expanded,actor,actor,actor.position(),shard);
            require(actor.getEffect(net.minecraft.world.effect.MobEffects.SPEED)!=null
                    &&actor.getEffect(net.minecraft.world.effect.MobEffects.SPEED).getDuration()==495,
                    "fifteenfold duration did not reach actual native Speed effect");
            checks.add("native relic usability: unbreakable/container guards; replaceable grass shears loot once for placement/transmutation/liquid; same-state no dupes; count2 spawns2 lightning bolts; calibrated air adds60 ticks; calibrated launch adds0.5 upward velocity; native Speed lasts495 ticks");
        }finally{
            if(level.getBlockEntity(pos) instanceof net.minecraft.world.Container container)container.clearContent();
            level.setBlock(pos,old,3);actor.discard();
            for(var entity:level.getEntitiesOfClass(Entity.class,box))if(!before.contains(entity.getUUID())&&(entity instanceof ItemEntity||entity instanceof LightningBolt))entity.discard();
        }
    }
    private static void apply(Kind kind,String id,LivingEntity actor,Vec3 at,ItemStack tool,int count){
        NexusAbilityEffects.apply(new ActionSpec(kind,Identifier.withDefaultNamespace(id),new Parameters(1,40,2,count)),actor,null,at,tool);
    }
    private static int poppies(ServerLevel level,AABB box,Set<UUID> before){return level.getEntitiesOfClass(ItemEntity.class,box).stream().filter(e->!before.contains(e.getUUID())&&e.getItem().is(Items.SHORT_GRASS)).mapToInt(e->e.getItem().getCount()).sum();}
    private static int items(ServerLevel level,AABB box,Set<UUID> before){return level.getEntitiesOfClass(ItemEntity.class,box).stream().filter(e->!before.contains(e.getUUID())).mapToInt(e->e.getItem().getCount()).sum();}
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
