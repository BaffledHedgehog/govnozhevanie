package dev.govnoshevanie2.mixin.async;

import dev.govnoshevanie2.async.AsyncStructureSearch;
import dev.govnoshevanie2.async.Locating;
import dev.govnoshevanie2.async.MapLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.saveddata.maps.MapDecorationType;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.ExplorationMapFunction;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The exploration_map loot function. In 26.x it fills chest treasure maps and the maps that cartographers and
 * wandering traders sell. The map is handed out at once and filled when the search ends.
 */
@Mixin(ExplorationMapFunction.class)
public abstract class ExplorationMapFunctionMixin {
	@Shadow @Final private HolderSet<Structure> destination;
	@Shadow @Final private Holder<MapDecorationType> mapDecoration;
	@Shadow @Final private byte zoom;
	@Shadow @Final private int searchRadius;
	@Shadow @Final private boolean skipKnownStructures;

	@Inject(
		method = "run",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/server/level/ServerLevel;findNearestMapStructure(Lnet/minecraft/core/HolderSet;Lnet/minecraft/core/BlockPos;IZ)Lnet/minecraft/core/BlockPos;"
		),
		cancellable = true
	)
	private void gv2async$runAsync(ItemStack itemStack, LootContext context, CallbackInfoReturnable<ItemStack> cir) {
		Entity entity = context.getOptional(LootContextParams.THIS_ENTITY);
		boolean trade = entity instanceof AbstractVillager;
		if (trade ? !AsyncStructureSearch.config().merchantExplorationMaps : !AsyncStructureSearch.config().chestExplorationMaps) return;
		Vec3 origin = context.getOptional(LootContextParams.ORIGIN);
		if (origin == null) return;
		ServerLevel level = context.getLevel();
		if (!Locating.structuresEnabled(level)) return;
		ItemStack pending = MapLogic.startAsync(
			level, itemStack, destination, BlockPos.containing(origin), searchRadius, skipKnownStructures, zoom,
			mapDecoration, trade ? entity : null
		);
		cir.setReturnValue(pending == null ? itemStack : pending);
	}
}
