package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;

/** Removed crystals keep their blast; a chain cannot recurse through the Java stack. */
public final class EndCrystalChain {
    private record Blast(Vec3 at,DamageSource source){}
    private static final IdentityHashMap<ServerLevel,ArrayDeque<Blast>> PENDING=new IdentityHashMap<>();
    private EndCrystalChain(){}
    public static void add(ServerLevel level,Vec3 at,DamageSource source){PENDING.computeIfAbsent(level,l->new ArrayDeque<>()).addLast(new Blast(at,source));}
    public static void initialize(){
        ServerTickEvents.END_LEVEL_TICK.register(level->{
            var queue=PENDING.get(level);if(queue==null)return;
            int budget=Math.min(4,queue.size());
            for(int i=0;i<budget;i++){
                var blast=queue.removeFirst();var pos=net.minecraft.core.BlockPos.containing(blast.at);
                if(level.hasChunkAt(pos))level.explode(null,blast.source,null,blast.at,6,false,Level.ExplosionInteraction.BLOCK);
            }
            if(queue.isEmpty())PENDING.remove(level);
        });
        ServerLevelEvents.UNLOAD.register((server,level)->PENDING.remove(level));
        ServerLifecycleEvents.SERVER_STOPPED.register(server->PENDING.keySet().removeIf(level->level.getServer()==server));
    }
}
