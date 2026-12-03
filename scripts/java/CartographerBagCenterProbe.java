package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

/** Native virtual-frame packets verify centering in asymmetric stored map grids. */
public final class CartographerBagCenterProbe implements ModInitializer {
    final List<String> checks=new ArrayList<>();boolean done,forced;int ticks;
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{forced=server.overworld().getForceLoadedChunks().contains(0);if(!forced)server.overworld().setChunkForced(0,0,true);});
        ServerTickEvents.END_SERVER_TICK.register(server->{if(done || ++ticks<60)return;done=true;String error="";ServerPlayer player=null;CartographerBags.Storage storage=null;try{
            var world=server.overworld();player=ProbeActors.create(world,new GameProfile(UUID.randomUUID(),"GV2BagCenter"));var packets=new ProbePackets(player);player.initInventoryMenu();player.setGameMode(GameType.SURVIVAL);player.setPos(8.5,250,8.5);player.setYRot(0);
            var bag=new ItemStack(Content.CARTOGRAPHER_BAG);var id=CartographerBags.ensureId(bag);player.setItemInHand(InteractionHand.MAIN_HAND,bag);storage=CartographerBags.storage(world,id);
            for(int scale=0;scale<=4;scale++){
                int width=128<<scale;
                storage.set(0,map(world,-4*width,scale,(byte)16));storage.set(1,map(world,0,scale,(byte)32));storage.set(2,map(world,width,scale,(byte)48));
                for(int pitch:new int[]{0,90,-90})verify(player,packets,id,storage,scale,pitch,32);
                storage.take(1);verify(player,packets,id,storage,scale,0,48);
                for(int slot=0;slot<3;slot++)storage.take(slot);
            }
        }catch(Throwable failure){failure.printStackTrace();error=failure.toString();}finally{
            if(storage!=null)for(int slot=0;slot<3;slot++)storage.take(slot);if(player!=null)player.discard();if(!forced)server.overworld().setChunkForced(0,0,false);
            try{Files.writeString(Path.of(System.getProperty("gv2.centerReport")),new Gson().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}catch(Exception failure){throw new RuntimeException(failure);}
        }});
    }
    void verify(ServerPlayer player,ProbePackets packets,UUID bag,CartographerBags.Storage storage,int scale,int pitch,int color){
        player.setXRot(pitch);packets.sent.clear();var preview=CartographerBagPreview.create(player,bag,scale,storage);if(preview==null)throw new AssertionError("missing preview");
        try{
            for(int tick=0;tick<4;tick++)if(!preview.tick())throw new AssertionError("invalid projection");
            var sent=packets.sent.stream().flatMap(CartographerBagCenterProbe::unbundle).toList();
            var image=sent.stream().filter(ClientboundMapItemDataPacket.class::isInstance).map(ClientboundMapItemDataPacket.class::cast).filter(packet->packet.colorPatch().isPresent() && Byte.toUnsignedInt(packet.colorPatch().get().mapColors()[0])==color).findFirst().orElseThrow();
            int entity=sent.stream().filter(ClientboundSetEntityDataPacket.class::isInstance).map(ClientboundSetEntityDataPacket.class::cast).filter(packet->packet.packedItems().stream().anyMatch(value->value.value() instanceof ItemStack stack && image.mapId().equals(stack.get(DataComponents.MAP_ID)))).mapToInt(ClientboundSetEntityDataPacket::id).findFirst().orElseThrow();
            var frame=sent.stream().filter(ClientboundAddEntityPacket.class::isInstance).map(ClientboundAddEntityPacket.class::cast).filter(packet->packet.getId()==entity).findFirst().orElseThrow();
            Vec3 ahead=player.getEyePosition().add(player.getLookAngle().scale(5));Direction facing=pitch==90?Direction.UP:pitch==-90?Direction.DOWN:Direction.NORTH;
            BlockPos center=pitch==90?player.blockPosition():BlockPos.containing(ahead);
            // Native hanging-entity spawn packets carry the attachment block, not the adjusted mesh center.
            Vec3 expected=Vec3.atLowerCornerOf(center);
            if(expected.distanceToSqr(new Vec3(frame.getX(),frame.getY(),frame.getZ()))>1e-8)throw new AssertionError("focused tile is off center: scale="+scale+" pitch="+pitch+" expected="+expected+" actual="+new Vec3(frame.getX(),frame.getY(),frame.getZ())+" focus="+storage.at(player,scale).cell()+" eye="+player.getEyePosition()+" look="+player.getLookAngle());
            checks.add("scale "+scale+" pitch "+pitch+": "+(color==32?"player's map":"nearest fallback map")+" occupies the center frame");
        }finally{preview.close();}
    }
    static Stream<Packet<?>> unbundle(Packet<?> packet){if(packet instanceof net.minecraft.network.protocol.BundlePacket<?> bundle)return java.util.stream.StreamSupport.stream(bundle.subPackets().spliterator(),false).flatMap(CartographerBagCenterProbe::unbundle);return Stream.of(packet);}
    static ItemStack map(ServerLevel world,int x,int scale,byte color){var stack=MapItem.create(world,x,0,(byte)scale,true,false);var saved=MapItem.getSavedData(stack,world);Arrays.fill(saved.colors,color);saved.setDirty();return stack;}
}
