package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.Level;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Local atmosphere packets and their +12000 clock view in each native Nexus skybox. */
public final class NexusSkyEnvironmentProbe implements ModInitializer {
    private boolean done;
    private final List<String> checks=new ArrayList<>();
    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done)return;done=true;String error="";
            try {
                long overworldTime=server.overworld().getDefaultClockTime();
                for(String style:List.of("overworld","end","none")) {
                    NexusServerLevel level=null;
                    try {
                        level=NexusSkyFixture.open(server,style,292);
                        level.getChunk(0,0);
                        var player=new ServerPlayer(server,level,new GameProfile(UUID.randomUUID(),"NexusSkyProbe"),ClientInformation.createDefault());
                        new ProbePackets(player);player.setPos(8.5,280,8.5);
                        var clock=level.dimensionType().defaultClock().orElseThrow();
                        level.clockManager().setTotalTicks(clock,6000);level.environmentAttributes().invalidateTickCache();
                        var before=level.nexusClockState();
                        int[] packet=PhantomSkyEnvironment.packet(player);
                        var sky=level.environmentAttributes().getValue(EnvironmentAttributes.SKY_COLOR,player.getEyePosition());
                        require(packet[0]==unit(sky.x())&&packet[1]==unit(sky.y())&&packet[2]==unit(sky.z()),style+": current packet uses local biome/dimension sky color");
                        require(packet[44]==(128|switch(style){case "overworld"->1;case "end"->2;default->3;}),style+": packet carries its native skybox mode");
                        require(packet.length==83&&packet[47]==179&&packet[82]==194,style+": unchanged environment packet size and sentinels");
                        require(level.nexusClockState().equals(before),style+": sampling never mutates the Nexus clock");
                        level.clockManager().setTotalTicks(clock,18000);level.environmentAttributes().invalidateTickCache();
                        int[] shifted=PhantomSkyEnvironment.packet(player);
                        for(int i=0;i<20;i++)require(packet[20+i]==shifted[i],style+": opposite native +12000 field "+i);
                        for(int i=0;i<8;i++)require(packet[56+i]==shifted[48+i],style+": opposite native cloud field "+i);
                        require(!Arrays.equals(Arrays.copyOfRange(packet,10,17),Arrays.copyOfRange(shifted,10,17)),style+": own timeline advances sun/moon/stars independently of Overworld");
                        require(server.overworld().getDefaultClockTime()==overworldTime,style+": own clock changes leave Overworld time unchanged");
                        var batch=NexusRegistries.begin(server);batch.edit(Registries.WORLD_CLOCK);batch.finish();
                        int[] refreshed=PhantomSkyEnvironment.packet(player);
                        require(Arrays.equals(shifted,refreshed),style+": clock view survives registry holder replacement");
                        require(PhantomSkyEnvironment.skyLevel(level)==level,style+": renderer selects the actual Nexus level");
                        require(!PhantomMining.sunHidden(level)&&!PhantomMining.moonHidden(level),style+": Overworld celestial hiding does not leak into Nexus");
                    } finally {NexusSkyFixture.close(server,level);}
                }
                require(PhantomSkyEnvironment.skyLevel(server.getLevel(Level.NETHER))==server.overworld(),"ordinary Nether retains existing Overworld-backed sky blocks");
                require(PhantomSkyEnvironment.skyLevel(server.getLevel(Level.END))==server.overworld(),"ordinary End retains existing Overworld-backed day/night blocks");
            }catch(Throwable failure){failure.printStackTrace();error=failure.toString();}
            try {Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(
                    Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}
            catch(Exception failure){throw new RuntimeException(failure);}
        });
    }
    private static int unit(float value){return Math.clamp(Math.round(value*255),0,255);}
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
}
