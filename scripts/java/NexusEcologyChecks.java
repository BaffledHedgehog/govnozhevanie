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
        require(tag.getCompoundOrEmpty("SpawnData").getCompoundOrEmpty("entity").contains(NexusEntitySpawning.SPAWNER_TYPE),"spawner opt-in metadata not saved");
        checks.add("ecology: native Mob classification, all-entity catalog, exclusions, unadded factory, opt-in spawner NBT");
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
