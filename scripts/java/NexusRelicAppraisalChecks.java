package dev.govnoshevanie2;

import java.util.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.minecraft.world.effect.MobEffects;
import static dev.govnoshevanie2.NexusAbility.*;

/** Pinned real sample programs from the pre-appraisal report, not rerolled substitutes. */
final class NexusRelicAppraisalChecks {
    static void run(ServerPlayer actor,List<String> checks) {
        absorption(actor,checks);
        savedCrossbow(actor,checks);
        temporaryBowPower(actor,checks);
        var rune=Items.TRIDENT.getDefaultInstance();
        var action=new ActionSpec(Kind.ACTIVE_ACTION,Govnoshevanie2.id("active/life_siphon_rune"),new Parameters(19.387483496906576,88,3.190080589158611,2));
        // Historical sample8's trident mining event is now forbidden. Use a valid combat
        // event with the same20-tick appraisal opportunity; keep every effect parameter.
        rune.set(Content.NEXUS_ABILITY,new NexusAbility("hit_entity",new Conditions(.9607732320546041,0,1,0,Flag.ANY),
                List.of(new Effect(new PositionSpec(Position.AIM,0,0,0,8.065827491516185),new TargetSpec(Target.POINT,Filter.ANY),action)),12));
        double runeQuality=NexusRelicAppraisal.quality(rune,0);
        require(runeQuality>=10&&runeQuality<=15,"saved two-pulse life siphon must appraise10..15: "+runeQuality);
        var speed=Items.ENCHANTED_BOOK.getDefaultInstance();
        var speedAction=new ActionSpec(Kind.SPEED,Identifier.withDefaultNamespace("stone"),new Parameters(338.82389642873625,105,1.1800361407134519,2));
        var original=new NexusAbility("tick_equipped",new Conditions(.9631488791703446,0,1,0,Flag.ANY),
                List.of(new Effect(new PositionSpec(Position.BEHIND,-.1521348732665014,0,0,4.673649078658864),new TargetSpec(Target.SELF,Filter.PLAYER),speedAction)),64);
        speed.set(Content.NEXUS_ABILITY,original);
        double speedQuality=NexusRelicAppraisal.quality(speed,0);
        require(speedQuality>=40&&speedQuality<=50,"saved sustained Speed339 must appraise40..50: "+speedQuality);
        NexusAbilityEffects.apply(speedAction,actor,actor,actor.position(),speed);
        require(actor.getEffect(MobEffects.SPEED)!=null&&actor.getEffect(MobEffects.SPEED).getAmplifier()==338
                &&actor.getEffect(MobEffects.SPEED).getDuration()==105,"pinned native Speed339 effect differs from appraisal inputs");
        actor.removeEffect(MobEffects.SPEED);
        var conditioned=new NexusAbility(original.trigger(),new Conditions(.01,0,1,0,Flag.ANY),original.effects(),original.cooldownTicks());
        speed.set(Content.NEXUS_ABILITY,conditioned);
        require(NexusRelicAppraisal.quality(speed,0)<speedQuality,"rare proc was valued as permanent speed");
        speed.set(Content.NEXUS_ABILITY,original);
        var calibration=NexusRelicAppraisal.calibrate(speed,.6,0);
        var calibrated=speed.get(Content.NEXUS_ABILITY);
        require(calibration.scale()<1&&NexusRelicAppraisal.quality(speed,0)<=.600001,"common rarity budget retained Speed339");
        require(calibrated.conditions().equals(original.conditions())&&calibrated.cooldownTicks()==original.cooldownTicks()
                &&calibrated.trigger().equals(original.trigger())&&calibrated.effects().getFirst().target().equals(original.effects().getFirst().target()),"calibration rewrote trigger/chance/conditions/target");
        speed.set(Content.NEXUS_ABILITY,new NexusAbility(original.trigger(),original.conditions(),List.of(new Effect(
                original.effects().getFirst().position(),original.effects().getFirst().target(),new ActionSpec(Kind.SPEED,
                Identifier.withDefaultNamespace("stone"),new Parameters(10000,105,1,1)))),64));
        require(NexusRelicAppraisal.quality(speed,0)>speedQuality*10,"practical appraisal has an artificial upper tier");
        var lightning=Items.ECHO_SHARD.getDefaultInstance();lightning.set(Content.NEXUS_ABILITY,new NexusAbility("tick_low_hunger",Conditions.ALWAYS,
                List.of(new Effect(new PositionSpec(Position.ABOVE,.029346694439609904,0,0,1.369861790444326),
                new TargetSpec(Target.POINT,Filter.ANY),new ActionSpec(Kind.LIGHTNING,Identifier.withDefaultNamespace("stone"),new Parameters(.8391102842897902,131,1.3575857286960036,1)))),51));
        require(NexusRelicAppraisal.quality(lightning,0)<=.100001,"lightning above owner inflated positive benefit");
        require(NexusRelicAppraisal.quality(lightning,0)>=.099999,"owner-lightning hazard lost its weak practical rating");
        require(NexusRelicAppraisal.quality(lightning,5)<NexusArtifactQuality.qualityFromUtility(5),
                "new generation policy discarded the downside of saved owner-lightning next to independent bonuses");
        var poison=Items.ECHO_SHARD.getDefaultInstance();
        poison.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(new Effect(
                new PositionSpec(Position.SELF_FEET,0,0,0,1),new TargetSpec(Target.SELF,Filter.PLAYER),
                new ActionSpec(Kind.MOB_EFFECT,Identifier.withDefaultNamespace("poison"),new Parameters(0,200,1,1)))),20));
        require(NexusRelicAppraisal.quality(poison,5)<NexusArtifactQuality.qualityFromUtility(5),"harmful owner status did not reduce independent bonuses");
        require(Math.abs(NexusArtifactQuality.weight(0,1)-50)<1e-10&&Math.abs(NexusArtifactQuality.weight(1,1)-10)<1e-10
                &&Math.abs(NexusArtifactQuality.weight(2,1)-2)<1e-10,"appraisal changed rarity weights50/10/2");
        checks.add("practical appraisal: saved rune="+runeQuality+", native Speed339="+speedQuality+"; low-budget calibration preserves chance/conditions and removes extreme power; owner-lightning risk and unbounded-strength counterexamples; original50/10/2 rarity weights retained");
    }
    private static void absorption(ServerPlayer actor,List<String> checks){
        var item=Items.STICK.getDefaultInstance();
        var effect=new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,0),new TargetSpec(Target.SELF,Filter.PLAYER),
                new ActionSpec(Kind.MOB_EFFECT,Identifier.withDefaultNamespace("absorption"),new Parameters(3929,720000,0,1)));
        item.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(effect),20));
        double quality=NexusRelicAppraisal.quality(item,0);
        require(quality>=15720,"ten-hour Absorption3930 cannot appraise as quality11: "+quality);
        float oldAbsorption=actor.getAbsorptionAmount();
        try{
            NexusAbilityEffects.apply(effect.action(),actor,actor,actor.position(),item);
            require(actor.getEffect(MobEffects.ABSORPTION)!=null&&actor.getEffect(MobEffects.ABSORPTION).getAmplifier()==3929
                    &&actor.getEffect(MobEffects.ABSORPTION).getDuration()==720000,"native absorption level/duration match the saved program");
            require(actor.getAbsorptionAmount()>=15720,"native actor really receives15720 protective HP: "+actor.getAbsorptionAmount());
            var rare=new Conditions(.000001,0,1,0,Flag.ANY);
            var rareItem=item.copy();rareItem.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",rare,List.of(effect),20));
            require(NexusRelicAppraisal.quality(rareItem,0)<quality/10,"extremely rare absorption has lower practical coverage");
            var brief=item.copy();brief.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(new Effect(effect.position(),effect.target(),
                    new ActionSpec(Kind.TOTEM,effect.action().registryId(),new Parameters(3929,1,0,1)))),12000));
            require(NexusRelicAppraisal.quality(brief,0)<quality/100,"one-tick shield with ten-minute cooldown is not valued as permanent");
            var bigger=item.copy();bigger.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(new Effect(effect.position(),effect.target(),
                    new ActionSpec(Kind.TOTEM,effect.action().registryId(),new Parameters(7859,720000,0,1)))),20));
            require(NexusRelicAppraisal.quality(bigger,0)>=quality*2,"defensive appraisal has no artificial quality cap");
            var nativeEntry=com.google.gson.JsonParser.parseString("{\"effects\":{\"minecraft:tick\":[{\"effect\":{\"type\":\"minecraft:apply_mob_effect\",\"to_apply\":[\"minecraft:absorption\"],\"min_amplifier\":3929,\"max_amplifier\":3929,\"min_duration\":36000,\"max_duration\":36000}}]}}").getAsJsonObject();
            var leveled=List.of(new NexusEnchantmentUtility.Leveled(nativeEntry,1));
            require(NexusEnchantmentUtility.defense(leveled,id->null)>=15720,"native enchantment absorption receives the same protective HP floor");
            var conditional=nativeEntry.deepCopy();var entry=conditional.getAsJsonObject("effects").getAsJsonArray("minecraft:tick").get(0).getAsJsonObject();
            entry.addProperty("enchanted","attacker");entry.addProperty("affected","victim");
            require(NexusEnchantmentUtility.defense(List.of(new NexusEnchantmentUtility.Leveled(conditional,1)),id->null)==0,"shielding the opponent is not appraised as owner immortality");
            var program=new NexusEnchantmentEffect(List.of(new NexusEnchantmentEffect.Operation("totem",31432,720000)),1);
            require(NexusRelicAppraisal.programDefense(program,1,1,20)>=15720,"legacy totem programs receive practical shield appraisal");
            checks.add("Absorption3930/10h: native15720 protectiveHP, quality="+quality+"; brief/rare conditions discounted, higher strength uncapped, native enchantment/legacy paths covered, opponent shielding excluded");
        }finally{actor.removeEffect(MobEffects.ABSORPTION);actor.setAbsorptionAmount(oldAbsorption);}
    }
    private static void savedCrossbow(ServerPlayer actor,List<String> checks) {
        final com.google.gson.JsonObject fixture;
        try(var stream=NexusRelicAppraisalChecks.class.getResourceAsStream("/nexus-crossbow-appraisal.json")) {
            require(stream!=null,"missing pinned crossbow fixture");
            fixture=com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(stream,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        } catch(java.io.IOException failure) {throw new RuntimeException(failure);}
        var server=actor.level().getServer();var access=server.registryAccess();
        var definitions=fixture.getAsJsonArray("generated_definitions");
        var definition=definitions.get(0).getAsJsonObject();
        var id=Identifier.parse(definition.get("id").getAsString());
        var enchantment=NexusJson.decode(net.minecraft.world.item.enchantment.Enchantment.DIRECT_CODEC,definition.get("value"),access);
        var registry=new net.minecraft.core.MappedRegistry<net.minecraft.world.item.enchantment.Enchantment>(net.minecraft.core.registries.Registries.ENCHANTMENT,com.mojang.serialization.Lifecycle.stable());
        var holder=registry.register(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.ENCHANTMENT,id),enchantment,net.minecraft.core.RegistrationInfo.BUILT_IN);
        var meleeDefinition=definition.deepCopy();meleeDefinition.addProperty("id","govnoshevanie2:nexus/appraisal/enchantment/melee");
        var meleeValue=meleeDefinition.getAsJsonObject("value");meleeValue.add("supported_items",NexusJson.array("minecraft:diamond_sword"));
        meleeValue.add("effects",NexusJson.object("minecraft:damage",NexusJson.array(NexusJson.object("effect",NexusJson.object("type","minecraft:add","value",8)))));
        var meleeHolder=registry.register(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.ENCHANTMENT,Identifier.parse(meleeDefinition.get("id").getAsString())),
                NexusJson.decode(net.minecraft.world.item.enchantment.Enchantment.DIRECT_CODEC,meleeValue,access),net.minecraft.core.RegistrationInfo.BUILT_IN);
        var chargeDefinition=definition.deepCopy();chargeDefinition.addProperty("id","govnoshevanie2:nexus/appraisal/enchantment/charge");
        var chargeValue=chargeDefinition.getAsJsonObject("value");
        chargeValue.add("effects",NexusJson.object("minecraft:crossbow_charge_time",NexusJson.object("type","minecraft:multiply","factor",.5)));
        var chargeHolder=registry.register(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.ENCHANTMENT,Identifier.parse(chargeDefinition.get("id").getAsString())),
                NexusJson.decode(net.minecraft.world.item.enchantment.Enchantment.DIRECT_CODEC,chargeValue,access),net.minecraft.core.RegistrationInfo.BUILT_IN);
        registry.bindAllTagsToEmpty();registry.freeze();
        var fixtureAccess=new net.minecraft.core.RegistryAccess.Frozen() {
            @Override @SuppressWarnings("unchecked")
            public <E> Optional<net.minecraft.core.Registry<E>> lookup(net.minecraft.resources.ResourceKey<? extends net.minecraft.core.Registry<? extends E>> key) {
                return key.equals(net.minecraft.core.registries.Registries.ENCHANTMENT)?Optional.of((net.minecraft.core.Registry<E>)(Object)registry):access.lookup(key);
            }
            @Override public java.util.stream.Stream<net.minecraft.core.RegistryAccess.RegistryEntry<?>> registries() {
                return java.util.stream.Stream.concat(access.registries().filter(entry->!entry.key().equals(net.minecraft.core.registries.Registries.ENCHANTMENT)),
                        java.util.stream.Stream.of(new net.minecraft.core.RegistryAccess.RegistryEntry<>(net.minecraft.core.registries.Registries.ENCHANTMENT,registry)));
            }
        };
        var original=ItemStack.CODEC.parse(fixtureAccess.createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE),fixture.get("item_stack")).getOrThrow();
        NexusArtifacts.registerDefinitions(server,definitions);
        NexusArtifacts.registerDefinitions(server,NexusJson.array(meleeDefinition,chargeDefinition));
        var oldAbility=original.get(Content.NEXUS_ABILITY);var oldEnchantments=original.get(DataComponents.ENCHANTMENTS);
        int oldDamage=original.getDamageValue(),oldMaxDamage=original.getMaxDamage();
        double historical=NexusArtifacts.nonAbilityUtility(original,server);
        NexusArtifacts.refreshLegacy(original,server);
        double quality=NexusArtifacts.storedQuality(original);
        require(quality>=6&&quality<=7,"pinned III crossbow must appraise6..7: "+quality);
        require(original.get(Content.NEXUS_ABILITY).equals(oldAbility)&&original.get(DataComponents.ENCHANTMENTS).equals(oldEnchantments)
                &&original.getDamageValue()==oldDamage&&original.getMaxDamage()==oldMaxDamage,"quality refresh changed saved relic mechanics");
        require(Math.abs(historical-NexusArtifacts.nonAbilityUtility(original,server))<1e-10,"practical appraisal changed historical budget utility");
        var weak=original.copy();var weaker=new net.minecraft.world.item.enchantment.ItemEnchantments.Mutable(oldEnchantments);weaker.set(holder,1);weak.set(DataComponents.ENCHANTMENTS,weaker.toImmutable());
        var strong=original.copy();var stronger=new net.minecraft.world.item.enchantment.ItemEnchantments.Mutable(oldEnchantments);stronger.set(holder,20);strong.set(DataComponents.ENCHANTMENTS,stronger.toImmutable());
        require(NexusArtifacts.appraisedQuality(weak,server)<quality&&NexusArtifacts.appraisedQuality(strong,server)>quality*10,"native offense appraisal has a tier cap or ignores level strength");
        var log=Items.OAK_LOG.getDefaultInstance();log.set(DataComponents.ENCHANTMENTS,oldEnchantments);
        require(NexusArtifacts.appraisedQuality(log,server)==0,"unsupported enchantment carrier received free offense quality");
        var book=Items.ENCHANTED_BOOK.getDefaultInstance();book.set(DataComponents.STORED_ENCHANTMENTS,oldEnchantments);
        require(NexusArtifacts.appraisedQuality(book,server)>=6,"stored book lost transferable projectile offense");
        var meleeBook=Items.ENCHANTED_BOOK.getDefaultInstance();
        var transferable=new net.minecraft.world.item.enchantment.ItemEnchantments.Mutable(net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);transferable.set(meleeHolder,1);
        meleeBook.set(DataComponents.STORED_ENCHANTMENTS,transferable.toImmutable());
        require(Math.abs(NexusArtifacts.appraisedQuality(meleeBook,server)-1)<1e-10,"melee-only book was appraised at projectile base2");
        transferable.set(chargeHolder,1);meleeBook.set(DataComponents.STORED_ENCHANTMENTS,transferable.toImmutable());
        require(Math.abs(NexusArtifacts.appraisedQuality(meleeBook,server)-1)<1e-10,"mixed book multiplied sword damage by unrelated crossbow charge rate");
        require(Math.abs(quality-NexusArtifacts.appraisedQuality(original,server))<1e-10,"saved quality is stale after refreshLegacy");
        checks.add("pinned saved depth8 crossbow: oldquality="+fixture.get("original_quality")+", practical="+quality+"; exact III native definition and ability retained; weaker/stronger monotonic, uncapped, unsupported log zero, stored book meaningful; melee books use8 and cannot multiply unrelated crossbow charge");
    }
    private static void temporaryBowPower(ServerPlayer actor,List<String> checks) {
        ArtifactPassives.refresh(actor,List.of(),false);
        require(ArtifactPassives.value(actor,"bow_power")==0,"bow-power fixture has an active bag bonus");
        var attribute=net.minecraft.core.registries.BuiltInRegistries.ATTRIBUTE.get(Govnoshevanie2.id("artifact_bow_power")).orElseThrow();
        var instance=actor.getAttribute(attribute);
        require(instance!=null,"player lacks native custom bow-power attribute");
        var bow=Items.BOW.getDefaultInstance();
        var action=new ActionSpec(Kind.ATTR_ADD,Govnoshevanie2.id("artifact_bow_power"),new Parameters(.1,40,1,1));
        var modifier=Govnoshevanie2.id("ability/"+Integer.toUnsignedString(action.hashCode(),36));
        var level=actor.level();
        var victim=net.minecraft.world.entity.EntityTypes.COW.create(level,net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        require(victim!=null,"native bow-power victim creation");
        victim.setPos(actor.position().add(1,0,0));
        victim.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(100);
        try {
            double baseline=arrowDamage(actor,victim);
            NexusAbilityEffects.apply(action,actor,actor,actor.position(),bow);
            require(instance.hasModifier(modifier)&&Math.abs(ArtifactPassives.value(actor,"bow_power")-.1)<1e-10,
                    "temporary native bow attribute is invisible without an active artifact bag");
            double enhanced=arrowDamage(actor,victim);
            require(Math.abs(baseline-10)<1e-6&&Math.abs(enhanced-11)<1e-6,
                    "native arrow does not receive temporary10percent bow power: "+baseline+" -> "+enhanced);
            checks.add("temporary bow attribute: ATTR_ADD0.10 for40 ticks works without a bag; native arrow health damage10 ->11; exact transient modifier removed");
        } finally {
            instance.removeModifier(modifier);victim.discard();
        }
        require(Math.abs(ArtifactPassives.value(actor,"bow_power"))<1e-10,"temporary bow-power cleanup left a bonus");
    }
    private static double arrowDamage(ServerPlayer actor,net.minecraft.world.entity.LivingEntity victim) {
        victim.setHealth(100);victim.setInvulnerableTime(0);victim.damageCooldownTime=0;
        var arrow=new BowProbeArrow(actor);
        try {
            arrow.setBaseDamage(10);arrow.setCritArrow(false);arrow.setDeltaMovement(1,0,0);
            float before=victim.getHealth();arrow.hit(victim);return before-victim.getHealth();
        } finally {arrow.discard();}
    }
    private static final class BowProbeArrow extends net.minecraft.world.entity.projectile.arrow.Arrow {
        BowProbeArrow(ServerPlayer owner) {super(owner.level(),owner,new ItemStack(Items.ARROW),new ItemStack(Items.BOW));}
        void hit(net.minecraft.world.entity.Entity victim) {super.onHitEntity(new net.minecraft.world.phys.EntityHitResult(victim));}
    }
    private static void require(boolean valid,String message) {if(!valid)throw new AssertionError(message);}
}
