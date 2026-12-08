package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.*;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

/** Native enchantment selection/anvil and actual pulse/cooldown/display packet regression. */
public final class ResonatorEnchantProbe implements ModInitializer {
    final List<String> checks=new ArrayList<>();final Map<BlockPos,BlockState> saved=new LinkedHashMap<>();final List<Long> forced=new ArrayList<>();
    ServerLevel world;ServerPlayer player;ProbePackets packets;int ticks,phase=-1,age;boolean done;Set<Integer> markers=Set.of();
    @Override public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(server->{world=server.overworld();for(int z=0;z<=1;z++){long key=net.minecraft.world.level.ChunkPos.pack(0,z);if(!world.getForceLoadedChunks().contains(key)){forced.add(key);world.setChunkForced(0,z,true);}}
        ServerTickEvents.END_SERVER_TICK.register(ticking->{if(done || ++ticks<60)return;try{
            if(phase<0){setup();basic();begin(false);return;}
            player.getCooldowns().tick();age++;
            if(age==25){markers=markerIds();require(markers.size()==(phase==0?1:2),phase==0?"base cone finds the on-axis ore only":"Sweeping III also reveals the off-axis ore");}
            if(phase==0 && age==85)require(markers.stream().allMatch(id->glow(id)==0),"base nearby layer fades to zero by tick 85");
            if(phase==0 && age==101){require(removed(markers),"base pulse removes its displays after 100 ticks");begin(true);return;}
            if(phase==1 && age==100)require(markers.stream().allMatch(id->glow(id)>0) && !removed(markers),"Power II preserves visible ore glow beyond the base expiry");
            if(phase==1 && age==165)require(markers.stream().allMatch(id->glow(id)==0),"Power II retains per-layer smooth fading with an 80-tick extension");
            if(phase==1 && age==181){require(removed(markers),"Power II pulse removes its displays after 180 ticks");finish("");}
            if(ticks>500)throw new AssertionError("resonator probe timeout");
        }catch(Throwable failure){failure.printStackTrace();finish(failure.toString());}});
    });ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done && world!=null)finish("stopped early");});}
    void setup(){player=ProbeActors.create(world,new GameProfile(UUID.randomUUID(),"GV2ResonatorEnch"));packets=new ProbePackets(player);player.initInventoryMenu();player.setPos(8.5,250,8.5);player.setYRot(0);player.setXRot(0);
        for(var pos:List.of(new BlockPos(8,251,15),new BlockPos(11,251,18))){if(world.getBlockEntity(pos)!=null)throw new AssertionError("occupied test cell");saved.put(pos,world.getBlockState(pos));world.setBlock(pos,Blocks.IRON_ORE.defaultBlockState(),3);}
    }
    void basic(){
        var registry=world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);var base=new ItemStack(Content.RESONATOR);require(base.get(DataComponents.ENCHANTABLE).value()>0,"resonator has native enchantability");
        double cos=Math.cos(Math.toRadians(10)),sin=Math.sin(Math.toRadians(10));
        require(Resonance.intersectsCone(3,3*3+1+0.12*0.12,cos,sin),"base cone includes a near block whose corner intersects it");
        require(Resonance.intersectsCone(3,3*3,cos,sin),"base cone includes its near axis");
        require(!Resonance.intersectsCone(3,3*3+4,cos,sin),"base cone excludes a near block wholly outside its bounding sphere");
        int copper=0;for(var id:net.minecraft.core.registries.BuiltInRegistries.BLOCK.keySet())if(id.getNamespace().equals("minecraft") && id.getPath().contains("copper")){
            if(!net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(id).defaultBlockState().is(Resonance.METALS))throw new AssertionError("missing copper metal "+id);copper++;
        }
        require(copper==117,"all 117 native copper blocks, including every chest, lantern, bulb, oxidation and wax variant, are detectable");
        for(var block:List.of(Blocks.LODESTONE,Blocks.BLAST_FURNACE,Blocks.SPAWNER,Blocks.TRIAL_SPAWNER,Blocks.REDSTONE_LAMP,Blocks.RAIL,Blocks.POWERED_RAIL,Blocks.DETECTOR_RAIL,Blocks.ACTIVATOR_RAIL))
            require(block.defaultBlockState().is(Resonance.METALS),"metal palette includes "+net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block));
        var keys=List.of(Enchantments.UNBREAKING,Enchantments.MENDING,Enchantments.EFFICIENCY,Enchantments.POWER,Enchantments.SWEEPING_EDGE);
        for(var key:keys){var holder=registry.getOrThrow(key);require(holder.value().isSupportedItem(base),"resonator supports "+key.identifier());
            var menu=new AnvilMenu(31,player.getInventory(),ContainerLevelAccess.NULL);var book=new ItemStack(Items.ENCHANTED_BOOK);var builder=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);builder.set(holder,1);book.set(DataComponents.STORED_ENCHANTMENTS,builder.toImmutable());menu.getSlot(0).set(base.copy());menu.getSlot(1).set(book);
            require(EnchantmentHelper.getItemEnchantmentLevel(holder,menu.getSlot(2).getItem())==1,"native anvil applies "+key.identifier()+" from a book");
        }
        var seen=new HashSet<net.minecraft.resources.ResourceKey<Enchantment>>();
        for(int seed=0;seed<128;seed++)for(var instance:EnchantmentHelper.selectEnchantment(RandomSource.create(seed),base,30,java.util.stream.StreamSupport.stream(registry.getTagOrEmpty(EnchantmentTags.IN_ENCHANTING_TABLE).spliterator(),false)))instance.enchantment().unwrapKey().ifPresent(seen::add);
        require(seen.containsAll(List.of(Enchantments.UNBREAKING,Enchantments.EFFICIENCY,Enchantments.POWER,Enchantments.SWEEPING_EDGE)),"native enchanting-table selection offers all four non-treasure enchantments");
        require(!seen.contains(Enchantments.MENDING),"Mending stays excluded from the native table and applies only through the anvil");
        var repaired=base.copy();repaired.enchant(registry.getOrThrow(Enchantments.MENDING),1);repaired.setDamageValue(3);player.setItemInHand(InteractionHand.MAIN_HAND,repaired);require(MendingExperience.repair(player,2)==0 && repaired.getDamageValue()==2,"native Mending selection repairs the resonator at the normal server rate");
        var sturdy=base.copy();sturdy.enchant(registry.getOrThrow(Enchantments.UNBREAKING),3);player.setItemInHand(InteractionHand.MAIN_HAND,sturdy);player.getRandom().setSeed(8);for(int i=0;i<30;i++)sturdy.hurtAndBreak(1,player,EquipmentSlot.MAINHAND);require(sturdy.getDamageValue()<30,"native Unbreaking reduces resonator durability consumption");
    }
    void begin(boolean enhanced){phase=enhanced?1:0;age=0;packets.sent.clear();var stack=new ItemStack(Content.RESONATOR);var registry=world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        if(enhanced){stack.enchant(registry.getOrThrow(Enchantments.EFFICIENCY),5);stack.enchant(registry.getOrThrow(Enchantments.POWER),2);stack.enchant(registry.getOrThrow(Enchantments.SWEEPING_EDGE),3);}
        player.setItemInHand(InteractionHand.MAIN_HAND,stack);require(Resonance.use(player,InteractionHand.MAIN_HAND).consumesAction(),"native resonator use accepted");
        int duration=packets.sent.stream().filter(ClientboundCooldownPacket.class::isInstance).map(ClientboundCooldownPacket.class::cast).mapToInt(ClientboundCooldownPacket::duration).filter(value->value>0).reduce((a,b)->b).orElseThrow();
        require(duration==(enhanced?67:100),enhanced?"Efficiency V sends the client a 67-tick cooldown":"unenchanted resonator sends the base 100-tick cooldown");
    }
    List<Packet<?>> sent(){return packets.sent.stream().flatMap(ResonatorEnchantProbe::unbundle).toList();}
    Set<Integer> markerIds(){var ids=new HashSet<Integer>();for(var packet:sent())if(packet instanceof ClientboundAddEntityPacket add && add.getType()==EntityTypes.ITEM_DISPLAY)ids.add(add.getId());return ids;}
    boolean removed(Set<Integer> ids){var removed=new HashSet<Integer>();for(var packet:sent())if(packet instanceof ClientboundRemoveEntitiesPacket removal)for(int id:removal.entityIds())removed.add(id);return removed.containsAll(ids);}
    int glow(int id){int glow=-1;for(var packet:sent())if(packet instanceof ClientboundSetEntityDataPacket data && data.id()==id && data.packedItems().size()==1 && data.packedItems().getFirst().value() instanceof Integer value)glow=value;return glow;}
    static Stream<Packet<?>> unbundle(Packet<?> packet){if(packet instanceof net.minecraft.network.protocol.BundlePacket<?> bundle)return java.util.stream.StreamSupport.stream(bundle.subPackets().spliterator(),false).flatMap(ResonatorEnchantProbe::unbundle);return Stream.of(packet);}
    void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
    void finish(String error){if(done)return;done=true;try{Files.writeString(Path.of(System.getProperty("gv2.resonatorReport")),new Gson().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}catch(Exception failure){throw new RuntimeException(failure);}finally{if(player!=null){player.discard();}saved.forEach((pos,state)->world.setBlock(pos,state,3));for(long key:forced)world.setChunkForced(net.minecraft.world.level.ChunkPos.unpack(key).x(),net.minecraft.world.level.ChunkPos.unpack(key).z(),false);}}
}
