package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/** A continuously edible chocolate carrier that never consumes its stack. */
public final class BedrockChocolateItem extends SimplePolymerItem {
    private static final int EAT_INTERVAL_TICKS = 80;

    public BedrockChocolateItem(Properties properties) {
        super(properties.component(net.minecraft.core.component.DataComponents.CONSUMABLE,
                net.minecraft.world.item.component.Consumable.builder().consumeSeconds(Integer.MAX_VALUE / 20.0f)
                        .animation(ItemUseAnimation.EAT)
                        .sound(net.minecraft.core.Holder.direct(net.minecraft.sounds.SoundEvents.EMPTY))
                        .hasConsumeParticles(false).build()), Items.COOKED_BEEF, true);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        return ItemUtils.startUsingInstantly(level, player, hand);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return Integer.MAX_VALUE;
    }

    @Override
    public ItemUseAnimation getUseAnimation(ItemStack stack) {
        return ItemUseAnimation.EAT;
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remaining) {
        if (level.isClientSide() || !(entity instanceof Player player)) return;
        int elapsed = getUseDuration(stack, entity) - remaining;
        if (elapsed > 0 && elapsed % EAT_INTERVAL_TICKS == 0) {
            player.getFoodData().eat(1, 0.5F);
        }
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        return stack;
    }
}
