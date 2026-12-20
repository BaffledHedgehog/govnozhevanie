package dev.govnoshevanie2;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.effect.MobEffects;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import static dev.govnoshevanie2.NexusAbility.*;

/** Player-facing facts derived from the exact saved program, without changing its execution. */
final class NexusRelicLore {
    static final String PREFIX = "item.govnoshevanie2.relic_lore.";
    private NexusRelicLore() {}
    static Component row(String key, Object... args) { return Content.description(PREFIX + key, args); }
    static String n(double value) {
        if(!Double.isFinite(value))return value>0?"∞":value<0?"−∞":"?";
        if (value == 0) return "0";
        double magnitude = Math.abs(value);
        if (magnitude < .001 || magnitude >= 1_000_000) return String.format(Locale.ROOT,"%.3g",value);
        return java.math.BigDecimal.valueOf(value).round(new java.math.MathContext(4)).stripTrailingZeros().toPlainString();
    }
    static Component label(String part, String value) { return Component.translatable("item.govnoshevanie2.nexus_ability." + part + "." + value); }

    static List<Component> describe(ItemStack stack, NexusAbility ability) {
        var rows = new ArrayList<Component>();
        var c = ability.conditions(); String event = ability.trigger();
        if(event.equals("respawn")){rows.add(row("respawn_snapshot"));return rows;}
        String scope = event.equals("smelt") ? "furnace" : event.equals("tick_inventory") ? "inventory"
                : event.equals("tick_held") ? "held" : NexusContextualAbilities.workstation(event)?"operation"
                : event.equals("unequip")?"unequip":NexusRelicPolicy.armor(stack)?"equipped":NexusAbilityTriggers.carrierEvent(event) ? "used" : "equipped";
        if(!java.util.Set.of("tick_inventory","tick_held","tick_equipped").contains(event))rows.add(row("scope." + scope));
        rows.add(event.equals("smelt")?row("smelting"):row(event.startsWith("tick")?"trigger.periodic":"trigger", label("event",event)));
        if(!event.equals("smelt")) {
            if(c.chance()<1)rows.add(row(ability.cooldownTicks()>0?"roll":"chance",n(c.chance()*100),n(ability.cooldownTicks()/20.0)));
            else if(ability.cooldownTicks()>0)rows.add(row("cooldown",n(ability.cooldownTicks()/20.0)));
        }
        if(c.flag()!=Flag.ANY) rows.add(row("condition",label("flag",c.flag().name().toLowerCase(Locale.ROOT))));
        if(c.minHealth()>0 || c.maxHealth()<1) rows.add(row("health",n(c.minHealth()*100),n(c.maxHealth()*100)));
        if(c.minAmount()>0) rows.add(row(event.startsWith("hurt")||event.startsWith("hit_entity")?"minimum_damage":"minimum_amount",n(c.minAmount())));
        boolean shared=ability.effects().size()>1&&ability.effects().stream().allMatch(effect->effect.target().equals(ability.effects().getFirst().target())
                &&effect.position().equals(ability.effects().getFirst().position())&&!NexusStructureAbilities.structure(effect.action().kind())&&!NexusRelicPolicy.smelting(effect.action().kind()));
        if(shared)context(rows,ability.effects().stream().filter(effect->usesPosition(effect.action().kind())).findFirst().orElse(ability.effects().getFirst()),event);
        int index=0;
        for(var effect:ability.effects()) {
            if(ability.effects().size()>1) rows.add(row("effect_number",++index));
            if(NexusStructureAbilities.structure(effect.action().kind())
                    || NexusRelicPolicy.smelting(effect.action().kind())) {
                rows.addAll(action(effect.action()));
                continue;
            }
            if(!shared)context(rows,effect,event);
            rows.addAll(action(effect.action()));
        }
        var rules=new java.util.HashSet<String>();
        rows.removeIf(line->line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr
                &&java.util.Set.of(PREFIX+"attribute.rule",PREFIX+"attribute.refresh").contains(tr.getKey())&&!rules.add(tr.getKey()));
        return rows;
    }

