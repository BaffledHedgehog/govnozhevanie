package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.*;
import java.nio.file.*;
import java.util.*;

/** Native orb pickup, fractional repair, legacy credit and high-level regression. */
public final class MendingScalingProbe implements ModInitializer {
    final List<String> checks=new ArrayList<>();int ticks;boolean forced,done;
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{forced=server.overworld().getForceLoadedChunks().contains(0);if(!forced)server.overworld().setChunkForced(0,0,true);});
        ServerTickEvents.END_SERVER_TICK.register(server->{if(done || ++ticks<60)return;done=true;String error="";ServerPlayer player=null;try{
            var world=server.overworld();var enchantment=world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.MENDING);
            for(int level:new int[]{1,2,3,4,8,255}){
                player=ProbeActors.create(world,new GameProfile(UUID.randomUUID(),"GV2Mending"+level));var stack=stack(world,level,1500);player.setItemSlot(EquipmentSlot.MAINHAND,stack);player.setPos(8.5,250,8.5);
                var orb=new ExperienceOrb(world,8.5,250,8.5,8);
                try{if(!world.addFreshEntity(orb))throw new AssertionError("orb not spawned");orb.playerTouch(player);require(stack.getDamageValue()==1500-4*level && player.totalExperience==0 && orb.isRemoved(),"native 8-XP orb repairs "+4*level+" durability at Mending "+level);}finally{orb.discard();player.discard();player=null;}
            }
            player=ProbeActors.create(world,new GameProfile(UUID.randomUUID(),"GV2MendingCredit"));
            var one=stack(world,1,3);player.setItemSlot(EquipmentSlot.MAINHAND,one);
            require(MendingExperience.repair(player,1)==0 && one.getDamageValue()==3,"Mending I preserves its original one-XP credit");
            require(MendingExperience.repair(player,1)==0 && one.getDamageValue()==2,"Mending I still costs two XP per durability");
            require(MendingExperience.repair(player,5)==1 && one.getDamageValue()==0,"Mending I returns unused XP after full repair");
            var odd=stack(world,3,20);player.setItemSlot(EquipmentSlot.MAINHAND,odd);
            require(MendingExperience.repair(player,1)==0 && odd.getDamageValue()==19,"Mending III repairs one and retains a half-durability credit");
            require(MendingExperience.repair(player,1)==0 && odd.getDamageValue()==17,"Mending III repairs exactly three durability over two small orbs");
            odd.setDamageValue(3);require(MendingExperience.repair(player,8)==6 && odd.getDamageValue()==0,"higher-level full repair returns unused whole XP");
            var legacy=stack(world,2,5);CustomData.update(DataComponents.CUSTOM_DATA,legacy,tag->tag.putInt("gv2_mending_xp_credit",1));player.setItemSlot(EquipmentSlot.MAINHAND,legacy);
            require(MendingExperience.repair(player,1)==0 && legacy.getDamageValue()==4 && legacy.get(DataComponents.CUSTOM_DATA).copyTag().getIntOr("gv2_mending_xp_credit",0)==1,"legacy item credit survives an enchantment upgrade");
            var high=stack(world,10000,1500);player.setItemSlot(EquipmentSlot.MAINHAND,high);
            require(MendingExperience.repair(player,2)==1 && high.getDamageValue()==0,"Mending 10000 remains bounded and costs one XP for a partial-capacity repair");
            require(MendingExperience.repair(player,5)==5,"undamaged equipment consumes no XP");
        }catch(Throwable failure){failure.printStackTrace();error=failure.toString();}finally{
            if(player!=null)player.discard();if(!forced)server.overworld().setChunkForced(0,0,false);
            try{Files.writeString(Path.of(System.getProperty("gv2.mendingReport")),new Gson().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}catch(Exception failure){throw new RuntimeException(failure);}
        }});
    }
    static ItemStack stack(ServerLevel world,int level,int damage){var stack=new ItemStack(Items.NETHERITE_SWORD);stack.enchant(world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.MENDING),level);stack.setDamageValue(damage);return stack;}
    void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
}
