package dev.govnoshevanie2;

import java.util.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.parameters.*;
import net.minecraft.world.phys.*;

/** Real custom death paths in a disposable flat Nexus, including native custom-table overrides. */
final class NexusCustomMobRelicChecks {
    static void run(MinecraftServer server,List<String> checks) throws Exception {
        NexusServerLevel level=null;
        try{
            level=NexusSkyFixture.open(server,"overworld",192);
            var profile=level.nexusProfile();var batch=NexusRegistries.begin(server);
            for(int i=0;i<8;i++){
                var json=NexusSpecialMobs.lootTable(profile,i,List.of("minecraft:sharpness"));
                var table=LootTable.DIRECT_CODEC.parse(batch.ops(),json).getOrThrow();
                batch.edit(Registries.LOOT_TABLE).register(ResourceKey.create(Registries.LOOT_TABLE,profile.key("loot/entity/"+i)),table,RegistrationInfo.BUILT_IN);
            }
            batch.finish();level.getChunk(0,0);
            // SERVER_STARTED precedes the first asynchronous chunk-status
            // publication. Make only this disposable chunk query-visible.
            ((dev.govnoshevanie2.mixin.ServerLevelEntityManagerAccessor)(Object)level).govnoshevanie2$getEntityManager()
                    .updateChunkStatus(new net.minecraft.world.level.ChunkPos(0,0),net.minecraft.world.level.entity.Visibility.TRACKED);
            var at=new Vec3(8,80,8);
            for(String type:List.of("ronin","hell_tower","lost_engineer")){
                var probe=net.minecraft.world.entity.EntityTypes.ZOMBIE.create(level,net.minecraft.world.entity.EntitySpawnReason.COMMAND);probe.setPos(at);
                var source=level.damageSources().generic();
                var key=NexusLoot.table(profile,probe.blockPosition(),true);
                var table=server.reloadableRegistries().getLootTable(key);
                var params=new LootParams.Builder(level).withParameter(LootContextParams.THIS_ENTITY,probe).withParameter(LootContextParams.ORIGIN,at).withParameter(LootContextParams.DAMAGE_SOURCE,source).create(LootContextParamSets.ENTITY);
                long seed=0;int found=0;
                for(long candidate=1;candidate<=5000;candidate++)if(table.getRandomItems(params,candidate).stream().anyMatch(NexusArtifacts::isArtifact)){if(seed==0)seed=candidate;found++;}
                require(seed!=0&&found>5&&found<80,"native relic chance is not rare/nonzero "+found);
                probe.discard();
                var data=new net.minecraft.nbt.CompoundTag();data.put("UUID",net.minecraft.core.UUIDUtil.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE,new UUID(0,seed^profile.seed())).getOrThrow());
                var entity=(Mob)MobSummons.summon(level,Identifier.fromNamespaceAndPath("gv2",type),at,data);
                require(NexusCustomMobRelics.custom(entity),"custom type not eligible "+type);
                require((entity.getUUID().getMostSignificantBits()^entity.getUUID().getLeastSignificantBits()^profile.seed())==seed,"native summon changed forced UUID "+type);
                require(NexusLoot.table(profile,entity.blockPosition(),true).equals(key),"native summon changed loot cell "+type+" "+entity.position());
                var actualParams=new LootParams.Builder(level).withParameter(LootContextParams.THIS_ENTITY,entity).withParameter(LootContextParams.ORIGIN,entity.position()).withParameter(LootContextParams.DAMAGE_SOURCE,source).create(LootContextParamSets.ENTITY);
                require(table.getRandomItems(actualParams,seed).stream().anyMatch(NexusArtifacts::isArtifact),"actual mob parameter lost forced rare seed "+type);
                entity.setHealth(0);entity.die(source);
                require(entity.entityTags().contains("gv2_nexus_custom_relic_death"),"native death did not execute custom relic hook "+type);
                require(relics(level,at)==1,"actual custom native death misses/duplicates relic "+type+" count="+relics(level,at));
                if(!type.equals("lost_engineer"))require(level.getEntities(null,AABB.ofSize(at,32,32,32)).stream().anyMatch(e->e instanceof ItemEntity item&&!NexusArtifacts.isArtifact(item.getItem())),"custom native drops were replaced "+type);
                NexusCustomMobRelics.onDeath(entity,level,source);
                require(relics(level,at)==1,"re-entered death hook duplicated relic "+type);
                clearDrops(level,at);entity.discard();
            }
            var zombie=net.minecraft.world.entity.EntityTypes.ZOMBIE.create(level,net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            require(!NexusCustomMobRelics.custom(zombie),"ordinary native mob gained custom relic eligibility");zombie.discard();
            var clone=MobSummons.summon(level,Identifier.fromNamespaceAndPath("gv2","ronin_clone"),at,new net.minecraft.nbt.CompoundTag());
            require(!NexusCustomMobRelics.custom(clone),"clones became a relic farming source");clone.discard();
            var ordinary=(Mob)MobSummons.summon(server.overworld(),Identifier.fromNamespaceAndPath("gv2","ronin"),at,new net.minecraft.nbt.CompoundTag());
            ordinary.setHealth(0);ordinary.die(server.overworld().damageSources().generic());
            require(!ordinary.entityTags().contains("gv2_nexus_custom_relic_death"),"outside Nexus death executed the relic hook");
            require(relics(server.overworld(),at)==0,"outside Nexus custom mob gained bonus relic");clearDrops(server.overworld(),at);ordinary.discard();
            checks.add("actual native Ronin/HellTower/engineer deaths in flat Nexus each drop one forced-seed rare relic; 5000-seed native pool remains rare; reentry/clone/vanilla/outside guards");
        }finally{if(level!=null){
            clearDrops(level,new Vec3(8,80,8));
            ((dev.govnoshevanie2.mixin.ServerLevelEntityManagerAccessor)(Object)level).govnoshevanie2$getEntityManager()
                    .updateChunkStatus(new net.minecraft.world.level.ChunkPos(0,0),net.minecraft.world.level.entity.Visibility.HIDDEN);
            // Native entity-storage writes finish via the server executor. Keep
            // this disposable level registered until normal server shutdown,
            // rather than joining its flush inside SERVER_STARTED.
        }}
    }
    private static long relics(ServerLevel level,Vec3 at){return level.getEntities(null,AABB.ofSize(at,32,32,32)).stream().filter(e->e instanceof ItemEntity item&&NexusArtifacts.isArtifact(item.getItem())).count();}
    private static void clearDrops(ServerLevel level,Vec3 at){for(var e:level.getEntities(null,AABB.ofSize(at,32,32,32)))if(e instanceof ItemEntity)e.discard();}
    private static void require(boolean good,String message){if(!good)throw new AssertionError(message);}
}