    private static void context(List<Component> rows,Effect effect,String event) {
        var target=effect.target();var p=effect.position();
        boolean search=java.util.Set.of(Target.NEAREST,Target.ALL,Target.FARTHEST,Target.RANDOM).contains(target.mode());
        boolean localSearch=search&&(p.mode()==Position.SELF_FEET||p.mode()==Position.SELF_EYE)&&p.x()==0&&p.y()==0&&p.z()==0;
        if(target.mode()==Target.SELF)rows.add(row("target.self"));
        else if(java.util.Set.of(Target.OWNER,Target.VEHICLE,Target.PASSENGERS).contains(target.mode()))rows.add(row("target.fixed",label("target",target.mode().name().toLowerCase(Locale.ROOT))));
        else if(search)rows.add(row(localSearch?"target.range.self":"target.range",label("target",target.mode().name().toLowerCase(Locale.ROOT)),
                label("filter",target.filter().name().toLowerCase(Locale.ROOT)),n(p.range())));
        else if(target.mode()!=Target.BLOCK&&target.mode()!=Target.POINT) {
            Component name=label("target",target.mode().name().toLowerCase(Locale.ROOT));
            if(target.mode()==Target.DIRECT) {
                String direct=event.startsWith("hurt")||event.equals("shield_block")?"attacker":event.startsWith("kill")?"defeated":
                        event.startsWith("use_entity")?"used_entity":event.startsWith("hit_entity")||event.startsWith("attack_entity")||event.equals("projectile_hit_entity")?"hit_entity":null;
                if(direct!=null)name=Component.translatable(PREFIX+"target."+direct);
            }
            rows.add(row("target",name,label("filter",target.filter().name().toLowerCase(Locale.ROOT))));
            if(target.mode()==Target.DIRECT)rows.add(row("direct_fallback",n(p.range())));
        }
        boolean destination=usesPosition(effect.action().kind());
        if(!localSearch&&(target.mode()!=Target.SELF||destination)) {
            if(target.mode()!=Target.DIRECT||p.mode()!=Position.TARGET)
                rows.add(row("position."+p.mode().name().toLowerCase(Locale.ROOT),n(p.range())));
            var axes=new ArrayList<Component>();
            if(p.x()!=0)axes.add(row(p.x()>0?"offset.right":"offset.left",n(Math.abs(p.x()))));
            if(p.y()!=0)axes.add(row(p.y()>0?"offset.up":"offset.down",n(Math.abs(p.y()))));
            if(p.z()!=0)axes.add(row(p.z()>0?"offset.forward":"offset.back",n(Math.abs(p.z()))));
            if(!axes.isEmpty()) {
                var description=Component.empty();for(int i=0;i<axes.size();i++){if(i>0)description.append(", ");description.append(axes.get(i));}
                rows.add(row("offset.axes",description));
            }
        }
    }

    private static boolean usesPosition(Kind kind){return kind.block()||switch(kind){
        case TELEPORT,BLINK,PROJECTILE,ENTITY,ITEM,LIGHTNING,EXPLOSION,SOUND,PARTICLES,FANGS,ACTIVE_ACTION->true;
        default->false;
    };}

