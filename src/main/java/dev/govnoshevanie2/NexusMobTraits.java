package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.navigation.WaterBoundPathNavigation;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.item.DyeColor;

import java.util.EnumSet;

/** Native family data and a saved tactical role; never installs a replacement brain/navigation. */
public final class NexusMobTraits {
    private static final AttachmentType<Integer> ROLE = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("nexus_mob_tactics"), Codec.intRange(0, 2));
    private NexusMobTraits() {}

    public static void initialize() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof Mob mob) restore(mob);
        });
    }

    public static int role(Mob mob) {
        var saved = ((AttachmentTarget) mob).getAttached(ROLE);
        return saved == null ? -1 : saved;
    }

    public static void generate(Mob mob) {
        generate(mob, mob.getRandom());
    }

    /** A cohort may own this stream without resetting the mob's native AI random source. */
    public static void generate(Mob mob, RandomSource random) {
        nativeVariants(mob, random);
        mob.setLeftHanded(random.nextInt(5) == 0);
        if (mob instanceof AgeableMob ageable && random.nextInt(5) == 0) ageable.setAge(-24000);
        NexusMobNbt.generate(mob, random);
        if (mob instanceof net.minecraft.world.entity.monster.zombie.Zombie zombie) zombie.setCanBreakDoors(random.nextBoolean());
        if (mob instanceof net.minecraft.world.entity.monster.cubemob.AbstractCubeMob cube) {
            int maximum = cube instanceof net.minecraft.world.entity.monster.cubemob.SulfurCube
                    ? net.minecraft.world.entity.monster.cubemob.SulfurCube.MAX_SIZE : 4;
            cube.setSize(1 + random.nextInt(maximum), true);
        }
        if (mob instanceof net.minecraft.world.entity.monster.Phantom phantom) phantom.setPhantomSize(random.nextInt(5));
        if (mob instanceof net.minecraft.world.entity.animal.panda.Panda panda) {
            var genes = net.minecraft.world.entity.animal.panda.Panda.Gene.values();
            panda.setMainGene(genes[random.nextInt(genes.length)]);
            panda.setHiddenGene(genes[random.nextInt(genes.length)]);
            panda.setAttributes();
        }
        if (mob instanceof net.minecraft.world.entity.npc.villager.VillagerDataHolder villager && mob.level() instanceof ServerLevel level) {
            var professions = level.registryAccess().lookupOrThrow(Registries.VILLAGER_PROFESSION);
            var profession = professions.getRandom(random);
            var data = villager.getVillagerData().withLevel(1 + random.nextInt(5));
            if (profession.isPresent()) data = data.withProfession(profession.get());
            villager.setVillagerData(data);
            int xp = net.minecraft.world.entity.npc.villager.VillagerData.getMinXpPerLevel(data.level());
            if (mob instanceof net.minecraft.world.entity.npc.villager.Villager live) live.setVillagerXp(xp);
            if (mob instanceof net.minecraft.world.entity.monster.zombie.ZombieVillager zombie) zombie.setVillagerXp(xp);
        }
        if (mob instanceof net.minecraft.world.entity.raid.Raider raider) raider.setCanJoinRaid(random.nextBoolean());
        // Boss phase machines, invulnerability timers and summoning/battle UUIDs remain native.
        ((AttachmentTarget) mob).setAttached(ROLE, random.nextInt(3));
        restore(mob);
    }

    private static void nativeVariants(Mob mob, RandomSource random) {
        registryVariant(mob, DataComponents.CAT_VARIANT, Registries.CAT_VARIANT, random);
        registryVariant(mob, DataComponents.WOLF_VARIANT, Registries.WOLF_VARIANT, random);
        registryVariant(mob, DataComponents.WOLF_SOUND_VARIANT, Registries.WOLF_SOUND_VARIANT, random);
        registryVariant(mob, DataComponents.CAT_SOUND_VARIANT, Registries.CAT_SOUND_VARIANT, random);
        registryVariant(mob, DataComponents.FROG_VARIANT, Registries.FROG_VARIANT, random);
        registryVariant(mob, DataComponents.COW_VARIANT, Registries.COW_VARIANT, random);
        registryVariant(mob, DataComponents.PIG_VARIANT, Registries.PIG_VARIANT, random);
        registryVariant(mob, DataComponents.CHICKEN_VARIANT, Registries.CHICKEN_VARIANT, random);
        registryVariant(mob, DataComponents.COW_SOUND_VARIANT, Registries.COW_SOUND_VARIANT, random);
        registryVariant(mob, DataComponents.PIG_SOUND_VARIANT, Registries.PIG_SOUND_VARIANT, random);
        registryVariant(mob, DataComponents.CHICKEN_SOUND_VARIANT, Registries.CHICKEN_SOUND_VARIANT, random);
        registryVariant(mob, DataComponents.ZOMBIE_NAUTILUS_VARIANT, Registries.ZOMBIE_NAUTILUS_VARIANT, random);
        registryVariant(mob, DataComponents.VILLAGER_VARIANT, Registries.VILLAGER_TYPE, random);
        setSupported(mob, DataComponents.SHEEP_COLOR, DyeColor.values(), random);
        // Native uncolored shulkers expose a null getter but still accept this component.
        if (mob instanceof net.minecraft.world.entity.monster.Shulker && random.nextInt(17) < 16)
            mob.setComponent(DataComponents.SHULKER_COLOR, DyeColor.values()[random.nextInt(16)]);
        setSupported(mob, DataComponents.WOLF_COLLAR, DyeColor.values(), random);
        setSupported(mob, DataComponents.CAT_COLLAR, DyeColor.values(), random);
        setSupported(mob, DataComponents.TROPICAL_FISH_BASE_COLOR, DyeColor.values(), random);
        setSupported(mob, DataComponents.TROPICAL_FISH_PATTERN_COLOR, DyeColor.values(), random);
        setSupported(mob, DataComponents.FOX_VARIANT, net.minecraft.world.entity.animal.fox.Fox.Variant.values(), random);
        setSupported(mob, DataComponents.AXOLOTL_VARIANT, net.minecraft.world.entity.animal.axolotl.Axolotl.Variant.values(), random);
        setSupported(mob, DataComponents.HORSE_VARIANT, net.minecraft.world.entity.animal.equine.Variant.values(), random);
        setSupported(mob, DataComponents.LLAMA_VARIANT, net.minecraft.world.entity.animal.equine.Llama.Variant.values(), random);
        setSupported(mob, DataComponents.PARROT_VARIANT, net.minecraft.world.entity.animal.parrot.Parrot.Variant.values(), random);
        setSupported(mob, DataComponents.RABBIT_VARIANT, net.minecraft.world.entity.animal.rabbit.Rabbit.Variant.values(), random);
        setSupported(mob, DataComponents.TROPICAL_FISH_PATTERN, net.minecraft.world.entity.animal.fish.TropicalFish.Pattern.values(), random);
        setSupported(mob, DataComponents.SALMON_SIZE, net.minecraft.world.entity.animal.fish.Salmon.Variant.values(), random);
        setSupported(mob, DataComponents.MOOSHROOM_VARIANT, net.minecraft.world.entity.animal.cow.MushroomCow.Variant.values(), random);
    }

    private static <T> void setSupported(Mob mob, DataComponentType<T> component, T[] values, RandomSource random) {
        if (mob.get(component) != null) mob.setComponent(component, values[random.nextInt(values.length)]);
    }

    private static <T> void registryVariant(Mob mob, DataComponentType<Holder<T>> component,
            ResourceKey<? extends Registry<T>> registry, RandomSource random) {
        if (mob.get(component) == null) return;
        mob.level().registryAccess().lookupOrThrow(registry).getRandom(random).ifPresent(value -> mob.setComponent(component, value));
    }

    public static void restore(Mob mob) {
        int role = role(mob);
        if (role < 0 || mob.getGoalSelector().getAvailableGoals().stream().anyMatch(goal -> goal.getGoal() instanceof Tactics)) return;
        mob.getGoalSelector().addGoal(2, new Tactics(mob, role));
    }

    /** Retaliation for passives, native target tactics for hostiles, and native ranged attacks. */
    private static final class Tactics extends Goal {
        private final Mob mob;
        private final int role;
        private final boolean boss;
        private LivingEntity target;
        private int attack, path;

        Tactics(Mob mob, int role) {
            this.mob = mob; this.role = role;
            boss = mob instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon
                    || mob instanceof net.minecraft.world.entity.boss.wither.WitherBoss;
            setFlags(boss ? EnumSet.of(Flag.LOOK) : EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override public boolean canUse() {
            target = mob.getTarget();
            if (target == null) target = mob.getLastHurtByMob();
            return target != null && target != mob && target.isAlive() && !target.isSpectator() && mob.canAttack(target)
                    && !(target instanceof net.minecraft.world.entity.player.Player player && player.isCreative())
                    && !target.isPassengerOfSameVehicle(mob) && mob.distanceToSqr(target) < 24 * 24
                    && mob.level().hasChunkAt(target.blockPosition());
        }

        @Override public boolean canContinueToUse() { return canUse(); }
        @Override public void stop() { if (!boss) mob.getNavigation().stop(); target = null; }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() {
            if (target == null || !(mob.level() instanceof ServerLevel level)) return;
            mob.getLookControl().setLookAt(target, 20, 20);
            double distance = mob.distanceToSqr(target);
            boolean visible = mob.getSensing().hasLineOfSight(target);
            if (!boss && --path <= 0) {
                path = 20;
                boolean aquatic = mob.getNavigation() instanceof WaterBoundPathNavigation;
                boolean flying = mob.getMoveControl() instanceof FlyingMoveControl<?>
                        || mob.getNavigation() instanceof net.minecraft.world.entity.ai.navigation.FlyingPathNavigation
                        || mob instanceof net.minecraft.world.entity.monster.Phantom
                        || mob instanceof net.minecraft.world.entity.monster.Vex
                        || mob instanceof net.minecraft.world.entity.monster.Ghast;
                if (!aquatic || target.isInWater()) {
                    if (flying) mob.getMoveControl().setWantedPosition(target.getX(), target.getY() + (role == 1 ? 2 : 0), target.getZ(), 1);
                    else if (role == 1 && distance < 25 && visible) {
                        var away = mob.position().subtract(target.position()).normalize().scale(3);
                        mob.getNavigation().moveTo(mob.getX() + away.x, mob.getY(), mob.getZ() + away.z, 1);
                    } else if (distance > 4) mob.getNavigation().moveTo(target, role == 2 ? 1.15 : 1);
                }
            }
            if (--attack > 0 || !visible) return;
            if (mob instanceof RangedAttackMob ranged && distance < 16 * 16) {
                ranged.performRangedAttack(target, .8f); attack = 50;
            } else if (!boss && distance < Math.pow(mob.getBbWidth() + target.getBbWidth() + 1, 2)) {
                if (mob.getAttribute(Attributes.ATTACK_DAMAGE) != null) mob.doHurtTarget(level, target);
                else target.hurtServer(level, mob.damageSources().mobAttack(mob), 2);
                attack = 30;
            }
        }
    }
}
