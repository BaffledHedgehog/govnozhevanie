package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Dev-only short-lived fixture for a real protocol connection, without a player-facing command. */
public final class WirePresentationProbe implements ModInitializer {
    private Creeper creeper;
    private WarningSphere warning;
    private int age;
    private boolean complete;
    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            var player = server.getPlayerList().getPlayerByName("GV2ProtoTest");
            if (player == null) { if (creeper != null) clear(); return; }
            if (complete) return;
            age++;
            if (age == 40) {
                var data = new net.minecraft.nbt.CompoundTag(); ResonantCreeper.prepareSummon(data);
                data.putBoolean("Invulnerable", true);
                creeper = new Creeper(net.minecraft.world.entity.EntityTypes.CREEPER, player.level());
                creeper.load(net.minecraft.world.level.storage.TagValueInput.create(
                        net.minecraft.util.ProblemReporter.DISCARDING, player.level().registryAccess(), data));
                creeper.setPos(player.position().add(3, 0, 0));
                creeper.setNoAi(true);
                player.level().addFreshEntity(creeper);
                warning = new WarningSphere(player.level(), player.position().add(0, 3, 4));
                player.getInventory().add(new ItemStack(Content.DRILLING_SUSPENSION));
                System.out.println("GV2_WIRE_PRESENTATION_STARTED");
            }
            if (warning != null && warning.tick()) { warning.close(); warning = null; }
            if (age >= 150) { player.getInventory().clearContent(); clear(); complete = true; }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> clear());
    }
    private void clear() {
        if (warning != null) { warning.close(); warning = null; }
        if (creeper != null) { creeper.discard(); creeper = null; System.out.println("GV2_WIRE_PRESENTATION_CLEANED"); }
    }
}
