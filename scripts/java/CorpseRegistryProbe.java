package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.phys.*;
import java.nio.file.*;
import java.util.*;

/** Native registry publication followed by a real death at remote coordinates. */
public final class CorpseRegistryProbe implements ModInitializer {
    private static final BlockPos FEET=new BlockPos(350059,200,-20343);
    private final List<String> checks=new ArrayList<>();
    private final Set<UUID> existingDrops=new HashSet<>();
    private int age;private boolean finished,previousForced;private MinecraftServer activeServer;
    public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(server->{
        if(finished)return;var level=server.overworld();var chunk=net.minecraft.world.level.ChunkPos.containing(FEET);
        if(++age==1)previousForced=!level.setChunkForced(chunk.x(),chunk.z(),true);
        if(age>=40&&(level.areEntitiesLoaded(chunk.pack())||age>=1200)){finished=true;run(server);}
    });}
    private void run(MinecraftServer server){
        activeServer=server;
        String error="";Set<UUID> before=new HashSet<>();
        var level=server.overworld();var feet=FEET;
        var area=new AABB(feet).inflate(8);
        try{
            require(level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.pack(feet)),"far corpse chunk has completed native entity loading");
            for(var entity:level.getEntitiesOfClass(ItemEntity.class,area))existingDrops.add(entity.getUUID());
            for(var metadata:PlayerCorpses.database().list())before.add(metadata.id());
            level.getChunk(feet.getX()>>4,feet.getZ()>>4);
            var oldAccess=server.registryAccess();var oldOps=RegistryOps.create(NbtOps.INSTANCE,oldAccess);
            var sword=new ItemStack(Items.DIAMOND_SWORD);sword.enchant(oldAccess.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS),5);
            var key=ResourceKey.create(Registries.ENCHANTMENT,Govnoshevanie2.id("nexus/corpse_registry_probe"));
            var definition=Enchantment.DIRECT_CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE,oldAccess),oldAccess.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS).value()).getOrThrow();
            definition.getAsJsonObject().add("exclusive_set",new com.google.gson.JsonArray());
            var batch=NexusRegistries.begin(server);var edited=batch.edit(Registries.ENCHANTMENT);
            edited.register(key,Enchantment.DIRECT_CODEC.parse(batch.ops(),definition).getOrThrow(),RegistrationInfo.BUILT_IN);batch.finish();
            require(server.registryAccess()!=oldAccess,"real Nexus publication replaces registry access");
            var oldSword=sword.copy();sword=new ItemStack(Items.DIAMOND_SWORD);sword.enchant(server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS),5);
            require(ItemStack.CODEC.encodeStart(oldOps,sword).error().isPresent(),"cached old registry ops reproduces reported enchanted-item failure");
            var book=new ItemStack(Items.ENCHANTED_BOOK);var enchants=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);enchants.set(server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key),4);book.set(DataComponents.STORED_ENCHANTMENTS,enchants.toImmutable());
            var bundle=new ItemStack(Items.BUNDLE);bundle.set(DataComponents.BUNDLE_CONTENTS,new BundleContents(List.of(ItemStackTemplate.fromNonEmptyStack(book),ItemStackTemplate.fromNonEmptyStack(oldSword))));
            var box=new ItemStack(Items.SHULKER_BOX);box.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(bundle,new ItemStack(Items.DIAMOND,17))));
            var helmet=new ItemStack(Items.DIAMOND_HELMET);helmet.enchant(server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.UNBREAKING),3);helmet.setDamageValue(37);
            var expected=List.of(sword.copy(),box.copy(),helmet.copy());
            var actor=ProbeActors.create(level,new GameProfile(UUID.nameUUIDFromBytes("corpse-registry-owner".getBytes(java.nio.charset.StandardCharsets.UTF_8)),"CorpseRegistry"));
            actor.getInventory().clearContent();actor.setHealth(20);actor.setPos(Vec3.atBottomCenterOf(feet));actor.getInventory().setItem(0,sword);actor.getInventory().setItem(1,box);actor.setItemSlot(EquipmentSlot.HEAD,helmet);
            actor.setHealth(0);actor.die(level.damageSources().generic());
            var deaths=PlayerCorpses.database().listForOwner(actor.getUUID());require(deaths.size()==1,"native far-coordinate death persists a corpse after registry publication");
            var id=deaths.getFirst().id();var corpse=PlayerCorpses.database().get(id).orElseThrow();
            require(corpse.position().distanceToSqr(Vec3.atBottomCenterOf(feet))<1,"corpse remains at actual far-coordinate death position");
            require(exact(expected,corpse.items()),"regular and generated enchants, nested bundle/container and item damage round-trip exactly");
            require(ItemStack.isSameItemSameComponents(corpse.visuals().get(5),helmet),"enchanted visual helmet retains damage and enchantments");
            require(actor.getInventory().isEmpty(),"native death clears the authoritative player inventory");
            require(level.getEntitiesOfClass(ItemEntity.class,area).stream().allMatch(item->existingDrops.contains(item.getUUID())),"native death creates no duplicate fallback item drops");
            require(server.getCommands().getDispatcher().execute("corpse list CorpseRegistry",server.createCommandSourceStack())==1,"native corpse list includes the new death");
            var second=NexusRegistries.begin(server);second.edit(Registries.ENCHANTMENT);second.finish();
            require(exact(expected,PlayerCorpses.database().get(id).orElseThrow().items()),"same corpse store reads pending loot after a second publication");
            var collector=ProbeActors.create(level,new GameProfile(UUID.nameUUIDFromBytes("corpse-registry-collector".getBytes(java.nio.charset.StandardCharsets.UTF_8)),"CorpseCollector"));collector.setPos(corpse.position());
            var handle=(net.minecraft.world.entity.decoration.Mannequin)level.getEntity(id);
            require(handle!=null&&PlayerCorpses.collect(collector,handle),"native interaction collects the persisted corpse after a second publication");
            require(!PlayerCorpses.collect(collector,handle)&&PlayerCorpses.database().get(id).isEmpty(),"repeated native corpse collection cannot pay twice");
            require(exact(expected,level.getEntitiesOfClass(ItemEntity.class,area).stream().filter(item->!existingDrops.contains(item.getUUID())).map(ItemEntity::getItem).toList()),"native item delivery contains all original items and exact nested components once");
        }catch(Throwable failure){error=failure.toString();failure.printStackTrace();}
        finally{
            try{for(var metadata:PlayerCorpses.database().list())if(!before.contains(metadata.id())&&metadata.ownerName().equals("CorpseRegistry")){PlayerCorpses.database().claim(metadata.id());CorpseRecovery.remove(metadata.id());var handle=level.getEntity(metadata.id());if(handle!=null)handle.discard();}
                for(var item:level.getEntitiesOfClass(ItemEntity.class,area))if(!existingDrops.contains(item.getUUID()))item.discard();
                if(!previousForced)level.setChunkForced(feet.getX()>>4,feet.getZ()>>4,false);
                Path report=Path.of(System.getProperty("gv2.edgeReport"));Files.createDirectories(report.getParent());Files.writeString(report,new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error))+"\n");
            }catch(Exception failure){throw new RuntimeException(failure);}
        }
    }
    private void require(boolean value,String label){if(!value)throw new AssertionError(label);checks.add(label);}
    private boolean exact(List<ItemStack> expected,List<ItemStack> actual){
        // Different registry snapshots have distinct holders for the same key.
        // Compare the entire native persistent representation, including counts.
        var ops=RegistryOps.create(NbtOps.INSTANCE,activeServer.registryAccess());
        var left=expected.stream().map(stack->ItemStack.CODEC.encodeStart(ops,stack).getOrThrow()).toList();
        var right=actual.stream().map(stack->ItemStack.CODEC.encodeStart(ops,stack).getOrThrow()).toList();
        return left.size()==right.size()&&left.stream().allMatch(a->right.stream().filter(a::equals).count()==1);
    }
}
