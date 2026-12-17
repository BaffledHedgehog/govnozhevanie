package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ArtifactSmelting;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import java.util.UUID;

@Mixin(AbstractFurnaceBlockEntity.class)
abstract class ArtifactSmeltingMixin implements ArtifactSmelting.Access {
    @Shadow protected NonNullList<ItemStack> items;
    @Shadow private int cookingTotalTime;
    @Shadow private int cookingTimer;
    @Shadow @Final private RecipeManager.CachedCheck<SingleRecipeInput,? extends AbstractCookingRecipe> quickCheck;
    @Shadow private static native int getTotalCookTime(ServerLevel level,AbstractFurnaceBlockEntity furnace);
    @Unique private UUID gv2$owner;
    @Unique private double gv2$outputCredit,gv2$experienceCredit,gv2$lastSpeed=-1;
    @Override public UUID gv2$smeltingOwner(){return gv2$owner;}
    @Override public void gv2$bindSmelting(UUID owner){gv2$owner=owner;((AbstractFurnaceBlockEntity)(Object)this).setChanged();}
    @Override public double gv2$pendingSmeltingExperience(){return gv2$experienceCredit;}
    @Override public void gv2$refreshSmeltingSpeed(){
        var furnace=(AbstractFurnaceBlockEntity)(Object)this;
        double speed=ArtifactSmelting.ratings(furnace).speed();
        if(speed==gv2$lastSpeed)return;gv2$lastSpeed=speed;
        if(furnace.getLevel() instanceof ServerLevel level){
            int previousTotal=cookingTotalTime;
            int nextTotal=getTotalCookTime(level,furnace);
            // Match the native fuel-speed transition used by FurnaceClockMixin.
            if(previousTotal>0&&cookingTimer<previousTotal){
                float fraction=(float)cookingTimer/(float)previousTotal;
                cookingTimer=(int)Math.ceil(fraction*nextTotal);
            }
            cookingTotalTime=nextTotal;
            furnace.setChanged();
        }
    }
    @Inject(method="loadAdditional",at=@At("TAIL"))
    private void gv2$load(ValueInput input,CallbackInfo callback){
        gv2$owner=input.read("gv2_smelting_owner",net.minecraft.core.UUIDUtil.CODEC).orElse(null);
        gv2$outputCredit=Math.clamp(input.getDoubleOr("gv2_smelting_output_credit",0),0,Math.nextDown(1d));
        gv2$experienceCredit=Math.max(0,input.getDoubleOr("gv2_smelting_experience",0));
    }
    @Inject(method="saveAdditional",at=@At("TAIL"))
    private void gv2$save(ValueOutput output,CallbackInfo callback){
        if(gv2$owner!=null)output.store("gv2_smelting_owner",net.minecraft.core.UUIDUtil.CODEC,gv2$owner);
        output.putDouble("gv2_smelting_output_credit",gv2$outputCredit);output.putDouble("gv2_smelting_experience",gv2$experienceCredit);
    }
    @WrapMethod(method="serverTick")
    private static void gv2$tick(ServerLevel level,BlockPos pos,BlockState state,AbstractFurnaceBlockEntity furnace,Operation<Void> original){
        ((ArtifactSmelting.Access)furnace).gv2$refreshSmeltingSpeed();
        ArtifactSmelting.withFurnace(furnace,()->original.call(level,pos,state,furnace));
    }
    @Inject(method="getTotalCookTime(Lnet/minecraft/world/item/crafting/RecipeHolder;Lnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;)I",at=@At("RETURN"),cancellable=true)
    private static void gv2$speed(RecipeHolder<? extends AbstractCookingRecipe> recipe,AbstractFurnaceBlockEntity furnace,CallbackInfoReturnable<Integer> callback){callback.setReturnValue(ArtifactSmelting.cookTime(furnace,callback.getReturnValue()));}
    @WrapMethod(method="burn")
    private static void gv2$burn(NonNullList<ItemStack> items,ItemStack input,ItemStack result,Operation<Void> original){
        var furnace=ArtifactSmelting.current();float experience=0;
        if(furnace!=null&&furnace.getLevel() instanceof ServerLevel level){
            var access=(ArtifactSmeltingMixin)(Object)furnace;
            experience=access.quickCheck.getRecipeFor(new SingleRecipeInput(input.copyWithCount(1)),level).map(recipe->recipe.value().experience()).orElse(0f);
        }
        original.call(items,input,result);
        if(furnace!=null)((ArtifactSmelting.Access)furnace).gv2$smeltingBurn(result,experience);
    }
    @Override public void gv2$smeltingBurn(ItemStack result,float experience){
        var furnace=(AbstractFurnaceBlockEntity)(Object)this;var ratings=ArtifactSmelting.ratings(furnace);var output=items.get(2);
        if(ItemStack.isSameItemSameComponents(result,output)){
            double earned=gv2$outputCredit+Math.max(0,ratings.output())*result.getCount();
            int room=Math.max(0,Math.min(furnace.getMaxStackSize(),output.getMaxStackSize())-output.getCount());
            int extra=(int)Math.min(room,Math.floor(earned));
            if(extra>0)output.grow(extra);
            // Whole bonuses that do not fit are discarded; no hidden duplicating output queue.
            gv2$outputCredit=Double.isFinite(earned)?earned-Math.floor(earned):0;
        }
        gv2$experienceCredit=Math.min(Double.MAX_VALUE,gv2$experienceCredit+Math.max(0,experience)*Math.max(0,ratings.experience()));
        furnace.setChanged();
    }
    @Inject(method="getRecipesToAwardAndPopExperience",at=@At("RETURN"))
    private void gv2$experience(ServerLevel level,net.minecraft.world.phys.Vec3 pos,CallbackInfoReturnable<?> callback){
        // One native orb per claim, even at very large ratings: no unbounded orb loop.
        int paid=(int)Math.min(Integer.MAX_VALUE,Math.floor(gv2$experienceCredit));
        if(paid>0){gv2$experienceCredit-=paid;level.addFreshEntity(new net.minecraft.world.entity.ExperienceOrb(level,pos.x,pos.y,pos.z,paid));((AbstractFurnaceBlockEntity)(Object)this).setChanged();}
    }
}
