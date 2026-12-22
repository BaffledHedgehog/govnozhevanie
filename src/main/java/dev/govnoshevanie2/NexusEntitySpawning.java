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
        entity.snapTo(at.x,at.y,at.z,level.getRandom().nextFloat()*360,0);
        if(entity instanceof Mob mob)mob.finalizeSpawn(level,level.getCurrentDifficultyAt(BlockPos.containing(at)),EntitySpawnReason.SPAWNER,null);
        if(custom!=null)NexusSpecialMobs.afterSummon(level,id,entity);
        if(entity instanceof Mob mob&&!flies(mob,id))lowerToGround(level,mob);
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
    private static boolean flies(Mob mob,Identifier id) {
        String nativeId=BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getPath();
        return mob.getMoveControl() instanceof net.minecraft.world.entity.ai.control.FlyingMoveControl||
                Set.of("ghast","phantom","blaze","wither","ender_dragon","allay","bee","vex","happy_ghast","bat","parrot").contains(nativeId)||
                id.getPath().equals("phantom_dragon");
    }
    private static void lowerToGround(ServerLevel level,Mob mob) {
        int x=net.minecraft.util.Mth.floor(mob.getX()),z=net.minecraft.util.Mth.floor(mob.getZ());
        var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);if(chunk==null)return;
        var view=new LoadedCollisionView(level);
        for(int y=Math.min(net.minecraft.util.Mth.floor(mob.getY()),level.getMaxY()-1);y>=level.getMinY();y--) {
            var pos=new BlockPos(x,y,z);var shape=chunk.getBlockState(pos).getCollisionShape(view,pos);
            if(shape.isEmpty())continue;
            double floor=y+shape.max(net.minecraft.core.Direction.Axis.Y);
            if(floor>mob.getY())continue;
            var box=mob.getBoundingBox().move(0,floor-mob.getY(),0);
            if(LoadedCollisionView.isClear(level,mob,box)){mob.setPos(mob.getX(),floor,mob.getZ());return;}
        }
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
    public static void configureSpawner(ServerLevel level,BaseSpawner spawner,NexusProfile profile,Vec3 at) {
        if(!NexusProfile.isNexus(level.dimension()))return;
        var ids=catalog(level);
        if(ids.isEmpty())return;
        var random=new SplittableRandom(profile.seed()^BlockPos.containing(at).asLong());
        int first=random.nextInt(ids.size());
        var id=ids.get(first);
        // A managed spawner cart already occupies the world's only cart slot.
        // Selecting another cart for its own contents produces a permanently
        // blocked spawner, rather than a useful nested generation.
        if(((NexusSpawnerAccess)spawner).gv2$isMinecart()&&id.getPath().equals("spawner_minecart")){
            id=ids.get((first+1+random.nextInt(ids.size()-1))%ids.size());
        }
        ((dev.govnoshevanie2.NexusSpawnerAccess)spawner).gv2$configure(level,BlockPos.containing(at),id,profile.seed());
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
