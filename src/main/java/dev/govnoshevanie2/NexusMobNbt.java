package dev.govnoshevanie2;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.bee.Bee;
import net.minecraft.world.entity.animal.equine.AbstractChestedHorse;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.animal.equine.Llama;
import net.minecraft.world.entity.animal.equine.Markings;
import net.minecraft.world.entity.animal.equine.SkeletonHorse;
import net.minecraft.world.entity.animal.feline.Ocelot;
import net.minecraft.world.entity.animal.fish.Pufferfish;
import net.minecraft.world.entity.animal.goat.Goat;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.animal.golem.SnowGolem;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.animal.turtle.Turtle;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.monster.Zoglin;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.monster.illager.Vindicator;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.skeleton.Bogged;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.block.WeatheringCopper;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

import java.util.LinkedHashSet;
import java.util.Set;

/** Generation-only native family state. No synthetic UUIDs, brain memories or combat-phase flags. */
public final class NexusMobNbt {
    private NexusMobNbt() {}

    public static void generate(Mob mob, RandomSource random) {
        // These setters update native synchronized state, dimensions and dependent attributes.
        if (mob instanceof Zombie zombie) zombie.setBaby(random.nextInt(5) == 0);
        if (mob instanceof Piglin piglin) piglin.setBaby(random.nextInt(5) == 0);
        if (mob instanceof Zoglin zoglin) zoglin.setBaby(random.nextInt(5) == 0);
        if (mob instanceof Sheep sheep) sheep.setSheared(random.nextBoolean());
        if (mob instanceof Bogged bogged) bogged.setSheared(random.nextBoolean());
        if (mob instanceof net.minecraft.world.entity.animal.chicken.Chicken chicken && chicken.isVehicle())
            chicken.setChickenJockey(random.nextBoolean());
        if (mob instanceof net.minecraft.world.entity.ambient.Bat bat) bat.setResting(random.nextBoolean());
        if (mob instanceof net.minecraft.world.entity.animal.dolphin.Dolphin dolphin) dolphin.setGotFish(random.nextBoolean());
        if (mob instanceof Goat goat) goat.setScreamingGoat(random.nextBoolean());
        if (mob instanceof SnowGolem snow) snow.setPumpkin(random.nextBoolean());
        if (mob instanceof IronGolem iron) iron.setPlayerCreated(random.nextBoolean());
        if (mob instanceof Pufferfish puffer) puffer.setPuffState(random.nextInt(3));
        if (mob instanceof net.minecraft.world.entity.Bucketable bucket) bucket.setFromBucket(random.nextBoolean());
        if (mob instanceof CopperGolem copper) {
            // OXIDIZED makes a statue and removes the mob. Preserve a functioning native mob.
            var states = WeatheringCopper.WeatherState.values();
            copper.setWeatherState(states[random.nextInt(states.length - 1)]);
        }
        if (mob instanceof AbstractHorse horse) {
            horse.setBred(random.nextBoolean());
            horse.setTemper(random.nextInt(horse.getMaxTemper() + 1));
            if (!horse.isTamed()) horse.setTamed(random.nextInt(5) == 0);
        }
        if (mob instanceof SkeletonHorse skeleton) skeleton.setTrap(random.nextInt(8) == 0);
        if (mob instanceof AbstractPiglin piglin) piglin.setImmuneToZombification(random.nextBoolean());
        if (mob instanceof Hoglin hoglin) hoglin.setImmuneToZombification(random.nextBoolean());
        if (mob instanceof Enderman enderman && enderman.getCarriedBlock() == null && random.nextInt(3) == 0) {
            var blocks = new java.util.ArrayList<net.minecraft.world.level.block.state.BlockState>();
            for (var holder : BuiltInRegistries.BLOCK.getTagOrEmpty(BlockTags.ENDERMAN_HOLDABLE))
                blocks.add(holder.value().defaultBlockState());
            if (!blocks.isEmpty()) enderman.setCarriedBlock(blocks.get(random.nextInt(blocks.size())));
        }

        // Native exposes no public setters for these serialized states. Read its own complete save,
        // replacing only this explicit whitelist; never feed a partial entity tag to Entity.load.
        var changes = new CompoundTag();
        if (mob instanceof Creeper && !ResonantCreeper.isResonant(mob)) {
            changes.putBoolean("powered", random.nextInt(8) == 0);
            changes.putShort("Fuse", (short) (20 + random.nextInt(41)));
            changes.putByte("ExplosionRadius", (byte) (1 + random.nextInt(5)));
        }
        if (mob instanceof Ghast && !Darkst.isDarkst(mob)) changes.putByte("ExplosionPower", (byte) (1 + random.nextInt(4)));
        if (mob instanceof Horse horse) {
            int markings = Markings.values()[random.nextInt(Markings.values().length)].getId();
            changes.putInt("Variant", horse.getVariant().getId() | markings << 8);
        }
        if (mob instanceof Llama llama) {
            int strength = 1 + random.nextInt(5);
            // Existing chest contents must not be truncated by a smaller storage width.
            if (llama.hasChest()) strength = Math.max(strength, llama.getStrength());
            changes.putInt("Strength", strength);
        }
        if (mob instanceof AbstractChestedHorse horse && !horse.hasChest())
            changes.putBoolean("ChestedHorse", random.nextBoolean());
        if (mob instanceof Bee) changes.putBoolean("HasNectar", random.nextBoolean());
        if (mob instanceof Goat) {
            changes.putBoolean("HasLeftHorn", random.nextBoolean());
            changes.putBoolean("HasRightHorn", random.nextBoolean());
        }
        if (mob instanceof Hoglin) changes.putBoolean("CannotBeHunted", random.nextBoolean());
        if (mob instanceof Piglin) changes.putBoolean("CannotHunt", random.nextBoolean());
        if (mob instanceof Vindicator) changes.putBoolean("Johnny", random.nextInt(4) == 0);
        if (mob instanceof Ocelot) changes.putBoolean("Trusting", random.nextBoolean());
        if (mob instanceof Turtle turtle && !turtle.isBaby()) changes.putBoolean("has_egg", random.nextInt(4) == 0);
        if (mob instanceof net.minecraft.world.entity.animal.cow.MushroomCow cow
                && cow.getVariant() == net.minecraft.world.entity.animal.cow.MushroomCow.Variant.BROWN) {
            var stew = new java.util.ArrayList<net.minecraft.world.item.component.SuspiciousStewEffects.Entry>();
            BuiltInRegistries.MOB_EFFECT.getRandom(random).ifPresent(effect -> stew.add(
                    new net.minecraft.world.item.component.SuspiciousStewEffects.Entry(effect, 20 + random.nextInt(581))));
            var encoded = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, mob.registryAccess());
            encoded.store("stew_effects", net.minecraft.world.item.component.SuspiciousStewEffects.CODEC,
                    new net.minecraft.world.item.component.SuspiciousStewEffects(stew));
            for (var entry : encoded.buildResult().entrySet()) changes.put(entry.getKey(), entry.getValue());
        }
        if (mob instanceof net.minecraft.world.entity.animal.frog.Tadpole) {
            changes.putInt("Age", random.nextInt(Math.max(1, net.minecraft.world.entity.animal.frog.Tadpole.ticksToBeFrog)));
            changes.putBoolean("AgeLocked", random.nextInt(5) == 0);
        }
        if (mob instanceof AgeableMob ageable && ageable.isBaby() && random.nextInt(5) == 0)
            changes.putBoolean("AgeLocked", true);
        applyNativeState(mob, changes);
    }

    /** Exact raw-NBT write policy, also used by the exhaustive native coverage fixture. */
    public static Set<String> writableKeys(Mob mob) {
        var keys = new LinkedHashSet<String>();
        if (mob instanceof Creeper && !ResonantCreeper.isResonant(mob)) keys.addAll(Set.of("powered", "Fuse", "ExplosionRadius"));
        if (mob instanceof Ghast && !Darkst.isDarkst(mob)) keys.add("ExplosionPower");
        if (mob instanceof Horse) keys.add("Variant");
        if (mob instanceof Llama) keys.add("Strength");
        if (mob instanceof AbstractChestedHorse) keys.add("ChestedHorse");
        if (mob instanceof Bee) keys.add("HasNectar");
        if (mob instanceof Goat) keys.addAll(Set.of("HasLeftHorn", "HasRightHorn"));
        if (mob instanceof Hoglin) keys.add("CannotBeHunted");
        if (mob instanceof Piglin) keys.add("CannotHunt");
        if (mob instanceof Vindicator) keys.add("Johnny");
        if (mob instanceof Ocelot) keys.add("Trusting");
        if (mob instanceof Turtle) keys.add("has_egg");
        if (mob instanceof net.minecraft.world.entity.animal.cow.MushroomCow) keys.add("stew_effects");
        if (mob instanceof net.minecraft.world.entity.animal.frog.Tadpole) keys.addAll(Set.of("Age", "AgeLocked"));
        if (mob instanceof AgeableMob) keys.add("AgeLocked");
        return Set.copyOf(keys);
    }

    static void applyNativeState(Mob mob, CompoundTag changes) {
        if (changes.isEmpty()) return;
        var allowed = writableKeys(mob);
        for (String key : changes.keySet())
            if (!allowed.contains(key)) throw new IllegalArgumentException("Not a native Nexus family state: " + key);
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, mob.registryAccess());
        mob.saveWithoutId(output);
        var saved = output.buildResult();
        for (var entry : changes.entrySet()) saved.put(entry.getKey(), entry.getValue().copy());
        // Entity.load does not create/remove/reload passengers; EntityType.loadEntityRecursive owns that.
        // A complete save preserves native inventory, tags, attachments, identity, pose and timers.
        mob.load(TagValueInput.create(ProblemReporter.DISCARDING, mob.registryAccess(), saved));
    }
}
