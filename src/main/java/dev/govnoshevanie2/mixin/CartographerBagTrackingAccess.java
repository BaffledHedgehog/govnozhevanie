package dev.govnoshevanie2.mixin;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;
import java.util.Map;

/** Release only temporary background drawing trackers, leaving native viewers intact. */
@Mixin(MapItemSavedData.class)
public interface CartographerBagTrackingAccess {
    @Accessor("carriedByPlayers") Map<Player, MapItemSavedData.HoldingPlayer> gv2$mapPlayers();
    @Accessor("carriedBy") List<MapItemSavedData.HoldingPlayer> gv2$mapHolders();
}
