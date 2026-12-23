package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import java.util.*;

/** Actual native player damage/mitigation and the separate wolf-body equipment route. */
final class ElectricArmorWearChecks {
    private static final List<EquipmentSlot> SLOTS=List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET);
    private record Applied(Holder<Attribute> attribute,net.minecraft.resources.Identifier id) {}
    static void run(MinecraftServer server,List<String> checks){
        var level=server.overworld();var profile=new GameProfile(UUID.randomUUID(),"GV2Electric");
        ProbeActors.create(level,profile).discard(); // Ledger identity, without Fabric's unconditional damage immunity.
        var actor=new ServerPlayer(server,level,profile,net.minecraft.server.level.ClientInformation.createDefault());
        new ProbePackets(actor);actor.initInventoryMenu();
        actor.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var attacker=EntityTypes.ZOMBIE.create(level,EntitySpawnReason.COMMAND);
        require(attacker!=null,"native electrical armor attacker creation");actor.setPos(8.5,160,8.5);attacker.setPos(11.5,160,8.5);
        actor.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
        var applied=new ArrayList<Applied>();
        var electric=level.damageSources().lightningBolt();var melee=level.damageSources().mobAttack(attacker);
        require(ElectricDamage.isElectric(electric)&&!electric.is(DamageTypeTags.BYPASSES_ARMOR)&&!ElectricDamage.isElectric(melee),"electric classification must not change native armor bypass policy");
        var sets=List.of(
                Map.of(EquipmentSlot.HEAD,Items.IRON_HELMET,EquipmentSlot.CHEST,Items.IRON_CHESTPLATE,EquipmentSlot.LEGS,Items.IRON_LEGGINGS,EquipmentSlot.FEET,Items.IRON_BOOTS),
                Map.of(EquipmentSlot.HEAD,Content.STEEL_EQUIPMENT.get("steel_helmet"),EquipmentSlot.CHEST,Content.STEEL_EQUIPMENT.get("steel_chestplate"),EquipmentSlot.LEGS,Content.STEEL_EQUIPMENT.get("steel_leggings"),EquipmentSlot.FEET,Content.STEEL_EQUIPMENT.get("steel_boots")),
                Content.ADVANCED_ARMOR);
        try{
            actor.setGameMode(GameType.SURVIVAL);
            for(int set=0;set<sets.size();set++){
                clear(actor,applied);
                for(var slot:SLOTS){
                    var stack=sets.get(set).get(slot).getDefaultInstance();stack.setDamageValue(7+slot.ordinal());actor.setItemSlot(slot,stack);
                    // The test runs within one server callback; apply the same native item
                    // modifiers equipment detection would install at the following tick.
                    stack.forEachModifier(slot,(attribute,modifier)->{var instance=actor.getAttribute(attribute);if(instance!=null){instance.removeModifier(modifier.id());instance.addTransientModifier(modifier);applied.add(new Applied(attribute,modifier.id()));}});
                }
                var before=damage(actor);float expected=CombatRules.getDamageAfterAbsorb(actor,12,electric,actor.getArmorValue(),(float)actor.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
                float actual=hit(actor,electric,12);
                require(actual>0&&actual<12&&Math.abs(actual-expected)<.001,"electrical health mitigation changed for armor set"+set+": "+actual+" != "+expected);
                require(damage(actor).equals(before),"electrical contact consumed armor durability in set"+set);
                float ordinary=hit(actor,melee,12);require(ordinary>0,"ordinary melee native control did not hurt");
                for(var slot:SLOTS)require(actor.getItemBySlot(slot).getDamageValue()>before.get(slot),"ordinary melee must still wear each armor slot: "+slot+" / set"+set);
                before=damage(actor);
                var bolts=new HashSet<UUID>();for(var bolt:level.getEntitiesOfClass(LightningBolt.class,new AABB(actor.blockPosition()).inflate(4)))bolts.add(bolt.getUUID());
                actor.setHealth(actor.getMaxHealth());actor.setInvulnerableTime(0);actor.damageCooldownTime=0;
                try{new NexusEnchantmentEffect(List.of(new NexusEnchantmentEffect.Operation("thunder",12,20)),1).applyAction(level,attacker,actor,actor.position());
                    require(damage(actor).equals(before)&&actor.getHealth()<actor.getMaxHealth(),"legacy electrical artifact thunder changed armor wear/damage semantics");
                }finally{for(var bolt:level.getEntitiesOfClass(LightningBolt.class,new AABB(actor.blockPosition()).inflate(4)))if(!bolts.contains(bolt.getUUID()))bolt.discard();}
                var definition=NexusActiveActionCatalog.all().stream().filter(d->d.payload()==NexusActiveActionCatalog.Payload.THUNDER).findFirst().orElseThrow();
                actor.setHealth(actor.getMaxHealth());actor.setInvulnerableTime(0);actor.damageCooldownTime=0;
                NexusActivePayloads.apply(definition,new NexusAbility.ActionSpec(NexusAbility.Kind.ACTIVE_ACTION,definition.id(),new NexusAbility.Parameters(12,20,3,1)),attacker,actor,actor.position(),ItemStack.EMPTY);
                require(damage(actor).equals(before)&&actor.getHealth()<actor.getMaxHealth(),"magic-based compound thunder must retain its existing zero armor wear");actor.removeAllEffects();
            }
            for(var mode:List.of(GameType.CREATIVE,GameType.SPECTATOR)){
                actor.setGameMode(mode);var before=damage(actor);float health=actor.getHealth();actor.damageCooldownTime=0;actor.setInvulnerableTime(0);
                require(!actor.hurtServer(level,electric,12)&&actor.getHealth()==health&&damage(actor).equals(before),"electrical guard changed native "+mode+" immunity");
            }
            actor.setGameMode(GameType.SURVIVAL);
            var wolf=EntityTypes.WOLF.create(level,EntitySpawnReason.COMMAND);require(wolf!=null,"native armored wolf creation");wolf.setPos(8.5,160,11.5);
            try{
                wolf.tame(actor);wolf.setHealth(wolf.getMaxHealth());
                var body=Items.WOLF_ARMOR.getDefaultInstance();body.setDamageValue(13);wolf.setItemSlot(EquipmentSlot.BODY,body);
                float before=wolf.getHealth();require(wolf.hurtServer(level,electric,12),"native wolf electrical impact rejected");
                require(body.getDamageValue()==13&&wolf.getHealth()==before,"electrical wolf BODY armor must retain native full mitigation without wear");
                wolf.damageCooldownTime=0;wolf.setInvulnerableTime(0);wolf.hurtServer(level,melee,12);
                require(body.getDamageValue()>13,"ordinary melee stopped wearing native wolf BODY armor");
            }finally{wolf.discard();}
            checks.add("Actual electrical armor wear: iron/steel/advanced fullsets preserve all four durability values while retaining native HP mitigation; ordinary melee still wears all slots, legacy electrical thunder and magic-based compound thunder keepzero wear; creative/spectator immunity and native wolf BODY route covered");
        }finally{clear(actor,applied);actor.removeAllEffects();actor.getInventory().clearContent();actor.discard();attacker.discard();}
    }
    private static float hit(ServerPlayer actor,DamageSource source,float amount){actor.removeAllEffects();actor.setHealth(actor.getMaxHealth());actor.setAbsorptionAmount(0);actor.damageCooldownTime=0;actor.setInvulnerableTime(0);float before=actor.getHealth();require(actor.hurtServer(actor.level(),source,amount),"native damage rejected");return before-actor.getHealth();}
    private static Map<EquipmentSlot,Integer> damage(ServerPlayer actor){var result=new EnumMap<EquipmentSlot,Integer>(EquipmentSlot.class);for(var slot:SLOTS)result.put(slot,actor.getItemBySlot(slot).getDamageValue());return result;}
    private static void clear(ServerPlayer actor,List<Applied> applied){for(var value:applied){var instance=actor.getAttribute(value.attribute());if(instance!=null)instance.removeModifier(value.id());}applied.clear();for(var slot:SLOTS)actor.setItemSlot(slot,ItemStack.EMPTY);}
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
