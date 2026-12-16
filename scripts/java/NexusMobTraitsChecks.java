package dev.govnoshevanie2;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import java.util.List;

/** Real native entity/NBT and defensive AI checks; run only inside the serial server fixture. */
final class NexusMobTraitsChecks {
    static void run(ServerLevel level, Vec3 at, List<String> checks) {
        var catalog = NexusSpecialMobs.speciesCatalog(level);
        for (String id : List.of("cow", "villager", "slime", "magma_cube", "phantom", "pufferfish", "wither", "ender_dragon"))
            require(catalog.contains(Identifier.withDefaultNamespace(id)), "special catalog omitted " + id);
        require(catalog.stream().noneMatch(id -> id.getPath().equals("corpse") || id.getPath().startsWith("nexus_special_")), "recursive/decorative alias in catalog");
        var first = NexusSpecialMobs.selectedId(level, 1);
        var second = NexusSpecialMobs.selectedId(level, 2);
        require(!first.equals(second) && first.equals(NexusSpecialMobs.selectedId(level, 1)), "special pair unstable/duplicate");
        checks.add("special_mobs_complete_catalog_distinct_persistent_selection");

        for (String id : List.of("cow", "sheep", "wolf", "cat", "horse", "panda", "tropical_fish", "villager", "slime", "phantom", "pillager", "wither", "ender_dragon")) {
            var type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(id));
            var mob = (Mob) type.create(level, EntitySpawnReason.COMMAND);
            require(mob != null, "native creation " + id);
            mob.setPos(at);
            NexusMobTraits.generate(mob);
            var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            mob.saveWithoutId(output);
            var restored = (Mob) type.create(level, EntitySpawnReason.LOAD);
            restored.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), output.buildResult()));
            require(NexusMobTraits.role(mob) == NexusMobTraits.role(restored), "tactical role lost through NBT " + id);
            require(java.util.Objects.equals(mob.get(DataComponents.SHEEP_COLOR), restored.get(DataComponents.SHEEP_COLOR)), "native sheep data lost");
            require(java.util.Objects.equals(mob.get(DataComponents.COW_VARIANT), restored.get(DataComponents.COW_VARIANT)), "native cow variant lost");
            int before = restored.getGoalSelector().getAvailableGoals().size();
            NexusMobTraits.restore(restored);
            NexusMobTraits.restore(restored);
            require(restored.getGoalSelector().getAvailableGoals().size() == before + 1, "tactics restore missing/duplicated " + id);
            mob.discard(); restored.discard();
        }
        checks.add("native_family_traits_bosses_and_roles_nbt_roundtrip");

        for (var definition : MobSummons.catalog()) {
            if (!catalog.contains(definition.id())) continue;
            var data = new net.minecraft.nbt.CompoundTag();
            definition.prepare(level, data);
            var entity = EntityType.loadEntityRecursive(definition.type(level), data, level, EntitySpawnReason.COMMAND, EntityProcessor.NOP);
            require(entity instanceof Mob, "catalog alias did not preserve Mob class " + definition.id());
            var tags = java.util.Set.copyOf(entity.entityTags());
            NexusMobTraits.generate((Mob) entity);
            require(entity.entityTags().containsAll(tags), "custom markers lost " + definition.id());
            NexusEntitySpawning.discardGraph(entity);
        }
        checks.add("all_custom_mob_alias_markers_survive_native_traits");

        var defender = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
        var attacker = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
        defender.setPos(at); attacker.setPos(at.add(1, 0, 0));
        NexusMobTraits.generate(defender);
        defender.setLastHurtByMob(attacker);
        float health = attacker.getHealth();
        for (int tick = 0; tick < 40; tick++) defender.getGoalSelector().tick();
        require(attacker.getHealth() < health, "passive defensive AI failed to attack its attacker");
        defender.discard(); attacker.discard();
        checks.add("passive_defensive_ai_real_native_damage");
    }

    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
