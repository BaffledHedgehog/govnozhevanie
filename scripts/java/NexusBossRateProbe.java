package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Registry-backed probability checks; no bosses or world terrain are created. */
public final class NexusBossRateProbe implements ModInitializer {
    private static final class Rolls extends LegacyRandomSource {
        int calls;
        Rolls(){super(0);}
        @Override public int nextInt(int bound){
            if(bound!=10)throw new AssertionError("boss gate must use one 1-in-10 roll, got bound "+bound);
            return calls++%bound;
        }
    }
    @Override public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(server->{
        var checks=new ArrayList<String>();String error="";
        try{
            var level=server.overworld();
            for(var type:List.of(EntityTypes.WARDEN,EntityTypes.ENDER_DRAGON,EntityTypes.WITHER)){
                var rolls=new Rolls();int accepted=0;
                for(int attempt=0;attempt<100000;attempt++)if(NexusBossSpawns.allow(true,type,rolls))accepted++;
                require(accepted==10000&&rolls.calls==100000,"exactly one roll per selected boss attempt, 10000/100000 admissions: "+type,checks);
                var random=RandomSource.create(0x424f535352415445L);accepted=0;
                for(int attempt=0;attempt<100000;attempt++)if(NexusBossSpawns.allow(true,type,random))accepted++;
                require(Math.abs(accepted-10000)<400,"seeded native RNG admits approximately 10%, got "+accepted+": "+type,checks);
                rolls=new Rolls();
                for(int attempt=0;attempt<100;attempt++)require(NexusBossSpawns.allow(false,type,rolls),"outside Nexus boss admission unchanged",null);
                require(rolls.calls==0,"ordinary dimensions do not consume boss rarity rolls: "+type,checks);
            }
            var ordinary=new Rolls();int nativeTypes=0;
            for(var type:BuiltInRegistries.ENTITY_TYPE)if(!NexusBossSpawns.isBoss(type)){
                require(NexusBossSpawns.allow(true,type,ordinary),"ordinary native species remains admitted",null);nativeTypes++;
            }
            require(ordinary.calls==0,"all "+nativeTypes+" nonboss native types bypass probability without consuming RNG",checks);
            int aliases=0;
            for(var definition:MobSummons.catalog()){
                var type=definition.type(level);if(!NexusBossSpawns.isBoss(type))continue;
                var rolls=new Rolls();int accepted=0;
                require(NexusEntitySpawning.type(level,definition.id())==type,"alias resolves to actual species",null);
                for(int attempt=0;attempt<100;attempt++)if(NexusBossSpawns.allow(true,type,rolls))accepted++;
                require(accepted==10&&rolls.calls==100,"boss alias receives the same single gate: "+definition.id(),checks);aliases++;
            }
            require(NexusEntitySpawning.type(level,Identifier.parse("gv2:phantom_dragon"))==EntityTypes.ENDER_DRAGON,"phantom-dragon variant shares the dragon rarity rule",checks);
            require(aliases>0,"registered boss aliases were exercised",checks);
            require(NexusBossSpawns.allow(level,Identifier.withDefaultNamespace("warden"),ordinary)&&ordinary.calls==0,
                    "level-aware entry point preserves native non-Nexus spawns",checks);
        }catch(Throwable failure){error=failure.toString();failure.printStackTrace();}
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}
        catch(Exception failure){throw new RuntimeException(failure);}
    });}
    private static void require(boolean valid,String message,List<String> checks){if(!valid)throw new AssertionError(message);if(checks!=null)checks.add(message);}
}
