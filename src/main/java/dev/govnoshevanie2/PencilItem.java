package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;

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
                            "item.govnoshevanie2.pencil.description.4"), color)));
        }
        return Map.copyOf(items);
    }

    static void initialize() {
        // Intercept before the other hand can eat/place/use its target, or a block can open a menu.
        UseItemCallback.EVENT.register((player, level, hand) -> useHeldPair(player, hand));
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> useHeldPair(player, hand));
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> useHeldPair(player, hand));
    }

    public static InteractionResult useHeldPair(Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer serverPlayer) || player.isSpectator()) return InteractionResult.PASS;
        ItemStack held = player.getItemInHand(hand);
        ItemStack other = player.getItemInHand(hand == InteractionHand.MAIN_HAND
                ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
        if (held.isEmpty() || other.isEmpty()) return InteractionResult.PASS;
        ItemStack pencil;
        ItemStack target;
        if (held.getItem() instanceof PencilItem) {
            pencil = held;
            target = other;
        } else if (other.getItem() instanceof PencilItem) {
            pencil = other;
            target = held;
        } else return InteractionResult.PASS;
        int color = DyedItemColor.getOrDefault(pencil, ((PencilItem) pencil.getItem()).color.getTextColor()) & 0xFFFFFF;
        if (target.has(DataComponents.MAP_ID)) {
            return PencilMarks.mark(serverPlayer, target, markerColor(color), tint(pencil.getHoverName(), color));
        }
        if (target.getItem() instanceof PencilItem) target.set(DataComponents.DYED_COLOR, new DyedItemColor(color));
        Component name = tint(target.getHoverName(), color);
        if (!name.equals(target.get(DataComponents.CUSTOM_NAME))) target.set(DataComponents.CUSTOM_NAME, name);
        player.containerMenu.broadcastChanges();
        return InteractionResult.SUCCESS;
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
