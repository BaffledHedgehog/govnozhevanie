package dev.govnoshevanie2;
import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
public final class ResonatorItem extends SimplePolymerItem {
    public ResonatorItem(Properties properties){super(properties.component(net.minecraft.core.component.DataComponents.USE_COOLDOWN,
            new net.minecraft.world.item.component.UseCooldown(5,java.util.Optional.of(Govnoshevanie2.id("resonator")))),Items.AMETHYST_SHARD,true);}
    @Override public InteractionResult use(Level level,Player player,InteractionHand hand){return Resonance.use(player,hand);}
    @Override public InteractionResult useOn(UseOnContext context){return Resonance.use(context.getPlayer(),context.getHand());}
}
