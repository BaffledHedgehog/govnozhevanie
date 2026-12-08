package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import eu.pb4.polymer.core.api.item.PolymerItem;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.fabricmc.fabric.api.attachment.v1.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.ChatFormatting;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;

/** Ordinary native wooden signs, with a persistent instrument marker and loaded-only ticker. */
public final class Voltmeters {
    public static final List<String> WOODS=List.of("oak","spruce","birch","jungle","acacia","dark_oak","mangrove","cherry","bamboo","crimson","warped","pale_oak","poplar");
    private static final AttachmentType<String> WOOD=AttachmentRegistry.createPersistent(Govnoshevanie2.id("voltmeter_wood"),Codec.STRING);
    private static final IdentityHashMap<ServerLevel,Long2ObjectOpenHashMap<Meter>> ACTIVE=new IdentityHashMap<>();
    private static final class Meter {
        final SignBlockEntity sign;final VoltageHistory history=new VoltageHistory();
        int voltage=Integer.MIN_VALUE,min,max;double average=Double.NaN;
        Meter(SignBlockEntity sign){this.sign=sign;}
    }
    private Voltmeters(){}
    static Map<String,Item> registerItems(){
        var items=new LinkedHashMap<String,Item>();
        for(var wood:WOODS){
            var standing=BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(wood+"_sign"));
            var wall=BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(wood+"_wall_sign"));
            items.put(wood,Content.item(wood+"_voltmeter",p->new MeterItem(wood,standing,wall,p
                    .component(DataComponents.WAXED,net.minecraft.util.Unit.INSTANCE)
                    .component(DataComponents.ITEM_NAME,Component.translatable("item.govnoshevanie2.voltmeter"))
                    .component(DataComponents.LORE,new net.minecraft.world.item.component.ItemLore(List.of(
                            Content.description("item.govnoshevanie2.voltmeter.description"),
                            Content.description("item.govnoshevanie2.voltmeter.description.2")))))));
        }
        return Collections.unmodifiableMap(items);
    }
    public static void initialize(){
        ServerChunkEvents.CHUNK_LOAD.register((level,chunk,generated)->{if(PhantomTerrainSampler.isIsolated(level))return;for(var be:chunk.getBlockEntities().values())if(be instanceof SignBlockEntity sign&&((AttachmentTarget)sign).hasAttached(WOOD))track(level,sign);});
        ServerChunkEvents.CHUNK_UNLOAD.register((level,chunk)->{var meters=ACTIVE.get(level);if(meters!=null)for(var be:chunk.getBlockEntities().values())meters.remove(be.getBlockPos().asLong());});
        ServerLevelEvents.UNLOAD.register((server,level)->ACTIVE.remove(level));
        ServerTickEvents.END_LEVEL_TICK.register(Voltmeters::tick);
    }
    private static void track(ServerLevel level,SignBlockEntity sign){
        // CHUNK_LOAD can run before C2ME publishes the full chunk. Mutating a sign here
        // calls Level.blockEntityChanged and synchronously waits for this same chunk.
        ACTIVE.computeIfAbsent(level,ignored->new Long2ObjectOpenHashMap<>()).put(sign.getBlockPos().asLong(),new Meter(sign));
    }
    private static void lock(SignBlockEntity sign){
        if(!sign.isWaxed()||sign.getPlayerWhoMayEdit()!=null){
            sign.setWaxed(true);sign.setAllowedPlayerEditor(null);sign.setChanged();
        }
    }
    private static void tick(ServerLevel level){
        var meters=ACTIVE.get(level);if(meters==null)return;
        var iterator=meters.values().iterator();
        while(iterator.hasNext()){
            var meter=iterator.next();var sign=meter.sign;
            if(sign.isRemoved()){iterator.remove();continue;}
            var pos=sign.getBlockPos();
            var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
            if(chunk==null)continue;
            if(chunk.getBlockEntity(pos)!=sign){iterator.remove();continue;}
            lock(sign);
            var state=sign.getBlockState();
            var support=state.getBlock() instanceof WallSignBlock?pos.relative(state.getValue(WallSignBlock.FACING).getOpposite()):pos.below();
            int voltage=CopperNetworks.voltage(level,support);meter.history.add(voltage);
            int min=meter.history.min(),max=meter.history.max();double average=Math.round(meter.history.average()*10)/10.0;
            if(meter.voltage==voltage&&meter.min==min&&meter.max==max&&meter.average==average)continue;
            meter.voltage=voltage;meter.min=min;meter.max=max;meter.average=average;
            var lines=List.of(Component.translatable("text.govnoshevanie2.voltmeter.tick",voltage).withStyle(ChatFormatting.RED),
                    Component.translatable("text.govnoshevanie2.voltmeter.unstable").withStyle(ChatFormatting.LIGHT_PURPLE),
                    Component.translatable("text.govnoshevanie2.voltmeter.range",min,max).withStyle(ChatFormatting.LIGHT_PURPLE),
                    Component.translatable("text.govnoshevanie2.voltmeter.avg",String.format(Locale.ROOT,"%.1f",average)).withStyle(ChatFormatting.AQUA));
            var text=new SignText(List.copyOf(lines),List.copyOf(lines),DyeColor.WHITE,true);
            if(!text.equals(sign.getText(SignTextSlot.FRONT))){
                sign.setText(text,SignTextSlot.FRONT);sign.setText(text,SignTextSlot.BACK);sign.setChanged();
                level.sendBlockUpdated(pos,state,state,Block.UPDATE_CLIENTS);
            }
        }
    }
    public static List<ItemStack> drops(BlockEntity entity,List<ItemStack> original){
        if(!(entity instanceof SignBlockEntity))return original;
        var wood=((AttachmentTarget)entity).getAttached(WOOD);if(wood==null)return original;
        var item=Content.VOLTMETERS.get(wood);if(item==null)return original;
        var vanilla=BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(wood+"_sign"));
        return original.stream().map(stack->stack.is(vanilla)?new ItemStack(item,stack.getCount()):stack).toList();
    }
    private static final class MeterItem extends StandingAndWallBlockItem implements PolymerItem {
        final String wood;final Item vanilla;final Identifier model;
        MeterItem(String wood,Block standing,Block wall,Properties properties){super(standing,wall,Direction.DOWN,properties);this.wood=wood;vanilla=BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(wood+"_sign"));model=Govnoshevanie2.id(wood+"_voltmeter");}
        @Override public Item getPolymerItem(ItemStack stack,PacketContext context){return vanilla;}
        @Override public Identifier getPolymerItemModel(ItemStack stack,PacketContext context,HolderLookup.Provider lookup){return model;}
        @Override public void registerBlocks(Map<Block,Item> map,Item item){} // Preserve native wood sign item ownership.
        @Override protected boolean placeBlock(BlockPlaceContext context,BlockState state){
            if(!super.placeBlock(context,state))return false;
            if(context.getLevel() instanceof ServerLevel level&&level.getBlockEntity(context.getClickedPos()) instanceof SignBlockEntity sign){
                ((AttachmentTarget)sign).setAttached(WOOD,wood);sign.setChanged();lock(sign);track(level,sign);
            }
            return true;
        }
    }
}
