package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.component.UseCooldown;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import java.util.Optional;

public final class RoninKatanaItem extends SimplePolymerItem {
    RoninKatanaItem(Properties properties) {
        super(Content.withDescriptions(properties.sword(ToolMaterial.NETHERITE,
                        9 - ToolMaterial.NETHERITE.attackDamageBonus(), -2.2F).fireResistant()
                .component(DataComponents.USE_COOLDOWN, new UseCooldown(8, Optional.of(Govnoshevanie2.id("ronin_katana")))),
                "item.govnoshevanie2.ronin_katana.description", "item.govnoshevanie2.ronin_katana.description.2",
                "item.govnoshevanie2.ronin_katana.description.3"), Items.NETHERITE_SWORD, true);
    }
    @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
        return KatanaDash.use(player, hand);
    }
    @Override public InteractionResult useOn(UseOnContext context) {
        return KatanaDash.use(context.getPlayer(), context.getHand());
    }
}
