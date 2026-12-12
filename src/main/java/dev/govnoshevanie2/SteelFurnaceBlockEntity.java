package dev.govnoshevanie2;

import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.*;
import java.util.*;

/** Shared input inventory and continuous paid-world-time production for all factories. */
public final class SteelFurnaceBlockEntity extends BaseContainerBlockEntity implements WorldlyContainer, MachineInventory.Input {
    public static final int ENERGY = 200, DURATION = 200;
    static final int SOUND_PERIOD = 112;
    private NonNullList<ItemStack> items;
    private final String machine;
    private final int[] slots;
    private final int[] claimed, allocation;
    private List<FactoryRecipes.Recipe> recipes = List.of();
    private long[] started = new long[0], paid = new long[0];
    private boolean[] planned = new boolean[0];
    private int revision = -1;
    private long planTick = -1;
    private long resultSoundTick = Long.MIN_VALUE;
    private final Map<String, long[]> saved = new HashMap<>();
    private FactoryStructure structure;
    boolean structureWasComplete;
    public SteelFurnaceBlockEntity(BlockPos pos, BlockState state) {
        super(Content.STEEL_FURNACE_ENTITY, pos, state);
        machine = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        int size = machine.equals("microprocessor_factory") ? 10 : 2;
        items = NonNullList.withSize(size, ItemStack.EMPTY);
        slots = new int[size]; for (int i=0;i<size;i++) slots[i]=i;
        claimed = new int[size]; allocation = new int[size];
    }
    @Override protected Component getDefaultName() { return getBlockState().getBlock().getName(); }
    @Override protected NonNullList<ItemStack> getItems() { return items; }
    @Override protected void setItems(NonNullList<ItemStack> items) { this.items = items; }
    @Override public int getContainerSize() { return slots.length; }
    @Override public int getMaxStackSize() { return 64; }
    @Override public int[] getSlotsForFace(Direction face) { return slots; }
    @Override public boolean canPlaceItemThroughFace(int slot, ItemStack stack, Direction face) { return canPlaceItem(slot, stack); }
    @Override public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction face) { return false; }
    @Override public boolean canPlaceItem(int slot, ItemStack stack) { return slot == machineInputSlot(stack); }
    @Override public int machineInputSlot(ItemStack stack) {
        if (machine.equals("steel_furnace")) return stack.is(ItemTags.COALS) ? 0 : stack.is(Items.IRON_INGOT) ? 1 : -1;
        if (machine.equals("silicon_smelter")) return stack.is(ItemTags.COALS) ? 0 : stack.is(ItemTags.SAND) ? 1 : -1;
        if (stack.is(Content.SILICON_BALL)) return 0;
        if (stack.is(Items.COPPER_NUGGET)) return 1;
        if (stack.is(Items.SULFUR)) return 2;
        if (stack.is(Items.GOLD_INGOT)) return 3;
        if (stack.is(Items.IRON_INGOT)) return 4;
        if (stack.is(Content.STEEL_INGOT)) return 5;
        if (stack.is(Content.UNREACHABLE_GEM)) return 6;
        if (stack.is(Items.GLASS_PANE)) return 7;
        if (stack.is(Items.GLASS)) return 8;
        return stack.is(Items.RESIN_BRICK) ? 9 : -1;
    }
    private void refreshRecipes() {
        if (revision == FactoryRecipes.revision) return;
        recipes = FactoryRecipes.get(machine); revision = FactoryRecipes.revision;
        started = new long[recipes.size()]; paid = new long[recipes.size()]; planned = new boolean[recipes.size()];
        Arrays.fill(started,-1); Arrays.fill(paid,-1);
        for (int i=0;i<recipes.size();i++) {
            var clocks=saved.get(recipes.get(i).id().toString());
            if(clocks!=null){started[i]=clocks[0];paid[i]=clocks[1];}
        }
        saved.clear(); planTick=-1;
    }
    /** Reserve logical input quantities before choosing concurrent lanes; inputs are consumed only on success. */
    public int requestedEnergy(int available) {
        refreshRecipes(); Arrays.fill(planned,false); Arrays.fill(claimed,0);
        if (!(level instanceof ServerLevel world) || !assembled()) return 0;
        planTick=world.getGameTime(); int total=0;
        for(int i=0;i<recipes.size();i++) {
            var recipe=recipes.get(i);
            if(recipe.energy()>available-total || !allocate(recipe)) continue;
            planned[i]=true; total+=recipe.energy();
            for(int slot:slots)claimed[slot]+=allocation[slot];
        }
        return total;
    }
    private boolean allocate(FactoryRecipes.Recipe recipe) {
        Arrays.fill(allocation,0);
        for(var input:recipe.inputs()) {
            int remaining=input.count();
            for(int slot:slots)if(input.matches(items.get(slot))) {
                int take=Math.min(remaining,Math.max(0,items.get(slot).getCount()-claimed[slot]-allocation[slot]));
                allocation[slot]+=take;remaining-=take;
            }
            if(remaining>0)return false;
        }
        return true;
    }
    public int progress() { refreshRecipes();return recipes.isEmpty()?0:progress(0); }
    int progress(int lane) { return started[lane]<0?0:(int)Math.min(recipes.get(lane).ticks(),ProcessingClock.due(paid[lane],started[lane],1)+1); }
    public boolean work(ServerLevel world) {
        // Preserve the former direct single-machine entry point for callers/probes.
        if(planTick!=world.getGameTime()) requestedEnergy(Integer.MAX_VALUE);
        if(!assembled())return false;
        boolean working=false, finished=false; long now=world.getGameTime();
        for(int i=0;i<recipes.size();i++)if(planned[i] && paid[i]!=now) {
            if(started[i]<0 || paid[i]<0 || now<paid[i] || ProcessingClock.elapsed(now,paid[i])>0)started[i]=now;
            paid[i]=now; working=true;
            if(progress(i)>=recipes.get(i).ticks()) {
                Arrays.fill(claimed,0);
                if(allocate(recipes.get(i))) {
                    for(int slot:slots)items.get(slot).shrink(allocation[slot]);
                    var recipe=recipes.get(i);
                    MachineInventory.outputFromFace(world,worldPosition,getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING),new ItemStack(recipe.result(),recipe.count()));
                    started[i]=-1; setChanged(); finished|=machine.equals("microprocessor_factory");
                }
            }
        }
        if(working) {
            setLit(true);
            if(machine.equals("steel_furnace"))WorkSoundLoop.touch(world,worldPosition,Content.STEEL_FURNACE_SOUND,SOUND_PERIOD,.8f);
            if(machine.equals("silicon_smelter"))WorkSoundLoop.touch(world,worldPosition,Content.SILICON_FURNACE_LOOP,146,.8f);
            if(machine.equals("microprocessor_factory"))WorkSoundLoop.touch(world,worldPosition,Content.MICROPROCESSOR_FACTORY_LOOP,882,.8f);
            var chunk=world.getChunkSource().getChunkNow(worldPosition.getX()>>4,worldPosition.getZ()>>4);
            if(chunk!=null)chunk.markUnsaved();
        }
        if(finished)playFactoryResultSound(world,Content.MICROPROCESSOR_FACTORY_FINISH);
        return working;
    }
    public void checkPowerGap() {
        refreshRecipes();boolean active=false,changed=false;
        for(int i=0;i<started.length;i++) {
            if(started[i]>=0 && level instanceof ServerLevel world
                    && ProcessingClock.elapsed(world.getGameTime(),paid[i])>0) {
                if(machine.equals("microprocessor_factory") && !isRemoved() && assembled()
                        && progress(i)>0 && hasRecipeInputs(i))
                    playFactoryResultSound(world,Content.MICROPROCESSOR_FACTORY_FAIL);
                started[i]=paid[i]=-1;changed=true;
            }
            active|=started[i]>=0;
        }
        if(changed)setChanged(); if(!active)setLit(false);
    }
    private boolean hasRecipeInputs(int lane) { Arrays.fill(claimed,0);return allocate(recipes.get(lane)); }
    private void playFactoryResultSound(ServerLevel world, net.minecraft.sounds.SoundEvent sound) {
        long now=world.getGameTime();
        if(resultSoundTick==now || isRemoved())return;
        resultSoundTick=now;
        world.playSound(null,worldPosition,sound,net.minecraft.sounds.SoundSource.BLOCKS,1,1);
    }
    public void tickMaintenance() { if(machine.equals("microprocessor_factory")){ensureStructure();structure.tick();}checkPowerGap(); }
    private void ensureStructure(){if(structure==null && level instanceof ServerLevel world)structure=new FactoryStructure(world,this);}
    public boolean assembled(){if(!machine.equals("microprocessor_factory"))return true;ensureStructure();return structure!=null && structure.complete();}
    void structureComplete(boolean value){if(structureWasComplete!=value){structureWasComplete=value;setChanged();}}
    @Override public void setRemoved(){if(structure!=null){structure.close();structure=null;}super.setRemoved();}
    private void setLit(boolean lit) {
        if(level==null || isRemoved() || getBlockState().getValue(BlockStateProperties.LIT)==lit)return;
        level.setBlock(worldPosition,getBlockState().setValue(BlockStateProperties.LIT,lit),Block.UPDATE_CLIENTS);
    }
    @Override protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input); items=NonNullList.withSize(slots.length,ItemStack.EMPTY);ContainerHelper.loadAllItems(input,items);
        saved.clear();structureWasComplete=input.getBooleanOr("factory_assembled",false);
        for(var child:input.childrenListOrEmpty("factory_clocks")) saved.put(child.getStringOr("recipe",""),new long[]{child.getLongOr("started",-1),child.getLongOr("paid",-1)});
        // Old steel clock names retain in-progress work across the refactor.
        if(saved.isEmpty() && machine.equals("steel_furnace"))saved.put("govnoshevanie2:factory_recipe/steel.json",new long[]{input.getLongOr("steel_started",-1),input.getLongOr("steel_paid",-1)});
        revision=-1;
    }
    @Override protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);ContainerHelper.saveAllItems(output,items);
        output.putBoolean("factory_assembled",structureWasComplete);
        var list=output.childrenList("factory_clocks");
        if(revision<0) saved.forEach((id,clocks)->{var child=list.addChild();child.putString("recipe",id);child.putLong("started",clocks[0]);child.putLong("paid",clocks[1]);});
        else for(int i=0;i<recipes.size();i++){var child=list.addChild();child.putString("recipe",recipes.get(i).id().toString());child.putLong("started",started[i]);child.putLong("paid",paid[i]);}
    }
    @Override public void preRemoveSideEffects(BlockPos pos,BlockState state) {
        if(level instanceof ServerLevel world){Containers.dropContents(world,pos,this);clearContent();}
        super.preRemoveSideEffects(pos,state);
    }
    @Override protected AbstractContainerMenu createMenu(int id,Inventory inventory){return null;}
}
