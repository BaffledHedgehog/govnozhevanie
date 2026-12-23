package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Captures the LSS-rendered distant wall while its six native chunks remain absent. */
public final class LssAsyncClientProbe implements ClientModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.lssClientWork"));
    private Minecraft minecraft;
    private boolean started,captureRequested,captureComplete,commandSent;
    private int age,settle,connectedTicks;
    private int oldFov;
    private boolean repaintRequested;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[lss-async-client] waiting for real client fixture");
    }

    private void tick(Minecraft client) {
        minecraft=client;
        if(++age>3000) { fail(client,"client probe timed out"); return; }
        if(age>100&&client.gui.screen() instanceof net.minecraft.client.gui.screens.DisconnectedScreen){
            fail(client,"client disconnected before the LSS fixture; inspect the server/client logs");return;
        }
        if(client.player==null||client.level==null||client.gui.overlay()!=null) return;
        try {
            if(commandSent) {
                if(Files.exists(WORK.resolve("server-result.json"))) finish(client);
                return;
            }
            if(!FabricLoader.getInstance().isModLoaded("lss")) throw new AssertionError("LSS client mod is not loaded");
            if(!FabricLoader.getInstance().isModLoaded("voxy")) throw new AssertionError("Voxy client mod is not loaded");
            if(!"minecraft:overworld".equals(client.level.dimension().identifier().toString())) return;
            String phase=readPhase();
            if(!started) {
                if(!phase.equals("ready")) return;
                started=true; oldFov=client.options.fov().get();
                client.options.fov().set(30);
            }
            connectedTicks++;
            List<String> full=new ArrayList<>();
            for(int x=-1;x<=1;x++) for(int z=15;z<=16;z++)
                if(client.level.getChunkSource().getChunk(x,z,ChunkStatus.FULL,false)!=null) full.add(x+","+z);
            if(!full.isEmpty()) throw new AssertionError("fixture chunks unexpectedly reached native FULL: "+full);
            if(repaintRequested&&!phase.equals("updated"))return;
            if(++settle<200) return;
            if(!captureRequested) {
                captureRequested=true;
                Screenshot.grab(client.gameDirectory,repaintRequested?"lss-async-wire-updated.png":"lss-async-wire.png",client.gameRenderer.mainRenderTarget(),1,
                        ignored->client.execute(()->captureComplete=true));
                return;
            }
            if(!captureComplete||commandSent) return;
            if(!repaintRequested){
                Files.writeString(WORK.resolve("command.txt"),"repaint");repaintRequested=true;
                settle=0;captureRequested=false;captureComplete=false;return;
            }
            var camera=client.gameRenderer.mainCamera(); Vec3 pos=camera.position();
            var result=new LinkedHashMap<String,Object>(); result.put("passed",true);
            result.put("phase",phase); result.put("target_full_chunks",full);
            result.put("target_chunks_native_full_false",true); result.put("connected_ticks",connectedTicks);
            result.put("camera",Map.of("x",pos.x,"y",pos.y,"z",pos.z,"yaw",camera.yRot(),"pitch",camera.xRot(),"fov",camera.getFov()));
            result.put("framebuffer_capture","lss-async-wire.png");
            result.put("updated_framebuffer_capture","lss-async-wire-updated.png");
            result.put("same_cache_repaint_requested",repaintRequested);
            Files.writeString(WORK.resolve("client-result.json"),new Gson().toJson(result));
            Files.writeString(WORK.resolve("command.txt"),"complete"); commandSent=true;
            if(Files.exists(WORK.resolve("server-result.json"))) finish(client);
        } catch(Throwable failure) { fail(client,failure.toString()); }
    }

    private String readPhase() {
        try { JsonObject json=JsonParser.parseString(Files.readString(WORK.resolve("phase.json"))).getAsJsonObject();
            return json.get("phase").getAsString(); }
        catch(Exception ignored) { return "waiting"; }
    }

    private void finish(Minecraft client) throws Exception {
        JsonObject server=JsonParser.parseString(Files.readString(WORK.resolve("server-result.json"))).getAsJsonObject();
        JsonObject result=JsonParser.parseString(Files.readString(WORK.resolve("client-result.json"))).getAsJsonObject();
        result.add("server_fixture",server); result.addProperty("passed",result.get("passed").getAsBoolean()&&server.get("passed").getAsBoolean());
        Files.writeString(WORK.resolve("client-result.json"),new Gson().toJson(result));
        client.options.fov().set(oldFov); client.stop();
    }

    private void fail(Minecraft client,String reason) {
        try {
            var result=new LinkedHashMap<String,Object>(); result.put("passed",false); result.put("error",reason);
            result.put("connected_ticks",connectedTicks); Files.writeString(WORK.resolve("client-result.json"),new Gson().toJson(result));
            Files.writeString(WORK.resolve("command.txt"),"complete");
        } catch(Exception ignored) {}
        System.err.println("[lss-async-client] failed: "+reason);
        if(started) client.options.fov().set(oldFov);
        client.stop();
    }
}
