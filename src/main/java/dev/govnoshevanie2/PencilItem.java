package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.SynchedEntityData;
import dev.govnoshevanie2.mixin.LivingItemUseAccess;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.EnumMap;
import java.util.Map;

/** All pencil colors share one reusable interaction; neither input stack is consumed. */
public final class PencilItem extends SimplePolymerItem {
    private final DyeColor color;

    public PencilItem(Properties properties, DyeColor color) {
        super(properties.component(DataComponents.DYED_COLOR, new DyedItemColor(color.getTextColor() & 0xFFFFFF)), Items.STICK, true);
        this.color = color;
    }

    static Map<DyeColor, Item> registerItems() {
        Map<DyeColor, Item> items = new EnumMap<>(DyeColor.class);
        for (DyeColor color : DyeColor.values()) {
            items.put(color, Content.item(color.getName() + "_pencil", properties -> new PencilItem(
                    Content.withDescriptions(properties, "item.govnoshevanie2.pencil.description",
                            "item.govnoshevanie2.pencil.description.2",
                            "item.govnoshevanie2.pencil.description.3",
                            "item.govnoshevanie2.pencil.description.4",
                            "item.govnoshevanie2.pencil.description.5",
                            "item.govnoshevanie2.pencil.description.6",
                            "item.govnoshevanie2.pencil.description.7",
                            "item.govnoshevanie2.pencil.description.8"), color)));
        }
        return Map.copyOf(items);
    }

