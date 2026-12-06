package dev.govnoshevanie2;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import java.util.*;

public final class WorldDecaySpawners {
    private static List<EntityType<?>> mobTypes;
    private WorldDecaySpawners() {}
    public static List<EntityType<?>> mobTypes(ServerLevel level){
        if(mobTypes==null){
            var types=new ArrayList<EntityType<?>>();
            for(var type:BuiltInRegistries.ENTITY_TYPE){
                if(!type.canSerialize() || type==EntityTypes.PLAYER)continue;
                Entity entity=type.create(level,EntitySpawnReason.SPAWNER);
                if(entity instanceof Mob)types.add(type);
            }
            mobTypes=List.copyOf(types);
        }
        return mobTypes;
    }
}
