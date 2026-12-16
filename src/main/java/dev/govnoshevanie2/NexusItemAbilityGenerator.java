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
    private NexusItemAbilityGenerator() {}
    public static NexusAbility generate(ItemStack stack,RandomSource random,int depth,double quality){
        var names=NexusAbilityTriggers.candidates(stack);
        return generate(names.isEmpty()?"use_air":names.get(random.nextInt(names.size())),stack,random,quality,null);
    }
    public static NexusAbility generateForMob(Mob mob,RandomSource random,int depth,double quality){
        String[] events={"hit_entity","hurt","tick_equipped","death","jump","kill_entity"};
        return generate(events[random.nextInt(events.length)],ItemStack.EMPTY,random,quality,mob);
    }
    private static NexusAbility generate(String event,ItemStack stack,RandomSource r,double quality,Mob owner){
        boolean mob=owner!=null;
        double roll=r.nextDouble();int count=roll<.8?1:roll<.95?2:3+r.nextInt(8);
        var effects=new ArrayList<Effect>();
        double budget=NexusArtifactQuality.utilityFromQuality(Math.max(0,quality));
        for(int i=0;i<count;i++){
            Kind kind=Kind.values()[r.nextInt(Kind.values().length)];
            if(i==0&&kind.cosmetic())kind=Kind.HEAL;
            if(event.equals("death")&&kind==Kind.HEAL)kind=Kind.EXPLOSION;
            if(mob&&(kind==Kind.REPAIR||kind==Kind.DAMAGE_ITEM||kind==Kind.FOOD||kind==Kind.SATURATION||kind==Kind.EXHAUSTION||kind==Kind.XP))kind=Kind.ATTRIBUTE;
            if((kind==Kind.REPAIR||kind==Kind.DAMAGE_ITEM)&&!stack.isDamageableItem())kind=Kind.HEAL;
            Identifier id=registry(kind,r,owner);
            boolean hostile=switch(kind){case DAMAGE,MAGIC_DAMAGE,FIRE,FREEZE,PUSH,PULL,LAUNCH,BLIND,WEAKEN,VORTEX,SWAP->true;default->false;};
            if(kind==Kind.MOB_EFFECT)hostile=!BuiltInRegistries.MOB_EFFECT.getValue(id).isBeneficial();
            if(kind==Kind.CLEAR_EFFECT)hostile=BuiltInRegistries.MOB_EFFECT.getValue(id).isBeneficial();
            Position position=Position.values()[r.nextInt(Position.values().length)];
            Target target=kind.block()?Target.BLOCK:kind.point()?Target.POINT:hostile?(r.nextBoolean()?Target.DIRECT:Target.NEAREST):r.nextInt(4)==0?Target.ALL:Target.SELF;
            boolean directEvent=event.startsWith("attack_entity")||event.startsWith("hit_entity")||event.startsWith("kill_entity")||event.startsWith("hurt")||event.startsWith("use_entity")||event.equals("shield_block")||event.equals("projectile_hit_entity");
            if(target==Target.DIRECT&&!directEvent)target=Target.NEAREST;
            Filter filter=target==Target.DIRECT?Filter.LIVING:hostile?(mob?Filter.PLAYER:Filter.HOSTILE):Filter.LIVING;
            if(target==Target.DIRECT)position=Position.TARGET;
            if(target==Target.NEAREST||target==Target.ALL)position=Position.SELF_FEET;
            if(kind==Kind.PROJECTILE)position=Position.SELF_EYE;
            if(kind.block())position=r.nextBoolean()?Position.AIM:Position.BELOW;
            if(kind==Kind.TELEPORT||kind==Kind.BLINK)position=r.nextBoolean()?Position.RANDOM_RING:Position.AIM;
            double power=(.05+budget/count)*(r.nextDouble()*.8+.6);
            if(!Double.isFinite(power))power=Double.MAX_VALUE;
            if(kind==Kind.ATTRIBUTE)power*=.05;
            if(kind==Kind.XP||kind==Kind.FOOD||kind==Kind.AIR||kind==Kind.REPAIR||kind==Kind.DAMAGE_ITEM)power=Math.max(1,power);
            if(kind==Kind.MOB_EFFECT||kind==Kind.CLEAR_EFFECT)power=Math.min(255,Math.log1p(power));
            var params=new Parameters(power,20+r.nextInt(281),.5+r.nextDouble()*3.5,1+r.nextInt(3));
            effects.add(new Effect(new PositionSpec(position,r.nextBoolean()?0:r.nextDouble()*2-1,r.nextBoolean()?0:r.nextDouble()*2,r.nextBoolean()?0:r.nextDouble()*2-1,2+r.nextDouble()*10),new TargetSpec(target,filter),new ActionSpec(kind,id,params)));
        }
        Flag flag=r.nextInt(5)==0?Flag.values()[r.nextInt(Flag.values().length)]:Flag.ANY;if(mob&&flag==Flag.SNEAKING)flag=Flag.ANY;
        var conditions=new Conditions(.4+r.nextDouble()*.6,0,r.nextInt(5)==0?.25+r.nextDouble()*.75:1,0,flag);
        return new NexusAbility(event,conditions,effects,event.startsWith("tick")?40+r.nextInt(161):10+r.nextInt(91));
    }
    private static Identifier registry(Kind kind,RandomSource r,Mob owner){
        var fallback=Identifier.withDefaultNamespace("stone");
        return switch(kind){
            case MOB_EFFECT,CLEAR_EFFECT->{var list=BuiltInRegistries.MOB_EFFECT.keySet().stream().toList();yield list.get(r.nextInt(list.size()));}
            case ATTRIBUTE->{var list=BuiltInRegistries.ATTRIBUTE.listElements().filter(holder->owner!=null?owner.getAttribute(holder)!=null:net.minecraft.world.entity.ai.attributes.DefaultAttributes.getSupplier(net.minecraft.world.entity.EntityTypes.PLAYER).hasAttribute(holder)).map(holder->holder.key().identifier()).toList();yield list.get(r.nextInt(list.size()));}
            case PROJECTILE->{var list=BuiltInRegistries.ENTITY_TYPE.keySet().stream().filter(NexusProjectileSpawns::supports).toList();yield list.isEmpty()?Identifier.withDefaultNamespace("arrow"):list.get(r.nextInt(list.size()));}
            case ENTITY->{var list=new ArrayList<>(BuiltInRegistries.ENTITY_TYPE.keySet().stream().filter(id->id.getNamespace().equals("minecraft")&&NexusEntitySpawnRules.allowed(id.toString())&&BuiltInRegistries.ENTITY_TYPE.getValue(id).canSerialize()).toList());MobSummons.catalog().stream().map(MobSummons.Definition::id).filter(id->NexusEntitySpawnRules.allowed(id.toString())).forEach(list::add);yield list.isEmpty()?Identifier.withDefaultNamespace("item"):list.get(r.nextInt(list.size()));}
            case ITEM->{var list=BuiltInRegistries.ITEM.keySet().stream().filter(id->id.getNamespace().equals("minecraft")&&!id.getPath().equals("air")).toList();yield list.get(r.nextInt(list.size()));}
            case SOUND->{var list=BuiltInRegistries.SOUND_EVENT.keySet().stream().toList();yield list.get(r.nextInt(list.size()));}
            case PLACE_BLOCK->{var list=NexusPalette.solids();yield BuiltInRegistries.BLOCK.getKey(list.get(r.nextInt(list.size())).getBlock());}
            case FILL_LIQUID->Identifier.withDefaultNamespace(r.nextInt(4)==0?"lava":"water");
            default->fallback;
        };
    }
    public static NexusAbility apply(ItemStack stack,RandomSource random,int depth,double quality){
        var ability=generate(stack,random,depth,quality);stack.set(Content.NEXUS_ABILITY,ability);
        var lore=new ArrayList<>(stack.getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines());
        lore.removeIf(line->line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr&&(tr.getKey().equals("item.govnoshevanie2.nexus_ability.trigger")||tr.getKey().startsWith("item.govnoshevanie2.nexus_ability.effect.")));
        lore.add(Content.description("item.govnoshevanie2.nexus_ability.trigger",net.minecraft.network.chat.Component.translatable("item.govnoshevanie2.nexus_ability.event."+ability.trigger())));
        for(int i=0;i<Math.min(3,ability.effects().size());i++)lore.add(Content.description("item.govnoshevanie2.nexus_ability.effect."+ability.effects().get(i).action().kind().name().toLowerCase(Locale.ROOT)));
        stack.set(DataComponents.LORE,new ItemLore(lore));return ability;
    }
    public static double utility(NexusAbility ability,ItemStack stack){
        if(ability==null||!stack.isEmpty()&&!NexusAbilityTriggers.compatible(ability.trigger(),stack))return 0;
        double total=0;
        for(var effect:ability.effects()){
            var action=effect.action();var p=action.parameters();
            double value=switch(action.kind()){
                case SOUND,PARTICLES,LOOK,DAMAGE_ITEM,EXHAUSTION->0;
                case HEAL,DAMAGE,MAGIC_DAMAGE->p.power()/4;
                case ATTRIBUTE->p.power()*Math.min(20,p.duration()/20.0);
                case MOB_EFFECT,SLOW_FALL,SHIELD,TOTEM,GLOW,BLIND,WEAKEN,SPEED->(1+p.power())*p.duration()/200.0;
                case FIRE,FREEZE->p.duration()/100.0;
                case PUSH,PULL,LAUNCH,DASH,VORTEX->Math.min(4,p.power())/2;
                case EXPLOSION->Math.min(4,p.radius());
                case FOOD,SATURATION->Math.min(20,p.power())/8;
                case XP,REPAIR,AIR->Math.min(Integer.MAX_VALUE,p.power())/20;
                case TELEPORT,BLINK,SWAP->effect.position().range()/8;
                case PROJECTILE->Math.min(5,Math.max(1,p.power()))*Math.min(2,p.count());
                default->.25*Math.min(2,p.count());
            };
            total+=value*(effect.target().mode()==Target.ALL?2:1);
        }
        double result=total*ability.conditions().chance()*Math.min(1,20.0/ability.cooldownTicks());
        return Double.isFinite(result)?Math.max(0,result):Double.MAX_VALUE;
    }
}
