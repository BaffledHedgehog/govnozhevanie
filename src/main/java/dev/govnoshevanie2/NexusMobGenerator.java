package dev.govnoshevanie2;

import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Independent generation modules, using native attributes, equipment, effects and riding. */
public final class NexusMobGenerator {
    private static final Identifier MODIFIER = Govnoshevanie2.id("nexus_mob_roll");
    private static final ThreadLocal<Boolean> PASSENGER = new ThreadLocal<>();
    private static List<Identifier> passengerCatalog;
    private static final java.util.Set<String> GRAVITY_OPTIONAL = java.util.Set.of("vex", "allay", "bat", "phantom", "ghast", "blaze");

    private NexusMobGenerator() {}

    public static boolean isGeneratingPassenger() { return Boolean.TRUE.equals(PASSENGER.get()); }

    public static void enhance(Mob mob, NexusProfile profile, int slot) {
        if (profile == null || mob.level().isClientSide() || NexusMobAbilities.has(mob) || isGeneratingPassenger()) return;
        generateSingle(mob, profile);
        enhanceExistingPassengers(mob, profile, 7);
        generatePassengers(mob, profile);
    }

    private static void generateSingle(Mob mob, NexusProfile profile) {
        var random = NexusSpawnPools.random(mob);
        int depth = profile.qualityDepth();
        double quality = NexusArtifactQuality.sample(random::nextDouble, depth);
        var abilities = new ArrayList<NexusAbility>();
        // Geometric tail: mean 1.43 programs. Each program owns a separate effect budget.
        int count = NexusRarity.count(random::nextDouble, .30);
        for (int i = 0; i < count; i++)
            abilities.add(NexusItemAbilityGenerator.generateForMob(mob, random, depth, quality));
        // Mark before generating riders, so nested factories cannot enhance this mob twice.
        NexusMobAbilities.attach(mob, abilities, quality);
        NexusMobTraits.generate(mob,random);
        attributes(mob, random, quality);
        NexusMobEquipment.generate(mob,profile,random,quality);
        properties(mob, random);
    }

    private static void attributes(Mob mob, RandomSource random, double quality) {
        double strength = 1 + .18 * NexusArtifactQuality.utilityFromQuality(quality);
        multiply(mob, Attributes.MAX_HEALTH, .85 + random.nextDouble() * .65 * strength);
        multiply(mob, Attributes.ATTACK_DAMAGE, .8 + random.nextDouble() * .6 * strength);
        multiply(mob, Attributes.MOVEMENT_SPEED, .85 + random.nextDouble() * .35);
        multiply(mob, Attributes.FOLLOW_RANGE, .9 + random.nextDouble() * .5);
        if (random.nextInt(3) == 0) multiply(mob, Attributes.SCALE, .65 + random.nextDouble() * .85);
        if (random.nextInt(4) == 0) multiply(mob, Attributes.ATTACK_KNOCKBACK, 1 + random.nextDouble() * strength);
        if (random.nextInt(4) == 0) {
            var resistance = mob.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
            if (resistance != null) resistance.addPermanentModifier(new AttributeModifier(MODIFIER,
                    random.nextDouble() * .4, AttributeModifier.Operation.ADD_VALUE));
        }
        mob.setHealth(mob.getMaxHealth());
    }

    private static void multiply(Mob mob, Holder<Attribute> attribute, double factor) {
        var instance = mob.getAttribute(attribute);
        if (instance != null && !instance.hasModifier(MODIFIER))
            instance.addPermanentModifier(new AttributeModifier(MODIFIER, factor - 1,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    static void properties(Mob mob, RandomSource random) {
        if (random.nextInt(8) == 0) mob.setCanPickUpLoot(true);
        if (random.nextInt(10) == 0) mob.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 12000, 0));
        if (random.nextInt(12) == 0) mob.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, 12000, 0));
        if (random.nextInt(20) == 0) mob.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 12000, 0));
        String nativeId = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getPath();
        // Ground navigation requires gravity. Only a native flyer can roll its absence.
        if (random.nextInt(8) == 0 && GRAVITY_OPTIONAL.contains(nativeId))
            mob.setNoGravity(true);
        if (random.nextInt(30) == 0 && mob.fireImmune()) mob.setRemainingFireTicks(100 + random.nextInt(400));
    }

    private static int enhanceExistingPassengers(Entity entity, NexusProfile profile, int budget) {
        int used = 0;
        for (var passenger : entity.getPassengers()) {
            if (used >= budget) break;
            if (passenger instanceof Mob mob && !NexusMobAbilities.has(mob)) generateSingle(mob, profile);
            entity.positionRider(passenger);
            used++;
            used += enhanceExistingPassengers(passenger, profile, budget - used);
        }
        return used;
    }

    private static void generatePassengers(Mob root, NexusProfile profile) {
        if (!(root.level() instanceof ServerLevel level)) return;
        var random = NexusSpawnPools.random(root);
        // 45% start, 55% continuation: about one rider per root, at most six levels/eight nodes.
        if (random.nextDouble() >= .45) return;
        if (passengerCatalog == null) passengerCatalog = NexusEntitySpawning.catalog(level).stream()
                .filter(id -> NexusEntitySpawning.isMob(level, id)).toList();
        var candidates = passengerCatalog;
        if (candidates.isEmpty()) return;
        Entity vehicle = root;
        int nodes = countGraph(root, 8);
        PASSENGER.set(true);
        try {
            for (int depth = 1; depth <= 6 && nodes < 8; depth++) {
                var id = candidates.get(random.nextInt(candidates.size()));
                if (!NexusEcology.canSpawn(level, id, root.position())) break;
                var entity = NexusEntitySpawning.create(level, id, root.position(), profile);
                if (!(entity instanceof Mob rider)) { if (entity != null) entity.discard(); break; }
                int size = countGraph(rider, 8);
                if (size + nodes > 8) { discardGraph(rider); break; }
                generateSingle(rider, profile);
                // Force permits unusual native pairs, while native riding still owns positions/collisions.
                if (!rider.startRiding(vehicle, true, false)) { discardGraph(rider); break; }
                vehicle.positionRider(rider);
                enhanceExistingPassengers(rider, profile, 8 - nodes - 1);
                if (!NexusEntitySpawning.clear(level, rider)) { discardGraph(rider); break; }
                nodes += size;
                vehicle = rider;
                if (random.nextDouble() >= .55) break;
            }
        } finally { PASSENGER.remove(); }
    }

    private static int countGraph(Entity entity, int budget) {
        int count = 1;
        for (var passenger : entity.getPassengers()) {
            count += countGraph(passenger, budget - count);
            if (count >= budget) break;
        }
        return count;
    }

    private static void discardGraph(Entity entity) {
        for (var passenger : List.copyOf(entity.getPassengers())) discardGraph(passenger);
        entity.discard();
    }
}
