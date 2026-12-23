package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.govnoshevanie2.mixin.MinecraftServerRegistriesAccessor;
import dev.govnoshevanie2.probe.NexusRuntimeProbeAccess;
import io.netty.buffer.Unpooled;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.CommonPlayerSpawnInfo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Native command completion and login wire roundtrip without opening a Nexus world. */
public final class NexusDimensionCatalogProbe implements ModInitializer {
    private boolean done;
    private final List<String> checks=new ArrayList<>();
    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done)return;
            var state=NexusRuntimeProbeAccess.nexus$servers().get(server);
            if(state==null)return;
            done=true;String error="";
            try {run(server,(NexusRuntimeProbeAccess)(Object)state);}
            catch(Throwable failure){failure.printStackTrace();error=failure.toString();}
            try {Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting()
                    .create().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}
            catch(Exception failure){throw new RuntimeException(failure);}
        });
    }
    private void run(MinecraftServer server,NexusRuntimeProbeAccess state) {
        var loaded=Set.copyOf(server.levelKeys());
        var levels=((MinecraftServerRegistriesAccessor)server).nexus$getLevels();
        int loadedCount=levels.size(),archivedCount=state.nexus$registryOnly().size();
        long id=1_000_000;
        while(state.nexus$worlds().containsKey(id)||state.nexus$worlds().containsKey(id+1)||state.nexus$worlds().containsKey(id+2))id+=3;
        var first=NexusProfile.create(id,7331,id,0);
        var second=NexusProfile.create(id+1,7332,id,32);
        var archived=NexusProfile.create(id+2,7333,id,33);
        var home=new NexusWorlds.Endpoint(Level.OVERWORLD,server.overworld().getRespawnData().pos());
        var one=new NexusWorlds.World(first,new JsonArray(),home);
        var two=new NexusWorlds.World(second,new JsonArray(),home);
        state.nexus$worlds().put(id,one);state.nexus$worlds().put(id+1,two);
        var retired=new JsonObject();retired.add("profile",archived.json());retired.addProperty("registry_only",true);
        state.nexus$registryOnly().add(retired);
        try {
            var keys=NexusWorlds.dimensionKeys(server,loaded);
            require(keys.containsAll(loaded),"all existing loaded dimension keys remain in the catalogue");
            require(keys.contains(first.dimension())&&keys.contains(second.dimension()),"saved unloaded first and deep-branch Nexus IDs are included");
            require(!keys.contains(archived.dimension()),"registry-only archived worlds are excluded");
            var overlapping=new LinkedHashSet<>(loaded);overlapping.add(first.dimension());
            require(NexusWorlds.dimensionKeys(server,overlapping).equals(keys),"loaded and saved keys merge without duplicates");
            require(overlapping.size()==loaded.size()+1,"catalogue construction does not mutate its input set");

            var source=server.createCommandSourceStack();
            require(source.levels().containsAll(keys),"native command source exposes saved unloaded keys");
            var dispatcher=server.getCommands().getDispatcher();
            var parsed=dispatcher.parse("execute in govnoshevanie2:nexus/",source);
            var suggestions=dispatcher.getCompletionSuggestions(parsed).join().getList().stream()
                    .map(com.mojang.brigadier.suggestion.Suggestion::getText).toList();
            require(suggestions.contains(first.dimension().identifier().toString())&&suggestions.contains(second.dimension().identifier().toString()),
                    "native /execute in completion includes both unloaded saved worlds");
            require(!suggestions.contains(archived.dimension().identifier().toString()),"native command completion excludes retired archive keys");

            var level=server.overworld();
            var info=new CommonPlayerSpawnInfo(level.dimensionTypeRegistration(),Level.OVERWORLD,0L,
                    GameType.SURVIVAL,Optional.empty(),false,false,Optional.empty(),0,level.getSeaLevel());
            var packet=new ClientboundLoginPacket(1,false,keys,20,6,6,false,true,false,info,false,false);
            var buffer=RegistryFriendlyByteBuf.decorator(server.registryAccess()).apply(Unpooled.buffer());
            try {
                ClientboundLoginPacket.STREAM_CODEC.encode(buffer,packet);
                var decoded=ClientboundLoginPacket.STREAM_CODEC.decode(buffer);
                require(buffer.readableBytes()==0&&decoded.levels().equals(keys),"native client login wire roundtrip retains the full dimension catalogue");
            } finally {buffer.release();}
            require(one.level==null&&two.level==null,"listing and protocol serialization never open a saved Nexus");
            require(levels.size()==loadedCount&&server.levelKeys().equals(loaded),"actual loaded-level map and global levelKeys remain unchanged");
        } finally {
            state.nexus$worlds().remove(first.id(),one);state.nexus$worlds().remove(second.id(),two);
            while(state.nexus$registryOnly().size()>archivedCount)state.nexus$registryOnly().remove(state.nexus$registryOnly().size()-1);
        }
    }
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
}
