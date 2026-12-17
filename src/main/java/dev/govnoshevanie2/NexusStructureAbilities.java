package dev.govnoshevanie2;

import dev.govnoshevanie2.async.Locating;
import dev.govnoshevanie2.async.core.LocateExecutor;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.function.Supplier;
import static dev.govnoshevanie2.NexusAbility.*;

/** Structure tags are resolved in the current dimension; native search runs on the shared locator. */
final class NexusStructureAbilities {
    static final int SEARCH_RADIUS=100; // Native placement-search radius, same as an Eye of Ender.
    private static final ScopedValue<List<Identifier>> GENERATION_TAGS=ScopedValue.newInstance();
    private static final Map<UUID,Request> PENDING=new HashMap<>();
    private static final class Request {
        final ServerPlayer player;final ServerLevel level;final ItemStack item;
        LocateExecutor.Task<?> task;
        Request(ServerPlayer player,ItemStack item){this.player=player;this.level=(ServerLevel)player.level();this.item=item;}
    }
    private NexusStructureAbilities(){}
    static boolean structure(Kind kind){return kind==Kind.LOCATE_STRUCTURE||kind==Kind.APPROACH_STRUCTURE||kind==Kind.TELEPORT_STRUCTURE;}
    static void initialize(){
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->cancel(handler.player.getUUID()));
        ServerLivingEntityEvents.AFTER_DEATH.register((entity,source)->{if(entity instanceof ServerPlayer player)cancel(player.getUUID());});
        ServerEntityEvents.ENTITY_UNLOAD.register((entity,level)->{if(entity instanceof ServerPlayer player)cancel(player.getUUID());});
        ServerLevelEvents.UNLOAD.register((server,level)->{for(var request:List.copyOf(PENDING.values()))if(request.level==level)cancel(request.player.getUUID());});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{for(var request:List.copyOf(PENDING.values()))if(request.level.getServer()==server)cancel(request.player.getUUID());});
    }
    private static void cancel(UUID player){var request=PENDING.remove(player);if(request!=null&&request.task!=null)request.task.cancel();}
    private static Set<ResourceKey<Structure>> placed(ServerLevel level){
        var result=new LinkedHashSet<ResourceKey<Structure>>();
        for(var set:level.getChunkSource().getGeneratorState().possibleStructureSets())for(var entry:set.value().structures())entry.structure().unwrapKey().ifPresent(result::add);
        return result;
    }
    static List<Identifier> availableTags(ServerLevel level){
        var registry=level.getServer().registryAccess().lookupOrThrow(Registries.STRUCTURE);var result=new TreeSet<Identifier>(Comparator.comparing(Identifier::toString));
        for(var key:placed(level))registry.get(key).ifPresent(holder->holder.tags().forEach(tag->result.add(tag.location())));
        return List.copyOf(result);
    }
    static <T> T in(ServerLevel level,Supplier<T> action){return ScopedValue.where(GENERATION_TAGS,availableTags(level)).call(action::get);}
    static Identifier randomTag(RandomSource random){
        var tags=GENERATION_TAGS.isBound()?GENERATION_TAGS.get():List.of(Identifier.withDefaultNamespace("stronghold"));
        return tags.isEmpty()?Identifier.withDefaultNamespace("stronghold"):tags.get(random.nextInt(tags.size()));
    }
    static boolean generationAvailable(){return !GENERATION_TAGS.isBound()||!GENERATION_TAGS.get().isEmpty();}
    static boolean pending(UUID player){return PENDING.containsKey(player);}
    static void cast(ActionSpec action,net.minecraft.world.entity.LivingEntity actor,ItemStack item){
        if(!(actor instanceof ServerPlayer player))return;
        if(PENDING.containsKey(player.getUUID())){message(player,"busy");return;}
        var level=(ServerLevel)player.level();var tag=TagKey.create(Registries.STRUCTURE,action.registryId());
        if(!availableTags(level).contains(action.registryId())){message(player,"unavailable",tagName(action));return;}
        var request=new Request(player,item);PENDING.put(player.getUUID(),request);
        // Existing levels can retain an earlier registry snapshot after publication.
        // Resolve current tag members by key, then use the native generator search.
        var registry=level.getServer().registryAccess().lookupOrThrow(Registries.STRUCTURE);var placed=placed(level);
        var members=new ArrayList<Holder<Structure>>();
        for(var holder:registry.getTagOrEmpty(tag))if(holder.unwrapKey().map(placed::contains).orElse(false))members.add(holder);
        request.task=Locating.nearestFromGenerator(level,HolderSet.direct(members),player.blockPosition(),SEARCH_RADIUS,false,result->{
            BlockPos pos=result==null?null:result.getFirst();
            if(!valid(request)){PENDING.remove(player.getUUID(),request);return;}
            if(pos==null){PENDING.remove(player.getUUID(),request);message(player,"not_found",tagName(action));return;}
            if(action.kind()==Kind.LOCATE_STRUCTURE){
                PENDING.remove(player.getUUID(),request);
                message(player,"found",tagName(action),pos.getX(),pos.getY(),pos.getZ(),(int)Math.min(Integer.MAX_VALUE,player.position().distanceTo(Vec3.atCenterOf(pos))));return;
            }
            var destination=action.kind()==Kind.APPROACH_STRUCTURE?approach(player.position(),pos,action.parameters().power()):pos;
            if(!level.getWorldBorder().isWithinBounds(destination)){PENDING.remove(player.getUUID(),request);message(player,"failed");return;}
            NexusArrival.findAt(level,destination).whenComplete((landing,error)->Locating.mainThread(level).execute(()->{
                PENDING.remove(player.getUUID(),request);
                if(!valid(request))return;
                if(error!=null||landing==null||!level.getWorldBorder().isWithinBounds(landing)){message(player,"failed");return;}
                player.resetFallDistance();
                player.teleport(new TeleportTransition(level,Vec3.atBottomCenterOf(landing),Vec3.ZERO,player.getYRot(),player.getXRot(),TeleportTransition.PLAY_PORTAL_SOUND.then(TeleportTransition.PLACE_PORTAL_TICKET)));
                message(player,"travelled",tagName(action),landing.getX(),landing.getY(),landing.getZ());
            }));
        },()->{if(PENDING.remove(player.getUUID(),request)&&valid(request))message(player,"failed");});
        if(request.task==null){PENDING.remove(player.getUUID(),request);message(player,"busy");}
    }
    static BlockPos approach(Vec3 origin,BlockPos target,double distance){
        var goal=Vec3.atCenterOf(target);var delta=goal.subtract(origin);double length=delta.length();
        if(length<=distance||length<1)return target;
        return BlockPos.containing(origin.add(delta.scale(Math.max(0,distance)/length)));
    }
    private static boolean valid(Request request){
        var player=request.player;
        return player.isAlive()&&!player.isRemoved()&&player.level()==request.level
                &&(player.getMainHandItem()==request.item||player.getOffhandItem()==request.item);
    }
    private static String tagName(ActionSpec action){return "#"+action.registryId();}
    private static void message(ServerPlayer player,String key,Object...args){player.sendSystemMessage(Component.translatable("item.govnoshevanie2.nexus_ability.structure."+key,args));}
}
