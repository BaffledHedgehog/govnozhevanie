package dev.govnoshevanie2;

import java.util.*;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import static dev.govnoshevanie2.NexusAbility.*;

/** Registry-derived gear with native recipient, slot, weapon and acquisition checks. */
final class NexusMobEquipment {
    private static Map<EquipmentSlot,List<Item>> pools;
    private static Object enchantmentRegistry;
    private static int enchantmentCount;
    private static final Map<Identifier,List<Holder<Enchantment>>> ENCHANTMENTS=new HashMap<>();
    private NexusMobEquipment(){}

    static void generate(Mob mob,NexusProfile profile,RandomSource random,double quality){
        if(!(mob.level() instanceof ServerLevel))return;
        for(var slot:EquipmentSlot.values()){
            // Reserved variant weapons, cosmetic markers and native spawn gear remain intact.
            if(!mob.canUseSlot(slot)||!mob.getItemBySlot(slot).isEmpty()||random.nextDouble()>.38)continue;
            var candidates=candidates(mob,slot);if(candidates.isEmpty())continue;
            var stack=create(mob,slot,candidates.get(random.nextInt(candidates.size())),profile,random,quality);
            if(!stack.isEmpty()&&accepts(mob,slot,stack)){
                mob.setItemSlot(slot,stack);
                mob.setDropChance(slot,random.nextInt(8)==0?.25f:random.nextFloat()*.085f);
            }
        }
    }

    static List<Item> candidates(Mob mob,EquipmentSlot slot){
        if(!mob.canUseSlot(slot))return List.of();
        return pools().get(slot).stream().filter(item->accepts(mob,slot,item.getDefaultInstance())).toList();
    }

