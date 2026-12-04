package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.UseCooldown;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import java.util.Optional;

public final class GoodwillScepterItem extends SimplePolymerItem {
    public GoodwillScepterItem(Properties properties) {
        super(properties.component(DataComponents.USE_COOLDOWN,
                new UseCooldown(.5F, Optional.of(Govnoshevanie2.id("goodwill_scepter")))), Items.BLAZE_ROD, true);
    }
    @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
        return WeakPoints.use(player, hand);
    }
    @Override public InteractionResult useOn(UseOnContext context) {
        return WeakPoints.use(context.getPlayer(), context.getHand());
    }
}
