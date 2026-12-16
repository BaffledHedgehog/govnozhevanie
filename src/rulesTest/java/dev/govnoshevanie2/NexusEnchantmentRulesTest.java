package dev.govnoshevanie2;
import java.util.*;
public final class NexusEnchantmentRulesTest {
 public static void run(){
  var random=new SplittableRandom(0x454e43484c564cL);int[] counts=new int[256];
  for(int i=0;i<100000;i++){int level=NexusEnchantmentRules.maximumLevel(random::nextDouble);require(level>=2&&level<=255,"native maximum bounds");counts[level]++;}
  int cumulative=0,median=0;for(int i=0;i<counts.length;i++){cumulative+=counts[i];if(cumulative>=50000){median=i;break;}}
  require(median==4,"declared maximum median "+median);
  for(String source:List.of("loyalty","riptide")){var trident=NexusEnchantmentRules.secondary("trident",source);require(!(trident.contains("trident_return_acceleration")&&trident.contains("trident_spin_attack_strength")),"incompatible trident modes");}
  var all=new HashSet<String>();for(String category:List.of("armor","tool","bow","crossbow","trident","fishing","odd","weapon"))all.addAll(NexusEnchantmentRules.secondary(category,"normal"));all.addAll(NexusEnchantmentRules.secondary("trident","riptide"));
  require(all.size()>=24,"useful native component breadth "+all.size());
  for(String cosmetic:List.of("crossbow_charging_sounds","trident_sound","prevent_armor_change","prevent_equipment_drop"))require(!all.contains(cosmetic),"non-scaling/cosmetic family "+cosmetic);
  require(!NexusEnchantmentRules.secondary("bow","power").contains("projectile_piercing"),"unverified bow piercing");
  System.out.println("NexusEnchantmentRulesTest PASS: max median4, strict useful profile pools");
 }
 private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
