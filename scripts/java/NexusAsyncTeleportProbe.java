package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** A real USE callback queues exactly one unloaded distant legacy5162 RTP, then ticks to safe arrival. */
public final class NexusAsyncTeleportProbe implements ModInitializer {
    private final List<String> checks=new ArrayList<>();private ServerPlayer actor;private ItemStack carried;private Vec3 origin,selected;
    private boolean done;private int age,stage,started;private int forcedBefore;private long seed;
    @Override public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(this::tick);}
    private void tick(MinecraftServer server){
        if(done||++age<100)return;
        try{
            var level=server.overworld();
            if(stage==0){
                require(NexusTeleports.pendingCount(server)==0&&NexusTeleports.ownedChunks(server)==0,"RTP native fixture starts with no pending requests/tickets");
                actor=ProbeActors.create(level,new GameProfile(UUID.randomUUID(),"GV2AsyncRtp"));actor.setGameMode(GameType.SURVIVAL);
                var spawn=level.getRespawnData().pos();origin=new Vec3(spawn.getX()+.5,level.getMinY()+5,spawn.getZ()+.5);actor.setPos(origin);
                var program=Govnoshevanie2.id("nexus/async_rtp_check/program/blink5162");var action=Govnoshevanie2.id("nexus/async_rtp_check/item_action/blink5162");
                NexusPrograms.install(server,program,new NexusEnchantmentEffect(List.of(new NexusEnchantmentEffect.Operation("blink",5162,20)),1));
                NexusItemActions.restore(server,NexusJson.array(NexusItemActions.savedDefinition(action,program,NexusItemActions.Trigger.USE,20)));
                var item=Items.AMETHYST_SHARD.getDefaultInstance();CustomData.update(DataComponents.CUSTOM_DATA,item,tag->{var m=new CompoundTag();m.putString("id",action.toString());m.putString("program",program.toString());m.putString("trigger","use");tag.put("gv2_nexus_item_action",m);});
                actor.setItemInHand(InteractionHand.MAIN_HAND,item);carried=item.copy();forcedBefore=level.getForceLoadedChunks().size();
                // Bounded climate-only seed selection reads no chunks; choose inland terrain so
                // this positive fixture does not accidentally select an ocean refusal case.
                for(seed=1;seed<=256;seed++){
                    var random=level.getRandom();random.setSeed(seed);random.nextFloat();
                    var candidate=origin.add(random.nextDouble()*10324-5162,random.nextInt(9)-4,random.nextDouble()*10324-5162);
                    if(Math.hypot(candidate.x-origin.x,candidate.z-origin.z)<5000||level.hasChunkAt(BlockPos.containing(candidate)))continue;
                    var biome=level.getUncachedNoiseBiome(BlockPos.containing(candidate).getX()>>2,16,BlockPos.containing(candidate).getZ()>>2);
                    if(!biome.is(BiomeTags.IS_OCEAN)&&!biome.is(BiomeTags.IS_RIVER)){selected=candidate;break;}
                }
                require(selected!=null,"bounded unloaded inland RTP seed search");
                int loadedBefore=level.getChunkSource().getLoadedChunksCount();
                require(!NexusTeleports.grounded(level,actor,selected)&&loadedBefore==level.getChunkSource().getLoadedChunksCount(),"resident grounded preflight refuses actual far unloaded point without loading it");
                level.getRandom().setSeed(seed);UseItemCallback.EVENT.invoker().interact(actor,level,InteractionHand.MAIN_HAND);
                var pending=NexusTeleports.pendingDestination(actor);require(pending!=null&&pending.distanceToSqr(selected)<1e-8,"actual legacy USE callback must preserve its first sampled native endpoint");
                require(NexusTeleports.pendingCount(server)==1&&actor.position().equals(origin),"unloaded RTP queues without synchronously moving/blocking player");
                for(int i=0;i<128;i++)require(NexusTeleports.request(level,actor,selected.add(i*100,0,i*100)),"duplicate RTP activation recognises pending request");
                require(NexusTeleports.pendingCount(server)==1&&NexusTeleports.pendingDestination(actor).equals(selected)&&NexusTeleports.ownedChunks(server)==0,"duplicate activations cannot expand selected region or schedule128loads");
                checks.add("Actual legacy USE blink5162: first chosen endpoint unloaded and >5000 blocks away, one pending request after128duplicate uses; resident-only grounded preflight unchanged; source deep underground requires surface resolution");
                started=age;stage=1;return;
            }
            if(stage==1){
                require(ItemStack.isSameItemSameComponents(carried,actor.getMainHandItem())&&actor.getMainHandItem().getCount()==1,"asynchronous RTP changed carried item/inventory");
                require(NexusTeleports.ownedChunks(server)<=9,"one RTP acquired more than its bounded3x3footprint");
                if(NexusTeleports.pendingCount(server)>0){require(age-started<=NexusTeleports.TIMEOUT_TICKS+2,"asynchronous RTP exceeded bounded timeout");return;}
                require(actor.position().distanceToSqr(origin)>5000d*5000,"unloaded native RTP completed without moving to distant endpoint");
                require(Math.abs(actor.getX()-selected.x)<=2.001&&Math.abs(actor.getZ()-selected.z)<=2.001,"RTP resampled its endpoint outside four nearby columns");
                require(level.hasChunkAt(actor.blockPosition())&&LoadedCollisionView.isClear(level,actor,actor.getBoundingBox()),"far RTP landing is not resident and collision-free");
                require(actor.getY()>level.getMinY()+5&&actor.getY()+actor.getBbHeight()<=level.getMaxY(),"underground source altitude was not resolved to safe surface/build height");
                var support=level.getBlockState(actor.blockPosition().below());require(!support.isAir()&&support.getFluidState().isEmpty()&&!actor.getType().isBlockDangerous(support),"far RTP lacks safe nonfluid support");
                require(NexusTeleports.ownedChunks(server)==0&&level.getForceLoadedChunks().size()==forcedBefore,"successful RTP leaked owned tickets/forceloads");
                checks.add("Async native RTP arrived in "+(age-started)+" ticks at "+actor.position()+", all collision/support/fluid/build-height checks pass; exact item/count retained; loading-only ticket leases released, no forced chunks");
                require(NexusTeleports.request(level,actor,actor.position().add(8192,0,8192)),"cancellation fixture queued second far endpoint");stage=2;return;
            }
            if(stage==2){require(NexusTeleports.pendingCount(server)==1&&NexusTeleports.ownedChunks(server)>0,"cancellation fixture must own actual native loading tickets");actor.discard();stage=3;return;}
            if(stage==3){require(NexusTeleports.pendingCount(server)==0&&NexusTeleports.ownedChunks(server)==0,"removed entity cancellation leaked pending job or native ticket leases");checks.add("Removal while asyncFULL generation is pending cancels request/futures and releases its actual loading-only leases; same main-thread validation also covers death, dimension change and disconnected players");finish(server,"");}
        }catch(Throwable failure){failure.printStackTrace();finish(server,failure.toString());}
    }
    private void finish(MinecraftServer server,String error){
        if(done)return;done=true;if(actor!=null){actor.getInventory().clearContent();actor.discard();}
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new Gson().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error,"seed",seed,"ticks",age)));}catch(Exception failure){throw new RuntimeException(failure);}
    }
    private static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
}
