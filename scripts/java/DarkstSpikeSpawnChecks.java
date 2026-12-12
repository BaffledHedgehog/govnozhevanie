package dev.govnoshevanie2;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.function.Consumer;

/** Exercises actual native air spawning at one seeded, generated spike. */
final class DarkstSpikeSpawnChecks {
    static void verify(ServerLevel level,ServerPlayer actor,Consumer<String> checks) {
        NetherRoofTerrainRules.Spike spike=null;
        outer:for(int x=0;x<16;x++)for(int z=0;z<16;z++) {
            var candidate=NetherRoofTerrainRules.spikeAtCell(level.getSeed(),x,z,level.getMaxY());
            if(candidate!=null&&candidate.height()>=40&&candidate.height()<110){spike=candidate;break outer;}
        }
        require(spike!=null,"bounded seed search found a large roof spike",checks);
        var tickets=new ArrayList<ChunkPos>();Vec3 old=actor.position();
        try {
            int cx=spike.x()>>4,cz=spike.z()>>4;
            for(int x=cx-1;x<=cx+1;x++)for(int z=cz-1;z<=cz+1;z++) {
                var pos=new ChunkPos(x,z);
                if(!level.getForceLoadedChunks().contains(pos.pack())){tickets.add(pos);level.setChunkForced(x,z,true);}
                NetherRoofMobsProbe.drainQueuedTerrain(level,level.getChunk(x,z));
            }
            actor.setPos(spike.x()+40.5,127+spike.height()*.5+4,spike.z()+.5);
            net.minecraft.world.entity.Mob mob=null;
            for(int i=0;i<8&&mob==null;i++)mob=NetherRoofMobs.spawnDarkstNearSpike(level,actor);
            require(mob!=null,"native Darkst sampler finds clear air beside the generated spike",checks);
            try {
                var pos=mob.blockPosition();
                require(level.getBlockState(pos.below()).isAir(),"Darkst spawns with literal air beneath its feet",checks);
                require(NetherRoofMobs.nearNaturalSpikeBedrock(level,pos)&&NetherRoofMobs.maySpawnAt(level,NetherRoofMobs.SpawnKind.DARKST,pos),
                        "spawned Darkst is within ten blocks of actual seeded spike bedrock",checks);
                require(level.addFreshEntity(mob)&&Darkst.isDarkst(mob),"air spawn creates a real marked Darkst entity",checks);
                int flatX=spike.x()+((spike.x()&15)<8?24:-24);
                var flat=NetherRoofMobs.surface(level,flatX,spike.z());
                require(flat!=null&&!NetherRoofMobs.maySpawnAt(level,NetherRoofMobs.SpawnKind.DARKST,flat),
                        "ordinary flat roof outside the spike neighborhood cannot spawn Darksts",checks);
            }finally{if(mob!=null)mob.discard();}
        }finally {
            actor.setPos(old);
            for(var pos:tickets)level.setChunkForced(pos.x(),pos.z(),false);
        }
    }
    private static void require(boolean value,String message,Consumer<String> checks){if(!value)throw new AssertionError(message);checks.accept(message);}
}
