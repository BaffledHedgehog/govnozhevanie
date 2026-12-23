package dev.govnoshevanie2;

import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.piston.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import java.util.*;
import java.util.function.BiConsumer;

/** Native extension destruction, intact container drops and sticky retraction for every box color. */
final class PistonShulkerChecks {
    static void run(ServerLevel level,BlockPos source,BiConsumer<Boolean,String> require){
        var boxes=BuiltInRegistries.BLOCK.stream().filter(ShulkerBoxBlock.class::isInstance).toList();
        require.accept(boxes.size()==17,"shulker regression includes uncolored plus all16 native colors");
        var piston=source.west();var destination=source.east();var power=piston.west();
        var owned=List.of(power,piston,source,destination);var original=new LinkedHashMap<BlockPos,BlockState>();
        for(var pos:owned){
            if(!level.getBlockState(pos).isAir()||level.getBlockEntity(pos)!=null)throw new IllegalStateException("occupied shulker piston fixture: "+pos);
            original.put(pos,level.getBlockState(pos));
        }
        var area=new AABB(source).inflate(4);boolean drops=level.getGameRules().get(GameRules.BLOCK_DROPS);
        var foreign=new HashSet<UUID>();for(var item:level.getEntitiesOfClass(ItemEntity.class,area))foreign.add(item.getUUID());
        var contents=NonNullList.withSize(27,ItemStack.EMPTY);
        contents.set(0,new ItemStack(Items.DIAMOND,37));
        var pickaxe=Items.DIAMOND_PICKAXE.getDefaultInstance();pickaxe.setDamageValue(83);pickaxe.set(DataComponents.CUSTOM_NAME,Component.literal("Piston shulker cargo"));
        CustomData.update(DataComponents.CUSTOM_DATA,pickaxe,tag->tag.putString("fixture","exact nested components"));
        contents.set(5,pickaxe);contents.set(26,new ItemStack(Items.ENDER_PEARL,11));
        try{
            for(boolean enabled:new boolean[]{true,false})for(var type:List.of(Blocks.PISTON,Blocks.STICKY_PISTON))for(var box:boxes){
                level.getGameRules().set(GameRules.BLOCK_DROPS,enabled,level.getServer());
                var pistonState=type.defaultBlockState().setValue(BlockStateProperties.FACING,Direction.EAST);
                level.setBlock(piston,pistonState,2);level.setBlock(source,box.defaultBlockState(),2);level.setBlock(power,Blocks.REDSTONE_BLOCK.defaultBlockState(),2);
                var blockEntity=(ShulkerBoxBlockEntity)level.getBlockEntity(source);
                for(int slot=0;slot<contents.size();slot++)blockEntity.setItem(slot,contents.get(slot).copy());
                require.accept(!PistonBlockEntities.single(box.defaultBlockState())&&box.defaultBlockState().getPistonPushReaction()==PushReaction.POPPED,
                        "native shulker destroy reaction preserved: "+box);
                var resolver=new PistonStructureResolver(level,piston,Direction.EAST,true);
                require.accept(resolver.resolve()&&resolver.getToDestroy().equals(List.of(source))&&!resolver.getToPush().contains(source),
                        "shulker enters native destruction list, never moving cargo: "+type+" / "+box);
                require.accept(pistonState.triggerEvent(level,piston,0,Direction.EAST.get3DDataValue()),"native piston extension destroys shulker: "+type+" / "+box);
                require.accept(!(level.getBlockEntity(source) instanceof ShulkerBoxBlockEntity)&&level.getBlockState(destination).isAir(),"destroyed shulker has no moved/world copy");
                var items=fresh(level,area,foreign);
                require.accept(items.size()==(enabled?1:0),"native blockDrops="+enabled+" produces exactly the expected drop count");
                if(enabled){
                    var dropped=items.getFirst().getItem();
                    require.accept(dropped.is(box.asItem())&&dropped.getCount()==1,"piston drops exactly one correctly colored shulker");
                    var copied=NonNullList.withSize(27,ItemStack.EMPTY);var container=dropped.get(DataComponents.CONTAINER);
                    require.accept(container!=null,"shulker item retains its native container component");container.copyInto(copied);
                    for(int slot=0;slot<contents.size();slot++)require.accept(same(contents.get(slot),copied.get(slot)),"exact shulker slot"+slot+" survives piston destruction without spill/duplication");
                }
                for(var item:items)item.discard();
                finish(level,source);finish(level,destination);
                for(var pos:owned)level.setBlock(pos,Blocks.AIR.defaultBlockState(),2);
            }
            level.getGameRules().set(GameRules.BLOCK_DROPS,true,level.getServer());
            for(var box:boxes){
                var extended=Blocks.STICKY_PISTON.defaultBlockState().setValue(BlockStateProperties.FACING,Direction.EAST).setValue(BlockStateProperties.EXTENDED,true);
                level.setBlock(piston,extended,2);level.setBlock(source,Blocks.PISTON_HEAD.defaultBlockState().setValue(BlockStateProperties.FACING,Direction.EAST)
                        .setValue(BlockStateProperties.PISTON_TYPE,net.minecraft.world.level.block.state.properties.PistonType.STICKY),2);
                level.setBlock(destination,box.defaultBlockState(),2);
                var entity=(ShulkerBoxBlockEntity)level.getBlockEntity(destination);entity.setItem(0,contents.get(0).copy());
                require.accept(extended.triggerEvent(level,piston,1,Direction.EAST.get3DDataValue()),"native sticky retraction succeeds beside shulker");
                require.accept(level.getBlockEntity(destination)==entity&&same(entity.getItem(0),contents.get(0))&&fresh(level,area,foreign).isEmpty(),
                        "sticky retraction leaves shulker and its contents intact instead of pulling/destroying it: "+box);
                entity.clearContent();finish(level,piston);for(var pos:owned)level.setBlock(pos,Blocks.AIR.defaultBlockState(),2);
            }
            for(var type:List.of(Blocks.PISTON,Blocks.STICKY_PISTON)){
                var state=type.defaultBlockState().setValue(BlockStateProperties.FACING,Direction.EAST);
                level.setBlock(piston,state,2);level.setBlock(source,Blocks.BARREL.defaultBlockState(),2);level.setBlock(power,Blocks.REDSTONE_BLOCK.defaultBlockState(),2);
                ((Container)level.getBlockEntity(source)).setItem(0,contents.get(0).copy());
                require.accept(state.triggerEvent(level,piston,0,Direction.EAST.get3DDataValue()),"neighboring barrel still enters native movement");
                require.accept(level.getBlockEntity(destination) instanceof PistonMovingBlockEntity moving&&((PistonCargo)moving).gv2$cargo()!=null,"barrel still carries block-entity cargo");
                finish(level,destination);var barrel=(Container)level.getBlockEntity(destination);
                require.accept(same(barrel.getItem(0),contents.get(0))&&fresh(level,area,foreign).isEmpty(),"barrel movement still preserves contents without loose drops");
                barrel.clearContent();finish(level,source);for(var pos:owned)level.setBlock(pos,Blocks.AIR.defaultBlockState(),2);
            }
        }finally{
            level.getGameRules().set(GameRules.BLOCK_DROPS,drops,level.getServer());
            for(var item:fresh(level,area,foreign))item.discard();
            for(var pos:owned){if(level.getBlockEntity(pos) instanceof Container container)container.clearContent();level.setBlock(pos,original.get(pos),2);}
        }
    }
    private static boolean same(ItemStack a,ItemStack b){return a.getCount()==b.getCount()&&ItemStack.isSameItemSameComponents(a,b);}
    private static List<ItemEntity> fresh(ServerLevel level,AABB area,Set<UUID> foreign){return level.getEntitiesOfClass(ItemEntity.class,area,item->!foreign.contains(item.getUUID()));}
    private static void finish(ServerLevel level,BlockPos pos){if(level.getBlockEntity(pos) instanceof PistonMovingBlockEntity moving){moving.finalTick();moving.finalTick();}}
}
