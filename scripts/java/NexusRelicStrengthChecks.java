package dev.govnoshevanie2;

import com.mojang.serialization.Lifecycle;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.enchantment.*;
import java.util.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Pinned reported boots: appraise native effects, old wire copies and the real nine-relic recipe. */
final class NexusRelicStrengthChecks {
    static void run(net.minecraft.server.MinecraftServer server,List<String> checks){
        var actor=ProbeActors.create(server.overworld(),new com.mojang.authlib.GameProfile(UUID.randomUUID(),"GV2Strength"));
        actor.setPos(8.5,160,8.5);
        try{check(actor,checks);}finally{actor.removeAllEffects();actor.getInventory().clearContent();actor.discard();}
    }
    private static void check(ServerPlayer actor,List<String> checks){
        var server=actor.level().getServer();
        var nativeValue=NexusJson.object("description",NexusJson.object("text","Whispering charge"),
                "supported_items",NexusJson.array("minecraft:golden_boots"),"weight",1,"max_level",14,
                "min_cost",NexusJson.object("base",1,"per_level_above_first",1),
                "max_cost",NexusJson.object("base",60,"per_level_above_first",1),"anvil_cost",1,"slots",NexusJson.array("feet"),
                "effects",NexusJson.object(
                        "minecraft:damage_protection",NexusJson.array(NexusJson.object("effect",NexusJson.object("type","minecraft:all_of","effects",NexusJson.array(
                                NexusJson.object("type","minecraft:multiply","factor",1.7),NexusJson.object("type","minecraft:add","value",22.68))))),
                        "minecraft:damage_immunity",NexusJson.array(NexusJson.object("effect",NexusJson.object(),"requirements",NexusJson.object("type","minecraft:random_chance","chance",.1415))),
                        "minecraft:repair_with_xp",NexusJson.array(NexusJson.object("effect",NexusJson.object("type","minecraft:multiply","factor",15))),
                        "minecraft:attributes",NexusJson.array(NexusJson.object("id","govnoshevanie2:strength_check_speed","attribute","minecraft:movement_speed","operation","add_multiplied_base",
                                "amount",NexusJson.object("type","minecraft:linear","base",4.425/14,"per_level_above_first",4.425/14)))));
        var id=Govnoshevanie2.id("nexus/strength_check/enchantment/boots");
        var registry=new MappedRegistry<Enchantment>(Registries.ENCHANTMENT,Lifecycle.stable());
        var enchantment=NexusJson.decode(Enchantment.DIRECT_CODEC,nativeValue,server.registryAccess());
        var holder=registry.register(ResourceKey.create(Registries.ENCHANTMENT,id),enchantment,RegistrationInfo.BUILT_IN);
        registry.bindAllTagsToEmpty();registry.freeze();
        var savedDefinition=NexusJson.object("registry","minecraft:enchantment","id",id.toString(),"artifact_generator",4,"value",nativeValue);
        NexusArtifacts.registerDefinitions(server,NexusJson.array(savedDefinition));
        var boots=Items.GOLDEN_BOOTS.getDefaultInstance();
        EnchantmentHelper.updateEnchantments(boots,mutable->mutable.set(holder,14));
        boots.set(Content.NEXUS_ABILITY,new NexusAbility("elytra_start",new Conditions(.925,0,1,0,Flag.ANY),List.of(new Effect(
                new PositionSpec(Position.SELF_FEET,0,0,0,0),new TargetSpec(Target.SELF,Filter.PLAYER),
                new ActionSpec(Kind.HEAL,net.minecraft.resources.Identifier.withDefaultNamespace("stone"),new Parameters(2,20,0,1)))),10));
        CustomData.update(DataComponents.CUSTOM_DATA,boots,root->root.put("gv2_nexus_artifact",tag(3.422)));
        var before=boots.copy();
        double protection=20/(.2*(1-.1415))-20;
        double floor=protection+22.125+14;
        var leveled=List.of(new NexusEnchantmentUtility.Leveled(nativeValue,14));
        near(NexusEnchantmentUtility.defense(leveled,key->null),protection);
        near(NexusEnchantmentUtility.practical(leveled,key->null),floor);
        var amount=new org.apache.commons.lang3.mutable.MutableFloat(0);
        enchantment.modifyDamageProtection(actor.level(),14,boots,actor,actor.damageSources().generic(),amount);
        near(amount.floatValue(),22.68);near(CombatRules.getDamageAfterMagicAbsorb(100,amount.floatValue()),20);
        var speed=new AttributeInstance(Attributes.MOVEMENT_SPEED,unused->{});speed.setBaseValue(.1);
        EnchantmentHelper.forEachModifier(boots,EquipmentSlot.FEET,(attribute,modifier)->{if(attribute.equals(Attributes.MOVEMENT_SPEED))speed.addTransientModifier(modifier);});
        near(speed.getValue(),.5425);
        near(EnchantmentHelper.modifyDurabilityToRepairFromXp(actor.level(),boots,2),30);
        double quality=NexusArtifacts.effectiveQuality(boots,server);
        require(quality>=floor-1e-4,"reported native boots remain underpriced: "+quality+" < "+floor);
        require(NexusArtifacts.storedQuality(boots)==3.422,"effective quality mutated saved metadata");
        var client=boots.copy();NexusArtifacts.refreshClientLore(boots,client,server);
        require(ItemStack.isSameItemSameComponents(before,boots),"wire appraisal mutated original item");
        String number=java.math.BigDecimal.valueOf(quality).setScale(3,java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
        require(client.getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines().stream().anyMatch(line->
                line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr
                &&tr.getKey().equals("item.govnoshevanie2.nexus_artifact.quality")&&tr.getArgs().length==1
                &&tr.getArgs()[0] instanceof net.minecraft.network.chat.Component value&&value.getString().equals(number)),"wire header kept stale quality3.422");
        var stronger=boots.copy();EnchantmentHelper.updateEnchantments(stronger,mutable->mutable.set(holder,28));
        require(NexusArtifacts.effectiveQuality(stronger,server)>quality+20,"component cache hid upgraded native speed");
        var healing=boots.copy();healing.set(Content.NEXUS_ABILITY,new NexusAbility("tick_inventory",new Conditions(.9887,0,1,0,Flag.ANY),List.of(new Effect(
                new PositionSpec(Position.SELF_FEET,0,0,0,0),new TargetSpec(Target.SELF,Filter.PLAYER),
                new ActionSpec(Kind.HEAL,net.minecraft.resources.Identifier.withDefaultNamespace("stone"),new Parameters(8.202,20,0,1)))),8));
        require(NexusArtifacts.effectiveQuality(healing,server)>=floor+8.202*.9887*5-1e-4,"native defenses swallowed independent healing throughput");
        var wrong=Items.OAK_LOG.getDefaultInstance();wrong.set(DataComponents.ENCHANTMENTS,boots.get(DataComponents.ENCHANTMENTS));
        require(NexusArtifacts.effectiveQuality(wrong,server)==0,"unsupported log acquired armor bonuses");
        var ingredients=Collections.nCopies(9,boots);
        var output=new ArtifactRecipe().assemble(CraftingInput.of(3,3,ingredients));
        double total=9*ArtifactProgression.displayedQuality(quality),value=ArtifactItems.value(output);
        require(value>=total-1e-6&&value<=total*1.5+1e-6,"actual artifact recipe used stale input qualities: "+value+" / "+total);
        require(ItemStack.isSameItemSameComponents(before,boots),"actual recipe appraisal mutated input item");
        for(var attribute:NexusEnchantmentRules.universalAttributes()){
            double direction=Set.of("fall_damage_multiplier","burning_time").contains(attribute)?-.2:.2;
            var one=NexusJson.array(NexusJson.object("attribute","minecraft:"+attribute,"id","govnoshevanie2:test/"+attribute,"operation","add_value","amount",direction));
            require(NexusEnchantmentUtility.attributeScore(one)>0,"universal attribute lacks practical cost: "+attribute);
        }
        checks.add("Pinned quality3.422 boots: native80% EPF cap,+442.5%speed,14.15%immunity,repairXPx15 =>quality"+quality+" (floor"+floor+"); immutable wire updates, actual nine-relic recipe, upgraded-component cache, all24 universal costs and unsupported-carrier counterexample");
        executions(actor,checks);
        legacyShield(actor,checks);
        compoundDefense(actor,checks);
        directDamage(actor,checks);
        healing(actor,checks);
    }
    private static net.minecraft.nbt.CompoundTag tag(double quality){var tag=new net.minecraft.nbt.CompoundTag();tag.putInt("version",2);tag.putDouble("quality",quality);return tag;}
    private static void healing(ServerPlayer actor,List<String> checks){
        var item=Items.PRISMARINE_SHARD.getDefaultInstance();
        var effect=new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,0),new TargetSpec(Target.SELF,Filter.PLAYER),
                new ActionSpec(Kind.HEAL,net.minecraft.resources.Identifier.withDefaultNamespace("stone"),new Parameters(8.202,20,0,1)));
        var ability=new NexusAbility("tick_inventory",new Conditions(.9887,0,1,0,Flag.ANY),List.of(effect),8);item.set(Content.NEXUS_ABILITY,ability);
        CustomData.update(DataComponents.CUSTOM_DATA,item,root->root.put("gv2_nexus_artifact",tag(4)));
        double quality=NexusArtifacts.effectiveQuality(item,actor.level().getServer());
        require(quality>=35,"reported renewable healing8.202HP/sec remains quality4: "+quality);
        var rare=item.copy();rare.set(Content.NEXUS_ABILITY,new NexusAbility(ability.trigger(),new Conditions(.01,0,1,0,Flag.ANY),ability.effects(),ability.cooldownTicks()));
        require(NexusArtifacts.effectiveQuality(rare,actor.level().getServer())<quality/10,"rare healing valued as permanent throughput");
        var infrequent=item.copy();infrequent.set(Content.NEXUS_ABILITY,new NexusAbility("dimension_change",ability.conditions(),ability.effects(),ability.cooldownTicks()));
        require(NexusArtifacts.effectiveQuality(infrequent,actor.level().getServer())<quality/10,"rare trigger healing valued as inventory renewal");
        float old=actor.getHealth();try{actor.setHealth(1);NexusAbilityEffects.apply(effect.action(),actor,actor,actor.position(),item);near(actor.getHealth(),9.202);}finally{actor.setHealth(old);}
        near(NexusRelicAppraisal.programDefense(new NexusEnchantmentEffect(List.of(new NexusEnchantmentEffect.Operation("heal",8.202f,20)),.9887f),1,1,20),8.202*.9887*5);
        checks.add("Reported inventory renewal8.202HP/98.87%/8tick cooldown: real callback period20ticks, practical quality="+quality+"; actual native heal, rare chance/trigger discounts and shared legacy healing-throughput appraisal");
    }
    private static void directDamage(ServerPlayer actor,List<String> checks){
        var victim=net.minecraft.world.entity.EntityTypes.COW.create(actor.level(),net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        require(victim!=null,"native direct-damage victim creation");victim.setPos(actor.position().add(3,0,0));
        victim.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000000);victim.setHealth(victim.getMaxHealth());
        try{
            for(var kind:List.of(Kind.DAMAGE,Kind.MAGIC_DAMAGE)){
                var target=new TargetSpec(Target.DIRECT,Filter.HOSTILE);var position=new PositionSpec(Position.TARGET,0,0,0,8);
                var action=new ActionSpec(kind,net.minecraft.resources.Identifier.withDefaultNamespace("stone"),new Parameters(1000000,20,0,1));
                var item=Items.STICK.getDefaultInstance();item.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(new Effect(position,target,action)),20));
                require(NexusRelicAppraisal.quality(item,0)>=200000,"million-HP primitive damage lost actual burst floor: "+kind);
                victim.damageCooldownTime=0;victim.setInvulnerableTime(0);victim.setHealth(victim.getMaxHealth());float before=victim.getHealth();
                NexusAbilityEffects.apply(new ActionSpec(kind,action.registryId(),new Parameters(1000,20,0,1)),actor,victim,victim.position(),item);
                near(before-victim.getHealth(),1000);
                item.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(new Effect(position,new TargetSpec(Target.SELF,Filter.PLAYER),action)),20));
                require(NexusRelicAppraisal.quality(item,0)==0,"self damage was appraised as valuable offense");
            }
        }finally{victim.discard();}
        checks.add("Actual primitive DAMAGE/MAGIC_DAMAGE deals1000HP and million-HP versions keep200000burst quality, matching compound damage cadence; self damage is never a valuable offense");
    }
    private static void compoundDefense(ServerPlayer actor,List<String> checks){
        for(var payload:List.of(NexusActiveActionCatalog.Payload.BULWARK,NexusActiveActionCatalog.Payload.VITALITY)){
            var definition=NexusActiveActionCatalog.all().stream().filter(d->d.payload()==payload&&d.delivery()==NexusActiveActionCatalog.Delivery.NOVA).findFirst().orElseThrow();
            double power=payload==NexusActiveActionCatalog.Payload.BULWARK?16:1000;
            var action=new ActionSpec(Kind.ACTIVE_ACTION,definition.id(),new Parameters(power,200,4,1));
            var stack=Items.STICK.getDefaultInstance();stack.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(new Effect(
                    new PositionSpec(Position.SELF_FEET,0,0,0,4),new TargetSpec(Target.POINT,Filter.ANY),action)),20));
            require(NexusRelicAppraisal.quality(stack,0)>=(payload==NexusActiveActionCatalog.Payload.BULWARK?10000:1000),"compound defensive payload lost practical protection floor: "+payload);
        }
        var resistance=NexusJson.object("effects",NexusJson.object("minecraft:tick",NexusJson.array(NexusJson.object("effect",NexusJson.object(
                "type","minecraft:apply_mob_effect","to_apply",NexusJson.array("minecraft:resistance"),"min_amplifier",4,"max_amplifier",4,"min_duration",1,"max_duration",1)))));
        near(NexusEnchantmentUtility.defense(List.of(new NexusEnchantmentUtility.Leveled(resistance,1)),id->null),10000);
        resistance.getAsJsonObject("effects").getAsJsonArray("minecraft:tick").get(0).getAsJsonObject().add("requirements",NexusJson.object("type","minecraft:random_chance","chance",.1));
        near(NexusEnchantmentUtility.defense(List.of(new NexusEnchantmentUtility.Leveled(resistance,1)),id->null),20/.9-20);
        checks.add("Compound protection: BULWARK16 includes renewable resistanceV premium, VITALITY1000 includes1000 filledHP; native apply_mob_effect resistance has10000full-coverage value but only2.222HP at10% one-second periodic coverage");
    }
    private static void legacyShield(ServerPlayer actor,List<String> checks){
        var id=Govnoshevanie2.id("nexus/strength_check/program/legacy_shield");
        var program=new NexusEnchantmentEffect(List.of(new NexusEnchantmentEffect.Operation("totem",1584,63680)),1);
        NexusPrograms.install(actor.level().getServer(),id,program);
        var shard=Items.AMETHYST_SHARD.getDefaultInstance();shard.set(DataComponents.USE_COOLDOWN,new UseCooldown(7.8f));
        CustomData.update(DataComponents.CUSTOM_DATA,shard,root->{
            root.put("gv2_nexus_artifact",tag(8.7));var action=new net.minecraft.nbt.CompoundTag();action.putString("program",id.toString());action.putString("trigger","use");root.put("gv2_nexus_item_action",action);
        });
        var before=shard.copy();double quality=NexusArtifacts.effectiveQuality(shard,actor.level().getServer());
        require(quality>=796,"saved legacy totem796 remained at cached quality8.7: "+quality);
        var client=shard.copy();NexusArtifacts.refreshClientLore(shard,client,actor.level().getServer());
        require(ItemStack.isSameItemSameComponents(shard,before),"legacy shield wire appraisal mutated its source");
        var scaled=shard.copy();CustomData.update(DataComponents.CUSTOM_DATA,scaled,root->{var marker=root.getCompoundOrEmpty("gv2_nexus_artifact").copy();marker.putDouble("action_scale",2);root.put("gv2_nexus_artifact",marker);});
        require(NexusArtifacts.effectiveQuality(scaled,actor.level().getServer())>=1588,"legacy marker action_scale not included in practical shield quality");
        float oldAbsorption=actor.getAbsorptionAmount();var old=actor.getEffect(net.minecraft.world.effect.MobEffects.ABSORPTION);
        try{
            actor.removeEffect(net.minecraft.world.effect.MobEffects.ABSORPTION);
            require(NexusPrograms.applyAction(id,actor.level(),actor,actor,actor.position()),"legacy shield program failed to execute");
            require(actor.getAbsorptionAmount()>=796,"legacy program does not really provide796 protectedHP");
        }finally{actor.removeEffect(net.minecraft.world.effect.MobEffects.ABSORPTION);if(old!=null)actor.addEffect(new net.minecraft.world.effect.MobEffectInstance(old));actor.setAbsorptionAmount(oldAbsorption);}
        var output=new ArtifactRecipe().assemble(CraftingInput.of(3,3,Collections.nCopies(9,shard)));
        require(ArtifactItems.value(output)>=9*ArtifactProgression.displayedQuality(quality),"legacy shield recipe still used quality8.7 instead of effective shield value");
        checks.add("Pinned legacy USE totem: oldquality8.7 =>"+quality+"; actual program796 absorptionHP/3184s/7.8s cooldown, action_scale2=>1588HP, immutable wire and real artifact-recipe value");
    }
    private static void executions(ServerPlayer actor,List<String> checks){
        var item=Items.GOLDEN_BOOTS.getDefaultInstance();
        var target=new TargetSpec(Target.RANDOM,Filter.HOSTILE);
        var position=new PositionSpec(Position.RANDOM_RING,0,0,0,32.09);
        var action=new ActionSpec(Kind.SET_HEALTH,net.minecraft.resources.Identifier.withDefaultNamespace("stone"),new Parameters(0,20,1,1));
        var effect=new Effect(position,target,action);
        var ability=new NexusAbility("sprint_start",new Conditions(.9608,0,1,0,Flag.ANY),List.of(effect),12);
        item.set(Content.NEXUS_ABILITY,ability);
        CustomData.update(DataComponents.CUSTOM_DATA,item,root->root.put("gv2_nexus_artifact",tag(3.472)));
        double quality=NexusArtifacts.effectiveQuality(item,actor.level().getServer());
        require(quality>=9600,"saved zero-health execution remains common quality: "+quality);
        double previous=Double.MAX_VALUE;
        for(double health:new double[]{0,1,5,20,1000}){
            var changed=new Effect(position,target,new ActionSpec(Kind.SET_HEALTH,action.registryId(),new Parameters(health,20,1,1)));
            var sample=item.copy();sample.set(Content.NEXUS_ABILITY,new NexusAbility(ability.trigger(),ability.conditions(),List.of(changed),12));
            double current=NexusRelicAppraisal.quality(sample,0);
            require(current<previous,"lower set-health ceiling was not stronger: "+health+" => "+current);previous=current;
        }
        var calibrated=item.copy();NexusRelicAppraisal.calibrate(calibrated,.6,0);
        require(calibrated.get(Content.NEXUS_ABILITY).effects().getFirst().action().parameters().power()>1000
                &&NexusRelicAppraisal.quality(calibrated,0)<=.60001,"calibration made health ceiling more lethal instead of weakening it");
        var suicidal=item.copy();suicidal.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(new Effect(
                new PositionSpec(Position.SELF_FEET,0,0,0,0),new TargetSpec(Target.SELF,Filter.PLAYER),action)),20));
        require(NexusRelicAppraisal.quality(suicidal,0)==0,"self execution increased relic quality");
        var random=net.minecraft.util.RandomSource.create(781351);
        for(int i=0;i<512;i++)for(var generated:NexusItemAbilityGenerator.generate(item,random,0,.6).effects())
            require(generated.action().kind()!=Kind.SET_HEALTH,"common new generation still contains cheap absolute-health ceilings");
        var sword=Items.DIAMOND_SWORD.getDefaultInstance();
        var shield=new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,0),new TargetSpec(Target.SELF,Filter.PLAYER),new ActionSpec(Kind.ABSORPTION,action.registryId(),new Parameters(40,200,0,1)));
        sword.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(shield),20));
        double shieldQuality=NexusRelicAppraisal.quality(sword,0);
        for(var recipient:List.of(new TargetSpec(Target.SELF,Filter.PLAYER),new TargetSpec(Target.NEAREST,Filter.HOSTILE))){
            var repair=new Effect(position,recipient,new ActionSpec(Kind.REPAIR,action.registryId(),new Parameters(2031,20,0,1)));
            var sample=sword.copy();sample.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(shield,repair),20));
            require(NexusRelicAppraisal.quality(sample,0)>=shieldQuality,"carrier repair was treated as hostile healing");
            if(recipient.mode()==Target.SELF)previous=NexusRelicAppraisal.quality(sample,0);
            else near(NexusRelicAppraisal.quality(sample,0),previous);
        }
        var wear=new Effect(position,target,new ActionSpec(Kind.DAMAGE_ITEM,action.registryId(),new Parameters(999999,20,0,1)));
        var worn=sword.copy();worn.setDamageValue(worn.getMaxDamage()-1);
        worn.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(shield,wear),20));
        near(NexusRelicAppraisal.quality(worn,0),shieldQuality);
        require(NexusAbilityMetrics.signedUtility(worn.get(Content.NEXUS_ABILITY),worn)>=0,"saturated carrier damage still creates a penalty");
        checks.add("Absolute-health execution: saved sprint_start0HP quality="+quality+"; lower health stronger, self-death not beneficial, inverse calibration and512 common production draws avoid free executions; carrier repair ignores entity target and saturated item damage cannot discount renewable shield40");
    }
    private static void near(double actual,double expected){require(Math.abs(actual-expected)<1e-4,"native strength mismatch "+actual+" != "+expected);}
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
