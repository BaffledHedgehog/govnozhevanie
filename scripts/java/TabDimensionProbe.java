package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.*;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.world.level.Level;
import java.nio.file.*;
import java.util.*;

/** Native initial list entries and captured observer updates after dimension/respawn callbacks. */
public final class TabDimensionProbe implements ModInitializer {
    final List<String> checks=new ArrayList<>();
    public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(server->{
        ServerPlayer actor=null,observer=null,respawned=null;String error="";
        try{
            var profile=new GameProfile(UUID.randomUUID(),"GV2TabTarget");
            actor=new ServerPlayer(server,server.overworld(),profile,ClientInformation.createDefault());new ProbePackets(actor);
            observer=new ServerPlayer(server,server.overworld(),new GameProfile(UUID.randomUUID(),"GV2TabViewer"),ClientInformation.createDefault());
            var received=new ProbePackets(observer);server.getPlayerList().getPlayers().add(actor);server.getPlayerList().getPlayers().add(observer);
            check(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(actor)),actor,ChatFormatting.WHITE,"initial joining player name is white");
            var levels=List.of(server.getLevel(Level.NETHER),server.getLevel(Level.END),server.overworld());
            var colors=List.of(ChatFormatting.GOLD,ChatFormatting.LIGHT_PURPLE,ChatFormatting.WHITE);
            for(int i=0;i<levels.size();i++){
                var previous=actor.level();actor.setServerLevel(levels.get(i));received.sent.clear();
                ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.invoker().afterChangeLevel(actor,previous,levels.get(i));
                var packet=received.sent.stream().filter(p->p instanceof ClientboundPlayerInfoUpdatePacket)
                        .map(p->(ClientboundPlayerInfoUpdatePacket)p).filter(p->p.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME)).reduce((a,b)->b).orElseThrow();
                check(packet,actor,colors.get(i),"observer immediately receives dimension color for "+levels.get(i).dimension().identifier());
                check(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(actor)),actor,colors.get(i),"later joining observers receive current dimension color");
            }
            actor.setServerLevel(server.getLevel(Level.END));
            respawned=new ServerPlayer(server,server.overworld(),profile,ClientInformation.createDefault());new ProbePackets(respawned);received.sent.clear();
            ServerPlayerEvents.AFTER_RESPAWN.invoker().afterRespawn(actor,respawned,false);
            var packet=received.sent.stream().filter(p->p instanceof ClientboundPlayerInfoUpdatePacket)
                    .map(p->(ClientboundPlayerInfoUpdatePacket)p).filter(p->p.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME)).reduce((a,b)->b).orElseThrow();
            check(packet,respawned,ChatFormatting.WHITE,"respawn in overworld restores white for existing observers");
        }catch(Throwable failure){failure.printStackTrace();error=failure.toString();}
        finally{
            if(actor!=null){server.getPlayerList().getPlayers().remove(actor);actor.discard();}
            if(observer!=null){server.getPlayerList().getPlayers().remove(observer);observer.discard();}
            if(respawned!=null)respawned.discard();
        }
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new Gson().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}catch(Exception failure){throw new RuntimeException(failure);}
    });}
    void check(ClientboundPlayerInfoUpdatePacket packet,ServerPlayer actor,ChatFormatting color,String label){
        var entry=packet.entries().stream().filter(e->e.profileId().equals(actor.getUUID())).findFirst().orElseThrow();
        var name=entry.displayName();
        if(name==null || !name.getString().equals(actor.getGameProfile().name()) || name.getStyle().getColor()==null
                || !name.getStyle().getColor().equals(net.minecraft.network.chat.TextColor.fromLegacyFormat(color)))throw new AssertionError(label+": "+name);
        checks.add(label);
    }
}
