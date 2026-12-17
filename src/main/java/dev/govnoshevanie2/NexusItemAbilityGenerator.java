package dev.govnoshevanie2;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import java.util.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Independent typed action, registry, target, position, condition and numeric draws. */
public final class NexusItemAbilityGenerator {
    private static final Set<String> ACTIVE_DESCRIPTION_KEYS=NexusActiveActionCatalog.all().stream()
            .map(NexusActiveActionCatalog.Definition::descriptionKey)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
    private NexusItemAbilityGenerator() {}
    public static NexusAbility generate(ItemStack stack,RandomSource random,int depth,double quality){
        var names=NexusAbilityTriggers.candidates(stack);
        return generate(names.isEmpty()?"use_air":names.get(random.nextInt(names.size())),stack,random,quality,null);
    }
    public static NexusAbility generateForMob(Mob mob,RandomSource random,int depth,double quality){
        var events=NexusAbilityTriggers.mobCandidates(mob);
        return generate(events.get(random.nextInt(events.size())),ItemStack.EMPTY,random,quality,mob);
    }
    private static NexusAbility generate(String event,ItemStack stack,RandomSource r,double quality,Mob owner){
        boolean mob=owner!=null;
        if(!mob&&event.equals("smelt"))return smelting(r,quality);
        double roll=r.nextDouble();int count=roll<.8?1:roll<.95?2:(int)Math.min(Integer.MAX_VALUE,2L+NexusRarity.count(r::nextDouble,.35));
        var effects=new ArrayList<Effect>();
        double budget=NexusArtifactQuality.utilityFromQuality(Math.max(0,quality));
        for(int i=0;i<count;i++){
            var primitives=Arrays.stream(Kind.values()).filter(k->k!=Kind.ACTIVE_ACTION&&NexusRelicPolicy.allowsKind(stack,event,k)
                    &&(!NexusStructureAbilities.structure(k)||effects.stream().noneMatch(e->NexusStructureAbilities.structure(e.action().kind())))).toList();
            int choice=r.nextInt(primitives.size()+(NexusActiveActions.isActiveTrigger(event)?NexusActiveActionCatalog.all().size():0));
            Kind kind=choice<primitives.size()?primitives.get(choice):Kind.ACTIVE_ACTION;
            if(i==0&&kind.cosmetic())kind=Kind.HEAL;
            if(event.equals("death")&&kind==Kind.HEAL)kind=Kind.EXPLOSION;
            if(mob&&(kind==Kind.REPAIR||kind==Kind.DAMAGE_ITEM||kind==Kind.FOOD||kind==Kind.SATURATION||kind==Kind.EXHAUSTION||kind==Kind.XP||kind==Kind.FEED_FULL))kind=Kind.ATTRIBUTE;
            if((kind==Kind.REPAIR||kind==Kind.DAMAGE_ITEM)&&!stack.isDamageableItem())kind=Kind.HEAL;
            if(event.equals("death")&&kind==Kind.HEAL)kind=Kind.EXPLOSION;
            if(event.equals("death")&&(kind==Kind.ATTRIBUTE||kind==Kind.ATTR_ADD||kind==Kind.ATTR_MULTIPLY_TOTAL))kind=Kind.ENTITY;
            Identifier id=registry(kind,r,owner);
            if(!mob&&(stack.getItem() instanceof net.minecraft.world.item.BowItem||stack.getItem() instanceof net.minecraft.world.item.CrossbowItem)
                    &&(kind==Kind.ATTRIBUTE||kind==Kind.ATTR_ADD||kind==Kind.ATTR_MULTIPLY_TOTAL)){
                kind=Kind.ATTR_ADD;id=Govnoshevanie2.id("artifact_bow_power");
            }
            boolean hostile=switch(kind){case DAMAGE,MAGIC_DAMAGE,FIRE,FREEZE,PUSH,PULL,LAUNCH,BLIND,WEAKEN,VORTEX,SWAP,SET_HEALTH,INVERT_MOTION,STOP_MOTION,ANGER,AGE,REMOVE_FIRE_RESISTANCE->true;default->false;};
            if(kind==Kind.MOB_EFFECT)hostile=!BuiltInRegistries.MOB_EFFECT.getValue(id).isBeneficial();
            if(kind==Kind.CLEAR_EFFECT)hostile=BuiltInRegistries.MOB_EFFECT.getValue(id).isBeneficial();
            Position position=Position.values()[r.nextInt(Position.values().length)];
            boolean directEvent=event.startsWith("attack_entity")||event.startsWith("hit_entity")||event.startsWith("kill_entity")||event.startsWith("hurt")||event.startsWith("use_entity")||event.equals("shield_block")||event.equals("projectile_hit_entity");
            Target[] searches={Target.NEAREST,Target.ALL,Target.FARTHEST,Target.RANDOM};
            Target target=kind.block()?Target.BLOCK:kind.point()?Target.POINT:hostile?(directEvent&&r.nextBoolean()?Target.DIRECT:searches[r.nextInt(searches.length)]):r.nextBoolean()?Target.SELF:searches[r.nextInt(searches.length)];
            if(!kind.block()&&!kind.point()&&r.nextInt(12)==0){
                if(owner instanceof net.minecraft.world.entity.OwnableEntity ownable&&ownable.getOwner()!=null)target=Target.OWNER;
                else if(owner!=null&&owner.isVehicle()&&(!kind.living()||owner.getPassengers().stream().allMatch(e->e instanceof net.minecraft.world.entity.LivingEntity)))target=Target.PASSENGERS;
                else if((owner!=null&&owner.isPassenger()||event.equals("tick_mounted")||event.equals("mount_start"))&&(!kind.living()||owner!=null&&owner.getVehicle() instanceof net.minecraft.world.entity.LivingEntity))target=Target.VEHICLE;
            }
            Filter filter;
            if(kind==Kind.FOOD||kind==Kind.SATURATION||kind==Kind.EXHAUSTION||kind==Kind.XP||kind==Kind.FEED_FULL)filter=Filter.PLAYER;
            else if(kind==Kind.AGE)filter=Filter.AGEABLE;
            else if(kind==Kind.SHEAR)filter=Filter.SHEARABLE;
            else if(kind==Kind.ANGER)filter=Filter.NEUTRAL;
            else if(kind==Kind.LEASH||kind==Kind.UNLEASH)filter=Filter.LEASHABLE;
            else if(kind==Kind.LOVE)filter=Filter.ANIMAL;
            else if(kind.living()) {Filter[] living={Filter.LIVING,Filter.MOB,Filter.HOSTILE,Filter.PLAYER,Filter.ANIMAL,Filter.TAMED,Filter.UNDEAD};filter=target==Target.DIRECT?Filter.LIVING:hostile?(mob?Filter.PLAYER:Filter.HOSTILE):living[r.nextInt(living.length)];}
            else filter=Filter.values()[r.nextInt(Filter.values().length)];
            if(kind==Kind.AGE||kind==Kind.SHEAR||kind==Kind.ANGER||kind==Kind.LEASH||kind==Kind.UNLEASH||kind==Kind.LOVE)target=directEvent&&r.nextBoolean()?Target.DIRECT:searches[r.nextInt(searches.length)];
            if(kind==Kind.ATTRIBUTE||kind==Kind.ATTR_ADD||kind==Kind.ATTR_MULTIPLY_TOTAL){target=Target.SELF;position=Position.SELF_FEET;}
            if(event.equals("death")&&target==Target.SELF&&kind.living())target=Target.NEAREST;
            if(kind==Kind.REPAIR||kind==Kind.DAMAGE_ITEM){target=Target.SELF;position=Position.SELF_FEET;}
            if(target==Target.SELF)filter=mob?Filter.MOB:Filter.PLAYER;
            if(target==Target.OWNER)filter=Filter.LIVING;
            if(kind.block()||kind.point())filter=Filter.ANY;
            if(target==Target.DIRECT)position=Position.TARGET;
            if(kind==Kind.PROJECTILE)position=Position.SELF_EYE;
            if(kind.block())position=NexusRelicPolicy.contextualBlock(kind)?Position.AIM:r.nextInt(3)==0?Position.HIT_POINT:r.nextBoolean()?Position.AIM:Position.BELOW;
            if(kind==Kind.TELEPORT||kind==Kind.BLINK)position=r.nextBoolean()?Position.RANDOM_RING:Position.AIM;
            double power=(.05+budget/count)*(.5+NexusRarity.sample(r::nextDouble,1,4));
            if(kind==Kind.APPROACH_STRUCTURE)power=Math.max(64,power*128);
            if(!Double.isFinite(power))power=Double.MAX_VALUE;
            if(kind==Kind.ATTRIBUTE||kind==Kind.ATTR_ADD||kind==Kind.ATTR_MULTIPLY_TOTAL){
                power=Math.max(.10,power*.75);
                if(kind==Kind.ATTR_ADD)power*=NexusRelicPolicy.temporaryAttributeUnit(id);
            }
            if(kind==Kind.XP||kind==Kind.FOOD||kind==Kind.AIR||kind==Kind.REPAIR||kind==Kind.DAMAGE_ITEM)power=Math.max(1,power);
            if(kind==Kind.MOB_EFFECT||kind==Kind.CLEAR_EFFECT)power=Math.log1p(power)*(1+NexusRarity.sample(r::nextDouble,1,3));
            int duration=positiveInt(1+NexusRarity.sample(r::nextDouble,100*(1+Math.log1p(budget)/10),3));
            if(kind==Kind.ATTRIBUTE||kind==Kind.ATTR_ADD||kind==Kind.ATTR_MULTIPLY_TOTAL)duration=Math.max(40,duration);
            double radius=1+NexusRarity.sample(r::nextDouble,3,3);
            int nativeCount=positiveInt(1+NexusRarity.sample(r::nextDouble,1,3));
            var rawParams=new Parameters(Math.min(Double.MAX_VALUE,power),duration,radius,nativeCount);
            var params=NexusRelicPolicy.usableParameters(new ActionSpec(kind,id,rawParams));
            double range=Math.max(12,4*(1+NexusRarity.sample(r::nextDouble,8,3)));
            if(kind==Kind.ACTIVE_ACTION){
                var definition=NexusActiveActionCatalog.find(id);
                position=definition.delivery()==NexusActiveActionCatalog.Delivery.NOVA?Position.SELF_FEET:Position.AIM;
                effects.add(new Effect(new PositionSpec(position,0,0,0,range),new TargetSpec(Target.POINT,Filter.ANY),new ActionSpec(kind,id,params)));
            }else{
                if(target!=Target.DIRECT&&target!=Target.SELF&&!kind.block()&&!kind.point()&&!hostile)position=Position.SELF_FEET;
                boolean danger=kind==Kind.LIGHTNING||kind==Kind.EXPLOSION||kind==Kind.FANGS;
                if(danger){position=directEvent?Position.TARGET:Position.AIM;range=Math.max(8,range);}
                boolean centered=danger||target==Target.SELF||target==Target.DIRECT||position==Position.SELF_FEET||NexusRelicPolicy.contextualBlock(kind);
                effects.add(new Effect(new PositionSpec(position,centered?0:offset(r),centered?0:offset(r),centered?0:offset(r),range),new TargetSpec(target,filter),new ActionSpec(kind,id,params)));
            }
        }
        Flag flag=r.nextInt(5)==0?Flag.values()[r.nextInt(Flag.values().length)]:Flag.ANY;if(mob&&flag==Flag.SNEAKING)flag=Flag.ANY;
        var conditions=new Conditions(1/(1+NexusRarity.sample(r::nextDouble,.3,3)),r.nextInt(8)==0?r.nextDouble()*.25:0,r.nextInt(5)==0?.25+r.nextDouble()*.75:1,0,flag);
        conditions=NexusRelicPolicy.usableConditions(event,conditions);
        return NexusAbilityMetrics.prepare(new NexusAbility(event,conditions,effects,positiveInt(1+NexusRarity.sample(r::nextDouble,event.startsWith("tick")?80:30,3))),stack,mob);
    }
    private static NexusAbility smelting(RandomSource random,double quality){
        var kinds=new ArrayList<>(List.of(Kind.SMELT_OUTPUT,Kind.SMELT_EXPERIENCE,Kind.SMELT_SPEED));
        Collections.rotate(kinds,random.nextInt(kinds.size()));
        int count=random.nextInt(5)==0?2:1;var effects=new ArrayList<Effect>();
        for(int i=0;i<count;i++){
            var kind=kinds.get(i);double coefficient=kind==Kind.SMELT_OUTPUT?.2:kind==Kind.SMELT_SPEED?.3:.6;
            double power=.10+Math.max(0,quality)*coefficient*(.8+NexusRarity.sample(random::nextDouble,.4,4));
            if(!Double.isFinite(power))power=Double.MAX_VALUE;
            effects.add(new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,0),new TargetSpec(Target.POINT,Filter.ANY),
                    new ActionSpec(kind,Identifier.withDefaultNamespace("stone"),new Parameters(power,1,0,1))));
        }
        return new NexusAbility("smelt",Conditions.ALWAYS,effects,1);
    }
    private static int positiveInt(double value){return (int)Math.max(1,Math.min(Integer.MAX_VALUE,value));}
    private static double offset(RandomSource random){return random.nextBoolean()?0:(random.nextBoolean()?1:-1)*NexusRarity.sample(random::nextDouble,1,4);}
    private static Identifier registry(Kind kind,RandomSource r,Mob owner){
        var fallback=Identifier.withDefaultNamespace("stone");
        return switch(kind){
            case LOCATE_STRUCTURE,APPROACH_STRUCTURE,TELEPORT_STRUCTURE->NexusStructureAbilities.randomTag(r);
            case ACTIVE_ACTION->NexusActiveActionCatalog.all().get(r.nextInt(NexusActiveActionCatalog.all().size())).id();
            case MOB_EFFECT,CLEAR_EFFECT->{var list=BuiltInRegistries.MOB_EFFECT.keySet().stream().toList();yield list.get(r.nextInt(list.size()));}
            case ATTRIBUTE,ATTR_ADD,ATTR_MULTIPLY_TOTAL->{
                var operation=kind==Kind.ATTR_ADD?net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE:
                        kind==Kind.ATTRIBUTE?net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_BASE:
                                net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
                var defaults=net.minecraft.world.entity.ai.attributes.DefaultAttributes.getSupplier(net.minecraft.world.entity.EntityTypes.PLAYER);
                var list=BuiltInRegistries.ATTRIBUTE.listElements().filter(holder->!ArtifactPassives.isBagAttribute(holder))
                        .filter(holder->owner!=null?owner.getAttribute(holder)!=null:defaults.hasAttribute(holder))
                        .filter(holder->kind==Kind.ATTR_ADD||(owner!=null?owner.getAttributeBaseValue(holder):defaults.getBaseValue(holder))>0)
                        .filter(holder->NexusAbilityMetrics.attribute(holder.key().identifier(),1,operation)>0)
                        .map(holder->holder.key().identifier()).toList();
                yield list.get(r.nextInt(list.size()));
            }
            case PROJECTILE->{var list=BuiltInRegistries.ENTITY_TYPE.keySet().stream().filter(NexusProjectileSpawns::supports).toList();yield list.isEmpty()?Identifier.withDefaultNamespace("arrow"):list.get(r.nextInt(list.size()));}
            case ENTITY->{var list=new ArrayList<>(BuiltInRegistries.ENTITY_TYPE.keySet().stream().filter(id->id.getNamespace().equals("minecraft")&&NexusEntitySpawnRules.allowed(id.toString())&&BuiltInRegistries.ENTITY_TYPE.getValue(id).canSerialize()).toList());MobSummons.catalog().stream().map(MobSummons.Definition::id).filter(id->NexusEntitySpawnRules.allowed(id.toString())).forEach(list::add);yield list.isEmpty()?Identifier.withDefaultNamespace("item"):list.get(r.nextInt(list.size()));}
            case ITEM->{var list=BuiltInRegistries.ITEM.keySet().stream().filter(id->id.getNamespace().equals("minecraft")&&!id.getPath().equals("air")).toList();yield list.get(r.nextInt(list.size()));}
            case SOUND->{var list=BuiltInRegistries.SOUND_EVENT.keySet().stream().toList();yield list.get(r.nextInt(list.size()));}
            case PLACE_BLOCK,TRANSMUTE_BLOCK->{var list=NexusPalette.solids();yield BuiltInRegistries.BLOCK.getKey(list.get(r.nextInt(list.size())).getBlock());}
            case FILL_LIQUID->Identifier.withDefaultNamespace(r.nextInt(4)==0?"lava":"water");
            default->fallback;
        };
    }
    public static NexusAbility apply(ItemStack stack,RandomSource random,int depth,double quality){
        var ability=generate(stack,random,depth,quality);stack.set(Content.NEXUS_ABILITY,ability);
        refreshLore(stack);return ability;
    }
    public static void refreshLore(ItemStack stack){
        var ability=stack.get(Content.NEXUS_ABILITY);if(ability==null)return;
        var lore=new ArrayList<>(stack.getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines());
        // Active descriptions live outside nexus_ability. Remove every old generated
        // row before rebuilding, including duplicates already stored on used relics.
        // Rebuild per effect so distinct bonuses sharing a description stay visible.
        lore.removeIf(line->line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr
                &&(tr.getKey().startsWith("item.govnoshevanie2.nexus_ability.")||ACTIVE_DESCRIPTION_KEYS.contains(tr.getKey())));
        int capacity=Math.max(0,254-lore.size());
        var lines=new ArrayList<net.minecraft.network.chat.Component>();
        var conditions=ability.conditions();
        if(ability.trigger().equals("smelt"))lines.add(Content.description("item.govnoshevanie2.nexus_ability.furnace_trigger"));
        else lines.add(Content.description("item.govnoshevanie2.nexus_ability.short_trigger",label("event",ability.trigger()),number(ability.cooldownTicks()/20.0),number(conditions.chance()*100)));
        if(conditions.flag()!=Flag.ANY||conditions.minHealth()>0||conditions.maxHealth()<1)
            lines.add(Content.description("item.govnoshevanie2.nexus_ability.short_condition",label("flag",conditions.flag().name().toLowerCase(Locale.ROOT)),number(conditions.minHealth()*100),number(conditions.maxHealth()*100)));
        if(conditions.minAmount()>0)lines.add(Content.description("item.govnoshevanie2.nexus_ability.short_threshold",number(conditions.minAmount())));
        int shown=0;
        for(var effect:ability.effects()){
            if(shown>=3||lines.size()+1>capacity-(shown+1<ability.effects().size()?1:0))break;
            var action=effect.action();var params=action.parameters();
            if(NexusStructureAbilities.structure(action.kind())){
                lines.add(Content.description("item.govnoshevanie2.nexus_ability.short_label",shortName(action)));
                lines.add(Content.description("item.govnoshevanie2.nexus_ability.structure.tag","#"+action.registryId()));
                if(action.kind()==Kind.APPROACH_STRUCTURE)lines.add(Content.description("item.govnoshevanie2.nexus_ability.structure.distance",number(params.power())));
                shown++;continue;
            }
            if(NexusRelicPolicy.smelting(action.kind())){
                lines.add(Content.description("item.govnoshevanie2.nexus_ability.short_value",shortName(action),"+"+number(params.power()*100)+"%"));
                shown++;continue;
            }
            if(action.kind()==Kind.ACTIVE_ACTION){
                lines.add(Content.description("item.govnoshevanie2.nexus_ability.short_value",shortName(action),number(params.power())));
                if(lines.size()<capacity)lines.add(Content.description(NexusActiveActionCatalog.find(action.registryId()).descriptionKey()));
                shown++;continue;
            }
            boolean timed=switch(action.kind()){case MOB_EFFECT,ATTRIBUTE,ATTR_ADD,ATTR_MULTIPLY_TOTAL,FIRE,FREEZE,SLOW_FALL,SHIELD,TOTEM,GLOW,BLIND,WEAKEN,SPEED,ABSORPTION,LOVE,RAIN,THUNDER->true;default->false;};
            boolean plain=switch(action.kind()){case CLEAR_EFFECT,CLEAR_ALL_EFFECTS,EXTINGUISH,REMOVE_FIRE_RESISTANCE,STOP_MOTION,INVERT_MOTION,DISMOUNT,MOUNT,LEASH,UNLEASH,SHEAR,CROP_REPLANT,FERTILIZE,TRANSMUTE_BLOCK,BREAK_BLOCK,PLACE_BLOCK,GROW,HARVEST,DRAIN_LIQUID,FILL_LIQUID,WEBBREAK,THAW,FROSTPATH->true;default->false;};
            boolean count=action.kind()==Kind.ENTITY||action.kind()==Kind.ITEM||action.kind()==Kind.FANGS||action.kind()==Kind.LIGHTNING||action.kind()==Kind.PARTICLES;
            if(plain)lines.add(Content.description("item.govnoshevanie2.nexus_ability.short_label",shortName(action)));
            else if(timed){
                boolean percent=action.kind()==Kind.ATTRIBUTE||action.kind()==Kind.ATTR_MULTIPLY_TOTAL||action.registryId().equals(Govnoshevanie2.id("artifact_bow_power"));
                lines.add(Content.description("item.govnoshevanie2.nexus_ability.short_effect",shortName(action),percent?"+"+number(params.power()*100)+"%":number(params.power()),number(params.duration()/20.0)));
            }
            else lines.add(Content.description("item.govnoshevanie2.nexus_ability.short_value",shortName(action),count?Integer.toString(params.count()):number(params.power())));
            if(!action.kind().block()&&!action.kind().point()){
                var target=effect.target();
                if(target.mode()==Target.SELF)lines.add(Content.description("item.govnoshevanie2.nexus_ability.short_owner"));
                else {
                    lines.add(Content.description("item.govnoshevanie2.nexus_ability.short_target",label("target",target.mode().name().toLowerCase(Locale.ROOT)),label("filter",target.filter().name().toLowerCase(Locale.ROOT))));
                    if(java.util.Set.of(Target.NEAREST,Target.ALL,Target.FARTHEST,Target.RANDOM).contains(target.mode()))
                        lines.add(Content.description("item.govnoshevanie2.nexus_ability.short_range",number(effect.position().range())));
                }
            }
            shown++;
        }
        if(shown<ability.effects().size())lines.add(Content.description("item.govnoshevanie2.nexus_ability.more",ability.effects().size()-shown));
        for(int i=0;i<Math.min(capacity,lines.size());i++)lore.add(lines.get(i));
        var replacement=new ItemLore(lore);if(!replacement.equals(stack.get(DataComponents.LORE)))stack.set(DataComponents.LORE,replacement);
    }
    private static net.minecraft.network.chat.Component shortName(ActionSpec action){
        var id=action.registryId();return switch(action.kind()){
            case ACTIVE_ACTION->net.minecraft.network.chat.Component.translatable(NexusActiveActionCatalog.find(id).nameKey());
            case MOB_EFFECT->BuiltInRegistries.MOB_EFFECT.get(id).map(h->h.value().getDisplayName()).orElseGet(()->label("effect","mob_effect"));
            case CLEAR_EFFECT->net.minecraft.network.chat.Component.translatable("item.govnoshevanie2.nexus_ability.short_clear",BuiltInRegistries.MOB_EFFECT.get(id).map(h->h.value().getDisplayName()).orElseGet(()->label("effect","clear_effect")));
            case ATTRIBUTE,ATTR_ADD,ATTR_MULTIPLY_TOTAL->BuiltInRegistries.ATTRIBUTE.get(id).<net.minecraft.network.chat.Component>map(h->net.minecraft.network.chat.Component.translatable(h.value().getDescriptionId())).orElseGet(()->label("effect","attribute"));
            case ENTITY,PROJECTILE->BuiltInRegistries.ENTITY_TYPE.get(id).<net.minecraft.network.chat.Component>map(h->h.value().getDescription()).orElseGet(()->label("effect",action.kind().name().toLowerCase(Locale.ROOT)));
            default->label("effect",action.kind().name().toLowerCase(Locale.ROOT));
        };
    }
    private static net.minecraft.network.chat.Component label(String part,String name){return net.minecraft.network.chat.Component.translatable("item.govnoshevanie2.nexus_ability."+part+"."+name);}
    private static String number(double value){return String.format(Locale.ROOT,"%.3g",value);}
    public static double attributeUtility(Identifier id,double amount){
        return Math.max(0,NexusAbilityMetrics.attribute(id,amount,net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
    }
    public static double utility(NexusAbility ability,ItemStack stack){
        return NexusAbilityMetrics.utility(ability,stack);
    }
}
