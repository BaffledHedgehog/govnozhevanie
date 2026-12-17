package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import dev.govnoshevanie2.probe.NexusRuntimeProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.placement.*;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static dev.govnoshevanie2.NexusAbility.*;

/** Actual async locator/teleport dispatch plus structure tags across worlds and restart. */
public final class NexusStructureAbilityProbe implements ModInitializer {
    private final List<String> checks=new ArrayList<>();private final List<ChunkPos> tickets=new ArrayList<>();
    private NexusWorlds.World world,other;private ServerLevel level;private ServerPlayer player;private ProbePackets packets;
    private CompletableFuture<?> loading;private Identifier tag;private BlockPos found;private Vec3 before;
    private int age,stage,reloadWait;private long reloadVersion;private boolean finished;
    public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(server->{
        if(finished||++age<80)return;
        try{
            if(age>4000)throw new AssertionError("structure relic timeout stage="+stage);
            if(world==null){
                server.getPlayerList().setViewDistance(2);server.getPlayerList().setSimulationDistance(2);
                var manager=(NexusRuntimeProbeAccess)(Object)NexusRuntimeProbeAccess.nexus$servers().get(server);if(manager==null)return;
                world=manager.nexus$reserve(Level.OVERWORLD,new BlockPos(8,40,8));level=manager.nexus$open(world);
                other=manager.nexus$reserve(Level.OVERWORLD,new BlockPos(80,40,8));manager.nexus$open(other);
                NexusStructureTagChecks.run(server,world.profile,world.definitions,checks);NexusStructureTagChecks.run(server,other.profile,other.definitions,checks);
                require(manager.nexus$worlds().size()==2,"restart allocated extra fixture worlds");
                int ordinal=0;for(var entry:world.definitions){var d=entry.getAsJsonObject();if(!d.get("registry").getAsString().equals("minecraft:worldgen/structure"))continue;
                    ordinal++;if(d.get("id").getAsString().equals(world.profile.key("stronghold").toString())){tag=world.profile.key("structure_tag/"+ordinal);break;}}
                require(tag!=null&&NexusStructureAbilities.availableTags(level).contains(tag),"own stronghold tag absent from current dimension: "+tag+" available="+NexusStructureAbilities.availableTags(level)+" sets="+level.getChunkSource().getGeneratorState().possibleStructureSets().stream().map(h->h.unwrapKey().orElseThrow().identifier()).toList());
                require(NexusStructureAbilities.availableTags(level).stream().noneMatch(id->id.toString().startsWith(other.profile.key("structure_tag/").toString())),"foreign world-specific tag in pool");
                var p=world.profile;var site=new RandomSpreadStructurePlacement(p.strongholdSpacing(),p.strongholdSeparation(),RandomSpreadType.LINEAR,p.strongholdSalt()).getPotentialStructureChunk(p.seed(),0,0);
                var staging=new ChunkPos(site.x()+16,site.z());var futures=new ArrayList<CompletableFuture<?>>();
                for(var chunk:List.of(site,staging)){require(!level.getForceLoadedChunks().contains(chunk.pack()),"old fixture ticket retained");tickets.add(chunk);level.getChunkSource().updateChunkForced(chunk,true);futures.add(level.getChunkSource().getChunkFuture(chunk.x(),chunk.z(),ChunkStatus.FULL,true));}
                before=new Vec3(staging.getMiddleBlockX(),64,staging.getMiddleBlockZ());loading=CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new));stage=1;return;
            }
            if(loading!=null){if(!loading.isDone())return;loading.join();loading=null;}
            if(stage==1){player=ProbeActors.create(level,new GameProfile(UUID.randomUUID(),"GV2StructureRelic"));packets=new ProbePackets(player);player.setPos(before);cast(Kind.LOCATE_STRUCTURE,tag);require(NexusStructureAbilities.pending(player.getUUID()),"locator not asynchronous");stage=2;return;}
            if(NexusStructureAbilities.pending(player.getUUID()))return;
            if(stage==2){
                var message=chat("found");require(message!=null,"native locator did not report matching structure");var args=message.getArgs();
                found=new BlockPos(((Number)args[1]).intValue(),((Number)args[2]).intValue(),((Number)args[3]).intValue());
                require(player.position().equals(before),"locate mode teleported player");checks.add("native async locator resolves profile stronghold tag and sends coordinates without moving player");
                player.setPos(found.getX()+256.5,found.getY(),found.getZ()+.5);before=player.position();cast(Kind.APPROACH_STRUCTURE,tag);stage=3;return;
            }
            if(stage==3){safe();require(horizontal(player.position(),found)<horizontal(before,found)-16,"approach did not advance");require(horizontal(player.position(),found)>32,"partial approach went all the way");checks.add("approach relic advances toward tagged structure and lands safely");cast(Kind.TELEPORT_STRUCTURE,tag);stage=4;return;}
            if(stage==4){
                safe();require(horizontal(player.position(),found)<=40,"direct travel missed tagged structure");checks.add("direct relic lands at target X/Z with safe floor and clear body");
                before=player.position();cast(Kind.LOCATE_STRUCTURE,Govnoshevanie2.id("missing_structure_tag"));require(!NexusStructureAbilities.pending(player.getUUID())&&chat("unavailable")!=null,"unavailable tag queued search");
                cast(Kind.TELEPORT_STRUCTURE,tag);player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,ItemStack.EMPTY);stage=5;return;
            }
            if(stage==5){
                require(player.position().equals(before),"late search teleported after item removal");var seen=EnumSet.noneOf(Kind.class);var tags=NexusStructureAbilities.availableTags(level);
                NexusStructureAbilities.in(level,()->{for(int i=0;i<8192;i++){
                    var a=NexusItemAbilityGenerator.generate(new ItemStack(Items.ECHO_SHARD),RandomSource.create(0x535452554354L+i),1,2);
                    for(var e:a.effects())if(NexusStructureAbilities.structure(e.action().kind())){
                        require(tags.contains(e.action().registryId()),"generated unavailable tag");require(a.trigger().startsWith("use_")&&e.target().mode()==Target.POINT,"structure ability on passive/mob path");
                        require(NexusJson.decode(NexusAbility.CODEC,NexusJson.encode(NexusAbility.CODEC,a,server.registryAccess()),server.registryAccess()).equals(a),"codec roundtrip");seen.add(e.action().kind());
                    }
                }return null;});
                require(seen.containsAll(EnumSet.of(Kind.LOCATE_STRUCTURE,Kind.APPROACH_STRUCTURE,Kind.TELEPORT_STRUCTURE)),"unreachable structure modes: "+seen);
                require(NexusStructureAbilities.approach(Vec3.ZERO,new BlockPos(3,0,4),100).equals(new BlockPos(3,0,4)),"approach overshoots");
                checks.add("missing tags reject immediately; removed item cancels late teleport; 8192 rolls reach all modes with current-world tags and native codec roundtrips");
                reloadVersion=NexusRegistries.version(server);loading=server.reloadResources(server.getPackRepository().getSelectedIds());stage=6;return;
            }
            if(stage==6){if(NexusRegistries.version(server)<=reloadVersion){require(++reloadWait<100,"native reload did not publish Nexus lifecycle rebase");return;}NexusStructureTagChecks.run(server,world.profile,world.definitions,checks);NexusStructureTagChecks.run(server,other.profile,other.definitions,checks);packets.sent.clear();cast(Kind.LOCATE_STRUCTURE,tag);stage=7;return;}
            if(stage==7){require(chat("found")!=null,"native reload lost functional structure lookup");checks.add("actual native resource reload preserves both profiles' tags, eye targeting and functional async relic search");finish(server,"");}
        }catch(Throwable failure){failure.printStackTrace();finish(server,failure.toString());}
    });}
    private void cast(Kind kind,Identifier id){var stack=new ItemStack(Items.ECHO_SHARD);stack.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,12),new TargetSpec(Target.POINT,Filter.ANY),new ActionSpec(kind,id,new Parameters(64,40,1,1)))),1));player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,stack);NexusAbilityRuntime.fire("use_air",player,null,player.position(),stack);}
    private TranslatableContents chat(String suffix){for(var packet:packets.sent)if(packet instanceof ClientboundSystemChatPacket chat&&chat.content().getContents() instanceof TranslatableContents tr&&tr.getKey().equals("item.govnoshevanie2.nexus_ability.structure."+suffix))return tr;return null;}
    private static double horizontal(Vec3 point,BlockPos target){return Math.hypot(point.x-target.getX()-.5,point.z-target.getZ()-.5);}
    private void safe(){var at=player.blockPosition();require(level.getBlockState(at.below()).isCollisionShapeFullBlock(level,at.below()),"no safe floor");for(var body:List.of(at,at.above())){var s=level.getBlockState(body);require(s.getFluidState().isEmpty()&&s.getCollisionShape(level,body).isEmpty(),"body obstructed/fluid");}require(player.fallDistance==0&&player.getDeltaMovement().lengthSqr()==0,"falling motion retained");}
    private void finish(MinecraftServer server,String error){if(finished)return;finished=true;if(player!=null)player.discard();if(level!=null)for(var ticket:tickets)level.getChunkSource().updateChunkForced(ticket,false);tickets.clear();try{Files.writeString(Path.of(System.getProperty("gv2.structureReport")),new Gson().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}catch(Exception failure){throw new RuntimeException(failure);}}
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
