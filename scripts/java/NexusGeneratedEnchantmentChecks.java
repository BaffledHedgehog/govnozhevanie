package dev.govnoshevanie2;

import com.google.gson.JsonObject;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.*;
import com.mojang.authlib.GameProfile;
import java.util.*;

/** Executes native enchantment helpers on five representative supported item profiles. */
public final class NexusGeneratedEnchantmentChecks {
 public static void run(ServerLevel level,List<String> checks){
  var covered=new HashSet<String>();
  var player=new ServerPlayer(level.getServer(),level,new GameProfile(UUID.randomUUID(),"GV2Enchant"),ClientInformation.createDefault());
  var cow=EntityTypes.COW.create(level,EntitySpawnReason.TRIGGERED);var arrow=EntityTypes.ARROW.create(level,EntitySpawnReason.TRIGGERED);arrow.setOwner(player);
  try{
   for(int seed=0;seed<64&&covered.size()<5;seed++){
    var profile=NexusProfile.create(83000+seed,0x656e63684c334cL+seed*7919L,83000+seed,0);
    var compiler=new NexusCompiler(level.getServer(),profile);var ids=new ArrayList<String>();NexusEnchantmentGenerator.generate(compiler,profile,ids);compiler.sealEnchantments();
    for(var element:compiler.definitionView()){
     var d=element.getAsJsonObject();if(!d.get("registry").getAsString().equals("minecraft:enchantment"))continue;
     String source=d.get("artifact_profile").getAsString();String category=switch(source){case "sharpness"->"weapon";case "protection"->"armor";case "power"->"bow";case "efficiency"->"tool";case "luck_of_the_sea"->"fishing";default->"";};
     if(category.isEmpty()||covered.contains(category))continue;
     // Discovery ancestry no longer promises the old vanilla primary effect:
     // half of fresh definitions deliberately start with a universal attribute.
     if(!hasNativeProfile(d.getAsJsonObject("value").getAsJsonObject("effects"),category))continue;
     var holder=compiler.access().lookupOrThrow(Registries.ENCHANTMENT).get(Identifier.parse(d.get("id").getAsString())).orElseThrow();
     int max=d.getAsJsonObject("value").get("max_level").getAsInt();
     if(max<2)continue;
     double low=value(level,player,cow,arrow,holder,category,1),high=value(level,player,cow,arrow,holder,category,max);
     require(high>low+1e-6,"native level outcome unchanged: "+category+" "+low+" -> "+high);
     require(low>(category.equals("weapon")||category.equals("bow")?4:category.equals("tool")?1:0),"no native level-one benefit "+category);
     covered.add(category);checks.add("native generated "+category+": level1="+low+", level"+max+"="+high);
    }
   }
   require(covered.size()==5,"missing native functional profile checks "+covered);
  }finally{player.discard();cow.discard();arrow.discard();}
 }
 private static boolean hasNativeProfile(JsonObject effects,String category){
  if(category.equals("tool")){
   if(!effects.has("minecraft:attributes"))return false;
   for(var entry:effects.getAsJsonArray("minecraft:attributes"))if(entry.getAsJsonObject().get("attribute").getAsString().equals("minecraft:block_break_speed"))return true;
   return false;
  }
  return effects.has("minecraft:"+switch(category){case "weapon","bow"->"damage";case "armor"->"damage_protection";default->"fishing_time_reduction";});
 }
 private static double value(ServerLevel level,ServerPlayer actor,Entity victim,net.minecraft.world.entity.projectile.arrow.AbstractArrow arrow,Holder<Enchantment> holder,String category,int enchantmentLevel){
  Item item=switch(category){case "weapon"->Items.DIAMOND_SWORD;case "armor"->Items.DIAMOND_CHESTPLATE;case "bow"->Items.BOW;case "tool"->Items.DIAMOND_PICKAXE;default->Items.FISHING_ROD;};
  var stack=new ItemStack(item);require(holder.value().isSupportedItem(stack),"unsupported fixture carrier "+category);stack.enchant(holder,enchantmentLevel);
  if(category.equals("weapon")||category.equals("bow"))return EnchantmentHelper.modifyDamage(level,stack,victim,category.equals("bow")?level.damageSources().arrow(arrow,actor):level.damageSources().playerAttack(actor),4);
  if(category.equals("armor")){actor.setItemSlot(EquipmentSlot.CHEST,stack);return EnchantmentHelper.getDamageProtection(level,actor,level.damageSources().generic());}
  if(category.equals("fishing"))return EnchantmentHelper.getFishingTimeReduction(level,stack,actor);
  var attribute=actor.getAttribute(Attributes.BLOCK_BREAK_SPEED);var applied=new ArrayList<Identifier>();
  EnchantmentHelper.forEachModifier(stack,EquipmentSlot.MAINHAND,(type,modifier)->{if(type.is(Attributes.BLOCK_BREAK_SPEED.unwrapKey().orElseThrow())){attribute.addTransientModifier(modifier);applied.add(modifier.id());}});
  double result=attribute.getValue();for(var id:applied)attribute.removeModifier(id);return result;
 }
 private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
