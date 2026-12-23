package dev.govnoshevanie2;

import dev.vox.lss.networking.server.LSSServerNetworking;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;

/** Feed live edits into LSS's native coalesced invalidation/broadcast path, without serializing. */
public final class LssLiveUpdates {
    private static long notifications;
    private LssLiveUpdates() {}

    /** Called at most once per loaded chunk per server tick; never from generation workers. */
    public static boolean changed(ServerLevel level,LevelChunk chunk){
        if(!level.getServer().isSameThread())return false;
        var service=LSSServerNetworking.getRequestService();
        if(service==null||!service.settingsConfig().enabled())return false;
        var pos=chunk.getPos();
        service.getDirtyTracker().markDirty(level.dimension().identifier().toString(),pos.x(),pos.z());
        // The native broadcaster batches positions. Its off-thread invalidation already deletes
        // cached store rows and invalidates loaded probes; per-edit store.delete would flood its
        // unbounded control queue. Encoding remains in LssAsyncColumns after the client re-requests.
        notifications++;
        return true;
    }
    public static long notifications(){return notifications;}
}
