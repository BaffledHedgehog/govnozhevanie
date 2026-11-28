package dev.govnoshevanie2;

import ac.grim.grimac.utils.collisions.CollisionData;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;

/** Console-only dependency metadata check; never changes collision or anticheat policy. */
public final class GrimCollisionDataProbe implements ModInitializer {
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            var reaction = ac.grim.grimac.utils.nmsutil.PistonPushReaction.of(StateTypes.LODESTONE);
            System.out.println("GV2_GRIM_LODESTONE_REACTION " + reaction);
            if (reaction != ac.grim.grimac.utils.nmsutil.PistonPushReaction.Reaction.NORMAL)
                throw new AssertionError("Grim still treats movable lodestone as " + reaction);
            for (var state : java.util.List.of(StateTypes.REDSTONE_WIRE, StateTypes.SHORT_GRASS,
                    StateTypes.REDSTONE_TORCH, StateTypes.WATER, StateTypes.STONE)) {
                System.out.println("GV2_GRIM_COLLISION " + state.getName() + " solid=" + state.isSolid()
                        + " collision=" + CollisionData.getData(state).name());
            }
        });
    }
}
