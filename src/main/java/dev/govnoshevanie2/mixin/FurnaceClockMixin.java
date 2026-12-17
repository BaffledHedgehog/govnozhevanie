package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ProcessingClock;
import dev.govnoshevanie2.ElapsedMachine;
import dev.govnoshevanie2.MachineInventory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;

@Mixin(AbstractFurnaceBlockEntity.class)
public abstract class FurnaceClockMixin implements ElapsedMachine, MachineInventory.Input {
    @Unique private static final String GOVNOSHEVANIE2_CLOCK_KEY = "govnoshevanie2_last_processed_game_time";

    @Shadow protected NonNullList<ItemStack> items;
    @Shadow @Final private Reference2IntOpenHashMap<ResourceKey<Recipe<?>>> recipesUsed;
    @Shadow @Final private RecipeManager.CachedCheck<SingleRecipeInput, ? extends AbstractCookingRecipe> quickCheck;
    @Shadow private int litTimeRemaining;
    @Shadow private int litTotalTime;
    @Shadow private int cookingTimer;
    @Shadow private int cookingTotalTime;
    @Shadow private float speedMultiplier;

    @Shadow protected abstract int getBurnDuration(ServerLevel level, ItemStack fuel);
    @Shadow protected abstract float getSpeedMultiplier(ServerLevel level, ItemStack fuel);
    @Shadow private static native void consumeFuel(ServerLevel level, BlockPos pos, NonNullList<ItemStack> items, ItemStack fuel);
    @Shadow private static native boolean canBurn(NonNullList<ItemStack> items, int maxStackSize, ItemStack result);
    @Shadow private static native void burn(NonNullList<ItemStack> items, ItemStack input, ItemStack result);
    @Shadow private static native int getTotalCookTime(ServerLevel level, AbstractFurnaceBlockEntity furnace);
    @Shadow private static native int getTotalCookTime(RecipeHolder<? extends AbstractCookingRecipe> recipe, AbstractFurnaceBlockEntity furnace);
    @Shadow public abstract void setRecipeUsed(RecipeHolder<?> recipe);

    @Unique private long govnoshevanie2$lastProcessedGameTime = -1;
    @Unique private boolean govnoshevanie2$catchingUp;

