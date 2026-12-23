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
                    var probe = type.create(server.overworld(), net.minecraft.world.entity.EntitySpawnReason.COMMAND);
                    row.addProperty("mob", probe instanceof net.minecraft.world.entity.Mob);
                    if (probe instanceof net.minecraft.world.entity.Mob mob) {
                        row.addProperty("native_class", mob.getClass().getName());
                        row.addProperty("default_nbt", saved(mob).toString());
                        mob.setPos(0.5, server.overworld().getSeaLevel() + 8, 0.5);
                        mob.getRandom().setSeed(0x26_3_4e4254L + entries.size());
                        mob.finalizeSpawn(server.overworld(), server.overworld().getCurrentDifficultyAt(mob.blockPosition()),
                                net.minecraft.world.entity.EntitySpawnReason.COMMAND, null);
                        row.addProperty("finalized_nbt", saved(mob).toString());
                        JsonArray keys = new JsonArray();
                        saved(mob).keySet().stream().sorted().forEach(keys::add);
                        row.add("finalized_keys", keys);
                    }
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

    private static net.minecraft.nbt.CompoundTag saved(net.minecraft.world.entity.Mob mob) {
        var output = net.minecraft.world.level.storage.TagValueOutput.createWithContext(
                net.minecraft.util.ProblemReporter.DISCARDING, mob.registryAccess());
        mob.saveWithoutId(output);
        return output.buildResult();
    }
}
