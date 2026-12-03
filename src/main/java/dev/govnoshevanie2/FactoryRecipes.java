package dev.govnoshevanie2;

import com.google.gson.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.*;
import java.util.*;

/** Data-driven multi-input production; ordinary crafting stays in native recipe JSON. */
public final class FactoryRecipes {
    public record Input(Item item, TagKey<Item> tag, int count) {
        public boolean matches(ItemStack stack) { return item != null ? stack.is(item) : stack.is(tag); }
    }
    public record Recipe(Identifier id, String machine, int ticks, int energy, List<Input> inputs, Item result, int count) {}
    private static Map<String, List<Recipe>> recipes = Map.of();
    static int revision;
    private FactoryRecipes() {}
    public static List<Recipe> get(String machine) { return recipes.getOrDefault(machine, List.of()); }
    public static void initialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(FactoryRecipes::load);
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> { if (success) load(server); });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> { recipes = Map.of(); revision++; });
    }
    static void load(MinecraftServer server) {
        var result = new HashMap<String, List<Recipe>>();
        server.getResourceManager().listResources("factory_recipe", id -> id.getPath().endsWith(".json"))
                .entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            try (var reader = entry.getValue().openAsReader()) {
                var json = JsonParser.parseReader(reader).getAsJsonObject();
                String machine = json.get("machine").getAsString();
                if (!Set.of("steel_furnace", "silicon_smelter", "microprocessor_factory").contains(machine))
                    throw new IllegalArgumentException("Unknown factory " + machine);
                var inputs = new ArrayList<Input>();
                for (var element : json.getAsJsonArray("inputs")) {
                    var in = element.getAsJsonObject();
                    int count = positive(in, "count", 64);
                    inputs.add(in.has("item") ? new Input(item(in.get("item").getAsString()), null, count)
                            : new Input(null, TagKey.create(Registries.ITEM, Identifier.parse(in.get("tag").getAsString())), count));
                }
                if (inputs.isEmpty() || inputs.size() > 8) throw new IllegalArgumentException("Expected 1..8 inputs");
                var out = json.getAsJsonObject("result");
                result.computeIfAbsent(machine, ignored -> new ArrayList<>()).add(new Recipe(entry.getKey(), machine,
                        positive(json, "ticks", 72_000), positive(json, "energy", 1_000_000), List.copyOf(inputs),
                        item(out.get("item").getAsString()), positive(out, "count", 64)));
            } catch (Exception exception) { throw new IllegalArgumentException("Invalid factory recipe " + entry.getKey(), exception); }
        });
        result.replaceAll((key, value) -> List.copyOf(value));
        recipes = Map.copyOf(result); revision++;
    }
    private static int positive(JsonObject json, String key, int max) {
        int value = json.get(key).getAsInt();
        if (value < 1 || value > max) throw new IllegalArgumentException("Invalid " + key);
        return value;
    }
    private static Item item(String name) {
        var id = Identifier.parse(name);
        return BuiltInRegistries.ITEM.getOptional(id).filter(item -> item != Items.AIR)
                .orElseThrow(() -> new IllegalArgumentException("Unknown item " + id));
    }
}
