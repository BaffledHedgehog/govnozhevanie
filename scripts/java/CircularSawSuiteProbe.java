package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import java.nio.file.Files;
import java.nio.file.Path;

/** Console-only coordinator: all independent fixtures clean up before native shutdown. */
public final class CircularSawSuiteProbe implements ModInitializer {
    @Override public void onInitialize() {
        long started = System.currentTimeMillis();
        int[] ticks = {0};
        Path work = Path.of(System.getProperty("gv2.beamWork"));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            try {
                boolean ready = true;
                for (String file : Boolean.getBoolean("gv2.sawNetworkOnly") ? new String[]{"circular-saw-network.json"}
                        : new String[]{"circular-saw.json", "circular-saw-network.json", "conveyor-container.json"}) {
                    Path path = work.resolve(file);
                    ready &= Files.exists(path) && Files.getLastModifiedTime(path).toMillis() >= started;
                }
                if (ready || ++ticks[0] > 1600) {
                    System.out.println("GV2_SAW_SUITE " + (ready ? "FINISHED" : "TIMEOUT"));
                    server.halt(false);
                }
            } catch (Exception failure) {
                failure.printStackTrace(); server.halt(false);
            }
        });
    }
}
