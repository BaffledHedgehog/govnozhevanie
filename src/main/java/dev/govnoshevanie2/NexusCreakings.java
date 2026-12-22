package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.creaking.Creaking;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CreakingHeartBlock;
import net.minecraft.world.level.block.entity.CreakingHeartBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.CreakingHeartState;
import net.minecraft.world.phys.AABB;
import java.util.*;

/** Native heart/protector pairs are committed only when the complete entity graph is added. */
final class NexusCreakings {
    private record Pending(ServerLevel level,Creaking mob,BlockPos heart,Map<BlockPos,BlockState> before,boolean existing) {}
    private static final Map<UUID,Pending> PENDING=new HashMap<>();
    private static final Map<ServerLevel,ArrayDeque<UUID>> REPAIR=new IdentityHashMap<>();
    private NexusCreakings(){}
    static void initialize(){
        // Native hearts can respawn their protector. Include those successors in
        // the same ecology accounting as the original managed Creaking.
        ServerEntityEvents.ENTITY_LOAD.register((entity,level)->{
            if(!(entity instanceof Creaking mob)||!NexusProfile.isNexus(level.dimension()))return;
            if(entity.entityTags().stream().noneMatch(tag->tag.startsWith("gv2_nexus_entity_")||tag.equals("gv2_nexus_artifact_spawn"))){
                var id=NexusEcology.identity(entity);
                if(!NexusEcology.canSpawnGraph(level,entity,id)){entity.discard();return;}
                NexusEcology.enroll(level,entity,id);
            }
            if(!mob.isHeartBound())REPAIR.computeIfAbsent(level,k->new ArrayDeque<>()).add(mob.getUUID());
        });
        // Native hearts setTransient only after their spawn callback returns.
        // Deferring repairs avoids giving their new protector a second heart.
        ServerTickEvents.END_LEVEL_TICK.register(level->{
            var queue=REPAIR.get(level);if(queue==null)return;
            for(int i=0;i<4&&!queue.isEmpty();i++)if(level.getEntity(queue.remove()) instanceof Creaking mob&&!mob.isHeartBound()){
                if(bind(level,mob))commit(mob);else mob.discard();
            }
            if(queue.isEmpty())REPAIR.remove(level);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{PENDING.entrySet().removeIf(e->e.getValue().level.getServer()==server);REPAIR.keySet().removeIf(level->level.getServer()==server);});
    }
    static boolean bindGraph(ServerLevel level,Entity root){
        if(!NexusProfile.isNexus(level.dimension()))return true;
        var graph=NexusEntitySpawning.graph(root);
        for(var member:graph)if(member instanceof Creaking mob&&!bind(level,mob,graph)){
            rollback(root);return false;
        }
        return true;
    }
    private static boolean bind(ServerLevel level,Creaking mob){
        return bind(level,mob,List.of(mob));
    }
    private static boolean bind(ServerLevel level,Creaking mob,List<Entity> graph){
        var old=mob.getHomePos();
        if(old!=null)return level.hasChunkAt(old)&&level.getBlockEntity(old) instanceof CreakingHeartBlockEntity heart&&heart.isProtector(mob);
        var center=mob.blockPosition();
        for(int radius=2;radius<=12;radius++)for(int dy=0;dy<=3;dy++)for(int z=-radius;z<=radius;z++)for(int x=-radius;x<=radius;x++){
            if(Math.max(Math.abs(x),Math.abs(z))!=radius)continue;
            var home=center.offset(x,dy+1,z);var cells=List.of(home.below(),home,home.above());
            if(cells.stream().anyMatch(pos->level.isOutsideBuildHeight(pos)||!level.hasChunkAt(pos)
                    ||!level.getWorldBorder().isWithinBounds(pos)||!level.getBlockState(pos).isAir()||level.getBlockEntity(pos)!=null))continue;
            var column=new AABB(home.below()).expandTowards(0,2,0);
            if(graph.stream().anyMatch(entity->entity.getBoundingBox().intersects(column))
                    ||!level.getEntities((Entity)null,column,Entity::isAlive).isEmpty())continue;
            var before=new LinkedHashMap<BlockPos,BlockState>();cells.forEach(pos->before.put(pos,level.getBlockState(pos)));
            var pending=new Pending(level,mob,home,before,level.getEntity(mob.getUUID())==mob);PENDING.put(mob.getUUID(),pending);
            var state=Blocks.CREAKING_HEART.defaultBlockState().setValue(CreakingHeartBlock.STATE,CreakingHeartState.AWAKE)
                    .setValue(CreakingHeartBlock.NATURAL,true).setValue(CreakingHeartBlock.AXIS,net.minecraft.core.Direction.Axis.Y);
            if(!level.setBlock(home.below(),Blocks.PALE_OAK_LOG.defaultBlockState(),2)
                    ||!level.setBlock(home.above(),Blocks.PALE_OAK_LOG.defaultBlockState(),2)
                    ||!level.setBlock(home,state,2)||!(level.getBlockEntity(home) instanceof CreakingHeartBlockEntity heart)){
                rollback(mob);continue;
            }
            mob.setTransient(home);mob.setPersistenceRequired();heart.setCreakingInfo(mob);
            return true;
        }
        return false;
    }
    static void commit(Entity root){for(var member:NexusEntitySpawning.graph(root))PENDING.remove(member.getUUID());}
    static void rollback(Entity root){
        for(var member:NexusEntitySpawning.graph(root)){
            var pending=PENDING.remove(member.getUUID());if(pending==null)continue;
            if(!pending.existing&&pending.level.getEntity(pending.mob.getUUID())==pending.mob)continue;
            // Resolve through the world's UUID index before removal. The rejected
            // protector was never added, so native heart teardown finds no entity.
            if(pending.level.getBlockEntity(pending.heart) instanceof CreakingHeartBlockEntity heart)
                heart.setCreakingInfo(pending.mob.getUUID());
            // This transaction has not been exposed as an added entity yet.
            pending.before.forEach((pos,state)->pending.level.setBlock(pos,state,2));
        }
    }
}
