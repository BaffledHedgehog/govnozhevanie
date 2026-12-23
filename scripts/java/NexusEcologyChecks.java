package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.BaseSpawner;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import java.util.List;

/** Console-only checks invoked by the serial native fixture. */
public final class NexusEcologyChecks {
    public static void run(ServerLevel level,NexusProfile profile,Vec3 at,List<String> checks) {
        NexusMobLandingChecks.run(level,at,checks);
        var catalog=NexusEntitySpawning.catalog(level);
        for(String id:List.of("minecraft:villager","minecraft:iron_golem","minecraft:snow_golem","minecraft:arrow","minecraft:item","minecraft:oak_boat","minecraft:spawner_minecart","gv2:lost_engineer"))
            require(catalog.contains(Identifier.parse(id)),"catalog missing "+id);
        for(var id:catalog)require(NexusEntitySpawnRules.allowed(id.toString()),"excluded technical type "+id);
        require(!catalog.contains(Identifier.parse("gv2:player_corpse")),"corpse selected");
        require(NexusEntitySpawning.isMob(level,Identifier.parse("minecraft:villager")),"villager classified by actual Mob");
        require(!NexusEntitySpawning.isMob(level,Identifier.parse("minecraft:arrow")),"projectile misclassified");
        var mob=NexusEntitySpawning.create(level,Identifier.parse("minecraft:villager"),at,profile);
        require(mob instanceof Mob&&level.getEntity(mob.getUUID())==null,"shared factory must not add mobs");mob.discard();
        var spawner=new BaseSpawner(){public void broadcastEvent(Level l,BlockPos p,int event){}};
        NexusEntitySpawning.configureSpawner(level,spawner,profile,at);
        var output=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());spawner.save(output);
        var tag=output.buildResult();
        require(tag.getCompoundOrEmpty("SpawnData").getCompoundOrEmpty("entity").contains(NexusEntitySpawning.SPAWNER_TYPE)==NexusProfile.isNexus(level.dimension()),"spawner opt-in metadata must be restricted to actual Nexus dimensions");
        checks.add("ecology: native Mob classification, all-entity catalog, exclusions, unadded factory, spawner opt-in restricted to actual Nexus dimensions");
        actualCatalog(level,profile,at,checks);
        reservedNaturalRound(level,profile,at,checks);
        vanillaSilverfish(level,profile,at,checks);
    }
    private static void actualCatalog(ServerLevel level,NexusProfile profile,Vec3 at,List<String> checks) {
        var actor=ProbeActors.create(level,new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"GV2Ecology"));
        actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);actor.setPos(at.add(12,0,0));level.addNewPlayer(actor);
        var owner=net.minecraft.world.entity.EntityTypes.COW.create(level,net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
        owner.setPos(at.add(-12,0,0));owner.setNoAi(true);require(level.addFreshEntity(owner),"projectile owner added");
        BlockPos support=BlockPos.containing(at).offset(2,0,0);var before=level.getBlockState(support);
        int mobs=0,objects=0;
        try {
            for(var id:NexusEntitySpawning.catalog(level)) {
                level.setBlock(support,id.getPath().contains("frame")?net.minecraft.world.level.block.Blocks.STONE.defaultBlockState():before,2);
                var entity=NexusEntitySpawning.create(level,id,at,profile);
                require(entity!=null,"actual catalog factory: "+id);
                try {
                    require(NexusEntitySpawning.addManaged(level,entity,id),"actual native managed insertion: "+id
                            +" native="+net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType())
                            +" bounds="+entity.getBoundingBox()+" graph="+NexusEntitySpawning.graph(entity).stream().map(e->e.getType().toString()).toList());
                    for(var member:NexusEntitySpawning.graph(entity))require(level.getEntity(member.getUUID())==member,"native tracking missing: "+id);
                    if(entity instanceof Mob)mobs++;else objects++;
                } finally {NexusEntitySpawning.discardGraph(entity);}
            }
            checks.add("Actual catalog insertion: "+mobs+" mob/custom variants and "+objects+" nonmobs added through production managed factory and observed in native level, then removed; pearl owner, shulker target and frame support supplied");
        } finally {
            level.setBlock(support,before,2);owner.discard();level.removePlayerImmediately(actor,net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
        }
    }
    private static void reservedNaturalRound(ServerLevel level,NexusProfile profile,Vec3 at,List<String> checks) {
        var occupied=new java.util.ArrayList<net.minecraft.world.entity.Entity>();
        var actor=ProbeActors.create(level,new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"GV2Natural"));
        actor.setPos(at);actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var area=net.minecraft.world.phys.AABB.ofSize(at,100,100,100);
        try {
            for(int i=0;i<NexusEcologyRules.MAX_LOCAL_LIVING_MOBS;i++){
                var mob=net.minecraft.world.entity.EntityTypes.COW.create(level,net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
                mob.setPos(at.add(0,12,0));mob.setNoAi(true);mob.setNoGravity(true);
                NexusEcology.mark(level,mob,Identifier.fromNamespaceAndPath("gv2_probe","reserved_"+i));
                require(level.addFreshEntity(mob),"reserved mob population insertion");occupied.add(mob);
            }
            require(!NexusEcology.canSpawn(level,Identifier.withDefaultNamespace("pig"),at),"living population cap must reserve headroom");
            var arrow=Identifier.withDefaultNamespace("arrow");
            require(NexusEcology.canSpawn(level,arrow,at),"objects retain headroom beside capped mobs");
            int spawned=0;
            for(int round=0;round<12;round++){
                if(round==6)actor.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                require(NexusEcology.eligible(actor),"natural scheduling includes survival and creative players");
                int count=NexusEcology.spawnRound(level,profile,List.of(actor),List.of(arrow));
                require(count<=NexusEcologyRules.MAX_SPAWNS_PER_INTERVAL,"natural round remains bounded");spawned+=count;
                for(var entity:level.getEntities(null,area))if(entity.getType()==net.minecraft.world.entity.EntityTypes.ARROW
                        &&entity.entityTags().contains("gv2_nexus_entity_minecraft:arrow"))entity.discard();
            }
            require(spawned>=6,"selected nonmob receives actual natural placement attempts without rarity veto, got "+spawned);
            checks.add("Natural director: "+spawned+" actual arrow insertions across 12 bounded survival/creative rounds beside 24 managed mobs; reserved object headroom, zero minimum player distance, no post-selection rarity gate");
        } finally {
            occupied.forEach(net.minecraft.world.entity.Entity::discard);
            for(var entity:level.getEntities(null,area))if(entity.getType()==net.minecraft.world.entity.EntityTypes.ARROW
                    &&entity.entityTags().contains("gv2_nexus_entity_minecraft:arrow"))entity.discard();
            actor.discard();
        }
    }
    private static void vanillaSilverfish(ServerLevel level,NexusProfile profile,Vec3 at,List<String> checks) {
        var species=NexusSpecialMobs.speciesCatalog(level);
        int silverfishIndex=species.indexOf(Identifier.withDefaultNamespace("silverfish"));
        require(silverfishIndex>=0,"silverfish must be available as a special species");
        long matchingSeed=-1;
        for(long seed=0;seed<65536;seed++)if(NexusSpecialMobRules.summonSpeciesIndex(seed,1,species.size())==silverfishIndex){matchingSeed=seed;break;}
        require(matchingSeed>=0,"bounded search finds a world profile whose special species is silverfish");
        profile=NexusProfile.create(profile.id(),matchingSeed,profile.root(),profile.depth());
        require(NexusSpecialMobs.selectedType(profile,1)==net.minecraft.world.entity.EntityTypes.SILVERFISH,"fixture special species is native silverfish");
        BlockPos pos=new BlockPos((int)Math.floor(at.x),220,(int)Math.floor(at.z));
        var spawner=new BaseSpawner(){
            boolean forbidWorldAccess;
            @Override protected void setNextSpawnData(Level l,BlockPos p,net.minecraft.world.level.SpawnData data){
                if(forbidWorldAccess)throw new AssertionError("generation-safe silverfish protection invoked the world-notifying native setter");
                super.setNextSpawnData(l,p,data);
            }
            @Override public void broadcastEvent(Level l,BlockPos p,int event){
                if(forbidWorldAccess)throw new AssertionError("generation-safe silverfish protection broadcast a world event");
            }
        };
        NexusEntitySpawning.configureSpawner(level,spawner,profile,Vec3.atCenterOf(pos));
        spawner.forbidWorldAccess=true;
        // Null level also makes direct world access fail immediately, without a deadlock.
        var access=(NexusSpawnerAccess)spawner;access.gv2$preserveSilverfish(null,pos);
        require(access.gv2$isVanillaSilverfish(),"FEATURES silverfish configuration needs no world reads, notifications or chunk access");
        NexusEntitySpawning.configureSpawner(level,spawner,profile,Vec3.atCenterOf(pos));
        var saved=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());spawner.save(saved);
        var tag=saved.buildResult();var data=tag.getCompoundOrEmpty("SpawnData");var entity=data.getCompoundOrEmpty("entity");
        require(entity.getStringOr("id","").equals("minecraft:silverfish")&&!entity.contains(NexusEntitySpawning.SPAWNER_TYPE)
                &&!data.contains("custom_spawn_rules")&&tag.getShortOr("SpawnCount",(short)0)==4,"stronghold restores native unmodified silverfish data/count");
        var restored=new BaseSpawner(){public void broadcastEvent(Level l,BlockPos p,int event){}};
        restored.load(level,pos,net.minecraft.world.level.storage.TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),tag));
        require(((NexusSpawnerAccess)restored).gv2$isVanillaSilverfish(),"stronghold exemption persists across native save/load");
        NexusEntitySpawning.configureSpawner(level,restored,profile,Vec3.atCenterOf(pos));
        var again=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());restored.save(again);
        require(again.buildResult().getCompoundOrEmpty("SpawnData").getCompoundOrEmpty("entity").getStringOr("id","").equals("minecraft:silverfish"),"random pool cannot overwrite restored exemption");
        var actor=ProbeActors.create(level,new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"GV2Silverfish"));
        actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);actor.setPos(Vec3.atCenterOf(pos).add(12,0,0));level.addNewPlayer(actor);
        var area=net.minecraft.world.phys.AABB.ofSize(Vec3.atCenterOf(pos),10,10,10);
        var born=new java.util.ArrayList<net.minecraft.world.entity.Entity>();
        try {
            tag.putShort("Delay",(short)0);tag.putShort("SpawnRange",(short)0);
            restored.load(level,pos,net.minecraft.world.level.storage.TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),tag));
            for(int attempt=0;attempt<64&&born.isEmpty();attempt++){
                restored.serverTick(level,pos);
                for(var fish:level.getEntities(null,area))if(fish.getType()==net.minecraft.world.entity.EntityTypes.SILVERFISH)born.add(fish);
            }
            require(!born.isEmpty(),"native protected spawner must actually produce silverfish");
            var control=net.minecraft.world.entity.EntityTypes.SILVERFISH.create(level,net.minecraft.world.entity.EntitySpawnReason.SPAWNER);
            try {
                for(var fish:born){
                    require(fish instanceof Mob,"spawner silverfish is native Mob");var mob=(Mob)fish;
                    require(mob.getMaxHealth()==8&&mob.getHealth()==8&&!NexusMobAbilities.has(mob)&&NexusMobTraits.role(mob)==-1
                            &&!NexusSpecialMobs.isSpecial(mob)&&mob.getActiveEffects().isEmpty()&&mob.getPassengers().isEmpty()
                            &&fish.entityTags().stream().noneMatch(t->t.startsWith("gv2_nexus_entity_")),"spawner silverfish retains native health and no random traits/variants/abilities/effects/riders/ecology marks");
                    for(var attribute:List.of(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH,
                            net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE,
                            net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED,
                            net.minecraft.world.entity.ai.attributes.Attributes.SCALE))
                        require(mob.getAttributeValue(attribute)==control.getAttributeValue(attribute),"protected silverfish native attribute "+attribute);
                }
            } finally {control.discard();}
        } finally {born.forEach(net.minecraft.world.entity.Entity::discard);level.removePlayerImmediately(actor,net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);}
        checks.add("Stronghold spawner: FEATURES-safe direct native fields with null-level/world-notification guards; silverfish-selected special-species profile, repaired/persisted vanilla four-spawn data; native serverTick produces 8-HP silverfish matching fresh native health/damage/speed/scale, no random abilities/tactics/effects/riders");
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
