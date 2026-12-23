package dev.govnoshevanie2;
import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.phys.Vec3;
import java.util.*;
/** Vanilla run_function is only a wire-compatible identifier. All behavior runs here in Java. */
public final class NexusPrograms {
    private static final Map<MinecraftServer,Map<Identifier,NexusEnchantmentEffect>> SERVERS=new IdentityHashMap<>();
    private NexusPrograms(){}
    static void install(MinecraftServer server,Identifier id,NexusEnchantmentEffect program){SERVERS.computeIfAbsent(server,s->new HashMap<>()).put(id,program);NexusArtifacts.invalidateQuality(server);}
    static void clear(MinecraftServer server){SERVERS.remove(server);NexusArtifacts.invalidateQuality(server);}
    static NexusEnchantmentEffect decode(JsonElement json){return NexusEnchantmentEffect.CODEC.codec().parse(JsonOps.INSTANCE,json).getOrThrow();}
    static NexusEnchantmentEffect get(MinecraftServer server,Identifier id){var programs=SERVERS.get(server);return programs==null?null:programs.get(id);}
    public static boolean apply(Identifier id,ServerLevel level,int enchantmentLevel,EnchantedItemInUse item,Entity target,Vec3 at){
        if(!id.getNamespace().equals(Govnoshevanie2.ID)||!id.getPath().startsWith("nexus/")||!id.getPath().contains("/program/"))return false;
        var programs=SERVERS.get(level.getServer());var program=programs==null?null:programs.get(id);
        if(program!=null)program.apply(level,enchantmentLevel,item,target,at);return true;
    }
    public static boolean applyAction(Identifier id,ServerLevel level,LivingEntity owner,Entity target,Vec3 at){return applyAction(id,level,owner,target,at,1);}
    public static boolean applyAction(Identifier id,ServerLevel level,LivingEntity owner,Entity target,Vec3 at,double strength){
        if(!id.getNamespace().equals(Govnoshevanie2.ID)||!id.getPath().startsWith("nexus/")||!id.getPath().contains("/program/"))return false;
        var programs=SERVERS.get(level.getServer());var program=programs==null?null:programs.get(id);
        if(program==null)return false;
        program.applyAction(level,owner,target,at,strength);return true;
    }
}
