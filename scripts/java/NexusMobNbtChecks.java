package dev.govnoshevanie2;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Exhaustive registered-Mob coverage and real native whitelist/serialization checks. */
final class NexusMobNbtChecks {
    static void run(ServerLevel level, Vec3 at, List<String> checks) {
        // Native Pillager deliberately enables pickup on every load, including an untouched save.
        var freshPillager = EntityTypes.PILLAGER.create(level, EntitySpawnReason.COMMAND);
        require(!freshPillager.canPickUpLoot(), "native Pillager constructor pickup policy changed");
        freshPillager.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), save(freshPillager)));
        require(freshPillager.canPickUpLoot(), "native Pillager load no longer forces pickup");
        freshPillager.discard();
        checks.add("nbt_native_unmodified_pillager_reload_forces_loot_pickup");
        int nativeCount = 0;
        for (var type : BuiltInRegistries.ENTITY_TYPE) {
            var entity = type.create(level, EntitySpawnReason.COMMAND);
            if (!(entity instanceof Mob mob)) continue;
            nativeCount++;
            var id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            mob.setPos(at);
            mob.setYRot(37); mob.setXRot(-12);
            mob.setDeltaMovement(.02, .03, -.04);
            mob.addTag("nbt_fixture_marker");
            var item = new ItemStack(Items.IRON_AXE);
            item.setDamageValue(13);
            item.set(DataComponents.CUSTOM_NAME, Component.literal("Kept family item"));
            mob.setItemSlot(EquipmentSlot.MAINHAND, item);
            var speed = mob.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            if (speed != null) {
                for (var operation : net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.values())
                    speed.addPermanentModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                            Govnoshevanie2.id("nbt_fixture/" + operation.name().toLowerCase(java.util.Locale.ROOT)), .03125, operation));
            }
            var uuid = mob.getUUID();
            var position = mob.position();
            var motion = mob.getDeltaMovement();
            boolean invulnerable = mob.isInvulnerable();
            boolean noAi = mob.isNoAi();
            boolean pickup = mob.canPickUpLoot();
            NexusMobTraits.generate(mob, RandomSource.create(0x263L + nativeCount));
            require(uuid.equals(mob.getUUID()) && position.equals(mob.position()) && motion.equals(mob.getDeltaMovement()),
                    "family generation changed identity/location/motion: " + id);
            require(mob.entityTags().contains("nbt_fixture_marker") && ItemStack.matches(item, mob.getMainHandItem()),
                    "family generation erased markers/equipment: " + id);
            require(invulnerable == mob.isInvulnerable() && noAi == mob.isNoAi(), "forbidden random invulnerability/NoAI: " + id);
            require(pickup == mob.canPickUpLoot(), "native family generation changed pickup policy: " + id);
            var saved = save(mob);
            var restored = (Mob) type.create(level, EntitySpawnReason.LOAD);
            restored.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved));
            var expected = expectedNativeLoad(mob, saved);
            require(expected.equals(save(restored)), "native generated state failed exact NBT roundtrip: " + id
                    + " changes=" + differences(expected, save(restored)));
            mob.discard(); restored.discard();
        }
        require(nativeCount == 90, "26.3 native Mob audit must be updated, found " + nativeCount);
        checks.add("nbt_all_90_registered_native_mobs_exact_roundtrip_native_reload_policy_identity_equipment");

        int aliases = 0;
        var catalog = NexusSpecialMobs.speciesCatalog(level);
        for (var definition : MobSummons.catalog()) {
            if (!catalog.contains(definition.id())) continue;
            var tag = new CompoundTag();
            definition.prepare(level, tag);
            var mob = (Mob) EntityType.loadEntityRecursive(definition.type(level), tag, level,
                    EntitySpawnReason.COMMAND, EntityProcessor.NOP);
            require(mob != null, "custom alias not created: " + definition.id());
            var oldUuid = mob.getUUID();
            var oldTags = Set.copyOf(mob.entityTags());
            int oldPhase = save(mob).getIntOr("DragonPhase", -1);
            if (mob instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon dragon && EndDragonMechanics.isPhantom(dragon)) {
                var untouched = save(mob);
                require(untouched.getIntOr("DragonPhase", -1) == 10, "fresh phantom alias no longer starts in native HOVER");
                var nativeReload = EntityTypes.ENDER_DRAGON.create(level, EntitySpawnReason.LOAD);
                nativeReload.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), untouched));
                require(EndDragonMechanics.isPhantom(nativeReload) && save(nativeReload).getIntOr("DragonPhase", -1) == 0,
                        "untouched phantom alias no longer applies its native HOVER-to-HOLDING_PATTERN reload policy");
                require(expectedNativeLoad(mob, untouched).equals(save(nativeReload)), "untouched phantom reload changed unrelated state: "
                        + differences(expectedNativeLoad(mob, untouched), save(nativeReload)));
                NexusEntitySpawning.discardGraph(nativeReload);
                checks.add("nbt_unmodified_phantom_alias_reload_applies_existing_hover_to_holding_policy");
            }
            NexusMobTraits.generate(mob, RandomSource.create(0x263 + aliases));
            require(mob.getUUID().equals(oldUuid), "custom UUID changed: " + definition.id());
            require(mob.entityTags().containsAll(oldTags), "custom alias markers lost: " + definition.id());
            require(oldPhase == save(mob).getIntOr("DragonPhase", -1), "generation changed native/custom dragon phase: " + definition.id());
            if (Darkst.isDarkst(mob)) require(!NexusMobNbt.writableKeys(mob).contains("ExplosionPower"), "inactive Darkst blast roll");
            if (ResonantCreeper.isResonant(mob)) require(!NexusMobNbt.writableKeys(mob).contains("Fuse"), "inactive custom creeper fuse roll");
            var generated = save(mob);
            var restored = (Mob) definition.type(level).create(level, EntitySpawnReason.LOAD);
            restored.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), generated));
            require(expectedNativeLoad(mob, generated).equals(save(restored)), "custom alias native state failed exact roundtrip: "
                    + definition.id() + " changes=" + differences(expectedNativeLoad(mob, generated), save(restored)));
            NexusEntitySpawning.discardGraph(restored);
            NexusEntitySpawning.discardGraph(mob);
            aliases++;
        }
        require(aliases == 13 && catalog.size() == nativeCount + aliases, "custom/native catalog coverage mismatch");
        checks.add("nbt_all_13_custom_alias_markers_and_overridden_mechanic_exclusions");

        for (String id : List.of("creeper", "ghast", "horse", "llama", "trader_llama", "donkey", "mule", "bee", "goat",
                "hoglin", "piglin", "vindicator", "ocelot", "turtle", "tadpole", "cow", "mooshroom")) {
            var type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(id));
            var mob = (Mob) type.create(level, EntitySpawnReason.COMMAND);
            mob.setPos(at);
            if (mob instanceof AgeableMob ageable) ageable.setAge(-12000);
            if (mob instanceof net.minecraft.world.entity.animal.cow.MushroomCow)
                mob.setComponent(DataComponents.MOOSHROOM_VARIANT, net.minecraft.world.entity.animal.cow.MushroomCow.Variant.BROWN);
            mob.setHealth(mob.getMaxHealth() / 2);
            mob.addTag("raw_whitelist_marker");
            mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND, 17));
            var rider = EntityTypes.CHICKEN.create(level, EntitySpawnReason.COMMAND);
            require(rider.startRiding(mob, true, true), "whitelist fixture passenger could not ride " + id);
            var before = save(mob);
            var changes = explicitStates(mob);
            NexusMobNbt.applyNativeState(mob, changes);
            var after = save(mob);
            require(mob.getPassengers().size() == 1 && mob.getPassengers().getFirst() == rider && rider.getVehicle() == mob,
                    "native whitelist detached/replaced passenger: " + id);
            for (String key : before.keySet()) if (!changes.contains(key))
                require(java.util.Objects.equals(before.get(key), after.get(key)), "whitelist changed unrelated " + id + "/" + key);
            for (var entry : changes.entrySet())
                require(java.util.Objects.equals(entry.getValue(), after.get(entry.getKey())), "whitelist was ignored " + id + "/" + entry.getKey());
            try {
                var invalid = new CompoundTag(); invalid.putBoolean("NoAI", true);
                NexusMobNbt.applyNativeState(mob, invalid);
                throw new AssertionError("unsafe arbitrary NBT accepted");
            } catch (IllegalArgumentException expected) { }
            rider.stopRiding(); rider.discard(); mob.discard();
        }
        checks.add("nbt_17_family_native_whitelists_apply_preserve_every_other_key_and_passenger_graph");

        var llama = EntityTypes.LLAMA.create(level, EntitySpawnReason.COMMAND);
        var chest = new CompoundTag(); chest.putInt("Strength", 5); chest.putBoolean("ChestedHorse", true);
        NexusMobNbt.applyNativeState(llama, chest);
        require(llama.getInventorySize() == 15, "llama native strength did not create 15 storage slots");
        require(llama.getSlot(500 + 14).set(new ItemStack(Items.DIAMOND, 23)), "llama final storage slot inaccessible");
        for (int seed = 0; seed < 32; seed++) {
            NexusMobNbt.generate(llama, RandomSource.create(seed));
            require(llama.getStrength() == 5 && llama.getSlot(500 + 14).get().getCount() == 23,
                    "native state reroll truncated existing llama inventory");
        }
        llama.discard();
        checks.add("nbt_llama_existing_chest_strength_rerolls_preserve_last_slot_items");

        variation(level, checks);
    }

    private static CompoundTag explicitStates(Mob mob) {
        var values = new CompoundTag();
        for (String key : NexusMobNbt.writableKeys(mob)) switch (key) {
            case "powered", "ChestedHorse", "HasNectar", "HasLeftHorn", "HasRightHorn", "CannotBeHunted", "CannotHunt", "Johnny", "Trusting", "has_egg", "AgeLocked" -> values.putBoolean(key, true);
            case "Fuse" -> values.putShort(key, (short) 45);
            case "ExplosionRadius" -> values.putByte(key, (byte) 5);
            case "ExplosionPower" -> values.putByte(key, (byte) 4);
            case "Variant" -> values.putInt(key, 6 | 4 << 8);
            case "Strength" -> values.putInt(key, 5);
            case "Age" -> values.putInt(key, 12000);
            case "stew_effects" -> {
                var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, mob.registryAccess());
                output.store("stew_effects", net.minecraft.world.item.component.SuspiciousStewEffects.CODEC,
                        new net.minecraft.world.item.component.SuspiciousStewEffects(List.of(
                                new net.minecraft.world.item.component.SuspiciousStewEffects.Entry(net.minecraft.world.effect.MobEffects.REGENERATION, 120))));
                values.put(key, output.buildResult().get(key));
            }
            default -> throw new AssertionError("new whitelist field lacks native fixture: " + key);
        }
        return values;
    }

    private static void variation(ServerLevel level, List<String> checks) {
        for (String id : List.of("creeper", "horse", "llama", "goat", "bee", "ocelot", "turtle", "tadpole", "copper_golem",
                "piglin", "zoglin", "sheep", "bogged", "zombie_nautilus", "sulfur_cube", "mooshroom", "shulker")) {
            var seen = new java.util.HashSet<String>();
            var type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(id));
            // Consecutive LegacyRandomSource seeds have correlated first nextInt(2) draws.
            // Disperse deterministic seeds so a two-entry registry actually samples both variants.
            var seeds = new java.util.SplittableRandom(0x26_300L);
            for (int seed = 0; seed < 32; seed++) {
                var mob = (Mob) type.create(level, EntitySpawnReason.COMMAND);
                NexusMobTraits.generate(mob, RandomSource.create(seeds.nextLong()));
                var value = save(mob);
                // Remove generic handedness/tactics/equipment/identity; variation must be family state.
                Set<String> keys = switch (id) {
                    case "creeper" -> Set.of("powered", "Fuse", "ExplosionRadius");
                    case "horse" -> Set.of("Variant");
                    case "llama" -> Set.of("Strength");
                    case "goat" -> Set.of("HasLeftHorn", "HasRightHorn");
                    case "bee" -> Set.of("HasNectar");
                    case "ocelot" -> Set.of("Trusting");
                    case "turtle" -> Set.of("has_egg");
                    case "tadpole" -> Set.of("Age", "AgeLocked");
                    case "piglin" -> Set.of("IsBaby", "CannotHunt");
                    case "zoglin" -> Set.of("IsBaby");
                    case "mooshroom" -> Set.of("stew_effects");
                    case "sheep" -> Set.of("Sheared");
                    case "bogged" -> Set.of("sheared");
                    case "copper_golem" -> Set.of("weather_state");
                    case "sulfur_cube" -> Set.of("Size");
                    case "shulker" -> Set.of("Color");
                    default -> Set.of();
                };
                var family = new CompoundTag();
                for (String key : keys) if (value.contains(key)) family.put(key, value.get(key).copy());
                // Registry components are native save components, not guaranteed literal legacy Variant.
                for (var component : List.of(DataComponents.ZOMBIE_NAUTILUS_VARIANT)) {
                    var variant = mob.get(component);
                    if (variant != null) family.putString("registry_variant", variant.unwrapKey().orElseThrow().identifier().toString());
                }
                seen.add(family.toString());
                mob.discard();
            }
            require(seen.size() > 1, "family meaningful native variation missing: " + id);
        }
        checks.add("nbt_17_family_semantic_state_variety_32_seeds_each");
    }

    private static CompoundTag save(Mob mob) {
        // Native Enderman.load calls setTarget(null), which realizes its default speed instance.
        // AttributeMap.pack serializes only realized instances, so make both sides complete first.
        BuiltInRegistries.ATTRIBUTE.listElements().filter(mob.getAttributes()::hasAttribute).forEach(mob::getAttribute);
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, mob.registryAccess());
        mob.saveWithoutId(output);
        var saved = output.buildResult();
        var attributes = new ArrayList<CompoundTag>();
        var ids = new java.util.HashSet<String>();
        for (var entry : saved.getListOrEmpty("attributes")) {
            require(entry instanceof CompoundTag, "native attribute record is not a compound");
            var attribute = ((CompoundTag) entry).copy();
            require(ids.add(attribute.getStringOr("id", "")), "duplicate native attribute ID");
            if (attribute.contains("modifiers")) {
                var modifiers = new ArrayList<CompoundTag>();
                var modifierIds = new java.util.HashSet<String>();
                for (var modifier : attribute.getListOrEmpty("modifiers")) {
                    require(modifier instanceof CompoundTag, "native modifier is not a compound");
                    var value = ((CompoundTag) modifier).copy();
                    require(modifierIds.add(value.getStringOr("id", "")), "duplicate native modifier ID");
                    modifiers.add(value);
                }
                modifiers.sort(java.util.Comparator.comparing(value -> value.getStringOr("id", "")));
                var sortedModifiers = new net.minecraft.nbt.ListTag();
                modifiers.forEach(sortedModifiers::add);
                attribute.put("modifiers", sortedModifiers);
            }
            attributes.add(attribute);
        }
        attributes.sort(java.util.Comparator.comparing(value -> value.getStringOr("id", "")));
        var sortedAttributes = new net.minecraft.nbt.ListTag();
        attributes.forEach(sortedAttributes::add);
        saved.put("attributes", sortedAttributes);
        return saved;
    }
    private static List<String> differences(CompoundTag a, CompoundTag b) {
        var result = new ArrayList<String>();
        var keys = new java.util.HashSet<>(a.keySet()); keys.addAll(b.keySet());
        for (String key : keys) if (!java.util.Objects.equals(a.get(key), b.get(key)))
            result.add(key + ": before=" + a.get(key) + ", after=" + b.get(key));
        return result;
    }
    private static CompoundTag expectedNativeLoad(Mob mob, CompoundTag saved) {
        CompoundTag expected = saved;
        if (mob instanceof net.minecraft.world.entity.monster.illager.Pillager) {
            expected = saved.copy();
            expected.putBoolean("CanPickUpLoot", true);
        }
        if (mob instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon dragon
                && EndDragonMechanics.isPhantom(dragon) && saved.getIntOr("DragonPhase", -1) == 10) {
            if (expected == saved) expected = saved.copy();
            // Existing DragonPhaseManagerMixin applies allowedPhase when native load requests HOVER.
            expected.putInt("DragonPhase", 0);
        }
        return expected;
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
