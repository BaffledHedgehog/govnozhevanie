package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.*;
import java.nio.file.*;
import java.util.*;

/** Console-only real furnace ticks, owner menu binding, extraction and saved catch-up. */
public final class ArtifactSmeltingProbe implements ModInitializer {
    private final List<String> checks=new ArrayList<>();
    private void check(boolean value,String message){if(!value)throw new AssertionError(message);checks.add(message);}
    public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(server->{
        String error="";ServerLevel level=server.overworld();var pos=level.getRespawnData().pos().offset(2,12,2);
        var old=level.getBlockState(pos);var oldEntity=level.getBlockEntity(pos);long oldTime=level.getGameTime();boolean changed=false;
        var uuid=UUID.fromString("f146efff-8d16-4216-b367-08190bed0003");net.minecraft.server.level.ServerPlayer actor=null;
        var beforeOrbs=new HashSet<UUID>();for(var entity:level.getEntitiesOfClass(net.minecraft.world.entity.ExperienceOrb.class,new net.minecraft.world.phys.AABB(pos).inflate(8)))beforeOrbs.add(entity.getUUID());
        var beforeItems=new HashSet<UUID>();for(var entity:level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new net.minecraft.world.phys.AABB(pos).inflate(8)))beforeItems.add(entity.getUUID());
        try{
            check(oldEntity==null,"furnace fixture uses an unoccupied saved location");
            check(!server.getPlayerList().getPlayersByUUID().containsKey(uuid),"furnace fixture never replaces an existing player identity");
            actor=ProbeActors.create(level,new com.mojang.authlib.GameProfile(uuid,"GV2Smelting"));actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);actor.setPos(net.minecraft.world.phys.Vec3.atCenterOf(pos));server.getPlayerList().getPlayersByUUID().put(uuid,actor);
            changed=true;level.setBlock(pos,Blocks.FURNACE.defaultBlockState(),3);
            var furnace=(AbstractFurnaceBlockEntity)level.getBlockEntity(pos);
            furnace.setItem(0,new ItemStack(Items.RAW_IRON));furnace.setItem(1,new ItemStack(Items.COAL));
            int vanilla=cook(level,pos,furnace,500);
            check(vanilla>=190&&furnace.getItem(2).getCount()==1,"unowned native furnace retains ordinary cooking speed/output");
            furnace.clearContent();level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);level.setBlock(pos,Blocks.FURNACE.defaultBlockState(),3);furnace=(AbstractFurnaceBlockEntity)level.getBlockEntity(pos);
            var artifact=ArtifactItems.create(4,123);
            net.minecraft.world.item.component.CustomData.update(DataComponents.CUSTOM_DATA,artifact,root->{var tag=root.getCompoundOrEmpty("gv2_passive_artifact").copy();tag.putInt("substats",2);tag.putInt("balance_version",2);String[] ids={"smelting_output","smelting_experience","smelting_speed"};double[] values={2,2,1};for(int i=0;i<3;i++){tag.putString("stat_"+i,ids[i]);tag.putDouble("base_"+i,values[i]);tag.putBoolean("relative_"+i,false);}root.put("gv2_passive_artifact",tag);});ArtifactItems.refresh(artifact);
            ArtifactPassives.refresh(actor,List.of(artifact),true);ArtifactSmelting.invalidate(actor);open(actor,furnace);
            check(uuid.equals(((ArtifactSmelting.Access)furnace).gv2$smeltingOwner()),"opening native furnace menu binds online owner UUID");
            furnace.setItem(0,new ItemStack(Items.RAW_IRON,2));furnace.setItem(1,new ItemStack(Items.COAL));
            int boosted=cook(level,pos,furnace,500);
            check(boosted<vanilla*1.1&&furnace.getItem(2).getCount()==6,"native cooking speed doubles and two inputs produce six outputs");
            double pending=((ArtifactSmelting.Access)furnace).gv2$pendingSmeltingExperience();check(Math.abs(pending-2.8)<.001,"bonus smelting XP accrues from actual recipe experience per consumed input");
            var saved=furnace.saveWithFullMetadata(level.registryAccess());
            var loaded=(AbstractFurnaceBlockEntity)BlockEntity.loadStatic(pos,level.getBlockState(pos),saved,level.registryAccess());level.setBlockEntity(loaded);furnace=loaded;
            check(uuid.equals(((ArtifactSmelting.Access)furnace).gv2$smeltingOwner())&&Math.abs(((ArtifactSmelting.Access)furnace).gv2$pendingSmeltingExperience()-pending)<.001,"owner and unclaimed bonus XP survive native block entity save/load");
            actor.closeContainer();open(actor,furnace);actor.containerMenu.clicked(2,0,net.minecraft.world.inventory.ContainerInput.PICKUP,actor);
            check(actor.containerMenu.getCarried().getCount()==6&&furnace.getItem(2).isEmpty(),"native output-slot click extracts six items exactly once");
            double remainder=((ArtifactSmelting.Access)furnace).gv2$pendingSmeltingExperience();check(Math.abs(remainder-.8)<.001,"native extraction pays whole bonus XP and retains only fractional credit");
            furnace.getRecipesToAwardAndPopExperience(level,net.minecraft.world.phys.Vec3.atCenterOf(pos));check(((ArtifactSmelting.Access)furnace).gv2$pendingSmeltingExperience()==remainder,"repeated empty XP extraction creates no duplicate bonus");actor.containerMenu.setCarried(ItemStack.EMPTY);
            furnace.setItem(0,new ItemStack(Items.RAW_IRON));furnace.setItem(2,new ItemStack(Items.IRON_INGOT,63));cook(level,pos,furnace,500);
            check(furnace.getItem(2).getCount()==64&&furnace.getItem(0).isEmpty(),"bonus output near a full slot stays within native stack capacity");
            furnace.setItem(0,new ItemStack(Items.RAW_IRON));for(int i=0;i<250;i++)AbstractFurnaceBlockEntity.serverTick(level,pos,level.getBlockState(pos),furnace);
            check(furnace.getItem(0).getCount()==1&&furnace.getItem(2).getCount()==64,"full native output blocks further input consumption without duplication");
            furnace.setItem(2,ItemStack.EMPTY);furnace.setItem(0,new ItemStack(Items.RAW_IRON,2));
            ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(Math.max(1000,oldTime));var elapsed=furnace.saveWithFullMetadata(level.registryAccess());elapsed.putLong("govnoshevanie2_last_processed_game_time",level.getGameTime()-220);
            furnace=(AbstractFurnaceBlockEntity)BlockEntity.loadStatic(pos,level.getBlockState(pos),elapsed,level.registryAccess());level.setBlockEntity(furnace);ArtifactSmelting.invalidate(actor);((ElapsedMachine)furnace).catchUpBeforeInteraction();
            check(furnace.getItem(0).isEmpty()&&furnace.getItem(2).getCount()==6,"elapsed furnace catch-up reuses native speed/output hooks exactly once per real cook");
            var program=com.google.gson.JsonParser.parseString("{\"trigger\":\"smelt\",\"effects\":[{\"position\":{\"mode\":\"self_feet\"},\"target\":{\"mode\":\"self\",\"filter\":\"living\"},\"action\":{\"kind\":\"smelt_output\",\"parameters\":{\"power\":0.5}}},{\"position\":{\"mode\":\"self_feet\"},\"target\":{\"mode\":\"self\",\"filter\":\"living\"},\"action\":{\"kind\":\"smelt_experience\",\"parameters\":{\"power\":0.25}}},{\"position\":{\"mode\":\"self_feet\"},\"target\":{\"mode\":\"self\",\"filter\":\"living\"},\"action\":{\"kind\":\"smelt_speed\",\"parameters\":{\"power\":1}}}],\"cooldown\":1}");
            var relic=new ItemStack(Items.DIAMOND_CHESTPLATE);relic.set(Content.NEXUS_ABILITY,NexusAbility.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE,program).getOrThrow());
            actor.getInventory().setItem(9,relic);ArtifactSmelting.invalidate(actor);check(ArtifactSmelting.ratings(furnace).equals(new ArtifactSmelting.Ratings(2,2,1)),"inventory-only relic never contributes furnace bonuses");
            actor.getInventory().setItem(9,ItemStack.EMPTY);actor.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST,relic);ArtifactSmelting.invalidate(actor);
            check(ArtifactSmelting.ratings(furnace).equals(new ArtifactSmelting.Ratings(2.5,2.25,2)),"equipped smelt relic combines its three exact powers with artifact attributes");
            furnace.setItem(2,ItemStack.EMPTY);furnace.setItem(0,new ItemStack(Items.RAW_IRON));int relicTicks=cook(level,pos,furnace,300);
            check(relicTicks<vanilla/2&&furnace.getItem(2).getCount()==3,"equipped relic speed/output powers alter actual native cooking");actor.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST,ItemStack.EMPTY);
            ArtifactSmelting.invalidate(actor);actor.closeContainer();open(actor,furnace);
            furnace.setItem(2,ItemStack.EMPTY);furnace.setItem(0,new ItemStack(Items.RAW_IRON));
            for(int i=0;i<25;i++)AbstractFurnaceBlockEntity.serverTick(level,pos,level.getBlockState(pos),furnace);
            var progressMenu=(net.minecraft.world.inventory.AbstractFurnaceMenu)actor.containerMenu;
            float beforeEquip=progressMenu.getBurnProgress();check(beforeEquip>.20f&&beforeEquip<.30f,"native mid-cook fixture has partial progress before changing equipped speed");
            actor.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST,relic);ArtifactSmelting.invalidate(actor);AbstractFurnaceBlockEntity.serverTick(level,pos,level.getBlockState(pos),furnace);
            float afterEquip=progressMenu.getBurnProgress();check(afterEquip>=beforeEquip&&afterEquip-beforeEquip<.031f,"equipping smelting speed preserves completion fraction apart from native ceiling and one tick");
            actor.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST,ItemStack.EMPTY);ArtifactSmelting.invalidate(actor);AbstractFurnaceBlockEntity.serverTick(level,pos,level.getBlockState(pos),furnace);
            float afterUnequip=progressMenu.getBurnProgress();check(afterUnequip>=afterEquip&&afterUnequip-afterEquip<.021f,"unequipping smelting speed preserves completion fraction apart from native ceiling and one tick");
            check(furnace.getItem(0).getCount()==1&&furnace.getItem(2).isEmpty(),"mid-cook speed changes do not finish recipes or consume input prematurely");
            cook(level,pos,furnace,300);check(furnace.getItem(0).isEmpty()&&furnace.getItem(2).getCount()==3,"recipe after mid-cook equip/unequip consumes input once and produces one native bonus batch");
            double beforeBreak=((ArtifactSmelting.Access)furnace).gv2$pendingSmeltingExperience();furnace.preRemoveSideEffects(pos,level.getBlockState(pos));
            double afterBreak=((ArtifactSmelting.Access)furnace).gv2$pendingSmeltingExperience();check(Math.abs(afterBreak-(beforeBreak-Math.floor(beforeBreak)))<.001,"native furnace break claims earned whole bonus XP exactly once");
            furnace.getRecipesToAwardAndPopExperience(level,net.minecraft.world.phys.Vec3.atCenterOf(pos));check(((ArtifactSmelting.Access)furnace).gv2$pendingSmeltingExperience()==afterBreak,"repeated claim after native break never duplicates bonus XP");
            server.getPlayerList().getPlayersByUUID().remove(uuid);ArtifactSmelting.invalidate(actor);check(ArtifactSmelting.ratings(furnace).equals(ArtifactSmelting.Ratings.ZERO),"offline owner has no active artifact or relic smelting bonuses");
        }catch(Throwable failure){failure.printStackTrace();error=failure.toString();}
        finally{
            if(actor!=null){actor.containerMenu.setCarried(ItemStack.EMPTY);actor.closeContainer();ArtifactPassives.refresh(actor,List.of(),false);ArtifactSmelting.invalidate(actor);actor.discard();server.getPlayerList().getPlayersByUUID().remove(uuid,actor);}((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(oldTime);
            if(changed){if(level.getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity f)f.clearContent();level.setBlock(pos,old,3);}
            if(changed)for(var item:level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new net.minecraft.world.phys.AABB(pos).inflate(8)))if(!beforeItems.contains(item.getUUID()))item.discard();
            if(changed)for(var orb:level.getEntitiesOfClass(net.minecraft.world.entity.ExperienceOrb.class,new net.minecraft.world.phys.AABB(pos).inflate(8)))if(!beforeOrbs.contains(orb.getUUID()))orb.discard();

        }
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new Gson().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","passed",error.isEmpty(),"checks",checks,"error",error)));}catch(Exception failure){throw new RuntimeException(failure);}
    });}
    private static void open(net.minecraft.server.level.ServerPlayer actor,AbstractFurnaceBlockEntity furnace){
        // Fabric FakePlayer.openMenu intentionally returns empty without constructing a menu.
        actor.containerMenu=java.util.Objects.requireNonNull(furnace.createMenu(71,actor.getInventory(),actor),"native furnace menu creation failed");
    }
    private static int cook(ServerLevel level,BlockPos pos,AbstractFurnaceBlockEntity furnace,int limit){int ticks=0;while(!furnace.getItem(0).isEmpty()&&ticks<limit){AbstractFurnaceBlockEntity.serverTick(level,pos,level.getBlockState(pos),furnace);ticks++;}return ticks;}
}
