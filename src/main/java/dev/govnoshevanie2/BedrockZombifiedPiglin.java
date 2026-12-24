package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.storage.loot.LootTable;

import java.util.Optional;

/** Roof-only marked zombified piglin; unmarked native mobs keep their anger and AI. */
public final class BedrockZombifiedPiglin {
    public static final ResourceKey<LootTable> LOOT = ResourceKey.create(Registries.LOOT_TABLE,
            Govnoshevanie2.id("entities/bedrock_zombified_piglin"));
    private static final MobVariant VARIANT = new MobVariant("bedrock_zombified_piglin",
            "bedrock_zombified_piglin_health_initialized", EntityTypes.ZOMBIFIED_PIGLIN);
    private static final ResourceKey<net.minecraft.world.item.equipment.EquipmentAsset> ARMOR_ASSET =
            ResourceKey.create(EquipmentAssets.ROOT_ID, Govnoshevanie2.id("bedrock_zombified_piglin"));

    private BedrockZombifiedPiglin() {}

    public static void prepareSummon(CompoundTag data) { VARIANT.prepareSummon(data); }
    public static boolean isBedrock(Entity entity) { return VARIANT.matches(entity); }
    public static void markNatural(ZombifiedPiglin piglin) { VARIANT.mark(piglin); }

    /** Called by server entity tracking and on saved-entity load; ordinary mobs are only marked false. */
    public static void prepareTracking(Entity entity) {
        if (!(entity instanceof ZombifiedPiglin piglin) || !VARIANT.select(piglin, false)) return;
        VARIANT.health(piglin, 20);
        piglin.setBaby(false);
        NetherRoofMobs.clearGeneratedName(piglin);
        piglin.setInvisible(true);
        piglin.setSilent(true);
        piglin.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(30);
        piglin.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        piglin.setCanPickUpLoot(false);
        equip(piglin, EquipmentSlot.HEAD, Items.NETHERITE_HELMET);
        equip(piglin, EquipmentSlot.CHEST, Items.NETHERITE_CHESTPLATE);
        equip(piglin, EquipmentSlot.LEGS, Items.NETHERITE_LEGGINGS);
        equip(piglin, EquipmentSlot.FEET, Items.NETHERITE_BOOTS);
    }

    /** The marked bit is a summon-only selection; never randomly replace natural zombified piglins. */
    public static void initialize() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof ZombifiedPiglin) prepareTracking(entity);
        });
    }

    public static float capActualDamage(Entity entity, DamageSource source, float amount) {
        if (!isBedrock(entity) || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return amount;
        // A mixed melee/projectile hit still contains independently protected elemental damage.
        // Keep its void component outside the cap without exempting the rest of the attack.
        float bypass = entity instanceof net.minecraft.world.entity.LivingEntity living
                ? Math.min(amount, ArtifactCombat.invulnerabilityBypassingDamage(living, source)) : 0;
        return bypass + Math.min(Math.max(0, amount - bypass), .001f);
    }

    /** Native ambient timing, with direct level playback despite the Silent shell. */
    public static boolean playIdle(net.minecraft.world.entity.Mob mob) {
        if (!isBedrock(mob)) return false;
        if (mob.isAlive() && mob.level() instanceof net.minecraft.server.level.ServerLevel level)
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), Content.BEDROCK_PIGLIN_IDLE,
                    net.minecraft.sounds.SoundSource.HOSTILE, 1f, 1f);
        return true;
    }

    public static void applyHitKnockback(Entity attacker, Entity target) {
        if (isBedrock(attacker)) target.push(attacker.getLookAngle().scale(40));
    }

    private static void equip(ZombifiedPiglin piglin, EquipmentSlot slot, net.minecraft.world.item.Item item) {
        ItemStack stack = new ItemStack(item);
        Equippable old = stack.get(DataComponents.EQUIPPABLE);
        if (old == null) throw new IllegalStateException("Netherite armor has no native equippable component: " + item);
        stack.set(DataComponents.EQUIPPABLE, new Equippable(old.slot(), old.equipSound(), Optional.of(ARMOR_ASSET),
                old.cameraOverlay(), old.allowedEntities(), old.dispensable(), old.swappable(), old.damageOnHurt(),
                old.equipOnInteract(), old.canBeSheared(), old.shearingSound()));
        piglin.setItemSlot(slot, stack);
        piglin.setDropChance(slot, 0.0f);
    }
}
