package dev.govnoshevanie2;

import com.google.gson.*;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Lifecycle;
import java.util.*;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.phys.Vec3;

/** Pinned slot22 mace mechanics, without committing inventory/player data or publishing a registry. */
final class NexusReportedMaceChecks {
    // Exact exported native effect definition; only the cosmetic description is anonymised.
    private static final String DEFINITION="""
{"description":{"text":"Reported mace native fixture"},"supported_items":"#minecraft:enchantable/mace","slots":["mainhand"],"weight":7,"max_level":16,"min_cost":{"base":17,"per_level_above_first":2},"max_cost":{"base":46,"per_level_above_first":2},"anvil_cost":8,"effects":{"minecraft:attributes":[{"id":"govnoshevanie2:nexus/15/enchantment/2/0","attribute":"minecraft:attack_knockback","amount":{"type":"minecraft:linear","base":0.01679980677853726,"per_level_above_first":0.015771061029569787},"operation":"add_value"}],"minecraft:repair_with_xp":[{"effect":{"type":"minecraft:multiply","factor":{"type":"minecraft:linear","base":2.0,"per_level_above_first":1.0}}}],"minecraft:item_damage":[{"effect":{"type":"minecraft:remove_binomial","chance":{"type":"minecraft:fraction","numerator":{"type":"minecraft:linear","base":0.11663405278649405,"per_level_above_first":0.11663405278649405},"denominator":{"type":"minecraft:linear","base":1.116634052786494,"per_level_above_first":0.11663405278649405}}}}],"minecraft:damage":[{"effect":{"type":"minecraft:all_of","effects":[{"type":"minecraft:add","value":{"type":"minecraft:fraction","numerator":{"type":"minecraft:linear","base":1.1250541881807616,"per_level_above_first":0.8154623883085983},"denominator":2}},{"type":"minecraft:exponential","base":{"type":"minecraft:linear","base":1.05,"per_level_above_first":0.05},"exponent":1}]}}]}}
""";
    static void run(MinecraftServer server,List<String> checks){
        var level=server.overworld();var id=Govnoshevanie2.id("nexus/reported_mace/enchantment/2");
        var value=JsonParser.parseString(DEFINITION).getAsJsonObject();var originalDefinition=value.deepCopy();
        var nativeValue=NexusJson.decode(Enchantment.DIRECT_CODEC,value,server.registryAccess());
        var registry=new MappedRegistry<Enchantment>(Registries.ENCHANTMENT,Lifecycle.stable());
        var holder=registry.register(ResourceKey.create(Registries.ENCHANTMENT,id),nativeValue,RegistrationInfo.BUILT_IN);
        registry.bindAllTagsToEmpty();registry.freeze();
        NexusArtifacts.registerDefinitions(server,NexusJson.array(NexusJson.object("registry","minecraft:enchantment","id",id.toString(),"value",value,"artifact_generator",4)));
        var reported=Items.MACE.getDefaultInstance();var ordinary=Items.MACE.getDefaultInstance();
        var tool=reported.get(DataComponents.TOOL);require(tool!=null,"native mace must carry its mining TOOL");
        reported.set(DataComponents.TOOL,new Tool(tool.rules(),12030598709248F,tool.damagePerBlock(),tool.canDestroyBlocksInCreative()));
        reported.set(DataComponents.MAX_DAMAGE,Integer.MAX_VALUE);reported.set(DataComponents.DAMAGE,0);
        reported.set(DataComponents.ATTRIBUTE_MODIFIERS,reported.get(DataComponents.ATTRIBUTE_MODIFIERS).withModifierAdded(Attributes.WATER_MOVEMENT_EFFICIENCY,new AttributeModifier(Govnoshevanie2.id("artifact/reported_mace_water"),1,AttributeModifier.Operation.ADD_VALUE),EquipmentSlotGroup.MAINHAND));
        reported.enchant(holder,2);
        NexusArtifacts.applyArtifact(reported,new NexusArtifacts.Stats(0,0,0,0,0));
        var saved=reported.copy();double quality=NexusArtifacts.appraisedQuality(reported,server);
        require(Math.abs(quality-601529909259.2147)<10,"reported mace practical quality must be explained by exact TOOL/durability values: "+quality);
        double miningQuality=(reported.get(DataComponents.TOOL).defaultMiningSpeed()-ordinary.get(DataComponents.TOOL).defaultMiningSpeed())/20;
        require(quality>=miningQuality&&quality<miningQuality+100,"mace enormous practical Q must be mining/durability, independent of melee damage");
        var profile=new GameProfile(UUID.randomUUID(),"GV2ReportedMace");
        // FakePlayer deliberately skips native equipment/cooldown ticking. Register
        // the Ledger identity, then exercise a real ServerPlayer and its doTick path.
        ProbeActors.create(level,profile).discard();
        var actor=new net.minecraft.server.level.ServerPlayer(server,level,profile,
                net.minecraft.server.level.ClientInformation.createDefault());
        new ProbePackets(actor);actor.setNoGravity(true);actor.setPermanentlyInvulnerable(true);
        var cow=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);require(cow!=null,"native mace target");
        try{
            var at=level.getRespawnData().pos();actor.setPos(at.getX()+.5,at.getY()+12,at.getZ()+.5);cow.setPos(actor.position().add(0,0,2));cow.setNoAi(true);
            cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);cow.getAttribute(Attributes.ARMOR).setBaseValue(0);cow.getAttribute(Attributes.ARMOR_TOUGHNESS).setBaseValue(0);cow.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);cow.setHealth(100);
            double add=(1.1250541881807616+.8154623883085983)/2,factor=1.1;
            float helperOrdinary=EnchantmentHelper.modifyDamage(level,ordinary,cow,level.damageSources().playerAttack(actor),6);
            float helperReported=EnchantmentHelper.modifyDamage(level,reported,cow,level.damageSources().playerAttack(actor),6);
            near(helperOrdinary,6,"ordinary native mace helper");near(helperReported,(6+add)*factor,"reported level2 native helper");
            float attackOrdinary=attack(level,actor,cow,ordinary),attackReported=attack(level,actor,cow,reported);
            require(attackOrdinary>0&&attackOrdinary<20&&attackReported>attackOrdinary&&attackReported<20,"real grounded charged native mace attacks must have ordinary HP-scale damage");
            near(attackOrdinary,helperOrdinary,"ordinary actual player hit vs native helper");near(attackReported,helperReported,"reported actual player hit vs native helper");
            List<String> damageRows=null;
            for(int repeat=0;repeat<32;repeat++){
                var client=reported.copy();NexusArtifacts.refreshClientLore(reported,client,server);var found=new ArrayList<String>();
                for(var line:client.getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines())extract(line,found,factor,add*factor);
                require(!found.isEmpty(),"reported native enchantment must explain actual melee damage in client lore");
                if(damageRows==null)damageRows=List.copyOf(found);else require(damageRows.equals(found),"repeated client lore projection corrupted cached enchantment numeric values");
            }
            require(value.equals(originalDefinition)&&ItemStack.isSameItemSameComponents(reported,saved),"read-only client projection mutated source native definition or existing mace");
            near(EnchantmentHelper.modifyDamage(level,reported,cow,level.damageSources().playerAttack(actor),6),helperReported,"lore projection changed real native enchantment damage");
            checks.add("Reported mace slot22: native level2 damage helper ordinary="+helperOrdinary+" reported="+helperReported+"; actual grounded fully charged ServerPlayer.attack cow HP ordinary="+attackOrdinary+" reported="+attackReported+"; native affine x"+factor+" +"+(add*factor)+"; 32 immutable repeated client damage rows="+damageRows);
            checks.add("Reported mace practical Q="+quality+" comes from TOOL.defaultMiningSpeed12030598709248 /20="+miningQuality+" plus native durability2147483647; water movement modifier1 adds no attack damage; no conclusion about unobserved main-server live cache follows from this isolated exact-definition fixture");
        }finally{actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);actor.discard();cow.discard();}
    }
    private static float attack(ServerLevel level,net.minecraft.server.level.ServerPlayer actor,net.minecraft.world.entity.animal.cow.Cow cow,ItemStack stack){
        actor.setItemInHand(InteractionHand.MAIN_HAND,stack.copy());
        for(int tick=0;tick<80;tick++)actor.doTick();
        actor.setOnGround(true);actor.setSprinting(false);actor.fallDistance=0;actor.setDeltaMovement(Vec3.ZERO);
        cow.damageCooldownTime=0;cow.setHealth(100);float before=cow.getHealth();actor.attack(cow);return before-cow.getHealth();
    }
    private static void extract(Component line,List<String> found,double expectedFactor,double expectedOffset){
        if(line.getContents() instanceof TranslatableContents tr){
            if(tr.getKey().equals(NexusEnchantmentLore.PREFIX+"affine")&&tr.getArgs().length==3&&tr.getArgs()[0] instanceof Component label&&label.getContents() instanceof TranslatableContents kind&&kind.getKey().equals(NexusEnchantmentLore.PREFIX+"component.damage")){
                String factor=String.valueOf(tr.getArgs()[1]),offset=String.valueOf(tr.getArgs()[2]);
                require(Math.abs(Double.parseDouble(factor)-expectedFactor)<.001&&Math.abs(Double.parseDouble(offset)-expectedOffset)<.001,"mace lore damage row lies about native affine: "+factor+" "+offset);
                found.add("attack damage x"+factor+" "+offset);
            }
            for(var argument:tr.getArgs())if(argument instanceof Component child)extract(child,found,expectedFactor,expectedOffset);
        }
        for(var child:line.getSiblings())extract(child,found,expectedFactor,expectedOffset);
    }
    private static void near(double actual,double expected,String reason){require(Math.abs(actual-expected)<.001,reason+": "+actual+" != "+expected);}
    private static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
}