    static void initialize() {
        UseItemCallback.EVENT.register((player, level, hand) -> useHeldPair(player, hand));
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> player.level().getBlockEntity(hit.getBlockPos()) instanceof net.minecraft.world.level.block.entity.SignBlockEntity
                ? useHeldPair(player, hand, hit) : InteractionResult.PASS);
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (player instanceof ServerPlayer serverPlayer && entity instanceof ItemFrame frame
                    && frame.getItem().getItem() instanceof MapItem) {
                InteractionHand pencilHand = player.getItemInHand(hand).getItem() instanceof PencilItem ? hand
                        : hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
                if (player.getItemInHand(pencilHand).getItem() instanceof PencilItem) {
                    InteractionResult result = useMapFrame(serverPlayer, pencilHand, frame.getItem(), frame.getDirection(),
                            frame.getRotation(), frame.position(), hit == null ? null : hit.getLocation(), player.isShiftKeyDown());
                    return result == null ? InteractionResult.PASS : result;
                }
            }
            return useHeldPair(player, hand);
        });
    }

    @Override public InteractionResult useOn(UseOnContext context) {
        return useHeldPair(context.getPlayer(), context.getHand(), new BlockHitResult(context.getClickLocation(),
                context.getClickedFace(), context.getClickedPos(), false));
    }

    public static InteractionResult useHeldPair(Player player, InteractionHand hand) {
        return useHeldPair(player, hand, null);
    }

    static InteractionResult useHeldPair(Player player, InteractionHand hand, BlockHitResult hit) {
        if (!(player instanceof ServerPlayer serverPlayer) || player.isSpectator()) return InteractionResult.PASS;
        ItemStack held = player.getItemInHand(hand);
        ItemStack other = player.getItemInHand(hand == InteractionHand.MAIN_HAND
                ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
        ItemStack pencil;
        ItemStack target;
        InteractionHand targetHand;
        if (held.getItem() instanceof PencilItem) {
            pencil = held;
            target = other;
            targetHand = hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        } else if (other.getItem() instanceof PencilItem) {
            pencil = other;
            target = held;
            targetHand = hand;
        } else return InteractionResult.PASS;
        if (hand == InteractionHand.MAIN_HAND && player.isShiftKeyDown()
                && held.getItem() instanceof PencilItem && target.getItem() instanceof MapItem) {
            return PencilMarks.removeNearest(serverPlayer, target);
        }
        int color = DyedItemColor.getOrDefault(pencil, ((PencilItem) pencil.getItem()).color.getTextColor()) & 0xFFFFFF;
        if (hit != null && player.level().getBlockEntity(hit.getBlockPos()) instanceof net.minecraft.world.level.block.entity.SignBlockEntity) {
            InteractionResult result = PencilSignLines.color(serverPlayer, hit, color);
            if (!target.isEmpty()) syncPredictedUse(serverPlayer, targetHand, target);
            return result;
        }
        if (target.isEmpty()) return InteractionResult.PASS;
        if (target.has(DataComponents.MAP_ID)) {
            return PencilMarks.mark(serverPlayer, target, markerColor(color), tint(pencil.getHoverName(), color));
        }
        if (target.getItem() instanceof PencilItem) target.set(DataComponents.DYED_COLOR, new DyedItemColor(color));
        Component name = tint(target.getHoverName(), color);
        if (!name.equals(target.get(DataComponents.CUSTOM_NAME))) target.set(DataComponents.CUSTOM_NAME, name);
        player.containerMenu.broadcastChanges();
        syncPredictedUse(serverPlayer, targetHand, target);
        return InteractionResult.SUCCESS;
    }

    /** Shared path for native item frames and the bag's Polymer projection frames. */
    static InteractionResult useMapFrame(ServerPlayer player, InteractionHand hand, ItemStack map,
                                         Direction facing, int rotation, Vec3 framePosition, Vec3 hit,
                                         boolean remove) {
        ItemStack pencil = player.getItemInHand(hand);
        if (!(pencil.getItem() instanceof PencilItem) || !(map.getItem() instanceof MapItem)) return null;
        if (hit == null) return InteractionResult.PASS;
        int[] pixel = mapPixel(facing, rotation, framePosition, hit);
        if (pixel == null) return null;
        return useMapPixel(player, hand, map, pixel[0], pixel[1], remove);
    }

    static InteractionResult useMapPixel(ServerPlayer player, InteractionHand hand, ItemStack map,
                                         int pixelX, int pixelY, boolean remove) {
        if (player.isSpectator()) return InteractionResult.PASS;
        ItemStack pencil = player.getItemInHand(hand);
        if (!(pencil.getItem() instanceof PencilItem) || !(map.getItem() instanceof MapItem)) return null;
        int color = DyedItemColor.getOrDefault(pencil, ((PencilItem) pencil.getItem()).color.getTextColor()) & 0xFFFFFF;
        return remove
                ? PencilMarks.removeNearPixel(player, map, pixelX, pixelY)
                : PencilMarks.markPixel(player, map, markerColor(color), tint(pencil.getHoverName(), color), pixelX, pixelY);
    }

    /** Converts a world-space frame hit to the displayed filled-map pixel. */
    static int[] mapPixel(Direction facing, int rotation, Vec3 center, Vec3 hit) {
        Direction right = facing.getAxis().isVertical() ? Direction.EAST : facing.getCounterClockWise();
        Direction down = facing == Direction.UP ? Direction.SOUTH : facing == Direction.DOWN ? Direction.NORTH : Direction.DOWN;
        Vec3 relative = hit.subtract(center);
        double screenX = (relative.x * right.getStepX() + relative.y * right.getStepY() + relative.z * right.getStepZ() + .5) * 128;
        double screenY = (relative.x * down.getStepX() + relative.y * down.getStepY() + relative.z * down.getStepZ() + .5) * 128;
        double dx = screenX - 64, dy = screenY - 64;
        double angle = (rotation & 3) * Math.PI / 2;
        // ItemFrameRenderer rotates the map image by +Z; invert that transform
        // to map a screen-space hit back to the source map pixel.
        double mapX = 64 + Math.cos(angle) * dx + Math.sin(angle) * dy;
        double mapY = 64 - Math.sin(angle) * dx + Math.cos(angle) * dy;
        if (mapX < 0 || mapX >= 128 || mapY < 0 || mapY >= 128) return null;
        return new int[]{(int) mapX, (int) mapY};
    }

    /** A vanilla client can already have equipped/used the target before our server-only callback. */
    private static void syncPredictedUse(ServerPlayer player, InteractionHand hand, ItemStack target) {
        int handSlot = hand == InteractionHand.MAIN_HAND ? player.getInventory().getSelectedSlot() : Inventory.SLOT_OFFHAND;
        player.connection.send(new ClientboundSetPlayerInventoryPacket(handSlot, target.copy()));
        var equippable = target.get(DataComponents.EQUIPPABLE);
        if (equippable != null && equippable.swappable()) {
            for (var entry : Inventory.EQUIPMENT_SLOT_MAPPING.int2ObjectEntrySet()) {
                if (entry.getValue() == equippable.slot()) {
                    player.connection.send(new ClientboundSetPlayerInventoryPacket(entry.getIntKey(),
                            player.getItemBySlot(equippable.slot()).copy()));
                    break;
                }
            }
        }
        if (target.getUseDuration(player) > 0 || player.isUsingItem()) {
            player.stopUsingItem();
            var flags = LivingItemUseAccess.govnoshevanie2$itemUseFlags();
            player.connection.send(new ClientboundSetEntityDataPacket(player.getId(), java.util.List.of(
                    SynchedEntityData.DataValue.create(flags, player.getEntityData().get(flags)))));
        }
    }

    static MutableComponent tint(Component name, int color) {
        MutableComponent tinted = name.plainCopy().setStyle(name.getStyle().withColor(color).withItalic(false));
        for (Component sibling : name.getSiblings()) tinted.append(tint(sibling, color));
        return tinted;
    }

    /** Vanilla has sixteen banner sprites; labels and pencil pixels retain the exact RGB. */
    static DyeColor markerColor(int rgb) {
        DyeColor nearest = DyeColor.WHITE;
        int best = Integer.MAX_VALUE;
        for (DyeColor candidate : DyeColor.values()) {
            int value = candidate.getTextColor();
            int red = (rgb >> 16 & 255) - (value >> 16 & 255);
            int green = (rgb >> 8 & 255) - (value >> 8 & 255);
            int blue = (rgb & 255) - (value & 255);
            int distance = red * red + green * green + blue * blue;
            if (distance < best) { best = distance; nearest = candidate; }
        }
        return nearest;
    }
}