    static List<Component> action(ActionSpec action) {
        var lines=new ArrayList<Component>();var p=action.parameters();
        if(zeroBonus(action))return List.of(row("inactive_effect"));
        String power=n(Math.min(Float.MAX_VALUE,p.power())),seconds=n(p.duration()/20.0);
        String count=Integer.toString(p.count()),level=n(Math.floor(Math.min(Integer.MAX_VALUE,p.power()))+1);
        var id=action.registryId();
        switch(action.kind()) {
            case ACTIVE_ACTION -> lines.addAll(NexusActiveActionLore.describe(action));
            case MOB_EFFECT -> lines.add(row("potion",effectName(id),level,seconds));
            case SLOW_FALL,SHIELD,TOTEM,GLOW,BLIND,WEAKEN,SPEED -> {
                var holder=switch(action.kind()){case SLOW_FALL->MobEffects.SLOW_FALLING;case SHIELD->MobEffects.RESISTANCE;
                    case TOTEM->MobEffects.ABSORPTION;case GLOW->MobEffects.GLOWING;case BLIND->MobEffects.BLINDNESS;
                    case WEAKEN->MobEffects.WEAKNESS;default->MobEffects.SPEED;};
                lines.add(row("potion",holder.value().getDisplayName(),level,seconds));
            }
            case CLEAR_EFFECT -> lines.add(row("clear",effectName(id)));
            case ATTRIBUTE,ATTR_ADD,ATTR_MULTIPLY_TOTAL -> {
                Component name=BuiltInRegistries.ATTRIBUTE.get(id).<Component>map(h->Component.translatable(h.value().getDescriptionId())).orElse(Component.literal(id.toString()));
                lines.add(row(action.kind()==Kind.ATTR_ADD?"attribute.add.timed":action.kind()==Kind.ATTRIBUTE?"attribute.base.timed":"attribute.total.timed",
                        name,n(p.power()*(action.kind()==Kind.ATTR_ADD?1:100)),seconds));
                lines.add(row(action.kind()==Kind.ATTRIBUTE?"attribute.rule":"attribute.refresh"));
            }
            case HEAL,DAMAGE,MAGIC_DAMAGE,SET_HEALTH,ABSORPTION -> {
                lines.add(row(action.kind().name().toLowerCase(Locale.ROOT),power));
                if(action.kind()==Kind.ABSORPTION) lines.add(row("duration",seconds));
            }
            case FREEZE -> lines.add(row("freeze",p.duration()));
            case CLEAR_FREEZE -> lines.add(row("clear_freeze"));
            case FIRE,LOVE,RAIN,THUNDER -> lines.add(row(action.kind().name().toLowerCase(Locale.ROOT),seconds));
            case AIR -> lines.add(row("air",n(Math.floor(Math.min(Integer.MAX_VALUE,p.power()))),n(Math.floor(p.power())/20)));
            case FOOD -> lines.add(row("food",n(Math.floor(Math.min(Integer.MAX_VALUE,p.power()))),power));
            case XP,AGE -> lines.add(row(action.kind().name().toLowerCase(Locale.ROOT),n(Math.floor(Math.min(Integer.MAX_VALUE,p.power())))));
            case SATURATION,EXHAUSTION -> lines.add(row(action.kind().name().toLowerCase(Locale.ROOT),n(p.power())));
            case REPAIR,DAMAGE_ITEM -> lines.add(row(action.kind().name().toLowerCase(Locale.ROOT),n(action.kind()==Kind.REPAIR?Math.ceil(p.power()):Math.floor(p.power()))));
            case FEED_FULL -> lines.add(row("feed_full",power));
            case PUSH,PULL,LAUNCH,DASH,VORTEX,VELOCITY_LOOK -> lines.add(row(action.kind().name().toLowerCase(Locale.ROOT),power));
            case ENTITY,PROJECTILE -> {
                Component type=BuiltInRegistries.ENTITY_TYPE.get(id).<Component>map(h->h.value().getDescription())
                        .orElse(Component.translatable("entity.govnoshevanie2."+id.getPath()));
                lines.add(row(action.kind()==Kind.PROJECTILE?"projectile":"entity",type,count));
                if(action.kind()==Kind.PROJECTILE) {
                    lines.add(row("projectile_motion",n(p.power())));
                    if(id.getPath().equals("fireball"))lines.add(row("explosion",n(p.radius()),n(Math.min(Float.MAX_VALUE,Math.max(1,p.power()*2)))));
                }
            }
            case ITEM -> lines.add(row("item",BuiltInRegistries.ITEM.getValue(id).getDefaultInstance().getHoverName(),count));
            case LIGHTNING -> lines.add(row("lightning",count));
            case FANGS -> lines.add(row("fangs",count,power));
            case EXPLOSION -> lines.add(row("explosion",n(p.radius()),n(Math.min(Float.MAX_VALUE,Math.max(1,p.power()*2)))));
            case FALLING_BLOCK -> lines.add(p.power()==0?row("falling_block.still"):row("falling_block",n(p.power())));
            case PLACE_BLOCK,TRANSMUTE_BLOCK,FILL_LIQUID -> lines.add(row(action.kind().name().toLowerCase(Locale.ROOT),
                    BuiltInRegistries.BLOCK.getValue(id).getName()));
            case TIME -> lines.add(row("time",n(Math.floor(Math.min(Integer.MAX_VALUE,p.power())))));
            case SOUND -> lines.add(row("sound",id.toString(),n(.5+Math.min(1.5,p.power()))));
            case PARTICLES -> lines.add(row("particles",count,n(p.radius())));
            case SMELT_OUTPUT,SMELT_EXPERIENCE,SMELT_SPEED -> lines.add(row(action.kind().name().toLowerCase(Locale.ROOT),n(p.power()*100)));
            case LOCATE_STRUCTURE,APPROACH_STRUCTURE,TELEPORT_STRUCTURE -> {
                lines.add(row(action.kind().name().toLowerCase(Locale.ROOT),"#"+id));
                if(action.kind()==Kind.APPROACH_STRUCTURE) lines.add(row("approach_distance",n(p.power())));
            }
            case EXTINGUISH,TELEPORT,BLINK,SWAP,LOOK,CLEAR_ALL_EFFECTS,BREAK_BLOCK,GROW,HARVEST,DRAIN_LIQUID,
                    WEBBREAK,THAW,FROSTPATH,REMOVE_FIRE_RESISTANCE,INVERT_MOTION,STOP_MOTION,
                    DISMOUNT,MOUNT,LEASH,UNLEASH,ANGER,SHEAR,CROP_REPLANT,FERTILIZE -> lines.add(row(action.kind().name().toLowerCase(Locale.ROOT)));
        }
        return lines;
    }
    /** Zero-based potion amplifiers still mean level I; zero health setting can kill. */
    static boolean zeroBonus(ActionSpec action){
        double power=action.parameters().power();
        return switch(action.kind()){
            case HEAL,DAMAGE,MAGIC_DAMAGE,ABSORPTION,AIR,FOOD,SATURATION,EXHAUSTION,REPAIR,
                    PUSH,PULL,LAUNCH,DASH,VORTEX,VELOCITY_LOOK,ATTRIBUTE,ATTR_ADD,ATTR_MULTIPLY_TOTAL,
                    SMELT_OUTPUT,SMELT_EXPERIENCE,SMELT_SPEED->power==0;
            case XP,DAMAGE_ITEM,AGE,TIME->power<1;
            default->false;
        };
    }
    private static Component effectName(Identifier id) {
        return BuiltInRegistries.MOB_EFFECT.get(id).<Component>map(h->h.value().getDisplayName()).orElse(Component.literal(id.toString()));
    }
}
