package dev.govnoshevanie2;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.Projectile;

/** Calculations and scoped state for one native incoming attack. */
public final class ArtifactCombat {
    private static final ThreadLocal<Attack> ACTIVE = new ThreadLocal<>();
    private ArtifactCombat() {}

    /** Chance-critical damage: percent bonuses add to the normal 100%; flat HP follows. */
    public static double criticalDamage(double incoming,net.minecraft.world.entity.ai.attributes.AttributeInstance bonus){
        if(bonus==null)return incoming;
        double flat=bonus.getBaseValue(),percent=0;
        for(var modifier:bonus.getModifiers()){
            if(modifier.operation()==net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE)flat+=modifier.amount();
            else percent+=modifier.amount();
        }
        return ArtifactPassives.finite(incoming*(1+percent)+flat);
    }

    public static double evasionChance(double rating) {
        if (!(rating > 0)) return 0;
        double root = Math.sqrt(Double.isFinite(rating) ? rating : Double.MAX_VALUE);
        double scaled = root / 19.0;
        return Math.min(Math.nextDown(1.0), scaled / (1 + scaled));
    }

    public static boolean evade(LivingEntity defender, DamageSource source) {
        if (!(defender instanceof ServerPlayer player) || !(source.getEntity() instanceof LivingEntity)
                || source.is(net.minecraft.world.damagesource.DamageTypes.FELL_OUT_OF_WORLD)) return false;
        if (!isMelee(source) && !isProjectile(source)) return false;
        double chance = evasionChance(ArtifactPassives.value(defender, "evasion"));
        return chance > 0 && player.getRandom().nextDouble() < chance;
    }

    public static Attack begin(LivingEntity victim, DamageSource source, float base) {
        if (!(source.getEntity() instanceof ServerPlayer attacker) || base <= 0) return null;
        boolean ranged = isProjectile(source);
        if (!ranged && !isMelee(source)) return null;
        String prefix = ranged ? "ranged_" : "melee_";
        var level = victim.level().damageSources();
        Attack attack = new Attack(ACTIVE.get(), victim, source, base);
        add(attack, level.magic(), ArtifactPassives.value(attacker, prefix + "magic"));
        add(attack, level.fellOutOfWorld(), ArtifactPassives.value(attacker, prefix + "void"));
        add(attack, level.inFire(), ArtifactPassives.value(attacker, prefix + "fire_bonus"));
        add(attack, level.fall(), ArtifactPassives.value(attacker, prefix + "fall"));
        var arrow = source.getDirectEntity() instanceof net.minecraft.world.entity.projectile.arrow.AbstractArrow a ? a : null;
        add(attack, level.arrow(arrow, attacker), ArtifactPassives.value(attacker, prefix + "piercing"));
        add(attack, level.explosion(source.getDirectEntity(), attacker), ArtifactPassives.value(attacker, prefix + "explosion"));
        if (attack.parts.isEmpty()) return null;
        attack.totalRaw = base + attack.parts.stream().mapToDouble(Part::amount).sum();
        ACTIVE.set(attack);
        return attack;
    }

    private static boolean isProjectile(DamageSource source) {
        return source.is(DamageTypeTags.IS_PROJECTILE) || source.getDirectEntity() instanceof Projectile;
    }

    private static boolean isMelee(DamageSource source) {
        return source.is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK)
                || source.is(net.minecraft.world.damagesource.DamageTypes.MOB_ATTACK)
                || source.is(net.minecraft.world.damagesource.DamageTypes.MOB_ATTACK_NO_AGGRO)
                || source.is(net.minecraft.world.damagesource.DamageTypes.SPEAR);
    }

    private static void add(Attack attack, DamageSource type, double raw) {
        if (raw > 0) attack.parts.add(new Part(type, (float)Math.min(Float.MAX_VALUE, raw)));
    }

    public static Attack current() { return ACTIVE.get(); }
    public static boolean applies(LivingEntity victim, DamageSource source) {
        Attack attack = ACTIVE.get();
        return attack != null && attack.victim == victim && attack.source == source;
    }

    public static float invulnerabilityBypassingDamage(LivingEntity victim, DamageSource source) {
        return applies(victim, source) ? ACTIVE.get().invulnerabilityBypassingDamage : 0;
    }

    public static float baseArmor(LivingEntity victim, DamageSource source, float totalAmount) {
        Attack attack = ACTIVE.get();
        if (!applies(victim, source)) return totalAmount;
        attack.preArmorInput(totalAmount);
        float base = (float)(totalAmount * attack.base() / attack.totalRaw());
        return ArtifactPassives.protect(victim, source, base);
    }

    public static float combineTyped(LivingEntity victim, DamageSource source, float baseAfterArmor, float baseAfterMagic) {
        Attack attack = ACTIVE.get();
        if (!applies(victim, source) || attack.totalRaw() <= 0 || attack.preArmorInput() <= 0) return baseAfterMagic;
        double commonScale = attack.preArmorInput() / attack.totalRaw();
        double bonusAfterProtection = 0;
        double bypassingInvulnerability = 0;
        float armor = victim.getArmorValue();
        float toughness = (float)victim.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        float armorWear = 0;
        var access = (dev.govnoshevanie2.mixin.ArtifactDamageAccess)victim;
        for (var part : attack.parts()) {
            if (victim.level() instanceof net.minecraft.server.level.ServerLevel level
                    && victim.isInvulnerableTo(level, part.source())) continue;
            if (part.source().is(DamageTypeTags.IS_FIRE)
                    && (victim.fireImmune() || victim.hasEffect(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE))) continue;
            float component = ArtifactPassives.protect(victim, part.source(), (float)(part.amount() * commonScale));
            if (component <= 0) continue;
            float afterArmor;
            if (part.source().is(DamageTypeTags.BYPASSES_ARMOR)) afterArmor = component;
            else {
                afterArmor = CombatRules.getDamageAfterAbsorb(victim, component, part.source(), armor, toughness);
                armorWear += component;
            }
            float protectedComponent = access.gv2$magicAbsorb(part.source(), afterArmor);
            bonusAfterProtection += protectedComponent;
            if (part.source().is(DamageTypeTags.BYPASSES_INVULNERABILITY))
                bypassingInvulnerability += protectedComponent;
        }
        attack.invulnerabilityBypassingDamage = (float)Math.min(Float.MAX_VALUE, bypassingInvulnerability);
        if (armorWear > 0) access.gv2$hurtArmor(source, armorWear);
        return (float)Math.min(Float.MAX_VALUE, baseAfterMagic + bonusAfterProtection);
    }
    public static void end(Attack attack) {
        if (attack != null && ACTIVE.get() == attack) {
            if (attack.previous == null) ACTIVE.remove(); else ACTIVE.set(attack.previous);
        }
    }

    public static final class Attack {
        private final Attack previous;
        private final LivingEntity victim;
        private final DamageSource source;
        private final float base;
        private float preArmorInput;
        private float invulnerabilityBypassingDamage;
        private double totalRaw;
        private final java.util.ArrayList<Part> parts = new java.util.ArrayList<>(6);
        private Attack(Attack previous, LivingEntity victim, DamageSource source, float base) {
            this.previous = previous; this.victim = victim; this.source = source; this.base = base;
        }
        public LivingEntity victim() { return victim; }
        public DamageSource source() { return source; }
        public float base() { return base; }
        public float preArmorInput() { return preArmorInput; }
        public void preArmorInput(float value) { preArmorInput = value; }
        public double totalRaw() { return totalRaw; }
        public java.util.List<Part> parts() { return parts; }
    }

    public record Part(DamageSource source, float amount) {}

}
