package dev.govnoshevanie2;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.structure.Structure;

import java.util.ArrayList;
import java.util.List;

/** Registry-only checks for generated/restored Nexus structure tags. */
final class NexusStructureTagChecks {
    static void run(MinecraftServer server, NexusProfile profile, JsonArray definitions, List<String> checks) {
        var registry = server.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        var allTag = TagKey.create(Registries.STRUCTURE, Identifier.fromNamespaceAndPath("govnoshevanie2", "structures"));
        var all = registry.get(allTag).orElseThrow(() -> new AssertionError("missing Nexus structures tag"));
        var strongholds = registry.get(NexusStructureTags.STRONGHOLD)
                .orElseThrow(() -> new AssertionError("missing stronghold tag"));
        var vanillaKey = ResourceKey.create(Registries.STRUCTURE, Identifier.withDefaultNamespace("stronghold"));
        require(registry.get(vanillaKey).map(strongholds::contains).orElse(false), "vanilla stronghold missing from stronghold tag");
        require(registry.get(profile.key("stronghold")).orElseThrow().is(net.minecraft.tags.StructureTags.EYE_OF_ENDER_LOCATED),"main Nexus stronghold lost eye-of-ender tag");

        List<Holder<Structure>> ordered = new ArrayList<>();
        List<Holder<Structure>> nativeStrongholds = new ArrayList<>();
        for (var entry : definitions) {
            JsonObject definition = entry.getAsJsonObject();
            if (!Registries.STRUCTURE.identifier().toString().equals(definition.get("registry").getAsString())) continue;
            Identifier id = Identifier.parse(definition.get("id").getAsString());
            Holder<Structure> holder = registry.get(ResourceKey.create(Registries.STRUCTURE, id))
                    .orElseThrow(() -> new AssertionError("missing compiled structure " + id));
            ordered.add(holder);
            require(all.contains(holder), "compiled structure missing from #govnoshevanie2:structures: " + id);
            if (isStronghold(definition.getAsJsonObject("value"))) {
                nativeStrongholds.add(holder);
                require(strongholds.contains(holder), "native stronghold missing from #minecraft:stronghold: " + id);
            }
        }
        for (int i = 0; i < ordered.size(); i++) {
            int ordinal = i + 1;
            var shared = registry.get(TagKey.create(Registries.STRUCTURE,
                    Identifier.fromNamespaceAndPath("govnoshevanie2", "structure/" + ordinal))).orElseThrow();
            var specific = registry.get(TagKey.create(Registries.STRUCTURE,
                    profile.key("structure_tag/" + ordinal))).orElseThrow();
            require(shared.contains(ordered.get(i)), "incorrect shared ordinal tag " + ordinal);
            require(specific.size() == 1 && specific.contains(ordered.get(i)), "incorrect profile ordinal tag " + ordinal);
        }
        checks.add("Nexus structure tags cover " + ordered.size() + " compiled structures; " + nativeStrongholds.size()
                + " native strongholds and vanilla stronghold are tagged; ordinal tags match definition order");
    }

    private static boolean isStronghold(JsonObject value) {
        String type = value.get("type").getAsString();
        if (type.equals("minecraft:stronghold")) return true;
        return type.equals(Govnoshevanie2.id("nexus_cluster").toString())
                && value.has("source") && isStronghold(value.getAsJsonObject("source"));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
