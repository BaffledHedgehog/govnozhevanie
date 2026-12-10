package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.*;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.GameType;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

/** Native acquisition, conflicts, anvil/NBT and enchantment-only damage regressions. */
public final class MagicProtectionProbe implements ModInitializer {
    private ServerLevel level;private ServerPlayer player;private Cow victim;private Enderman attacker;
    private Holder<Enchantment> magic;private int ticks;private boolean forced,done;
    private final List<String> checks=new ArrayList<>();
    private static final EquipmentSlot[] SLOTS={EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
    private static final Item[] ARMOR={Items.IRON_HELMET,Items.IRON_CHESTPLATE,Items.IRON_LEGGINGS,Items.IRON_BOOTS};
    public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{
            level=server.overworld();forced=!level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(0,0));
            if(forced)level.setChunkForced(0,0,true);level.getChunk(0,0);
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{if(!done&&level!=null&&++ticks==40)run();});
    }
    private void run(){Throwable failure=null;try{
        var registry=level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        magic=registry.getOrThrow(Content.MAGIC_PROTECTION);var projectile=registry.getOrThrow(Enchantments.PROJECTILE_PROTECTION);
        require(magic.value().definition().equals(projectile.value().definition()),"all native weight, levels, costs, supported items and slot rules match Projectile Protection");
        require(magic.value().getMaxLevel()==4&&magic.value().getWeight()==5,"natural levels I-IV and weight five");
        var magicTags=magic.tags().collect(java.util.stream.Collectors.toSet());
        var projectileTags=projectile.tags().collect(java.util.stream.Collectors.toSet());
        if(!magicTags.equals(projectileTags))throw new AssertionError("acquisition tags differ: magic="+magicTags+" projectile="+projectileTags);
        require(true,"all runtime acquisition, exclusive-set and tooltip tags match Projectile Protection");
        for(var tag:List.of(EnchantmentTags.IN_ENCHANTING_TABLE,EnchantmentTags.TRADEABLE,EnchantmentTags.ON_RANDOM_LOOT,
                EnchantmentTags.ON_MOB_SPAWN_EQUIPMENT,EnchantmentTags.ON_TRADED_EQUIPMENT,EnchantmentTags.NON_TREASURE))
            require(magic.is(tag),"native acquisition pool includes magic protection: "+tag.location());
        for(var key:List.of(Enchantments.PROTECTION,Enchantments.FIRE_PROTECTION,Enchantments.BLAST_PROTECTION,Enchantments.PROJECTILE_PROTECTION)){
            var other=registry.getOrThrow(key);
            require(!Enchantment.areCompatible(magic,other)&&!Enchantment.areCompatible(other,magic),"mutual native protection conflict: "+key.identifier());
        }
        require(Enchantment.areCompatible(magic,registry.getOrThrow(Enchantments.UNBREAKING)),"non-protection enchants remain compatible");
        for(var item:List.of(Items.IRON_HELMET,Items.DIAMOND_CHESTPLATE,Items.IRON_LEGGINGS,Items.IRON_BOOTS,Items.BOOK,Items.BOW,Items.SHIELD)){
            var stack=new ItemStack(item);
            for(int cost=1;cost<=50;cost++){
                var options=EnchantmentHelper.getAvailableEnchantmentResults(cost,stack,Stream.of(magic,projectile));
                int a=options.stream().filter(x->x.enchantment().equals(magic)).mapToInt(EnchantmentInstance::level).findFirst().orElse(0);
                int b=options.stream().filter(x->x.enchantment().equals(projectile)).mapToInt(EnchantmentInstance::level).findFirst().orElse(0);
                if(a!=b)throw new AssertionError("table costs differ: "+item+" / "+cost);
            }
            require(true,"native table eligibility and levels match for all costs 1-50: "+item);
        }
        int selected=0;var tablePool=registry.getOrThrow(EnchantmentTags.IN_ENCHANTING_TABLE);
        for(int seed=0;seed<256;seed++){
            var result=EnchantmentHelper.selectEnchantment(RandomSource.create(seed),new ItemStack(Items.GOLDEN_CHESTPLATE),10+seed%11,tablePool.stream());
            if(result.stream().anyMatch(x->x.enchantment().equals(magic))){selected++;
                require(result.stream().filter(x->!x.enchantment().equals(magic)).allMatch(x->Enchantment.areCompatible(magic,x.enchantment())),
                        "native random table roll respects protective conflicts at seed "+seed);
            }
        }
        require(selected>0,"native random enchanting table produces Magic Protection");
        checkMobEquipment();
        player=ProbeActors.create(level,new GameProfile(UUID.randomUUID(),"GV2MagicGuard"));player.initInventoryMenu();player.setGameMode(GameType.SURVIVAL);player.setPos(8.5,250,6.5);
        var applied=anvil(new ItemStack(Items.IRON_HELMET),enchanted(Items.ENCHANTED_BOOK,4)).getSlot(2).getItem();
        require(!applied.isEmpty()&&EnchantmentHelper.getItemEnchantmentLevel(magic,applied)==4,"native anvil applies Magic Protection IV book");
        var upgraded=anvil(enchanted(Items.IRON_HELMET,3),enchanted(Items.ENCHANTED_BOOK,3)).getSlot(2).getItem();
        require(EnchantmentHelper.getItemEnchantmentLevel(magic,upgraded)==4,"native equal-level III+III upgrades to IV");
        for(var key:List.of(Enchantments.PROTECTION,Enchantments.FIRE_PROTECTION,Enchantments.BLAST_PROTECTION,Enchantments.PROJECTILE_PROTECTION)){
            var helmet=new ItemStack(Items.IRON_HELMET);helmet.enchant(registry.getOrThrow(key),4);
            require(!anvil(helmet,enchanted(Items.ENCHANTED_BOOK,4)).getSlot(2).hasItem(),"anvil rejects protection conflict: "+key.identifier());
        }
        var ops=level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var restored=ItemStack.CODEC.parse(ops,ItemStack.CODEC.encodeStart(ops,applied).getOrThrow()).getOrThrow();
        require(EnchantmentHelper.getItemEnchantmentLevel(magic,restored)==4,"native item NBT keeps custom enchantment and level");
        attacker=EntityTypes.ENDERMAN.create(level,EntitySpawnReason.COMMAND);attacker.setPos(8.5,250,8.5);
        victim=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);victim.setPos(8.5,250,10.5);victim.setNoAi(true);victim.setNoGravity(true);
        victim.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);victim.setHealth(1000);level.addFreshEntity(victim);
        var sharp=registry.getOrThrow(Enchantments.SHARPNESS);var power=registry.getOrThrow(Enchantments.POWER);
        var sword=new ItemStack(Items.IRON_SWORD);sword.enchant(sharp,5);var bow=new ItemStack(Items.BOW);bow.enchant(power,5);
        var source=level.damageSources().mobAttack(attacker);var arrow=EntityTypes.ARROW.create(level,EntitySpawnReason.COMMAND);
        try{
            var projectileSource=level.damageSources().arrow(arrow,player);
            float base=(float)attacker.getAttributeValue(Attributes.ATTACK_DAMAGE);
            float plain=EnchantmentHelper.modifyDamage(level,sword,victim,source,base);
            float plainPower=EnchantmentHelper.modifyDamage(level,bow,victim,projectileSource,base);
            for(int[] levels:new int[][]{{0,0,0,0},{1,0,0,0},{2,0,0,0},{3,0,0,0},{4,0,0,0},{4,1,0,0},{2,1,1,1},{4,2,0,0},{4,3,0,0},{4,4,0,0},{4,4,1,0},{4,4,2,0},{4,4,4,4},{1000,0,0,0}}){
                equip(levels);int total=Arrays.stream(levels).sum();float scale=Math.max(0,1-.1F*total);
                require(close(AdvancedEnchantmentResistance.scale(victim),scale),"ten percent per worn level, full resistance at ten: "+Arrays.toString(levels));
                float raw=base+(plain-base)*scale;
                require(close(EnchantmentHelper.modifyDamage(level,sword,victim,source,base),raw),"Sharpness only is resisted; native damage base retained: "+total);
                require(close(EnchantmentHelper.modifyDamage(level,bow,victim,projectileSource,base),base+(plainPower-base)*scale),"Power only is resisted: "+total);
                require(EnchantmentHelper.modifyDamage(level,ItemStack.EMPTY,victim,source,base)==base,"unenchanted damage never reduced by Magic Protection: "+total);
                reset();attacker.setItemSlot(EquipmentSlot.MAINHAND,sword);
                float expected=CombatRules.getDamageAfterAbsorb(victim,raw,source,victim.getArmorValue(),(float)victim.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
                require(attacker.doHurtTarget(level,victim)&&close(1000-victim.getHealth(),expected),"native melee damage matches resisted enchantment contribution: "+total);
            }
        }finally{arrow.discard();}
        equip(new int[]{0,0,0,0});victim.setItemSlot(EquipmentSlot.MAINHAND,enchanted(Items.IRON_HELMET,4));
        require(AdvancedEnchantmentResistance.scale(victim)==1,"held enchanted armor supplies no protection");victim.setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);
        victim.setItemSlot(EquipmentSlot.CHEST,new ItemStack(Content.ADVANCED_ARMOR.get(EquipmentSlot.CHEST)));
        victim.setItemSlot(EquipmentSlot.HEAD,enchanted(Items.IRON_HELMET,4));
        require(close(AdvancedEnchantmentResistance.scale(victim),.6F),"advanced armor adds no resistance to the forty percent from Magic Protection IV");
        for(var slot:SLOTS)victim.setItemSlot(slot,new ItemStack(Content.ADVANCED_ARMOR.get(slot)));
        require(AdvancedEnchantmentResistance.scale(victim)==1,"full unenchanted advanced armor has no intrinsic enchantment resistance");
        victim.getItemBySlot(EquipmentSlot.HEAD).enchant(magic,1);
        require(close(AdvancedEnchantmentResistance.scale(victim),.9F),"full advanced armor plus Magic Protection I gives only ten percent resistance");
        victim.getItemBySlot(EquipmentSlot.HEAD).enchant(magic,2);
        require(close(AdvancedEnchantmentResistance.scale(victim),.8F),"Magic Protection II gives only twenty percent resistance on advanced armor");
        equip(new int[]{4,4,2,0});reset();var wand=new ItemStack(Content.BLOOD_WAND);wand.enchant(power,2);
        var circleSource=BloodWandItem.damageSource(player,wand);
        float expected=CombatRules.getDamageAfterAbsorb(victim,7,circleSource,victim.getArmorValue(),(float)victim.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
        var circle=new CrimsonCircle(player,victim.position(),2,circleSource,9,false,0);
        try{for(int tick=0;tick<CrimsonCircle.CHARGE_TICKS;tick++)circle.tick();}finally{circle.close();}
        require(close(1000-victim.getHealth(),expected),"actual blood-wand circle keeps seven base damage while fully blocking Power bonus");
        reset();require(victim.hurtServer(level,level.damageSources().magic(),9)&&close(1000-victim.getHealth(),9),
                "ordinary magic damage without an enchantment contribution is unchanged");
    }catch(Throwable error){failure=error;error.printStackTrace();}finally{
        done=true;if(victim!=null)victim.discard();if(attacker!=null)attacker.discard();if(player!=null)player.discard();
        if(forced)level.setChunkForced(0,0,false);
    }
    try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
            "status",failure==null?"PASS":"FAIL","checks",checks,"error",failure==null?"":failure.toString())));}catch(Exception error){throw new RuntimeException(error);}}
    private ItemStack enchanted(Item item,int level){var stack=new ItemStack(item);stack.enchant(magic,level);return stack;}
    private void checkMobEquipment(){
        for(var dimension:List.of(net.minecraft.world.level.Level.OVERWORLD,net.minecraft.world.level.Level.NETHER)){
            var world=level.getServer().getLevel(dimension);int found=0,projectiles=0;
            var reference=world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.PROJECTILE_PROTECTION);
            for(int seed=0;seed<256&&(found==0||projectiles==0);seed++){
                var mob=EntityTypes.ZOMBIE.create(world,EntitySpawnReason.COMMAND);
                try{
                    mob.setPos(6000,80,0);mob.getRandom().setSeed(seed);
                    MobEquipmentScaling.captureSpawnDistance(mob);MobEquipmentScaling.initializeAtTracking(mob);
                    for(var slot:SLOTS){
                        if(EnchantmentHelper.getItemEnchantmentLevel(magic,mob.getItemBySlot(slot))>0)found++;
                        if(EnchantmentHelper.getItemEnchantmentLevel(reference,mob.getItemBySlot(slot))>0)projectiles++;
                    }
                }finally{mob.discard();}
            }
            require(found>0&&projectiles>0,"actual mob loadout generation produces both Magic and Projectile Protection in "+dimension.identifier());
        }
    }
    private AnvilMenu anvil(ItemStack left,ItemStack right){var menu=new AnvilMenu(42,player.getInventory(),ContainerLevelAccess.NULL);menu.getSlot(0).set(left);menu.getSlot(1).set(right);return menu;}
    private void equip(int[] levels){for(int i=0;i<4;i++)victim.setItemSlot(SLOTS[i],levels[i]>0?enchanted(ARMOR[i],levels[i]):ItemStack.EMPTY);}
    private void reset(){victim.setHealth(1000);victim.damageCooldownTime=0;victim.hurtTime=0;victim.setInvulnerableTime(0);}
    private static boolean close(float a,float b){return Math.abs(a-b)<.002F;}
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
}
