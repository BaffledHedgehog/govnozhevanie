package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;

/** Exports native registry facts from the running 26.3 server, then shuts down cleanly. */
public final class NexusEntityCatalogProbe implements ModInitializer {
    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            try {
                var entries = new ArrayList<JsonObject>();
                for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
                    var id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
                    if (id == null) continue;
                    if (!id.getNamespace().equals("minecraft")
                            && !id.getNamespace().equals("govnoshevanie2")) continue;
                    JsonObject row = new JsonObject();
                    row.addProperty("id", id.toString());
                    row.addProperty("description_id", type.getDescriptionId());
                    row.addProperty("mob_category", type.getCategory().name());
                    row.addProperty("can_summon", type.canSummon());
                    row.addProperty("width", type.getWidth());
                    row.addProperty("height", type.getHeight());
                    entries.add(row);
                }
                entries.sort(Comparator.comparing(row -> row.get("id").getAsString()));
                JsonArray rows = new JsonArray();
                entries.forEach(rows::add);
                JsonObject result = new JsonObject();
                result.addProperty("game_version", "26.3");
                result.addProperty("registry", "BuiltInRegistries.ENTITY_TYPE");
                result.addProperty("registry_size", BuiltInRegistries.ENTITY_TYPE.size());
                result.add("entries", rows);
                Path output = Path.of(System.getProperty("gv2.entityCatalogOutput"));
                Files.createDirectories(output.toAbsolutePath().getParent());
                Files.writeString(output, new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n");
            } catch (Throwable failure) {
                failure.printStackTrace();
                server.halt(false);
                return;
            }
            server.halt(false);
        });
    }
}
