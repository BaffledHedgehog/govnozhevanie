package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ProcessingClock;
import dev.govnoshevanie2.ElapsedMachine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CampfireCookingRecipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CampfireBlockEntity.class)
public abstract class CampfireClockMixin implements ElapsedMachine {
    @Unique private static final String GOVNOSHEVANIE2_CLOCK_KEY = "govnoshevanie2_last_processed_game_time";

    @Shadow @Final private NonNullList<ItemStack> items;
    @Shadow @Final private int[] cookingProgress;
    @Shadow @Final private int[] cookingTime;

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

    @Inject(method = "cookTick", at = @At("HEAD"))
    private static void govnoshevanie2$catchUpCooking(ServerLevel level, BlockPos pos, BlockState state,
            CampfireBlockEntity campfire,
            RecipeManager.CachedCheck<SingleRecipeInput, CampfireCookingRecipe> quickCheck, CallbackInfo ci) {
        CampfireClockMixin clock = (CampfireClockMixin)(Object)campfire;
        long now = level.getGameTime();
        long missing = ProcessingClock.elapsed(now, clock.govnoshevanie2$lastProcessedGameTime);
        clock.govnoshevanie2$lastProcessedGameTime = now;
        if (missing > 0) {
            clock.govnoshevanie2$catchingUp = true;
            try { clock.govnoshevanie2$cookMissingTicks(level, pos, state, missing, quickCheck); }
            finally { clock.govnoshevanie2$catchingUp = false; }
        }
    }

    @Inject(method = "cooldownTick", at = @At("HEAD"))
    private static void govnoshevanie2$catchUpCooling(Level level, BlockPos pos, BlockState state,
            CampfireBlockEntity campfire, CallbackInfo ci) {
        CampfireClockMixin clock = (CampfireClockMixin)(Object)campfire;
        long now = level.getGameTime();
        long missing = ProcessingClock.elapsed(now, clock.govnoshevanie2$lastProcessedGameTime);
        clock.govnoshevanie2$lastProcessedGameTime = now;
        if (missing > 0) {
            clock.govnoshevanie2$catchingUp = true;
            try { clock.govnoshevanie2$coolMissingTicks(level, campfire, missing); }
            finally { clock.govnoshevanie2$catchingUp = false; }
        }
    }

    @Override
    public void catchUpBeforeInteraction() {
        if (govnoshevanie2$catchingUp) return;
        CampfireBlockEntity campfire = (CampfireBlockEntity)(Object)this;
        if (!(campfire.getLevel() instanceof ServerLevel level)) return;
        if (!level.getServer().isSameThread()) return;

        long now = level.getGameTime();
        long previous = govnoshevanie2$lastProcessedGameTime;
        long next = Math.max(previous, now - 1);
        long missing = ProcessingClock.elapsed(now, previous);
        govnoshevanie2$lastProcessedGameTime = next;
        if (previous < 0 || missing > 0) campfire.setChanged();
        if (missing <= 0) return;

        govnoshevanie2$catchingUp = true;
        try {
            BlockPos pos = campfire.getBlockPos();
            BlockState state = campfire.getBlockState();
            if (state.hasProperty(CampfireBlock.LIT) && state.getValue(CampfireBlock.LIT)) {
                var quickCheck = RecipeManager.createCheck(RecipeType.CAMPFIRE_COOKING);
                govnoshevanie2$cookMissingTicks(level, pos, state, missing, quickCheck);
            } else {
                govnoshevanie2$coolMissingTicks(level, campfire, missing);
            }
        } finally {
            govnoshevanie2$catchingUp = false;
        }
    }

    @Inject(method = "placeFood", at = @At("HEAD"))
    private void govnoshevanie2$beforeFoodPlacement(ServerLevel level, LivingEntity placer,
            ItemStack food, CallbackInfoReturnable<Boolean> cir) {
        catchUpBeforeInteraction();
    }

    @Inject(method = "clearContent", at = @At("HEAD"))
    private void govnoshevanie2$beforeClearContent(CallbackInfo ci) {
        catchUpBeforeInteraction();
    }

    @Unique
    private void govnoshevanie2$cookMissingTicks(ServerLevel level, BlockPos pos, BlockState state, long ticks,
            RecipeManager.CachedCheck<SingleRecipeInput, CampfireCookingRecipe> quickCheck) {
        boolean changed = false;
        for (int slot = 0; slot < items.size(); slot++) {
            ItemStack inputStack = items.get(slot);
            if (inputStack.isEmpty()) continue;

            int initialProgress = cookingProgress[slot];
            long untilDone = Math.max(1L, (long)cookingTime[slot] - cookingProgress[slot]);
            boolean completes = ticks >= untilDone;
            long advance = completes ? untilDone : ticks;
            cookingProgress[slot] = initialProgress + (int)advance;
            changed = true;
            if (!completes) continue;

            SingleRecipeInput input = new SingleRecipeInput(inputStack);
            ItemStack result = quickCheck.getRecipeFor(input, level)
                    .map(recipe -> recipe.value().assemble(input))
                    .orElse(inputStack);
            if (!result.isItemEnabled(level.enabledFeatures())) {
                // Native cookTick keeps incrementing a disabled output's slot every tick.
                cookingProgress[slot] = initialProgress + (int)ticks;
                continue;
            }

            Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), result);
            items.set(slot, ItemStack.EMPTY);
            level.sendBlockUpdated(pos, state, state, 3);
            level.gameEvent(GameEvent.BLOCK_CHANGE, pos, GameEvent.Context.of(state));
        }
        if (changed) ((CampfireBlockEntity)(Object)this).setChanged();
    }

    @Unique
    private void govnoshevanie2$coolMissingTicks(Level level, CampfireBlockEntity campfire, long ticks) {
        boolean changed = false;
        for (int slot = 0; slot < cookingProgress.length; slot++) {
            int progress = cookingProgress[slot];
            if (progress <= 0) continue;
            long cooled = ticks >= ((long)progress + 1L) / 2L ? 0L : progress - 2L * ticks;
            cookingProgress[slot] = (int)Math.min(cookingTime[slot], cooled);
            changed = true;
        }
        if (changed) campfire.setChanged();
    }
}
