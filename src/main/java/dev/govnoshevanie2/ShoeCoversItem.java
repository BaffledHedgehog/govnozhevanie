package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItem;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.npc.InventoryCarrier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.*;
import net.minecraft.world.item.equipment.*;

import java.util.Map;

/** Native boots and arrow cargo. Only an equipped or damaged pair needs MAX_DAMAGE. */
public final class ShoeCoversItem extends ArrowItem implements PolymerItem {
    public static final int DURABILITY = 15;
    private static final ArmorMaterial MATERIAL = new ArmorMaterial(1, Map.of(ArmorType.BOOTS, 1),
            1, SoundEvents.ARMOR_EQUIP_LEATHER, 0, 0, ArmorMaterials.LEATHER.repairIngredient(),
            ResourceKey.create(EquipmentAssets.ROOT_ID, Govnoshevanie2.id("shoe_covers")));

    public ShoeCoversItem(Properties properties) {
        super(Content.withDescriptions(properties.humanoidArmor(MATERIAL, ArmorType.BOOTS)
                        .component(DataComponents.MAX_DAMAGE, null).component(DataComponents.DAMAGE, null).stacksTo(64),
                "item.govnoshevanie2.shoe_covers.description", "item.govnoshevanie2.shoe_covers.description.2"));
    }

    public static boolean isPair(ItemStack stack) { return !stack.isEmpty() && stack.getItem() instanceof ShoeCoversItem; }

    /** MAX_DAMAGE + stack size > 1 is rejected by both vanilla codecs and clients. */
    public static void normalize(ItemStack stack, boolean worn) {
        if (!isPair(stack)) return;
        if (worn) {
            if (!Boolean.TRUE.equals(stack.get(Content.SHOE_COVERS_WORN))) stack.set(Content.SHOE_COVERS_WORN, true);
        } else if (stack.has(Content.SHOE_COVERS_WORN)) stack.remove(Content.SHOE_COVERS_WORN);
        if (worn || stack.getDamageValue() > 0) {
            if (stack.getMaxStackSize() == 1 && stack.getMaxDamage() == DURABILITY && stack.has(DataComponents.DAMAGE)) return;
            stack.set(DataComponents.MAX_STACK_SIZE, 1);
            stack.set(DataComponents.MAX_DAMAGE, DURABILITY);
            if (!stack.has(DataComponents.DAMAGE)) stack.set(DataComponents.DAMAGE, 0);
        } else {
            if (stack.getMaxStackSize() == 64 && !stack.has(DataComponents.MAX_DAMAGE) && !stack.has(DataComponents.DAMAGE)) return;
            stack.remove(DataComponents.MAX_DAMAGE);
            stack.remove(DataComponents.DAMAGE);
            stack.set(DataComponents.MAX_STACK_SIZE, 64);
        }
    }

    @Override public void inventoryTick(ItemStack stack, ServerLevel level, Entity holder, EquipmentSlot slot) {
        normalize(stack, slot == EquipmentSlot.FEET);
    }

    /** The native inventory search includes armor slots; hands and storage alone may supply ammunition. */
    public static ItemStack ammunition(ItemStack stack, int inventorySlot) {
        return isPair(stack) && net.minecraft.world.entity.player.Inventory.EQUIPMENT_SLOT_MAPPING.containsKey(inventorySlot)
                && inventorySlot != net.minecraft.world.entity.player.Inventory.SLOT_OFFHAND ? ItemStack.EMPTY : stack;
    }

    public static boolean canWear(LivingEntity target) {
        return target.isAlive() && !target.isSpectator() && target.canUseSlot(EquipmentSlot.FEET)
                && (target instanceof Player || target instanceof Zombie || target instanceof AbstractSkeleton
                || target instanceof AbstractPiglin);
    }

    /** Called before native arrow damage. Projectile removal claims the single physical pair exactly once. */
    public static boolean hit(AbstractArrow arrow, Entity target) {
        ItemStack cargo = arrow.getPickupItemStackOrigin();
        if (!isPair(cargo)) return false;
        if (arrow.isRemoved()) return true;
        if (!(arrow.level() instanceof ServerLevel level)) return false;
        boolean creative = arrow.getOwner() instanceof Player player && player.hasInfiniteMaterials();
        boolean tangible = creative || !cargo.has(DataComponents.INTANGIBLE_PROJECTILE)
                && arrow.pickup == AbstractArrow.Pickup.ALLOWED;
        ItemStack pair = cargo.copyWithCount(1);
        arrow.discard();
        // Survival bonus projectiles are not extra physical pairs. Creative retains native unlimited use.
        if (!tangible) return true;
        pair.remove(DataComponents.INTANGIBLE_PROJECTILE);
        if (target instanceof LivingEntity living && canWear(living)) {
            ItemStack previous = living.getItemBySlot(EquipmentSlot.FEET);
            normalize(pair, true);
            living.setItemSlot(EquipmentSlot.FEET, pair);
            if (living instanceof Mob mob) mob.setGuaranteedDrop(EquipmentSlot.FEET);
            // Native onEquipItem supplies the usual armor sound after an entity's first tick.
            if (living.tickCount == 0)
                level.playSound(null, living.getX(), living.getY(), living.getZ(),
                        SoundEvents.ARMOR_EQUIP_LEATHER.value(), living.getSoundSource(), 1, 1);
            returnPrevious(living, previous);
        } else {
            normalize(pair, false);
            target.spawnAtLocation(level, pair);
        }
        return true;
    }

    private static void returnPrevious(LivingEntity target, ItemStack previous) {
        if (previous.isEmpty()) return;
        normalize(previous, false);
        if (target instanceof Player player) {
            // Inventory.add discards an overflow in creative; a displaced pair must still be returned.
            var inventory = player.getInventory();
            if (!player.hasInfiniteMaterials() || inventory.getFreeSlot() >= 0
                    || inventory.getSlotWithRemainingSpace(previous) >= 0) inventory.add(previous);
        }
        else if (target instanceof InventoryCarrier carrier) previous = carrier.getInventory().addItem(previous);
        if (!previous.isEmpty()) target.spawnAtLocation((ServerLevel) target.level(), previous);
        if (target instanceof net.minecraft.server.level.ServerPlayer player) player.containerMenu.broadcastChanges();
    }

    // The client must also exclude its worn pair from its own native bow-ammunition search.
    @Override public Item getPolymerItem(ItemStack stack, PacketContext context) {
        return Boolean.TRUE.equals(stack.get(Content.SHOE_COVERS_WORN)) ? Items.LEATHER_BOOTS : Items.ARROW;
    }
    @Override public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        return Govnoshevanie2.id("shoe_covers");
    }
}