    static boolean accepts(Mob mob,EquipmentSlot slot,ItemStack stack){
        if(stack.isEmpty()||!mob.canUseSlot(slot))return false;
        var wearable=stack.get(DataComponents.EQUIPPABLE);
        if(wearable!=null&&wearable.slot()==slot)return mob.isEquippableInSlot(stack,slot);
        if(slot!=EquipmentSlot.MAINHAND&&slot!=EquipmentSlot.OFFHAND)return false;
        if(!mob.canHoldItem(stack))return false;
        // Native item-carrier AI is useful independently of attacking with that item.
        if(slot==EquipmentSlot.MAINHAND&&(mob instanceof net.minecraft.world.entity.animal.fox.Fox||mob instanceof net.minecraft.world.entity.animal.allay.Allay))return true;
        // Native death protection works from either hand on every living species.
        if(stack.has(DataComponents.DEATH_PROTECTION))return true;
        if(slot==EquipmentSlot.OFFHAND){
            if(stack.has(DataComponents.BLOCKS_ATTACKS))return true; // Always gets a mob-usable passive below.
            var main=mob.getMainHandItem().getItem();
            return main instanceof ProjectileWeaponItem weapon&&weapon.getSupportedHeldProjectiles().test(stack);
        }
        if(stack.getItem() instanceof ProjectileWeaponItem)return mob.canUseNonMeleeWeapon(stack);
        if(stack.getItem() instanceof TridentItem){
            var preferred=mob.getPreferredWeaponType();
            return mob.canUseNonMeleeWeapon(stack)||mob instanceof RangedAttackMob&&preferred!=null&&stack.is(preferred)
                    ||mob.getAttribute(Attributes.ATTACK_DAMAGE)!=null&&meleeModifiers(stack);
        }
        if(mob instanceof net.minecraft.world.entity.animal.panda.Panda panda&&panda.isFood(stack))return true;
        return mob.getAttribute(Attributes.ATTACK_DAMAGE)!=null&&(stack.has(DataComponents.WEAPON)||stack.has(DataComponents.TOOL)||meleeModifiers(stack));
    }
    private static boolean meleeModifiers(ItemStack stack){return stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS,ItemAttributeModifiers.EMPTY).modifiers().stream()
            .anyMatch(entry->entry.attribute().equals(Attributes.ATTACK_DAMAGE)&&entry.slot().test(EquipmentSlot.MAINHAND)&&entry.modifier().amount()>0);}

    private static Map<EquipmentSlot,List<Item>> pools(){
        if(pools!=null)return pools;
        var result=new EnumMap<EquipmentSlot,List<Item>>(EquipmentSlot.class);
        for(var slot:EquipmentSlot.values())result.put(slot,new ArrayList<>());
        for(var item:BuiltInRegistries.ITEM){
            if(item==Items.AIR)continue;
            var wearable=item.components().get(DataComponents.EQUIPPABLE);
            if(wearable!=null)result.get(wearable.slot()).add(item);
            // Hand capability is species-dependent; retain the complete registry for native carriers.
            result.get(EquipmentSlot.MAINHAND).add(item);result.get(EquipmentSlot.OFFHAND).add(item);
        }
        result.replaceAll((slot,items)->List.copyOf(new LinkedHashSet<>(items)));
        pools=Map.copyOf(result);return pools;
    }

    static ItemStack create(Mob mob,EquipmentSlot slot,Item item,NexusProfile profile,RandomSource random,double quality){
        var stack=item.getDefaultInstance();
        if(!(mob.level() instanceof ServerLevel level)||!accepts(mob,slot,stack))return ItemStack.EMPTY;
        boolean relic=stack.has(DataComponents.BLOCKS_ATTACKS)||random.nextInt(4)==0;
        if(relic){
            stack.set(Content.NEXUS_ABILITY,mobProgram(mob,stack,slot,profile,random,quality/3));
            enchant(stack,level,profile,random);
            stack=NexusArtifacts.rollLoot(stack,level.getServer(),profile.qualityDepth(),random.nextDouble(),0,quality);
        }else{
            var original=stack.copy();
            if(random.nextBoolean())NexusItemComponentGenerator.apply(stack,random,profile.qualityDepth(),quality/3);
            enchant(stack,level,profile,random);
            if(!NexusArtifacts.calibrateGenerated(stack,original,level.getServer(),quality))stack=original;
        }
        // The general item generator targets player armor/hand slots. Remap its
        // added entries for body armor, saddles and offhand ammunition, preserving native entries.
        var modifiers=stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if(modifiers!=null){var entries=new ArrayList<ItemAttributeModifiers.Entry>();
            for(var entry:modifiers.modifiers()){
                var id=entry.modifier().id();
                if(id.getNamespace().equals(Govnoshevanie2.ID)&&id.getPath().startsWith("artifact/")&&mob.getAttribute(entry.attribute())==null)continue;
                entries.add(id.getNamespace().equals(Govnoshevanie2.ID)&&id.getPath().startsWith("artifact/")
                        ?new ItemAttributeModifiers.Entry(entry.attribute(),entry.modifier(),EquipmentSlotGroup.bySlot(slot),entry.display()):entry);
            }
            stack.set(DataComponents.ATTRIBUTE_MODIFIERS,new ItemAttributeModifiers(entries));
        }
        // The component generator temporarily makes every construction singleton.
        // Non-relic durable gear needs that limit; ordinary non-durable gear keeps
        // its native limit (including the server's 64-stack defaults) across NBT/wire.
        if(!relic&&!stack.has(DataComponents.MAX_DAMAGE))stack.set(DataComponents.MAX_STACK_SIZE,item.getDefaultInstance().getMaxStackSize());
        stack.setCount(1);if(relic)NexusArtifacts.refreshLegacy(stack,level.getServer());
        // Native item templates make server stack overrides explicit. Keep the
        // same patch before and after a save, so ordinary gear still stacks.
        if(!relic&&!stack.has(DataComponents.MAX_DAMAGE))stack=ItemStackTemplate.fromStack(stack).create();
        return stack;
    }

    private static NexusAbility mobProgram(Mob mob,ItemStack stack,EquipmentSlot slot,NexusProfile profile,RandomSource random,double quality){
        var ability=NexusItemAbilityGenerator.generateForMob(mob,random,profile.qualityDepth(),quality);
        return prepareMobProgram(mob,stack,slot,ability);
    }
    static NexusAbility prepareMobProgram(Mob mob,ItemStack stack,EquipmentSlot slot,NexusAbility ability){
        var events=NexusAbilityTriggers.mobCandidates(mob).stream().filter(event->NexusAbilityTriggers.compatible(event,stack)).toList();
        String fallback=slot==EquipmentSlot.MAINHAND||slot==EquipmentSlot.OFFHAND?"tick_held":"tick_equipped";
        String event=events.contains(ability.trigger())?ability.trigger():events.contains(fallback)?fallback:events.getFirst();
        String chosen=event;
        var effects=ability.effects().stream().filter(effect->NexusAbilityMetrics.possible(effect,chosen,stack)).toList();
        if(effects.isEmpty()){
            var heal=new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,0),new TargetSpec(Target.SELF,Filter.LIVING),
                    new ActionSpec(Kind.HEAL,Identifier.withDefaultNamespace("stone"),new Parameters(1,40,0,1)));
            // A contextual event such as powder snow only permits its own actions.
            // Move the replacement to a real equipment timer before inserting a heal.
            event=events.contains(fallback)&&NexusAbilityMetrics.possible(heal,fallback,stack)?fallback:
                    events.stream().filter(candidate->NexusAbilityMetrics.possible(heal,candidate,stack)).findFirst().orElseThrow();
            effects=List.of(heal);
        }
        return NexusAbilityMetrics.prepare(new NexusAbility(event,ability.conditions(),effects,ability.cooldownTicks()),stack,false);
    }

    static List<Holder<Enchantment>> enchantments(ServerLevel level,NexusProfile profile){
        var registry=level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        if(enchantmentRegistry!=registry||enchantmentCount!=registry.size()){
            enchantmentRegistry=registry;enchantmentCount=registry.size();ENCHANTMENTS.clear();
        }
        return ENCHANTMENTS.computeIfAbsent(profile.dimension().identifier(),dimension->
                NexusEnchantmentDiscovery.inDimension(dimension,level.registryAccess(),()->
                        NexusEnchantmentDiscovery.filter(registry.listElements().map(holder->(Holder<Enchantment>)holder)).toList()));
    }
    private static void enchant(ItemStack stack,ServerLevel level,NexusProfile profile,RandomSource random){
        if(random.nextInt(3)==0)return;
        var available=enchantments(level,profile).stream().filter(holder->holder.value().isSupportedItem(stack)).toList();
        if(available.isEmpty())return;
        var mutable=new ItemEnchantments.Mutable(stack.getOrDefault(DataComponents.ENCHANTMENTS,ItemEnchantments.EMPTY));
        int rolls=1+random.nextInt(3);
        for(int i=0;i<rolls;i++){
            var enchantment=available.get(random.nextInt(available.size()));
            if(mutable.keySet().stream().anyMatch(old->!old.equals(enchantment)&&!Enchantment.areCompatible(old,enchantment)))continue;
            mutable.set(enchantment,NexusLootEnchantmentLevels.sample(random::nextDouble,enchantment.value().getMaxLevel()));
        }
        stack.set(DataComponents.ENCHANTMENTS,mutable.toImmutable());
    }
}
