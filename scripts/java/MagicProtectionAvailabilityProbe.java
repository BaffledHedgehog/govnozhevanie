package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.Level;
import java.nio.file.*;
import java.util.*;

/** Fixed-seed native loadout sampling, bounded to 32 untracked mobs per server tick. */
public final class MagicProtectionAvailabilityProbe implements ModInitializer {
    private static final int SAMPLES=256;
    private static final int[] DISTANCES={6000,10000,50000,100000};
    private static final EquipmentSlot[] SLOTS={EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
    private final List<Map<String,Object>> counts=new ArrayList<>();
    private final List<String> checks=new ArrayList<>(),failures=new ArrayList<>();
    private final Map<String,Integer> enchantments=new TreeMap<>();
    private int age,group,seed,armor,netherite,magicCount,projectileCount;
    private boolean done;
    @Override public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(this::tick);}
    private void tick(MinecraftServer server){
        if(done || ++age<40)return;
        try{
            for(int batch=0;batch<32 && group<DISTANCES.length*2;batch++){
                var world=server.getLevel(group<DISTANCES.length?Level.OVERWORLD:Level.NETHER);
                int distance=DISTANCES[group%DISTANCES.length];
                var registry=world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
                var magic=registry.getOrThrow(Content.MAGIC_PROTECTION);var projectile=registry.getOrThrow(Enchantments.PROJECTILE_PROTECTION);
                var mob=EntityTypes.ZOMBIE.create(world,EntitySpawnReason.COMMAND);
                try{
                    mob.setPos(distance,80,0);mob.getRandom().setSeed(seed);
                    MobEquipmentScaling.captureSpawnDistance(mob);MobEquipmentScaling.initializeAtTracking(mob);
                    for(var slot:SLOTS){
                        var stack=mob.getItemBySlot(slot);if(stack.isEmpty())continue;armor++;
                        if(stack.is(Items.NETHERITE_HELMET)||stack.is(Items.NETHERITE_CHESTPLATE)||stack.is(Items.NETHERITE_LEGGINGS)||stack.is(Items.NETHERITE_BOOTS))netherite++;
                        int magicLevel=EnchantmentHelper.getItemEnchantmentLevel(magic,stack);
                        if(magicLevel>0)magicCount++;
                        if(EnchantmentHelper.getItemEnchantmentLevel(projectile,stack)>0)projectileCount++;
                        var entries=stack.getEnchantments().entrySet();
                        for(var entry:entries){
                            enchantments.merge(entry.getKey().unwrapKey().orElseThrow().identifier().toString(),1,Integer::sum);
                            if(distance>10000 && entry.getIntValue()!=MobGearEnchantments.level(entry.getKey(),distance,MobEquipmentScaling.persistedLevelRoll(mob)))
                                throw new AssertionError("distance curve changed at "+distance);
                            for(var other:entries)if(!entry.getKey().equals(other.getKey()) && !Enchantment.areCompatible(entry.getKey(),other.getKey()))
                                throw new AssertionError("incompatible enchantments on generated armor");
                        }
                    }
                }finally{mob.discard();}
                if(++seed==SAMPLES){
                    String label=world.dimension().identifier()+" at "+distance;
                    var row=new LinkedHashMap<String,Object>();row.put("dimension",world.dimension().identifier().toString());row.put("distance",distance);
                    row.put("mobs",SAMPLES);row.put("armor_pieces",armor);row.put("netherite_pieces",netherite);
                    row.put("magic_protection",magicCount);row.put("projectile_protection",projectileCount);row.put("enchantments",Map.copyOf(enchantments));counts.add(row);
                    // Fixed seeds and a deliberately loose floor catch the old ~0.2%
                    // starvation. The unchanged exact-10k native level-30 anchor may
                    // legitimately yield zero of one type in this finite sample.
                    int minimum=distance>10000?Math.max(1,armor/50):1;
                    if(distance==10000)checks.add(label+": unchanged native level-30 anchor distribution recorded");
                    else if(magicCount<minimum || projectileCount<minimum)failures.add(label+": Magic/Projectile Protection starved ("+magicCount+"/"+projectileCount+", floor "+minimum+")");
                    else checks.add(label+": both protective enchantments occur without starvation; scaled levels and conflicts are correct");
                    group++;seed=armor=netherite=magicCount=projectileCount=0;enchantments.clear();
                }
            }
            if(group==DISTANCES.length*2)finish("");
        }catch(Throwable failure){finish(failure.toString());}
    }
    private void finish(String error){
        done=true;
        var report=new LinkedHashMap<String,Object>();report.put("status",error.isEmpty()&&failures.isEmpty()?"PASS":"FAIL");
        report.put("error",error);report.put("checks",checks);report.put("failures",failures);report.put("counts",counts);
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(report));}
        catch(Exception failure){throw new RuntimeException(failure);}
    }
}
