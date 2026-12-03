package dev.govnoshevanie2.mixin;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.item.trading.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
@Mixin(AbstractVillager.class)
public interface EngineerTradeAccess {
    @Invoker("addOffersFromTradeSet") void gv2$addTradeSet(ServerLevel level,MerchantOffers offers,ResourceKey<TradeSet> key);
}
