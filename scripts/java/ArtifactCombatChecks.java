package dev.govnoshevanie2;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import java.util.List;
import java.util.function.BiConsumer;

/** Console-only native probe for one-hit typed damage and evasion cancellation. */
public final class ArtifactCombatChecks {
    private ArtifactCombatChecks() {}

    public static void check(ServerPlayer attacker, ServerPlayer victim, BiConsumer<Boolean, String> require) {
        ServerLevel level = (ServerLevel)victim.level();
        float oldAttackerHealth = attacker.getHealth();
        float oldVictimHealth = victim.getHealth();
        float oldVictimAbsorption = victim.getAbsorptionAmount();
        int oldVictimCooldown = victim.damageCooldownTime;
        boolean attackerHadBag = ArtifactBags.carriesBag(attacker);
        boolean victimHadBag = ArtifactBags.carriesBag(victim);
        List<ItemStack> attackerBagSnapshot = ArtifactBags.storage(attacker).items().stream().map(ItemStack::copy).toList();
        List<ItemStack> victimBagSnapshot = ArtifactBags.storage(victim).items().stream().map(ItemStack::copy).toList();
        var armorAttribute = victim.getAttribute(Attributes.ARMOR);
        var toughnessAttribute = victim.getAttribute(Attributes.ARMOR_TOUGHNESS);
        double oldArmor = armorAttribute.getBaseValue();
        double oldToughness = toughnessAttribute.getBaseValue();
        try {
            checkCurve(require);
            criticalDamage(attacker,victim,require);
            victim.setAbsorptionAmount(0);
            victim.setHealth(victim.getMaxHealth());
            victim.damageCooldownTime = 0;
            ArtifactPassives.refresh(attacker, List.of(), false);
            ArtifactPassives.refresh(victim, List.of(), false);

            DamageSource melee = level.damageSources().playerAttack(attacker);
            float baseline = hit(attacker, victim, melee);
            victim.setHealth(victim.getMaxHealth());
            victim.damageCooldownTime = 0;
            ArtifactPassives.refresh(attacker, List.of(artifact("melee_magic", 2, "melee_fall", 3)), true);
            float typed = hit(attacker, victim, melee);
            require.accept(Math.abs(typed - (baseline + 5)) < 0.001f,
                    "native melee magic and fall bonus components are each added once (base=" + baseline + ", typed=" + typed + ")");
            var piglinType=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.get(net.minecraft.resources.Identifier.withDefaultNamespace("zombified_piglin")).orElseThrow().value();
            var piglin=(net.minecraft.world.entity.monster.zombie.ZombifiedPiglin)piglinType.create(level,net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            if(piglin==null)throw new AssertionError("piglin fixture creation failed");
            try {
                BedrockZombifiedPiglin.markNatural(piglin);BedrockZombifiedPiglin.prepareTracking(piglin);
                float before=piglin.getHealth();piglin.hurtServer(level,melee,1);
                float loss=before-piglin.getHealth();
                require.accept(loss>0&&loss<=.00101f,"mixed damage preserves the Bedrock Piglin absolute per-hit cap (loss="+loss+")");
            } finally {piglin.discard();}

            armorAttribute.setBaseValue(20);
            toughnessAttribute.setBaseValue(0);
            victim.setHealth(victim.getMaxHealth());
            victim.damageCooldownTime = 0;
            ArtifactPassives.refresh(victim, List.of(artifact("magic_protection", 1, "max_health", 0)), true);
            float armoredTyped = hit(attacker, victim, melee);
            float expectedArmored = CombatRules.getDamageAfterAbsorb(victim, 1, melee, 20, 0) + 1 + 3;
            require.accept(Math.abs(armoredTyped - expectedArmored) < 0.01f,
                    "native armor reduces only the physical base and magic protection halves only its component (expected="
                            + expectedArmored + ", actual=" + armoredTyped + ")");

            armorAttribute.setBaseValue(0);
            victim.setHealth(victim.getMaxHealth());
            victim.damageCooldownTime = 0;
            ArtifactPassives.refresh(victim, List.of(artifact("fire_protection", 1, "max_health", 0)), true);
            ArtifactPassives.refresh(attacker, List.of(artifact("ranged_fire_bonus", 2, "melee_fire_bonus", 20)), true);
            DamageSource arrow = level.damageSources().arrow(null, attacker);
            float rangedBaseline;
            ArtifactPassives.refresh(attacker, List.of(), false);
            rangedBaseline = hit(attacker, victim, arrow);
            victim.setHealth(victim.getMaxHealth());
            victim.damageCooldownTime = 0;
            ArtifactPassives.refresh(attacker, List.of(artifact("ranged_fire_bonus", 2, "melee_fire_bonus", 20)), true);
            float rangedTyped = hit(attacker, victim, arrow);
            require.accept(Math.abs(rangedTyped - (rangedBaseline + 1)) < 0.01f,
                    "ranged fire bonus is halved by fire protection and does not use melee fire bonus (base="
                            + rangedBaseline + ", actual=" + rangedTyped + ")");

            victim.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE,200,0));
            victim.setHealth(victim.getMaxHealth());victim.damageCooldownTime=0;
            float fireImmuneHit=hit(attacker,victim,arrow);
            require.accept(Math.abs(fireImmuneHit-rangedBaseline)<.01f,
                    "native fire resistance removes only the fire component of a mixed hit");
            victim.removeEffect(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE);

            ArtifactPassives.refresh(attacker, List.of(), false);
            ArtifactPassives.refresh(victim, List.of(artifact("evasion", 20, "max_health", 0)), true);
            boolean canceled = false;
            for (int attempt = 0; attempt < 64 && !canceled; attempt++) {
                victim.setHealth(victim.getMaxHealth());
                victim.setAbsorptionAmount(0);
                victim.damageCooldownTime = 0;
                float before = victim.getHealth();
                boolean accepted = victim.hurtServer(level, melee, 1.0f);
                canceled = !accepted && victim.getHealth() == before && victim.damageCooldownTime == 0;
            }
            require.accept(canceled,
                    "evasion cancels a native player attack before health and hurt cooldown change");
        } finally {
            armorAttribute.setBaseValue(oldArmor);
            toughnessAttribute.setBaseValue(oldToughness);
            ArtifactPassives.refresh(attacker, attackerBagSnapshot, attackerHadBag);
            ArtifactPassives.refresh(victim, victimBagSnapshot, victimHadBag);
            attacker.setHealth(Math.min(oldAttackerHealth, attacker.getMaxHealth()));
            victim.setHealth(Math.min(oldVictimHealth, victim.getMaxHealth()));
            victim.setAbsorptionAmount(oldVictimAbsorption);
            victim.damageCooldownTime = oldVictimCooldown;
        }
    }

    private static void checkCurve(BiConsumer<Boolean, String> require) {
        double one = ArtifactCombat.evasionChance(1);
        double ten = ArtifactCombat.evasionChance(10);
        double twenty = ArtifactCombat.evasionChance(20);
        double largest = ArtifactCombat.evasionChance(Double.MAX_VALUE);
        require.accept(Math.abs(one - 0.05) < 1.0e-12 && Math.abs(ten - (Math.sqrt(10) / 19 / (1 + Math.sqrt(10) / 19))) < 1.0e-12
                        && Math.abs(twenty - (Math.sqrt(20) / 19 / (1 + Math.sqrt(20) / 19))) < 1.0e-12
                        && one < ten && ten < twenty && largest < 1,
                "evasion curve matches rating checkpoints and remains below one");
    }

    private static void criticalDamage(ServerPlayer attacker,ServerPlayer victim,BiConsumer<Boolean,String> require){
        var maximum=victim.getAttribute(Attributes.MAX_HEALTH);double oldMaximum=maximum.getBaseValue();
        var armor=victim.getAttribute(Attributes.ARMOR);double oldArmor=armor.getBaseValue();
        var toughness=victim.getAttribute(Attributes.ARMOR_TOUGHNESS);double oldToughness=toughness.getBaseValue();
        try{
            maximum.setBaseValue(100);armor.setBaseValue(0);toughness.setBaseValue(0);
            ArtifactPassives.refresh(victim,List.of(),false);
            var melee=victim.level().damageSources().playerAttack(attacker);
            var arrow=victim.level().damageSources().arrow(null,attacker);
            var chance=artifact("critical_chance",1e100,"max_health",0);
            var flat=artifact("critical_bonus",3,"max_health",0);
            var percent=percentageArtifact(.2);
            for(var source:List.of(melee,arrow)){
                ArtifactPassives.refresh(attacker,List.of(),false);
                close(hit(victim,source,10),10,"ordinary unmodified attack",require);
                ArtifactPassives.refresh(attacker,List.of(chance),true);
                close(hit(victim,source,10),10,"chance critical with no damage bonuses equals normal attack",require);
                ArtifactPassives.refresh(attacker,List.of(chance,flat),true);
                close(hit(victim,source,10),13,"flat critical bonus adds three HP after the base multiplier",require);
                ArtifactPassives.refresh(attacker,List.of(chance,percent),true);
                close(hit(victim,source,10),12,"twenty percent critical bonus works without a flat bonus",require);
                ArtifactPassives.refresh(attacker,List.of(chance,flat,percent),true);
                close(hit(victim,source,10),15,"ten damage times1.2 plus three flatHP equals fifteen",require);
                ArtifactPassives.refresh(attacker,List.of(chance,flat,percent,artifact("critical_bonus",2,"max_health",0),percentageArtifact(.1)),true);
                close(hit(victim,source,10),18,"two flat and two percent artifact channels stack linearly:10 times1.3 plus5",require);
                ArtifactPassives.refresh(attacker,List.of(chance),true);
                var critical=attacker.getAttribute(net.minecraft.core.registries.BuiltInRegistries.ATTRIBUTE.get(
                        dev.govnoshevanie2.Govnoshevanie2.id("artifact_critical_bonus")).orElseThrow());
                var basePercent=Govnoshevanie2.id("probe/critical/base_percent");var totalPercent=Govnoshevanie2.id("probe/critical/total_percent");
                double oldCriticalBase=critical.getBaseValue();
                try{
                    critical.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(basePercent,.1,
                            net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
                    critical.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(totalPercent,.2,
                            net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
                    close(hit(victim,source,10),13,"native base/total percent sources add linearly to100percent even with zero flat",require);
                    critical.setBaseValue(3);
                    close(hit(victim,source,10),16,"native flat critical base is added after both native percentage sources",require);
                }finally{critical.setBaseValue(oldCriticalBase);critical.removeModifier(basePercent);critical.removeModifier(totalPercent);}
            }
            ArtifactPassives.refresh(attacker,List.of(chance,flat,percent),true);
            // Native Player.attack has already applied its independent jumping
            // critical multiplier before the victim receives this incoming amount.
            close(hit(victim,melee,15),21,"vanilla jump critical damage fifteen is multiplied by1.2 before adding flat threeHP",require);
            ArtifactPassives.refresh(attacker,List.of(flat,percent),true);
            close(hit(victim,melee,10),10,"critical damage bonuses never apply without a successful chance critical",require);
            var oldFlat=artifact("critical_bonus",.5,"max_health",0);
            CustomData.update(DataComponents.CUSTOM_DATA,oldFlat,root->{var tag=root.getCompoundOrEmpty("gv2_passive_artifact").copy();tag.remove("critical_damage_version");root.put("gv2_passive_artifact",tag);});
            ArtifactItems.refresh(oldFlat);
            require.accept(ArtifactItems.bonuses(oldFlat).getOrDefault("critical_bonus",0d)==3.5,
                    "old sealed flat critical roll converts to seven-damage-reference HP once");
            var once=oldFlat.copy();ArtifactItems.refresh(oldFlat);
            require.accept(ItemStack.isSameItemSameComponents(once,oldFlat),"critical HP unit migration is idempotent");
            var oldPercent=percentageArtifact(.2);
            CustomData.update(DataComponents.CUSTOM_DATA,oldPercent,root->{var tag=root.getCompoundOrEmpty("gv2_passive_artifact").copy();tag.remove("critical_damage_version");root.put("gv2_passive_artifact",tag);});
            ArtifactItems.refresh(oldPercent);
            require.accept(ArtifactItems.bonuses(oldPercent).getOrDefault("critical_bonus%",0d)==.2,
                    "critical unit migration preserves old percentage rolls");
        }finally{
            ArtifactPassives.refresh(attacker,List.of(),false);ArtifactPassives.refresh(victim,List.of(),false);
            maximum.setBaseValue(oldMaximum);armor.setBaseValue(oldArmor);toughness.setBaseValue(oldToughness);
            victim.setHealth(Math.min(victim.getHealth(),victim.getMaxHealth()));victim.damageCooldownTime=0;
        }
    }
    private static ItemStack percentageArtifact(double amount){
        var stack=artifact("critical_bonus",amount,"max_health",0);
        CustomData.update(DataComponents.CUSTOM_DATA,stack,root->{var tag=root.getCompoundOrEmpty("gv2_passive_artifact").copy();tag.putBoolean("relative_0",true);root.put("gv2_passive_artifact",tag);});
        ArtifactItems.refresh(stack);return stack;
    }
    private static float hit(ServerPlayer victim,DamageSource source,float amount){
        victim.setHealth(victim.getMaxHealth());victim.setAbsorptionAmount(0);victim.damageCooldownTime=0;
        float before=victim.getHealth();victim.hurtServer((ServerLevel)victim.level(),source,amount);return before-victim.getHealth();
    }
    private static void close(float actual,float expected,String message,BiConsumer<Boolean,String> require){
        require.accept(Math.abs(actual-expected)<.001f,message+" (actual="+actual+", expected="+expected+")");
    }

    private static float hit(ServerPlayer attacker, ServerPlayer victim, DamageSource source) {
        float before = victim.getHealth();
        victim.hurtServer((ServerLevel)victim.level(), source, 1.0f);
        return before - victim.getHealth();
    }

    private static ItemStack artifact(String firstId, double firstValue, String secondId, double secondValue) {
        ItemStack stack = ArtifactItems.create(4, 2381);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            var tag = root.getCompoundOrEmpty("gv2_passive_artifact").copy();
            tag.putInt("substats", 2);
            tag.putString("stat_0", firstId);
            tag.putDouble("base_0", firstValue);
            tag.putBoolean("relative_0", false);
            tag.putString("stat_1", secondId);
            tag.putDouble("base_1", secondValue);
            tag.putBoolean("relative_1", false);
            String third=!firstId.equals("max_health")&&!secondId.equals("max_health")?"max_health":"protection";
            tag.putString("stat_2",third);tag.putDouble("base_2",0);tag.putBoolean("relative_2",false);
            root.put("gv2_passive_artifact", tag);
        });
        ArtifactItems.refresh(stack);
        return stack;
    }
}
