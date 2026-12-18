package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Native flight and wire metadata, without touching terrain or generating far chunks. */
public final class MeteorFlightProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private boolean wasForced, done;
    private int age;
    private void require(boolean value,String reason) { if(!value)throw new AssertionError(reason);checks.add(reason); }
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            var level=server.overworld(); wasForced=level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(0,0));
            level.setChunkForced(0,0,true);level.getChunk(0,0);
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> {
            if(done || ++age<40)return;done=true;
            var level=server.overworld(); boolean forced=wasForced;
            var actors=new ArrayList<ServerPlayer>(); LargeFireball fireball=null; String failure="";
            var shaft=new java.util.LinkedHashMap<net.minecraft.core.BlockPos,net.minecraft.world.level.block.state.BlockState>();
            try {
                level.setChunkForced(0,0,true);level.getChunk(0,0);
                for(int distance:new int[]{0,999,1000,1001,50000}) {
                    var actor=new ServerPlayer(server,level,new GameProfile(UUID.randomUUID(),"Meteor"+distance),ClientInformation.createDefault());
                    actor.setPos(distance,64,0);new ProbePackets(actor);level.players().add(actor);actors.add(actor);
                }
                WorldDecay.meteorThunder(level,new Vec3(0,1000,0));
                for(int i=0;i<actors.size();i++) {
                    var actor=actors.get(i);
                    var sounds=((ProbePackets)actor.connection).sent.stream().filter(p->p instanceof ClientboundSoundPacket).map(p->(ClientboundSoundPacket)p).toList();
                    require(sounds.size()==(i<=2?1:0),"spawn thunder uses horizontal radius; listener index "+i);
                    if(i<=2) {
                        var sound=sounds.getFirst();
                        require(actor.getEyePosition().distanceTo(new Vec3(sound.getX(),sound.getY(),sound.getZ()))<8.3,"spawn thunder stays audible near each eligible listener");
                    }
                }
                fireball=new LargeFireball(EntityTypes.FIREBALL,level);MeteorExplosions.mark(fireball);
                fireball.setPos(.5,1000,.5);fireball.setDeltaMovement(0,-1,0);
                require(level.addFreshEntity(fireball),"native meteor added above build height");
                var presentation=MeteorPresentation.get(fireball);
                require(presentation!=null,"load hook creates meteor presentation");
                var view=presentation.view(actors.getFirst());
                require(view.display.getBlockState().is(Blocks.MAGMA_BLOCK),"meteor proxy uses the magma block state");
                require(view.display.getViewRange()==Float.MAX_VALUE,"display view_range is maximum finite NBT float");
                require(presentation.viewerCount()==actors.size(),"all same-dimension viewers receive display, including 50000 blocks away");
                for(var actor:actors) {
                    var element=presentation.view(actor).display;
                    var actual=fireball.position().subtract(actor.getEyePosition());
                    double factor=Math.min(1,16/Math.max(16,actual.length()));
                    double scale=element.getScale().x();
                    require(Math.abs(scale/factor-3)<.00001,"projected meteor retains effective three-block world size for "+actor.getX());
                    var translation=element.getTranslation();
                    var projected=new Vec3(translation.x()+scale/2,translation.y()+scale/2,translation.z()+scale/2);
                    require(projected.length()<=16.00001&&projected.normalize().distanceTo(actual.normalize())<.00001,
                            "local meteor proxy stays inside far plane with correct viewing direction for "+actor.getX());
                    require(Math.abs(scale/projected.length()-3/actual.length())<.00001,
                            "meteor angular size matches actual distance for "+actor.getX());
                }
                require(eu.pb4.polymer.core.api.entity.PolymerEntity.get(fireball).getPolymerEntityType(null)==EntityTypes.INTERACTION,"native fireball visual is replaced by invisible shell");
                for(int tick=0;tick<400;tick++)fireball.tick();
                require(!fireball.isRemoved()&&fireball.getY()>590&&fireball.getY()<650,"after twenty seconds meteor remains high above normal terrain");
                require(fireball.getDeltaMovement().y>=-1.001&&fireball.accelerationPower==0,"native acceleration cannot shorten meteor warning window");
                for(int tick=400;tick<700;tick++)fireball.tick();
                require(!fireball.isRemoved()&&fireball.getY()>320,"meteor survives more than 600 native flight ticks");
                var saved=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());fireball.saveWithoutId(saved);
                fireball.discard();require(MeteorPresentation.get(fireball)==null,"entity unload destroys detached presentation");
                fireball=new LargeFireball(EntityTypes.FIREBALL,level);fireball.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),saved.buildResult()));
                require(MeteorExplosions.marked(fireball)&&level.addFreshEntity(fireball),"saved meteor reloads with persistent marker");
                require(MeteorPresentation.get(fireball)!=null,"reloaded meteor rebuilds detached presentation");
                // Clear only the private fixture's one-block flight shaft, then restore it below.
                for(int y=63;y<level.getMaxY();y++) {
                    var pos=new net.minecraft.core.BlockPos(0,y,0);shaft.put(pos,level.getBlockState(pos));
                    level.setBlock(pos,(y==63?Blocks.STONE:Blocks.AIR).defaultBlockState(),2|16);
                }
                int totalFlightTicks=700;
                while(!fireball.isRemoved()&&totalFlightTicks<1100){fireball.tick();totalFlightTicks++;}
                require(fireball.isRemoved()&&totalFlightTicks>=930&&totalFlightTicks<1100,"full native flight from Y1000 reaches Y64 after over forty seconds");
                require(MeteorPresentation.get(fireball)==null,"native terrain impact removes visual without leaving display entities");
            } catch(Throwable error) { error.printStackTrace();failure=error.toString(); }
            finally {
                if(fireball!=null)fireball.discard();
                shaft.forEach((pos,state)->level.setBlock(pos,state,2|16));
                for(var actor:actors){level.players().remove(actor);actor.discard();}
                if(!forced)level.setChunkForced(0,0,false);
                try { Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",failure.isEmpty()?"PASS":"FAIL","checks",checks,"error",failure))); }
                catch(Exception error){throw new RuntimeException(error);}
            }
        });
    }
}
