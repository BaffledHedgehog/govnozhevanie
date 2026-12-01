package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;

/** Isolated native dispenser regression check; no operator-facing command. */
public final class DispenserRuntimeProbe implements ModInitializer {
    private boolean done, forced;
    private int ticks;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            forced = server.overworld().setChunkForced(0, 0, true);
            server.overworld().getChunk(0, 0);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || ++ticks < 40) return;
            done = true;
            var report = new LinkedHashMap<String, Object>();
            try {
                DispenserPlacementProbe.verify(server.overworld(), new BlockPos(10, 260, 10));
                report.put("status", "PASS");
                report.put("scope", "Native dispenser stone bricks/cobblestone placement; derived behavior stone/end stone bricks; exact item conservation; blocked placement fallback; native doors, slabs, scaffolding and vertical living drill placement; native dropper still ejects stone bricks.");
            } catch (Throwable failure) {
                failure.printStackTrace();
                report.put("status", "FAIL");
                report.put("error", failure.toString());
            } finally {
                if (forced) server.overworld().setChunkForced(0, 0, false);
                try {
                    Path path = Path.of(System.getProperty("gv2.dispenserResult"));
                    Files.createDirectories(path.getParent());
                    Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n");
                } catch (Exception outputError) { outputError.printStackTrace(); }
                server.halt(false);
            }
        });
    }
}
