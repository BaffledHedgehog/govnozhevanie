package dev.govnoshevanie2;

import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.world.chunk.impl.v_1_18.Chunk_v1_18;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.DataPalette;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.GlobalPalette;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import java.nio.file.*;
import java.util.*;

/** Reproduces the exact global-palette promotion that disconnected Demrone. */
public final class PacketPaletteProbe implements ModInitializer {
    public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(server->{
        var report=new LinkedHashMap<String,Object>();var checks=new ArrayList<String>();
        try{
            var section=new Chunk_v1_18(ClientVersion.V_26_3);
            section.set(0,0,0,35428);
            for(int i=1;i<4096;i++)section.set(i&15,(i>>8)&15,(i>>4)&15,1+(i%1024));
            if(section.getBlockId(0,0,0)!=35428)throw new AssertionError("Incident state ID changed during promotion");
            checks.add("promoting more than 256 local states preserves incident block state 35428");
            if(GlobalPalette.INSTANCE.getBits()!=16)throw new AssertionError("Global palette is not 16-bit");
            var p=DataPalette.createForChunk();
            for(int i=0;i<4096;i++)p.set(i&15,(i>>8)&15,(i>>4)&15,i==0?65535:i);
            if(p.get(0,0,0)!=65535)throw new AssertionError("16-bit upper boundary lost");
            for(int i=1;i<4096;i++)if(p.get(i&15,(i>>8)&15,(i>>4)&15)!=i)throw new AssertionError("Palette neighbor corrupted at "+i);
            checks.add("all 4096 entries survive promotion, including 65535 boundary");
            var buffer=io.netty.buffer.Unpooled.buffer();
            try{
                var packet=PacketWrapper.createDummyWrapper(ClientVersion.V_26_3);packet.setBuffer(buffer);
                Chunk_v1_18.write(packet,section);
                var decoded=Chunk_v1_18.read(packet);
                if(decoded.getBlockId(0,0,0)!=35428)throw new AssertionError("26.3 chunk codec lost incident block ID");
                for(int i=1;i<4096;i++)if(decoded.getBlockId(i&15,(i>>8)&15,(i>>4)&15)!=1+(i%1024))throw new AssertionError("Round-trip neighbor mismatch");
                checks.add("PacketEvents 26.3 chunk codec round-trips the full section");
            }finally{buffer.release();}
            report.put("incidentNativeState",net.minecraft.world.level.block.Block.stateById(35428).toString());
            report.put("status","PASS");
        }catch(Throwable failure){failure.printStackTrace();report.put("status","FAIL");report.put("error",failure.toString());}
        report.put("checks",checks);
        try{Files.writeString(Path.of(System.getProperty("gv2.beamWork"),"packet-palette.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(report));}catch(Exception e){e.printStackTrace();}
        server.halt(false);
    });}
}
