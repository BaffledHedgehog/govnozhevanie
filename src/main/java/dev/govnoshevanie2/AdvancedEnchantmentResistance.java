package dev.govnoshevanie2;

import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import java.util.ArrayList;
import net.minecraft.world.level.Level;

/** Reduces the positive enchantment-added portion of native combat values. */
public final class AdvancedEnchantmentResistance {
    private AdvancedEnchantmentResistance() {}

    public static int wornPieces(Entity entity) {
        if (!(entity instanceof net.minecraft.world.entity.LivingEntity living)) return 0;
        return isPiece(living.getItemBySlot(EquipmentSlot.HEAD), EquipmentSlot.HEAD)
                + isPiece(living.getItemBySlot(EquipmentSlot.CHEST), EquipmentSlot.CHEST)
                + isPiece(living.getItemBySlot(EquipmentSlot.LEGS), EquipmentSlot.LEGS)
                + isPiece(living.getItemBySlot(EquipmentSlot.FEET), EquipmentSlot.FEET);
    }

    private static int isPiece(ItemStack stack, EquipmentSlot slot) {
        return stack.getItem() instanceof AdvancedArmor.Piece piece && piece.slot == slot ? 1 : 0;
    }

    /** Advanced pieces add 20%, worn Magic Protection levels add 10%, capped at full resistance. */
    public static float scale(Entity entity) {
        if (!(entity instanceof net.minecraft.world.entity.LivingEntity living)) return 1;
        int protection = wornPieces(entity) * 20;
        var enchantment = living.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Content.MAGIC_PROTECTION);
        for (var slot : EquipmentSlotGroup.ARMOR) {
            protection += Math.min(10, EnchantmentHelper.getItemEnchantmentLevel(enchantment, living.getItemBySlot(slot))) * 10;
            if (protection >= 100) return 0;
        }
        return (100 - protection) / 100.0F;
    }

    public static float delta(Entity target, float base, float enchanted) {
        float added = Math.max(0, enchanted - base);
        if (added == 0) return enchanted;
        return base + added * scale(target);
    }

    public static float scaleEnchantmentOnly(Entity target, float amount) {
        return delta(target, 0, amount);
    }

    public static float flameArrowFire(Entity target, ServerLevel level, ItemStack firedFrom, float fireSeconds) {
        if (firedFrom == null || firedFrom.isEmpty()) return fireSeconds;
        var flame = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.FLAME);
        return EnchantmentHelper.getItemEnchantmentLevel(flame, firedFrom) > 0
                ? scaleEnchantmentOnly(target, fireSeconds) : fireSeconds;
    }

    /** Native sweep input with only the Sweeping Edge ratio contribution resisted per victim. */
    public static float sweepingDamageInput(Player attacker, Entity target, float attackBase) {
        var sweepingRatio = Attributes.SWEEPING_DAMAGE_RATIO;
        var liveAttribute = attacker.getAttribute(sweepingRatio);
        if (liveAttribute == null) return 1 + (float)attacker.getAttributeValue(sweepingRatio) * attackBase;
        var enchantmentModifiers = new ArrayList<AttributeModifier>();
        EnchantmentHelper.forEachModifier(attacker.getMainHandItem(), EquipmentSlot.MAINHAND,
                (attribute, modifier) -> { if (attribute.equals(sweepingRatio)) enchantmentModifiers.add(modifier); });
        if (enchantmentModifiers.isEmpty()) return 1 + (float)liveAttribute.getValue() * attackBase;

        var withoutSweepingEdge = new AttributeInstance(liveAttribute.getAttribute(), ignored -> {});
        withoutSweepingEdge.replaceFrom(liveAttribute);
        boolean removed = false;
        for (var modifier : enchantmentModifiers) removed |= withoutSweepingEdge.removeModifier(modifier.id());
        if (!removed) return 1 + (float)liveAttribute.getValue() * attackBase;

        double nativeRatio = liveAttribute.getValue();
        double otherRatio = withoutSweepingEdge.getValue();
        double resistedRatio = otherRatio + Math.max(0, nativeRatio - otherRatio) * scale(target);
        return 1 + (float)resistedRatio * attackBase;
    }
}
