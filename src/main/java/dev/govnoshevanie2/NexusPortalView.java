package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Camera winding stays on the server thread; Polymer readers see immutable packed colors. */
public final class NexusPortalView {
    public static final int DEFAULT_COLOR=0x300000;
    private record Yaw(float wrapped,double unwrapped) {}
    private static final Map<UUID,Yaw> YAW=new HashMap<>();
    private static final ConcurrentHashMap<UUID,Integer> COLORS=new ConcurrentHashMap<>();
    private NexusPortalView() {}

    public static void initialize() {
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->{
            if(!YAW.containsKey(handler.player.getUUID()))observe(handler.player,handler.player.getYRot());
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{
            UUID id=handler.player.getUUID();
            if(!NexusWorlds.configuring(id)){YAW.remove(id);COLORS.remove(id);}
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{YAW.clear();COLORS.clear();});
    }

    /** Called only after a rotation packet has reached the server thread. */
    public static void observe(ServerPlayer player,float rawYawDegrees) {
        if(!Float.isFinite(rawYawDegrees))return;
        UUID id=player.getUUID();float wrapped=Mth.wrapDegrees(rawYawDegrees);
        Yaw previous=YAW.get(id);
        double unwrapped=previous==null?wrapped:previous.unwrapped()+Mth.wrapDegrees(wrapped-previous.wrapped());
        YAW.put(id,new Yaw(wrapped,unwrapped));
        long anchor=(long)Math.rint(unwrapped/90.0);
        int biased=(int)((anchor+(1L<<20))&0x1fffffL);
        int color=((32+((biased>>>16)&31))<<16)|(((biased>>>8)&255)<<8)|(biased&255);
        COLORS.put(id,color);
    }

    /** Safe from Polymer's asynchronous packet encoders. */
    public static int color(UUID playerId){return playerId==null?DEFAULT_COLOR:COLORS.getOrDefault(playerId,DEFAULT_COLOR);}
}
