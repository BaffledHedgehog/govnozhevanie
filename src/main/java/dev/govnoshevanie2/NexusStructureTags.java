package dev.govnoshevanie2;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.levelgen.structure.Structure;

import java.util.ArrayList;
import java.util.List;

/** Rebuilds Nexus structure tags from the persisted compiled definitions. */
final class NexusStructureTags {
    static final TagKey<Structure> STRONGHOLD = TagKey.create(Registries.STRUCTURE, Identifier.withDefaultNamespace("stronghold"));
    private NexusStructureTags() {}

    static void bind(NexusRegistries.Batch batch, NexusProfile profile, JsonArray definitions) {
        List<Holder<Structure>> all = new ArrayList<>();
        List<Holder<Structure>> strongholds = new ArrayList<>();
        List<List<Holder<Structure>>> ordinalMembers = new ArrayList<>();
        var registry = Registries.STRUCTURE;
        for (var entry : definitions) {
            JsonObject definition = entry.getAsJsonObject();
            if (!registry.identifier().toString().equals(definition.get("registry").getAsString())) continue;
            Identifier id = Identifier.parse(definition.get("id").getAsString());
            Holder<Structure> holder = batch.edit(registry).get(id).orElseThrow();
            if(id.equals(profile.key("stronghold")))batch.addTag(registry,net.minecraft.tags.StructureTags.EYE_OF_ENDER_LOCATED,List.of(holder));
            all.add(holder);
            ordinalMembers.add(List.of(holder));
            if (isStronghold(definition.getAsJsonObject("value"))) strongholds.add(holder);
        }

        Holder<Structure> vanillaStronghold = batch.original(registry)
                .get(Identifier.withDefaultNamespace("stronghold")).orElseThrow();
        strongholds.add(vanillaStronghold);
        batch.addTag(registry, STRONGHOLD, strongholds);
        batch.addTag(registry, TagKey.create(registry, Identifier.fromNamespaceAndPath("govnoshevanie2", "structures")), all);
        for (int i = 0; i < ordinalMembers.size(); i++) {
            int ordinal = i + 1;
            var members = ordinalMembers.get(i);
            batch.addTag(registry, TagKey.create(registry, Identifier.fromNamespaceAndPath("govnoshevanie2", "structure/" + ordinal)), members);
            batch.addTag(registry, TagKey.create(registry, profile.key("structure_tag/" + ordinal)), members);
        }
    }

    private static boolean isStronghold(JsonObject value) {
        String type = value.get("type").getAsString();
        if (type.equals("minecraft:stronghold")) return true;
        return type.equals(Govnoshevanie2.id("nexus_cluster").toString())
                && value.has("source") && isStronghold(value.getAsJsonObject("source"));
    }
}
