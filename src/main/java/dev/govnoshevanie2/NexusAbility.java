package dev.govnoshevanie2;

import com.mojang.serialization.*;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import java.util.List;
import java.util.Locale;

/** Persisted typed programs; registry IDs are data, never commands or reflection. */
public record NexusAbility(String trigger,Conditions conditions,List<Effect> effects,int cooldownTicks) {
    public NexusAbility {effects=List.copyOf(effects);}
    public enum Position { SELF_FEET, SELF_EYE, AIM, HIT_POINT, TARGET, NEAREST, RANDOM_RING, LOCAL_OFFSET, ABOVE, BELOW, BEHIND, LEFT, RIGHT, VELOCITY, OWNER, VECTOR_TO_TARGET }
    public enum Target { SELF, DIRECT, NEAREST, ALL, BLOCK, POINT, FARTHEST, RANDOM, OWNER, VEHICLE, PASSENGERS }
    public enum Filter { LIVING, MOB, HOSTILE, PLAYER, ANY, ANIMAL, TAMED, UNDEAD, PROJECTILE, ITEM, VEHICLE, AGEABLE, SHEARABLE, NEUTRAL, LEASHABLE }
    public enum Flag { ANY, SNEAKING, WET, BURNING, AIRBORNE }
    public enum Kind {
        HEAL,DAMAGE,MAGIC_DAMAGE,FIRE,EXTINGUISH,FREEZE,CLEAR_FREEZE,AIR,FOOD,SATURATION,EXHAUSTION,XP,REPAIR,DAMAGE_ITEM,
        PUSH,PULL,LAUNCH,DASH,TELEPORT,SWAP,LOOK,MOB_EFFECT,CLEAR_EFFECT,CLEAR_ALL_EFFECTS,ATTRIBUTE,
        PROJECTILE,ENTITY,ITEM,LIGHTNING,EXPLOSION,BREAK_BLOCK,PLACE_BLOCK,FALLING_BLOCK,GROW,HARVEST,
        DRAIN_LIQUID,FILL_LIQUID,RAIN,THUNDER,TIME,SOUND,PARTICLES,SLOW_FALL,SHIELD,TOTEM,WEBBREAK,THAW,FROSTPATH,
        FANGS,BLINK,VORTEX,GLOW,BLIND,WEAKEN,SPEED,
        SET_HEALTH,ABSORPTION,FEED_FULL,REMOVE_FIRE_RESISTANCE,ATTR_ADD,ATTR_MULTIPLY_TOTAL,INVERT_MOTION,STOP_MOTION,VELOCITY_LOOK,DISMOUNT,MOUNT,LEASH,UNLEASH,ANGER,AGE,LOVE,SHEAR,CROP_REPLANT,FERTILIZE,TRANSMUTE_BLOCK,SMELT_OUTPUT,SMELT_EXPERIENCE,SMELT_SPEED,ACTIVE_ACTION,LOCATE_STRUCTURE,APPROACH_STRUCTURE,TELEPORT_STRUCTURE;
        public boolean block(){return switch(this){case BREAK_BLOCK,PLACE_BLOCK,FALLING_BLOCK,GROW,HARVEST,DRAIN_LIQUID,FILL_LIQUID,WEBBREAK,THAW,FROSTPATH,CROP_REPLANT,FERTILIZE,TRANSMUTE_BLOCK->true;default->false;};}
        public boolean point(){return switch(this){case PROJECTILE,ENTITY,ITEM,LIGHTNING,EXPLOSION,RAIN,THUNDER,TIME,SOUND,PARTICLES,FANGS,SMELT_OUTPUT,SMELT_EXPERIENCE,SMELT_SPEED,ACTIVE_ACTION,LOCATE_STRUCTURE,APPROACH_STRUCTURE,TELEPORT_STRUCTURE->true;default->false;};}
        public boolean living(){return switch(this){case HEAL,DAMAGE,MAGIC_DAMAGE,FOOD,SATURATION,EXHAUSTION,XP,TELEPORT,BLINK,SWAP,MOB_EFFECT,CLEAR_EFFECT,CLEAR_ALL_EFFECTS,ATTRIBUTE,SLOW_FALL,SHIELD,TOTEM,GLOW,BLIND,WEAKEN,SPEED,SET_HEALTH,ABSORPTION,FEED_FULL,REMOVE_FIRE_RESISTANCE,ATTR_ADD,ATTR_MULTIPLY_TOTAL,ANGER,AGE,LOVE,SHEAR,LEASH,UNLEASH->true;default->false;};}
        public boolean cosmetic(){return this==SOUND||this==PARTICLES||this==LOOK;}
    }
    private static <E extends Enum<E>> Codec<E> enumeration(Class<E> type){return Codec.STRING.comapFlatMap(s->{try{return DataResult.success(Enum.valueOf(type,s.toUpperCase(Locale.ROOT)));}catch(IllegalArgumentException ex){return DataResult.error(()->"Unknown "+type.getSimpleName()+": "+s);}},e->e.name().toLowerCase(Locale.ROOT));}
    public record Conditions(double chance,double minHealth,double maxHealth,double minAmount,Flag flag) {
        public static final Conditions ALWAYS=new Conditions(1,0,1,0,Flag.ANY);
        public static final Codec<Conditions> CODEC=RecordCodecBuilder.create(i->i.group(
            Codec.doubleRange(0,1).optionalFieldOf("chance",1.0).forGetter(Conditions::chance),Codec.doubleRange(0,1).optionalFieldOf("min_health",0.0).forGetter(Conditions::minHealth),
            Codec.doubleRange(0,1).optionalFieldOf("max_health",1.0).forGetter(Conditions::maxHealth),Codec.doubleRange(0,Double.MAX_VALUE).optionalFieldOf("min_amount",0.0).forGetter(Conditions::minAmount),
            enumeration(Flag.class).optionalFieldOf("flag",Flag.ANY).forGetter(Conditions::flag)).apply(i,Conditions::new));
    }
    public record PositionSpec(Position mode,double x,double y,double z,double range) {
        public PositionSpec {
            x=Math.abs(x)<1?0:x;y=Math.abs(y)<1?0:y;z=Math.abs(z)<1?0:z;
        }
        public static final Codec<PositionSpec> CODEC=RecordCodecBuilder.create(i->i.group(enumeration(Position.class).fieldOf("mode").forGetter(PositionSpec::mode),
            Codec.doubleRange(-Double.MAX_VALUE,Double.MAX_VALUE).optionalFieldOf("x",0.0).forGetter(PositionSpec::x),Codec.doubleRange(-Double.MAX_VALUE,Double.MAX_VALUE).optionalFieldOf("y",0.0).forGetter(PositionSpec::y),Codec.doubleRange(-Double.MAX_VALUE,Double.MAX_VALUE).optionalFieldOf("z",0.0).forGetter(PositionSpec::z),Codec.doubleRange(0,Double.MAX_VALUE).optionalFieldOf("range",6.0).forGetter(PositionSpec::range)).apply(i,PositionSpec::new));
    }
    public record TargetSpec(Target mode,Filter filter) {
        public static final Codec<TargetSpec> CODEC=RecordCodecBuilder.create(i->i.group(enumeration(Target.class).fieldOf("mode").forGetter(TargetSpec::mode),enumeration(Filter.class).optionalFieldOf("filter",Filter.LIVING).forGetter(TargetSpec::filter)).apply(i,TargetSpec::new));
    }
    public record Parameters(double power,int duration,double radius,int count) {
        public static final Codec<Parameters> CODEC=RecordCodecBuilder.create(i->i.group(Codec.doubleRange(0,Double.MAX_VALUE).fieldOf("power").forGetter(Parameters::power),Codec.intRange(1,Integer.MAX_VALUE).optionalFieldOf("duration",100).forGetter(Parameters::duration),Codec.doubleRange(0,Double.MAX_VALUE).optionalFieldOf("radius",3.0).forGetter(Parameters::radius),Codec.intRange(1,Integer.MAX_VALUE).optionalFieldOf("count",1).forGetter(Parameters::count)).apply(i,Parameters::new));
    }
    public record ActionSpec(Kind kind,Identifier registryId,Parameters parameters) {
        public static final Codec<ActionSpec> CODEC=RecordCodecBuilder.create(i->i.group(enumeration(Kind.class).fieldOf("kind").forGetter(ActionSpec::kind),Identifier.CODEC.optionalFieldOf("registry",Identifier.withDefaultNamespace("stone")).forGetter(ActionSpec::registryId),Parameters.CODEC.fieldOf("parameters").forGetter(ActionSpec::parameters)).apply(i,ActionSpec::new));
    }
    public record Effect(PositionSpec position,TargetSpec target,ActionSpec action) {
        public static final Codec<Effect> CODEC=RecordCodecBuilder.create(i->i.group(PositionSpec.CODEC.fieldOf("position").forGetter(Effect::position),TargetSpec.CODEC.fieldOf("target").forGetter(Effect::target),ActionSpec.CODEC.fieldOf("action").forGetter(Effect::action)).apply(i,Effect::new));
        public boolean compatible(){return action.kind()==Kind.ACTIVE_ACTION?target.mode()==Target.POINT&&NexusActiveActionCatalog.find(action.registryId())!=null:action.kind().block()?target.mode()==Target.BLOCK:action.kind().point()||target.mode()!=Target.BLOCK&&target.mode()!=Target.POINT;}
    }
    public static final Codec<NexusAbility> CODEC=RecordCodecBuilder.<NexusAbility>create(i->i.group(Codec.STRING.fieldOf("trigger").forGetter(NexusAbility::trigger),Conditions.CODEC.optionalFieldOf("conditions",Conditions.ALWAYS).forGetter(NexusAbility::conditions),Effect.CODEC.listOf().validate(list->list.isEmpty()?DataResult.error(()->"Nexus ability needs an effect"):DataResult.success(list)).fieldOf("effects").forGetter(NexusAbility::effects),Codec.intRange(1,Integer.MAX_VALUE).fieldOf("cooldown").forGetter(NexusAbility::cooldownTicks)).apply(i,NexusAbility::new)).validate(a->a.effects.stream().allMatch(Effect::compatible)?DataResult.success(a):DataResult.error(()->"Incompatible Nexus action target"));
}
