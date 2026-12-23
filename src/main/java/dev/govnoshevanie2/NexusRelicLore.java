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
    static final int TRIGGER_COLOR=0xFFFF3A;
    private NexusRelicLore() {}
    static Component row(String key, Object... args) { return Content.description(PREFIX + key, args); }
    static Component heading(Component text){return row("heading",tint(text,TRIGGER_COLOR)).copy().withColor(TRIGGER_COLOR);}
    static Component detail(Component text){return row("detail",tint(text,0xAAAAAA)).copy().withStyle(net.minecraft.ChatFormatting.GRAY);}
    static Component effect(Component text){return row("effect",tint(text,0x55FF55)).copy().withStyle(net.minecraft.ChatFormatting.GREEN);}
    static Component gold(Component text){return tint(text,0xFFAA00);}
    static Component tint(Component text,int color){
        net.minecraft.network.chat.MutableComponent result;
        if(text.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr){
            var args=tr.getArgs().clone();
            for(int i=0;i<args.length;i++)if(args[i] instanceof Component child)args[i]=tint(child,color);
            result=Component.translatableWithFallback(tr.getKey(),tr.getFallback(),args);
        }else result=text.plainCopy();
        result.setStyle(text.getStyle().withColor(color).withItalic(false));
        for(var child:text.getSiblings())result.append(tint(child,color));
        return result;
    }
    static String key(Component text){
        if(!(text.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr))return "";
        if(java.util.Set.of(PREFIX+"heading",PREFIX+"detail",PREFIX+"effect",PREFIX+"recipient").contains(tr.getKey())
                &&tr.getArgs().length>0&&tr.getArgs()[0] instanceof Component child)return key(child);
        return tr.getKey();
    }
    private static boolean actionDetail(Component line){
        String key=key(line).replace(PREFIX,"");
        return java.util.Set.of("duration","attribute.rule","attribute.refresh","projectile_motion",
                "active.friendly","active.hostile","active.bolt","active.cone","active.nova","active.chain",
                "active.rune","active.rune_arm","active.repeat").contains(key);
    }
    static List<Component> actionRows(List<Component> raw){
        var result=new ArrayList<Component>();
        for(var line:raw)if(!actionDetail(line))result.add(effect(line));
        for(var line:raw)if(actionDetail(line))result.add(detail(line));
        return result;
    }
    static List<Component> enchantmentRows(List<Component> raw){
        return enchantmentRows(raw,true);
    }
    static List<Component> enchantmentRows(List<Component> raw,boolean passive){
        var result=new ArrayList<Component>();var details=new ArrayList<Component>();
        boolean event=raw.stream().anyMatch(line->key(line).equals(NexusEnchantmentLore.PREFIX+"event"));
        boolean explicitPassive=raw.stream().anyMatch(line->key(line).equals(PREFIX+"enchantment_passive"));
        if(passive&&!event&&!explicitPassive&&!raw.isEmpty())result.add(heading(row("enchantment_passive")));
        boolean seen=false;
        for(var line:raw){
            String key=key(line);
            if(key.equals(NexusEnchantmentLore.PREFIX+"event")||key.equals(PREFIX+"enchantment_passive")){
                if(seen){result.addAll(details);details.clear();}
                seen=true;result.add(heading(line));
            }else if(actionDetail(line)||java.util.Set.of("chance","period","program.chance","slot","target","target.same","owner","terrain","vector","unsupported","program_unavailable","stored","unsupported_carrier","item.use_extinguish_entity").contains(key.replace(NexusEnchantmentLore.PREFIX,"")))details.add(detail(line));
            else result.add(effect(line));
        }
        result.addAll(details);return result;
    }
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
        if(event.equals("respawn")){rows.add(detail(row("respawn_snapshot")));return rows;}
        String scope = event.equals("smelt") ? "furnace" : event.equals("tick_inventory") ? "inventory"
                : event.equals("tick_held") ? "held" : NexusContextualAbilities.workstation(event)?"operation"
                : event.equals("unequip")?"unequip":NexusRelicPolicy.armor(stack)?"equipped":NexusAbilityTriggers.carrierEvent(event) ? "used" : "equipped";
        boolean periodic=NexusAbilityTriggers.periodicEvent(event);
        rows.add(heading(event.equals("smelt")?row("smelting"):periodic?
                row("trigger.periodic_interval",triggerLabel(event),n(NexusAbilityTriggers.minimumTimerTicks(ability.cooldownTicks())/20.0)):
                row("trigger",triggerLabel(event))));
        boolean shared=ability.effects().size()>1&&ability.effects().stream().allMatch(effect->effect.target().equals(ability.effects().getFirst().target())
                &&effect.position().equals(ability.effects().getFirst().position())&&!NexusStructureAbilities.structure(effect.action().kind())&&!NexusRelicPolicy.smelting(effect.action().kind()));
        var sharedContext=new ArrayList<Component>();
        if(shared)context(sharedContext,ability.effects().stream().filter(effect->usesPosition(effect.action().kind())).findFirst().orElse(ability.effects().getFirst()),event);
        for(var projected:displayEffects(ability.effects())) {
            var effect=projected.effect();
            boolean separateContext=!NexusStructureAbilities.structure(effect.action().kind())&&!NexusRelicPolicy.smelting(effect.action().kind());
            List<Component> effectContext=shared?sharedContext:new ArrayList<>();
            if(!shared&&separateContext)context(effectContext,effect,event);
            var raw=action(effect.action());
            // The gray context owns the complete recipient/location. Keep an
            // inline recipient only for actions without a separate context.
            for(var line:raw)if(!actionDetail(line))rows.add(effect(effectContext.isEmpty()?row("recipient",line,recipient(effect,event)):line));
            for(var line:raw)if(actionDetail(line))rows.add(detail(line));
            if(projected.repeats()>1)rows.add(detail(row("repeated_action",projected.repeats())));
            if(!shared)effectContext.forEach(line->rows.add(detail(line)));
        }
        if(shared)sharedContext.forEach(line->rows.add(detail(line)));
        if(!event.equals("smelt")) {
            if(c.chance()<1)rows.add(detail(row("chance",n(c.chance()*100))));
            if(!periodic&&ability.cooldownTicks()>0)rows.add(detail(row("cooldown",n(ability.cooldownTicks()/20.0))));
        }
        if(c.flag()!=Flag.ANY)rows.add(detail(row("condition",label("flag",c.flag().name().toLowerCase(Locale.ROOT)))));
        if(c.minHealth()>0 || c.maxHealth()<1)rows.add(detail(c.minHealth()<=0?row("health.maximum",n(c.maxHealth()*100)):
                c.maxHealth()>=1?row("health.minimum",n(c.minHealth()*100)):row("health",n(c.minHealth()*100),n(c.maxHealth()*100))));
        if(c.minAmount()>0&&(event.startsWith("hurt")||event.startsWith("hit_entity")))rows.add(detail(row("minimum_damage",n(c.minAmount()))));
        else if(c.minAmount()>1)rows.add(detail(row("unreachable_amount",n(c.minAmount()))));
        if(!scope.equals("used")&&!scope.equals("unequip")&&!java.util.Set.of("tick_inventory","tick_held","tick_equipped").contains(event))rows.add(detail(row("scope."+scope)));
        var rules=new java.util.HashSet<String>();
        rows.removeIf(line->java.util.Set.of(PREFIX+"attribute.rule",PREFIX+"attribute.refresh").contains(key(line))&&!rules.add(key(line)));
        return rows;
    }

    private record DisplayEffect(Effect effect,int repeats) {}
    private static Component recipient(Effect effect,String event){
        var target=effect.target();var p=effect.position();
        if(target.mode()==Target.SELF)return row("recipient.self");
        if(target.mode()==Target.OWNER)return row("recipient.owner");
        if(target.mode()==Target.VEHICLE)return row("recipient.vehicle");
        if(target.mode()==Target.PASSENGERS)return row("recipient.passengers");
        if(target.mode()==Target.BLOCK||target.mode()==Target.POINT)return position(p,event);
        String selection=target.mode().name().toLowerCase(Locale.ROOT);
        if(target.mode()==Target.DIRECT){
            String direct=event.startsWith("hurt")||event.equals("shield_block")?"attacker":event.equals("projectile_launch")?"projectile":
                    event.startsWith("use_entity")?"used_entity":event.startsWith("hit_entity")||event.startsWith("attack_entity")||event.equals("projectile_hit_entity")||event.equals("critical_hit")||event.equals("enchantment_hit")?"hit_entity":null;
            if(direct!=null)return row("recipient.eligible",row("recipient."+direct));
            selection="nearest";
        }
        return row("recipient.around",row("recipient."+selection,label("filter",target.filter().name().toLowerCase(Locale.ROOT)),n(p.range())),position(p,event));
    }
    /** Adjacent only: never move healing across damage or hide a different spatial context. */
    private static List<DisplayEffect> displayEffects(List<Effect> effects){
        var result=new ArrayList<DisplayEffect>();
        for(var next:effects){
            if(!result.isEmpty()){
                var previous=result.getLast();var effect=previous.effect();
                if(effect.target().equals(next.target())&&effect.position().equals(next.position())&&effect.action().kind()==Kind.HEAL&&next.action().kind()==Kind.HEAL){
                    var p=effect.action().parameters();
                    double sum=Math.min(Float.MAX_VALUE,Math.min(Float.MAX_VALUE,p.power())+Math.min(Float.MAX_VALUE,next.action().parameters().power()));
                    var merged=new Effect(effect.position(),effect.target(),new ActionSpec(Kind.HEAL,effect.action().registryId(),new Parameters(sum,p.duration(),p.radius(),p.count())));
                    result.set(result.size()-1,new DisplayEffect(merged,1));continue;
                }
                if(effect.equals(next)){result.set(result.size()-1,new DisplayEffect(effect,previous.repeats()+1));continue;}
            }
            result.add(new DisplayEffect(next,1));
        }
        return result;
    }

    private static Component triggerLabel(String event){
        for(var state:List.of("sneaking","sprinting"))if(event.endsWith("_"+state))
            return row("event."+state,triggerLabel(event.substring(0,event.length()-state.length()-1)));
        if(java.util.Set.of("use_air","use_block","use_entity","attack_entity","mine_start","block_break","drop","pickup","consume","eat","drink","item_break","durability_loss","block_place","equip","unequip").contains(event))
            return row("event."+event);
        return label("event",event);
    }

    private static void context(List<Component> rows,Effect effect,String event) {
        var target=effect.target();var p=effect.position();
        boolean search=java.util.Set.of(Target.NEAREST,Target.ALL,Target.FARTHEST,Target.RANDOM).contains(target.mode());
        boolean localSearch=search&&(p.mode()==Position.SELF_FEET||p.mode()==Position.SELF_EYE)&&p.x()==0&&p.y()==0&&p.z()==0;
        boolean fallbackOnly=false;
        if(target.mode()==Target.SELF)rows.add(row("target.self"));
        else if(java.util.Set.of(Target.OWNER,Target.VEHICLE,Target.PASSENGERS).contains(target.mode()))rows.add(row("target.fixed",label("target",target.mode().name().toLowerCase(Locale.ROOT))));
        else if(search)rows.add(row(localSearch?"target.range.self":"target.range",label("target",target.mode().name().toLowerCase(Locale.ROOT)),
                label("filter",target.filter().name().toLowerCase(Locale.ROOT)),n(p.range())));
        else if(target.mode()!=Target.BLOCK&&target.mode()!=Target.POINT) {
            Component name=label("target",target.mode().name().toLowerCase(Locale.ROOT));
            if(target.mode()==Target.DIRECT) {
                String direct=event.startsWith("hurt")||event.equals("shield_block")?"attacker":event.equals("projectile_launch")?"projectile":
                        event.startsWith("use_entity")?"used_entity":event.startsWith("hit_entity")||event.startsWith("attack_entity")||event.equals("projectile_hit_entity")||event.equals("critical_hit")||event.equals("enchantment_hit")?"hit_entity":null;
                if(direct!=null)name=Component.translatable(PREFIX+"target."+direct);
                else fallbackOnly=true;
            }
            if(fallbackOnly)rows.add(row("target.range",label("target","nearest"),label("filter",target.filter().name().toLowerCase(Locale.ROOT)),n(p.range())));
            else{
                rows.add(target.filter()==Filter.LIVING?name:row("target",name,label("filter",target.filter().name().toLowerCase(Locale.ROOT))));
                if(target.mode()==Target.DIRECT)rows.add(row("direct_fallback",n(p.range())));
            }
        }
        boolean destination=usesPosition(effect.action().kind());
        if(!localSearch&&(target.mode()!=Target.SELF||destination)) {
            if(target.mode()!=Target.DIRECT||p.mode()!=Position.TARGET||fallbackOnly)
                rows.add(position(p,event));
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

    private static Component position(PositionSpec p,String event){
        if(p.mode()!=Position.HIT_POINT&&p.mode()!=Position.TARGET&&p.mode()!=Position.VECTOR_TO_TARGET)
            return row("position."+p.mode().name().toLowerCase(Locale.ROOT),n(p.range()));
        boolean hit=p.mode()==Position.HIT_POINT;
        String where;
        if(hit&&event.equals("shield_block"))where="self";
        else if(event.startsWith("hurt")||event.equals("shield_block"))where="attacker";
        else if(event.startsWith("kill"))where="defeated";
        else if(event.startsWith("projectile_hit"))where=hit?"projectile_impact":"projectile_target";
        else if(event.startsWith("hit_entity")||event.startsWith("attack_entity")||event.equals("critical_hit")||event.equals("enchantment_hit"))where="hit_entity";
        else if(event.startsWith("use_entity"))where="used_entity";
        else if(hit&&event.startsWith("use_block"))where="clicked_block";
        else if(hit&&event.startsWith("mine_start"))where="mined_block";
        else if(hit&&event.startsWith("block_break"))where="broken_block";
        else if(hit&&event.equals("block_place"))where="placed_block";
        else if(hit&&java.util.Set.of("strip","scrape","unwax","till","flatten","ignite","wax","shear").contains(event))where="block";
        else if(hit&&event.equals("projectile_launch"))where="projectile_launch";
        else if(hit&&event.startsWith("use_air"))where="use_air";
        else where="self";
        var location=row("anchor."+where);
        return p.mode()==Position.VECTOR_TO_TARGET&&!where.equals("self")?row("position.toward."+where,n(p.range())):location;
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