    @Override public int machineInputSlot(ItemStack stack) {
        // Use the same fuel component as vanilla, and the furnace's own cached recipe type/check.
        if (stack.has(DataComponents.COOKING_FUEL)) return 1;
        var furnace = (AbstractFurnaceBlockEntity) (Object) this;
        if (!(furnace.getLevel() instanceof ServerLevel level)) return -1;
        return quickCheck.getRecipeFor(new SingleRecipeInput(stack), level).isPresent() ? 0 : -1;
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"))
    private void govnoshevanie2$loadClock(ValueInput input, CallbackInfo ci) {
        govnoshevanie2$lastProcessedGameTime = input.getLongOr(GOVNOSHEVANIE2_CLOCK_KEY, -1L);
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"))
    private void govnoshevanie2$saveClock(ValueOutput output, CallbackInfo ci) {
        output.putLong(GOVNOSHEVANIE2_CLOCK_KEY, govnoshevanie2$lastProcessedGameTime);
    }

    @Inject(method = "getRecipesToAwardAndPopExperience", at = @At("RETURN"))
    private void govnoshevanie2$consumePoppedRecipeExperience(ServerLevel level, Vec3 pos,
                                                               CallbackInfoReturnable<?> cir) {
        if (recipesUsed.isEmpty()) return;
        recipesUsed.clear();
        ((AbstractFurnaceBlockEntity)(Object)this).setChanged();
    }

    @Inject(method = "serverTick", at = @At("HEAD"))
    private static void govnoshevanie2$catchUp(ServerLevel level, BlockPos pos, BlockState state,
                                                AbstractFurnaceBlockEntity furnace, CallbackInfo ci) {
        FurnaceClockMixin clock = (FurnaceClockMixin)(Object)furnace;
        long now = level.getGameTime();
        long missing = ProcessingClock.elapsed(now, clock.govnoshevanie2$lastProcessedGameTime);
        clock.govnoshevanie2$lastProcessedGameTime = now;
        if (missing > 0) {
            clock.govnoshevanie2$catchingUp = true;
            try { clock.govnoshevanie2$processMissingTicks(level, pos, furnace, missing); }
            finally { clock.govnoshevanie2$catchingUp = false; }
        }
    }

    @Inject(method = "setItem", at = @At("HEAD"))
    private void govnoshevanie2$beforeSetItem(int slot, ItemStack stack, CallbackInfo ci) {
        catchUpBeforeInteraction();
    }

    @Override
    public void catchUpBeforeInteraction() {
        if (govnoshevanie2$catchingUp) return;
        AbstractFurnaceBlockEntity furnace = (AbstractFurnaceBlockEntity)(Object)this;
        if (!(furnace.getLevel() instanceof ServerLevel level)) return;
        if (!level.getServer().isSameThread()) return;

        long now = level.getGameTime();
        long previous = govnoshevanie2$lastProcessedGameTime;
        long next = Math.max(previous, now - 1);
        long missing = ProcessingClock.elapsed(now, previous);
        govnoshevanie2$lastProcessedGameTime = next;
        if (previous < 0 || missing > 0) furnace.setChanged();
        if (missing <= 0) return;

        govnoshevanie2$catchingUp = true;
        try { ((dev.govnoshevanie2.ArtifactSmelting.Access)furnace).gv2$refreshSmeltingSpeed(); dev.govnoshevanie2.ArtifactSmelting.withFurnace(furnace,()->govnoshevanie2$processMissingTicks(level, furnace.getBlockPos(), furnace, missing)); }
        finally { govnoshevanie2$catchingUp = false; }
    }

    @Unique
    private void govnoshevanie2$processMissingTicks(ServerLevel level, BlockPos pos,
                                                     AbstractFurnaceBlockEntity furnace, long ticks) {
        long remaining = ticks;
        while (remaining > 0) {
            ItemStack input = items.get(0);
            ItemStack fuel = items.get(1);

            if (litTimeRemaining <= 1 && (input.isEmpty() || fuel.isEmpty())) {
                int drain = (int)Math.min(remaining, Math.max(0, litTimeRemaining));
                litTimeRemaining -= drain;
                cookingTimer = ProcessingClock.coolProgress(remaining, cookingTimer, cookingTotalTime);
                remaining = 0;
                break;
            }

            SingleRecipeInput recipeInput = new SingleRecipeInput(input);
            RecipeHolder<? extends AbstractCookingRecipe> recipe = quickCheck.getRecipeFor(recipeInput, level).orElse(null);
            ItemStack result = recipe == null ? ItemStack.EMPTY : recipe.value().assemble(recipeInput);

            if (recipe == null || result.isEmpty() || !canBurn(items, furnace.getMaxStackSize(), result)) {
                cookingTimer = 0;
                int drain = (int)Math.min(remaining, Math.max(0, litTimeRemaining));
                litTimeRemaining -= drain;
                remaining -= drain;
                break;
            }

            if (litTimeRemaining <= 1) {
                if (litTimeRemaining > 0) litTimeRemaining--;
                int duration = getBurnDuration(level, fuel);
                litTimeRemaining = duration;
                litTotalTime = duration;
                speedMultiplier = getSpeedMultiplier(level, fuel);
                if (cookingTotalTime > 0 && cookingTimer < cookingTotalTime) {
                    float fraction = (float)cookingTimer / (float)cookingTotalTime;
                    cookingTotalTime = getTotalCookTime(recipe, furnace);
                    cookingTimer = (int)Math.ceil(fraction * cookingTotalTime);
                }
                if (cookingTotalTime <= 0) cookingTotalTime = getTotalCookTime(level, furnace);
                if (duration > 0) {
                    consumeFuel(level, pos, items, fuel);
                    cookingTimer++;
                    remaining--;
                    if (cookingTimer >= cookingTotalTime) {
                        cookingTimer = 0;
                        cookingTotalTime = getTotalCookTime(recipe, furnace);
                        burn(items, input, result);
                        setRecipeUsed(recipe);
                    }
                } else {
                    cookingTimer = 0;
                    break;
                }
            }

            if (remaining <= 0) break;
            if (litTimeRemaining <= 1) continue;
            if (cookingTotalTime <= 0) cookingTotalTime = getTotalCookTime(level, furnace);
            long step = ProcessingClock.furnaceActiveTicks(remaining, litTimeRemaining, cookingTimer, cookingTotalTime);
            cookingTimer += (int)step;
            litTimeRemaining -= (int)step;
            remaining -= step;

            if (cookingTimer >= cookingTotalTime) {
                cookingTimer = 0;
                cookingTotalTime = getTotalCookTime(recipe, furnace);
                burn(items, input, result);
                setRecipeUsed(recipe);
            }
        }

        BlockState current = level.getBlockState(pos);
        if (current.hasProperty(AbstractFurnaceBlock.LIT)) {
            boolean lit = litTimeRemaining > 0;
            if (current.getValue(AbstractFurnaceBlock.LIT) != lit) {
                level.setBlockAndUpdate(pos, current.setValue(AbstractFurnaceBlock.LIT, lit));
            }
        }
        furnace.setChanged();
    }
}
