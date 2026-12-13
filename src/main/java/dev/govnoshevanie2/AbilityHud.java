package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;

/** One actionbar packet for all equipment abilities, with stable channel ordering. */
public final class AbilityHud {
    public enum Channel { DRAGON, REINCARNATION, KATANA, BRAINS }
    private static final Map<ServerPlayer,State> PLAYERS=new IdentityHashMap<>();
    private static final class State {
        final EnumMap<Channel,Component> parts=new EnumMap<>(Channel.class);
        boolean dirty;long sent=Long.MIN_VALUE;
    }
    private AbilityHud(){}
    static void initialize(){
        ServerTickEvents.END_SERVER_TICK.register(server->{
            var iterator=PLAYERS.entrySet().iterator();
            while(iterator.hasNext()){
                var entry=iterator.next();var player=entry.getKey();var state=entry.getValue();
                if(player.isRemoved()){iterator.remove();continue;}
                long now=server.overworld().getGameTime();
                if(state.dirty || !state.parts.isEmpty() && (now<state.sent || now-state.sent>=20)){
                    var text=Component.empty();boolean first=true;
                    for(var part:state.parts.values()){if(!first)text.append(Component.literal(" | "));text.append(part);first=false;}
                    player.sendSystemMessage(text,true);state.sent=now;state.dirty=false;
                }
                if(state.parts.isEmpty())iterator.remove();
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->PLAYERS.remove(handler.player));
        ServerLifecycleEvents.SERVER_STOPPED.register(server->PLAYERS.clear());
    }
    public static void set(ServerPlayer player,Channel channel,Component part){
        if(part==null){var state=PLAYERS.get(player);if(state!=null && state.parts.remove(channel)!=null)state.dirty=true;return;}
        var state=PLAYERS.computeIfAbsent(player,ignored->new State());
        if(!part.equals(state.parts.put(channel,part)))state.dirty=true;
    }
}
