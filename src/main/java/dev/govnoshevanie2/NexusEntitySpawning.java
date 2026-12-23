package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.BaseSpawner;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Shared factory: prepares an entity without adding it to the level. */
public final class NexusEntitySpawning {
    public static final int MAX_GRAPH_ENTITIES=8;
    public static final String SPAWNER_TYPE="gv2_nexus_type",SPAWNER_SEED="gv2_nexus_seed";
    private static List<Identifier> catalog;
    private static final Set<Identifier> MOBS=new HashSet<>();
    private NexusEntitySpawning() {}
    public static List<Identifier> catalog(ServerLevel level) {
        if(catalog==null) {
            var ids=new TreeSet<Identifier>(Comparator.comparing(Identifier::toString));
            for(var type:BuiltInRegistries.ENTITY_TYPE) {
                var id=BuiltInRegistries.ENTITY_TYPE.getKey(type);
                if(!id.getNamespace().equals("minecraft")||!type.canSerialize()||!NexusEntitySpawnRules.allowed(id.toString()))continue;
                if(NexusProjectileSpawns.supports(id)||NexusObjectSpawns.supports(id)){ids.add(id);continue;}
                var probe=type.create(level,EntitySpawnReason.SPAWNER);
                if(probe instanceof Mob){ids.add(id);MOBS.add(id);}
            }
            for(var definition:MobSummons.catalog())if(NexusEntitySpawnRules.allowed(definition.id().toString())){ids.add(definition.id());MOBS.add(definition.id());}
            catalog=List.copyOf(ids);
        }
        return catalog;
    }
    public static boolean isMob(ServerLevel level,Identifier id){catalog(level);return MOBS.contains(id);}
    public static EntityType<?> type(ServerLevel level,Identifier id) {
        var custom=MobSummons.definition(id);
        return custom==null?BuiltInRegistries.ENTITY_TYPE.getValue(id):custom.type(level);
    }
    public static Entity create(ServerLevel level,NexusSpawnPoolRules.Entry entry,Vec3 at,NexusProfile profile) {
        return NexusSpawnPools.in(entry,()->{
            var entity=create(level,Identifier.parse(entry.id()),at,profile);
            if(entity!=null)for(var member:graph(entity))NexusSpawnPools.mark(member,entry);
            return entity;
        });
    }
    public static Entity create(ServerLevel level,Identifier id,Vec3 at,NexusProfile profile) {
        if(!NexusEntitySpawnRules.allowed(id.toString())||!level.hasChunkAt(BlockPos.containing(at)))return null;
        if(NexusProjectileSpawns.supports(id))return NexusProjectileSpawns.create(level,id,at,profile);
        if(NexusObjectSpawns.supports(id))return NexusObjectSpawns.create(level,id,at,profile);
        var custom=MobSummons.definition(id);
        Entity entity;
        if(custom!=null) {
            var data=new CompoundTag();custom.prepare(level,data);
            entity=EntityType.loadEntityRecursive(custom.type(level),data,level,EntitySpawnReason.SPAWNER,EntityProcessor.NOP);
        }else {
            var type=BuiltInRegistries.ENTITY_TYPE.getValue(id);
            entity=type==null?null:type.create(level,EntitySpawnReason.SPAWNER);
        }
        if(entity==null)return null;
        NexusSpawnPools.markCurrent(entity);
        entity.snapTo(at.x,at.y,at.z,level.getRandom().nextFloat()*360,0);
        if(entity instanceof Mob mob)mob.finalizeSpawn(level,level.getCurrentDifficultyAt(BlockPos.containing(at)),EntitySpawnReason.SPAWNER,null);
        if(custom!=null)NexusSpecialMobs.afterSummon(level,id,entity);
        if(entity.isRemoved()||!NexusMobLanding.settle(level,entity)){discardGraph(entity);return null;}
        // Mark before recursive rider factories, preserving requested custom IDs for their accounting.
        NexusEcology.mark(level,entity,id);
        int slot=id.equals(NexusSpecialMobs.slotId(1))?1:id.equals(NexusSpecialMobs.slotId(2))?2:0;
        if(slot!=0&&entity instanceof Mob mob&&!NexusMobAbilities.isGeneratingPassenger())
            NexusMobAbilities.enhance(mob,profile,slot);
        positionPassengers(entity);
        if(graph(entity).isEmpty()){discardGraph(entity);return null;}
        return entity;
    }
    /** A bounded tree snapshot; an empty result rejects an oversized native/generated graph. */
    public static List<Entity> graph(Entity root) {
        var result=new ArrayList<Entity>(MAX_GRAPH_ENTITIES);
        var pending=new ArrayDeque<Entity>();pending.add(root);
        while(!pending.isEmpty()){
            var entity=pending.removeFirst();result.add(entity);
            for(var child:entity.getPassengers()){
                if(result.size()+pending.size()>=MAX_GRAPH_ENTITIES)return List.of();
                pending.addLast(child);
            }
        }
        return List.copyOf(result);
    }
    private static void positionPassengers(Entity root) {
        var graph=graph(root);if(graph.isEmpty())return;
        for(var vehicle:graph)for(var child:vehicle.getPassengers())vehicle.positionRider(child);
    }
    /** Discard descendants before the vehicle: native discard detaches its riding relationships. */
    public static void discardGraph(Entity root) {
        NexusCreakings.rollback(root);
        for(var child:List.copyOf(root.getPassengers()))discardGraph(child);
        root.discard();
    }
    /** One shared final gate for ecology, native spawners and ability-created passenger trees. */
    public static boolean prepareManaged(ServerLevel level,Entity root,Identifier id) {
        // Generated attributes may have changed the root's size since finalizeSpawn.
        // Its mounted riders are subsequently positioned by their native vehicles.
        if(!NexusMobLanding.settle(level,root)){discardGraph(root);return false;}
        positionPassengers(root);
        if(!clear(level,root)||!NexusEcology.canSpawnGraph(level,root,id)){discardGraph(root);return false;}
        if(!NexusCreakings.bindGraph(level,root)){discardGraph(root);return false;}
        NexusEcology.markGraph(level,root,id);return true;
    }
    public static boolean addManaged(ServerLevel level,Entity root,Identifier id) {
        if(!prepareManaged(level,root,id))return false;
        if(level.tryAddFreshEntityWithPassengers(root)){NexusCreakings.commit(root);return true;}
        discardGraph(root);return false;
    }
    public static void commitGraph(Entity root){NexusCreakings.commit(root);}
    /** Explicit artifact requests are scheduled by their caller, outside natural-population caps. */
    public static boolean addExplicit(ServerLevel level,Entity root,Identifier id) {
        if(!clear(level,root)){discardGraph(root);return false;}
        if(!NexusCreakings.bindGraph(level,root)){discardGraph(root);return false;}
        for(var member:graph(root)) {
            for(String tag:List.copyOf(member.entityTags()))
                if(tag.startsWith("gv2_nexus_entity_")||tag.startsWith("gv2_nexus_expiry_"))member.removeTag(tag);
            member.addTag("gv2_nexus_artifact_spawn");
        }
        if(level.tryAddFreshEntityWithPassengers(root)){NexusCreakings.commit(root);return true;}
        discardGraph(root);return false;
    }
    public static boolean clear(ServerLevel level,Entity entity){
        var graph=graph(entity);if(graph.isEmpty())return false;
        for(var member:graph)if(!LoadedCollisionView.isClear(level,member,member.getBoundingBox()))return false;
        return true;
    }
    public static NexusProfile profile(ServerLevel level,long seed) {
        var found=NexusWorlds.profile(level);
        return found==null?NexusProfile.create(seed,seed,seed,0):found;
    }
    public static boolean configureSpawner(ServerLevel level,BaseSpawner spawner,NexusProfile profile,Vec3 at) {
        if(!NexusProfile.isNexus(level.dimension()))return false;
        var selected=selectSpawnerEntry(level,spawner,profile,at);
        if(selected==null)return false;
        ((NexusSpawnerAccess)spawner).gv2$configure(level,BlockPos.containing(at),Identifier.parse(selected.id()),selected.variantSeed());
        return true;
    }
    static NexusSpawnPoolRules.Entry selectSpawnerEntry(ServerLevel level,BaseSpawner spawner,NexusProfile profile,Vec3 at) {
        var pool=NexusSpawnPools.get(level.getServer(),profile);
        if(pool==null){
            if(!level.getServer().isSameThread())return null;
            pool=NexusSpawnPools.ensure(level,profile);
        }
        if(!level.hasChunkAt(BlockPos.containing(at)))return null;
        var entries=pool.biome(NexusSpawnPools.biomeIndex(level,profile,BlockPos.containing(at))).stream()
                .filter(entry->!((NexusSpawnerAccess)spawner).gv2$isMinecart()||!entry.id().equals("minecraft:spawner_minecart")).toList();
        if(entries.isEmpty())return null;
        var random=new SplittableRandom(NexusSpawnPools.seed(profile.seed())^BlockPos.containing(at).asLong());
        return entries.get(random.nextInt(entries.size()));
    }
    public static boolean spawnerEntryAllowed(ServerLevel level,BaseSpawner spawner,NexusProfile profile,BlockPos pos,NexusSpawnPoolRules.Entry entry){
        return entry!=null&&(!((NexusSpawnerAccess)spawner).gv2$isMinecart()||!entry.id().equals("minecraft:spawner_minecart"))
                &&NexusSpawnPools.contains(level,profile,pos,entry);
    }
    /** Native NBT also supplies a complete nested cart to the parent spawner's preview. */
    public static CompoundTag spawnerMinecartData(ServerLevel level,BlockPos pos,long seed){
        var spawner=new BaseSpawner(){public void broadcastEvent(net.minecraft.world.level.Level world,BlockPos at,int event){}};
        ((NexusSpawnerAccess)spawner).gv2$setMinecart();
        configureSpawner(level,spawner,profile(level,seed),Vec3.atCenterOf(pos));
        var output=net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess());
        spawner.save(output);return output.buildResult();
    }
    /** Repair existing portal-room spawners from loaded structure data, without loading a start chunk. */
    public static void protectStrongholdSpawner(ServerLevel level,BlockPos pos,NexusProfile profile,NexusSpawnerAccess spawner) {
        if(!level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.SPAWNER))return;
        var holder=level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.STRUCTURE)
                .get(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.STRUCTURE,profile.key("stronghold")));
        if(holder.isEmpty())return;
        var structure=holder.get().value();
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);if(chunk==null)return;
        var starts=new java.util.HashSet<Long>();starts.add(chunk.getPos().pack());
        for(long reference:chunk.getReferencesForStructure(structure))starts.add(reference);
        for(long packed:starts){
            var startChunk=level.getChunkSource().getChunkNow(net.minecraft.world.level.ChunkPos.getX(packed),net.minecraft.world.level.ChunkPos.getZ(packed));
            if(startChunk==null)continue;
            var start=startChunk.getStartForStructure(structure);if(start==null||!start.isValid())continue;
            for(var piece:start.getPieces())if(piece instanceof net.minecraft.world.level.levelgen.structure.structures.StrongholdPieces.PortalRoom
                    &&((dev.govnoshevanie2.mixin.NexusPieceAccess)(Object)piece).nexus$pos(5,3,6).equals(pos)){
                spawner.gv2$preserveSilverfish(level,pos);var block=level.getBlockEntity(pos);if(block!=null)block.setChanged();
                var state=level.getBlockState(pos);level.sendBlockUpdated(pos,state,state,2);return;
            }
        }
    }
}
