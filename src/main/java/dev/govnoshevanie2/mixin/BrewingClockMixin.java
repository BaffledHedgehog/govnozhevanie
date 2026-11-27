package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ProcessingClock;
import dev.govnoshevanie2.ElapsedMachine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.component.BrewingFuel;
import net.minecraft.world.item.crafting.BrewingInput;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BrewingStandBlockEntity.class)
public abstract class BrewingClockMixin implements ElapsedMachine {
    @Unique private static final String GOVNOSHEVANIE2_CLOCK_KEY = "govnoshevanie2_last_processed_game_time";

    @Shadow private NonNullList<ItemStack> items;
    @Shadow @Final private RecipeManager.CachedCheck<BrewingInput, net.minecraft.world.item.crafting.BrewingRecipe> quickCheck;
    @Shadow private int brewTime;
    @Shadow private int totalBrewTime;
    @Shadow private int fuel;
    @Shadow private int totalFuel;
    @Shadow private float speedMultiplier;
    @Shadow private net.minecraft.world.item.Item ingredient;

    @Shadow protected abstract int getUses(ServerLevel level, BrewingFuel fuel);
    @Shadow protected abstract float getSpeedMultiplier(ServerLevel level, BrewingFuel fuel);
    @Shadow private static native boolean isBrewable(ServerLevel level, BrewingStandBlockEntity stand);
    @Shadow private static native void doBrew(ServerLevel level, BlockPos pos, BrewingStandBlockEntity stand);

    @Unique private long govnoshevanie2$lastProcessedGameTime = -1;
    @Unique private boolean govnoshevanie2$catchingUp;

    @Inject(method = "loadAdditional", at = @At("TAIL"))
    private void govnoshevanie2$loadClock(ValueInput input, CallbackInfo ci) {
        govnoshevanie2$lastProcessedGameTime = input.getLongOr(GOVNOSHEVANIE2_CLOCK_KEY, -1L);
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"))
    private void govnoshevanie2$saveClock(ValueOutput output, CallbackInfo ci) {
        output.putLong(GOVNOSHEVANIE2_CLOCK_KEY, govnoshevanie2$lastProcessedGameTime);
    }

    @Inject(method = "serverTick", at = @At("HEAD"))
    private static void govnoshevanie2$catchUp(ServerLevel level, BlockPos pos, BlockState state,
                                                BrewingStandBlockEntity stand, CallbackInfo ci) {
        BrewingClockMixin clock = (BrewingClockMixin)(Object)stand;
        long now = level.getGameTime();
        long missing = ProcessingClock.elapsed(now, clock.govnoshevanie2$lastProcessedGameTime);
        clock.govnoshevanie2$lastProcessedGameTime = now;
        if (missing > 0) {
            clock.govnoshevanie2$catchingUp = true;
            try { clock.govnoshevanie2$processMissingTicks(level, pos, state, stand, missing); }
            finally { clock.govnoshevanie2$catchingUp = false; }
        }
    }

    @Override
    public void catchUpBeforeInteraction() {
        if (govnoshevanie2$catchingUp) return;
        BrewingStandBlockEntity stand = (BrewingStandBlockEntity)(Object)this;
        if (!(stand.getLevel() instanceof ServerLevel level)) return;
        if (!level.getServer().isSameThread()) return;

        long now = level.getGameTime();
        long previous = govnoshevanie2$lastProcessedGameTime;
        long next = Math.max(previous, now - 1);
        long missing = ProcessingClock.elapsed(now, previous);
        govnoshevanie2$lastProcessedGameTime = next;
        if (previous < 0 || missing > 0) stand.setChanged();
        if (missing <= 0) return;

        govnoshevanie2$catchingUp = true;
        try { govnoshevanie2$processMissingTicks(level, stand.getBlockPos(), stand.getBlockState(), stand, missing); }
        finally { govnoshevanie2$catchingUp = false; }
    }

    @Unique
    private void govnoshevanie2$processMissingTicks(ServerLevel level, BlockPos pos, BlockState state,
                                                     BrewingStandBlockEntity stand, long ticks) {
        long remaining = ticks;
        while (remaining > 0) {
            govnoshevanie2$consumeBrewingFuelIfNeeded(level, pos, state);
            boolean brewable = isBrewable(level, stand);
            if (brewTime > 0) {
                if (!brewable || !items.get(3).is(ingredient)) {
                    brewTime = 0;
                    remaining--;
                    continue;
                }
                long advance = Math.min(remaining, (long)brewTime);
                brewTime -= (int)advance;
                remaining -= advance;
                if (brewTime == 0) {
                    if (brewable) doBrew(level, pos, stand);
                }
                continue;
            }

            if (!brewable) {
                if (fuel > 0 || items.get(4).get(DataComponents.BREWING_FUEL) == null) break;
                remaining--;
                continue;
            }
            // With no active brew, every simulated tick may consume one fuel item and may start
            // a batch, but that batch begins counting down on the following tick.
            remaining--;
            if (brewable && fuel > 0) {
                float speed = speedMultiplier > 0.0F ? speedMultiplier : 1.0F;
                fuel--;
                brewTime = (int)Math.ceil(400.0D / speed);
                totalBrewTime = brewTime;
                ingredient = items.get(3).getItem();
            } else if (fuel <= 0 && items.get(4).get(DataComponents.BREWING_FUEL) == null) {
                break;
            }
        }
        stand.setChanged();
    }

    @Unique
    private void govnoshevanie2$consumeBrewingFuelIfNeeded(ServerLevel level, BlockPos pos, BlockState state) {
        ItemStack fuelStack = items.get(4);
        BrewingFuel brewingFuel = fuelStack.get(DataComponents.BREWING_FUEL);
        if (fuel > 0 || brewingFuel == null) return;

        fuel = getUses(level, brewingFuel);
        totalFuel = fuel;
        speedMultiplier = getSpeedMultiplier(level, brewingFuel);
        ItemStackTemplate remainderTemplate = fuelStack.getItem().getCraftingRemainder();
        fuelStack.shrink(1);
        ItemStack replacement = fuelStack;
        if (remainderTemplate != null) {
            if (fuelStack.isEmpty()) replacement = remainderTemplate.create();
            else Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), remainderTemplate.create());
        }
        items.set(4, replacement);
    }
}
