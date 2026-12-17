package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import dev.govnoshevanie2.fixture.SurveillanceStorageAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import java.nio.file.*;
import java.util.*;

/** Console-only reproduction of reentrant C2ME chunk publication during queue draining. */
public final class SurveillanceStorageProbe implements ModInitializer {
    private static Runnable publication;
    public static void lookup() {
        var action=publication;publication=null;
        if(action!=null)action.run();
    }
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server->{
            var checks=new ArrayList<String>();Throwable failure=null;
            ServerLevel level=server.overworld();
            var queues=SurveillanceStorageAccess.pending();
            var saved=queues.get(level);
            try {
                var first=level.getChunk(2,2);var second=level.getChunk(3,2);var later=level.getChunk(4,2);
                var pending=new LinkedHashMap<Long,LevelChunk>();queues.put(level,pending);
                pending.put(first.getPos().pack(),first);pending.put(second.getPos().pack(),second);
                publication=()->pending.put(later.getPos().pack(),later);
                SurveillanceCameras.pruneLoadedStorage(level);
                require(publication==null,"native chunk lookup exercised reentrant publication",checks);
                require(pending.size()==1&&pending.get(later.getPos().pack())==later,
                        "newly published chunk remains queued for the next tick",checks);
                SurveillanceCameras.pruneLoadedStorage(level);
                require(pending.isEmpty(),"next tick processes the deferred chunk",checks);
                for(int i=0;i<64;i++)pending.put((long)i,first);
                SurveillanceCameras.pruneLoadedStorage(level);
                require(pending.size()==62,"per-level pruning remains bounded to two chunks",checks);
                pending.clear();pending.put(first.getPos().pack(),first);pending.put(second.getPos().pack(),second);
                publication=()->{pending.clear();pending.put(later.getPos().pack(),later);};
                SurveillanceCameras.pruneLoadedStorage(level);
                require(pending.size()==1&&pending.containsKey(later.getPos().pack()),
                        "reentrant unload/clear/replacement does not invalidate queue processing",checks);
            } catch(Throwable error) {failure=error;error.printStackTrace();}
            finally {publication=null;if(saved==null)queues.remove(level);else queues.put(level,saved);}
            try {
                var result=new LinkedHashMap<String,Object>();result.put("status",failure==null?"PASS":"FAIL");
                result.put("checks",checks);result.put("error",failure==null?"":failure.toString());
                Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(result));
            } catch(Exception error) {throw new RuntimeException(error);}
        });
    }
    private static void require(boolean valid,String message,List<String> checks) {
        if(!valid)throw new AssertionError(message);checks.add(message);
    }
}
