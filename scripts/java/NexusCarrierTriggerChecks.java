package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import java.util.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Registry-backed carrier compatibility, saved-program repair and real runtime dispatch. */
public final class NexusCarrierTriggerChecks {
    private static final List<String> PROJECTILES=List.of("projectile_launch","projectile_hit","projectile_hit_entity","projectile_hit_block");
    private NexusCarrierTriggerChecks() {}
    public static void run(MinecraftServer server,List<String> checks){
        var excluded=List.of(Items.DIAMOND_PICKAXE,Items.DIAMOND_AXE,Items.DIAMOND_SHOVEL,Items.DIAMOND_HOE,
                Items.DIAMOND_SWORD,Items.DIAMOND_HELMET,Items.DIAMOND_CHESTPLATE,Items.DIAMOND_LEGGINGS,Items.DIAMOND_BOOTS,
                Items.APPLE,Items.COOKED_BEEF,Items.POTION,Items.MILK_BUCKET,Items.SHIELD,Items.STICK,Items.COBBLESTONE,
                Items.ARROW,Items.SPECTRAL_ARROW,Items.FIRE_CHARGE,Content.PHANTOM_ENDER_PEARL);
        for(var item:excluded)for(var event:PROJECTILES){
            var stack=item.getDefaultInstance();
            require(!NexusAbilityTriggers.compatible(event,stack),"nonprojectile carrier accepted "+event+": "+item);
            require(!NexusAbilityTriggers.candidates(stack).contains(event),"nonprojectile candidate pool contains "+event+": "+item);
        }
        checks.add("Carrier compatibility: four projectile triggers excluded from tools, weapons without projectiles, armor, food, drinks, shield, blocks, ammunition and nonthrowable custom material");
        for(var item:List.of(Items.BOW,Items.CROSSBOW,Items.TRIDENT,Items.SNOWBALL,Items.EGG,Items.ENDER_PEARL,
                Items.EXPERIENCE_BOTTLE,Items.SPLASH_POTION,Items.LINGERING_POTION,Items.WIND_CHARGE))
            for(var event:PROJECTILES)require(NexusAbilityTriggers.compatible(event,item.getDefaultInstance()),"usable projectile event removed: "+item+" / "+event);
        int customRanged=0;
        for(var item:BuiltInRegistries.ITEM)if(!BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("minecraft")
                &&(item instanceof ProjectileWeaponItem||item instanceof TridentItem)){
            for(var event:PROJECTILES)require(NexusAbilityTriggers.compatible(event,item.getDefaultInstance()),"custom projectile subclass lost "+event+": "+item);
            customRanged++;
        }
        require(customRanged>0,"fixture must cover an actual modded projectile weapon subclass");
        for(var item:List.of(Items.FISHING_ROD,Items.FIREWORK_ROCKET)){
            require(!NexusAbilityTriggers.compatible("projectile_launch",item.getDefaultInstance()),"directly constructed projectile incorrectly promises shoot callback: "+item);
            for(var event:PROJECTILES.subList(1,PROJECTILES.size()))require(NexusAbilityTriggers.compatible(event,item.getDefaultInstance()),"native collision carrier lost hit event: "+item);
        }
        checks.add("Native ranged/throwable carriers and "+customRanged+" modded subclasses retain projectile callbacks; rods/rockets retain collisions without an impossible launch callback");
        var definition=NexusActiveActionCatalog.all().stream().filter(d->d.delivery()==NexusActiveActionCatalog.Delivery.CHAIN&&!d.beneficial()).findFirst().orElseThrow();
        var chain=new Effect(new PositionSpec(Position.HIT_POINT,0,0,0,8),new TargetSpec(Target.POINT,Filter.ANY),
                new ActionSpec(Kind.ACTIVE_ACTION,definition.id(),new Parameters(4,100,6,2)));
        var old=new NexusAbility("projectile_hit",new Conditions(.45,.2,.9,0,Flag.ANY),List.of(chain),27);
        var decoded=NexusAbility.CODEC.parse(JsonOps.INSTANCE,NexusAbility.CODEC.encodeStart(JsonOps.INSTANCE,old).getOrThrow()).getOrThrow();
        for(var item:excluded){
            var stack=item.getDefaultInstance();var repaired=NexusRelicPolicy.ownerProtection(stack,decoded);
            require(NexusAbilityTriggers.compatible(repaired.trigger(),stack),"saved program repaired to another impossible trigger: "+item+" / "+repaired.trigger());
            require(repaired.effects().equals(decoded.effects())&&repaired.conditions().equals(decoded.conditions())&&repaired.cooldownTicks()==decoded.cooldownTicks(),"repair rerolled saved effects or properties: "+item);
            require(NexusRelicPolicy.ownerProtection(stack,repaired).equals(repaired),"saved trigger repair not idempotent: "+item);
            require(NexusAbility.CODEC.parse(JsonOps.INSTANCE,NexusAbility.CODEC.encodeStart(JsonOps.INSTANCE,repaired).getOrThrow()).getOrThrow().equals(repaired),"repaired program does not survive codec round trip");
        }
        require(NexusRelicPolicy.ownerProtection(Items.DIAMOND_PICKAXE.getDefaultInstance(),decoded).trigger().equals("hit_entity"),"hostile chain pickaxe must trigger from actual melee contact");
        require(NexusRelicPolicy.ownerProtection(Items.BOW.getDefaultInstance(),decoded)==decoded,"valid ranged saved trigger must remain unchanged");
        checks.add("Legacy codec repair: impossible projectile triggers become usable item interactions; hostile chain pickaxe uses hit_entity, with exact effects, conditions, cooldown and subsequent codec stability preserved");
        var draws=List.of(Items.DIAMOND_PICKAXE,Items.DIAMOND_AXE,Items.DIAMOND_SHOVEL,Items.DIAMOND_HOE,
                Items.DIAMOND_SWORD,Items.DIAMOND_HELMET,Items.DIAMOND_CHESTPLATE,Items.APPLE,
                Items.COOKED_BEEF,Items.POTION,Items.STICK,Items.COBBLESTONE,Items.BOW,Items.CROSSBOW,Items.SNOWBALL,Items.FISHING_ROD);
        var random=RandomSource.create(0x4341525249455253L);int generated=0;
        for(var item:draws)for(int draw=0;draw<64;draw++){
            var stack=item.getDefaultInstance();var ability=NexusItemAbilityGenerator.generate(stack,random,0,.5);
            require(NexusAbilityTriggers.compatible(ability.trigger(),stack),"production generator selected impossible carrier trigger: "+item+" / "+ability.trigger());
            if(excluded.contains(item))require(!NexusAbilityTriggers.projectileEvent(ability.trigger()),"production nonprojectile draw retained projectile trigger");
            generated++;
        }
        checks.add("Production generator: "+generated+" fixed-seed draws across sixteen native item capabilities all have executable carrier triggers");
        runtime(server,checks);
    }
    private static void runtime(MinecraftServer server,List<String> checks){
        var actor=ProbeActors.create(server.overworld(),new GameProfile(UUID.randomUUID(),"GV2Carrier"));
        server.overworld().getChunk(0,0);actor.setPos(.5,100,.5);
        var pickaxe=Items.DIAMOND_PICKAXE.getDefaultInstance();
        var healing=new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,4),new TargetSpec(Target.SELF,Filter.LIVING),
                new ActionSpec(Kind.HEAL,Identifier.withDefaultNamespace("stone"),new Parameters(4,100,0,1)));
        var old=new NexusAbility("projectile_hit",Conditions.ALWAYS,List.of(healing),0);pickaxe.set(Content.NEXUS_ABILITY,old);
        try{
            actor.setItemSlot(EquipmentSlot.MAINHAND,Items.BOW.getDefaultInstance());actor.setItemSlot(EquipmentSlot.OFFHAND,pickaxe);actor.setHealth(10);
            NexusAbilityRuntime.fire("projectile_hit",actor,null,actor.position(),null);
            require(actor.getHealth()==10,"offhand pickaxe activated on projectile event from another held item");
            var repaired=pickaxe.get(Content.NEXUS_ABILITY);
            require(repaired.trigger().equals("block_break")&&repaired.effects().equals(old.effects()),"runtime did not persist the usable utility-pickaxe repair");
            NexusAbilityRuntime.fire("block_break",actor,null,actor.position(),pickaxe);
            require(actor.getHealth()==14,"repaired saved pickaxe did not execute its real block-break effect");
            checks.add("Actual runtime: bow-owner projectile callback cannot activate offhand pickaxe; saved program is repaired once and its unchanged heal executes on block_break");
        }finally{actor.getInventory().clearContent();actor.discard();}
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
