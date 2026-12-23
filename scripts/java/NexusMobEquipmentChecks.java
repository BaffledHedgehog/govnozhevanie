package dev.govnoshevanie2;

import java.util.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import static dev.govnoshevanie2.NexusAbility.*;

/** Registry-complete native gear/serialization audit, then actual mob item-program execution. */
public final class NexusMobEquipmentChecks {
    private NexusMobEquipmentChecks(){}
    public static void run(ServerLevel level,NexusProfile profile,Vec3 at,List<String> checks){
        stackLimits(level,profile,at,checks);
        contextualFallback(level,profile,at,checks);
        int nativeCount=0,customCount=0,generatedCount=0;
        for(var type:BuiltInRegistries.ENTITY_TYPE){
            var id=BuiltInRegistries.ENTITY_TYPE.getKey(type);
            if(!id.getNamespace().equals("minecraft")||!type.canSerialize())continue;
            var entity=type.create(level,EntitySpawnReason.COMMAND);
            if(!(entity instanceof Mob mob)){if(entity!=null)entity.discard();continue;}
            try{mob.setPos(at);audit(mob,profile,RandomSource.create(0x47454152L+id.hashCode()));nativeCount++;
                for(var slot:EquipmentSlot.values())if(!mob.getItemBySlot(slot).isEmpty())generatedCount++;
            }finally{NexusEntitySpawning.discardGraph(mob);}
        }
        for(var definition:MobSummons.catalog()){
            if(!NexusEntitySpawnRules.allowed(definition.id().toString()))continue;
            var data=new net.minecraft.nbt.CompoundTag();definition.prepare(level,data);
            var entity=EntityType.loadEntityRecursive(definition.type(level),data,level,EntitySpawnReason.COMMAND,EntityProcessor.NOP);
            if(!(entity instanceof Mob mob)){if(entity!=null)NexusEntitySpawning.discardGraph(entity);continue;}
            try{
                mob.setPos(at);Ronin.prepareTracking(mob);CrimsonWitherSkeleton.prepareTracking(mob);BedrockZombifiedPiglin.prepareTracking(mob);
                audit(mob,profile,RandomSource.create(0x43555354L+definition.id().hashCode()));customCount++;
            }finally{NexusEntitySpawning.discardGraph(mob);}
        }
        require(nativeCount>80&&customCount>8&&generatedCount>0,"all native/custom Mob equipment audit actually visited registered species and generated native gear");
        checks.add("Mob equipment registry audit: "+nativeCount+" native Mob species, "+customCount+" allowed custom aliases, "+generatedCount+" equipped stacks; reserved gear/allowed native slots/NBT survive");
        roles(level,profile,at,checks);programs(level,profile,at,checks);aiPolicy(level,checks);
    }
    private static void aiPolicy(ServerLevel level,List<String> checks){
        var bat=EntityTypes.BAT.create(level,EntitySpawnReason.COMMAND);
        try{
            for(int seed=0;seed<512;seed++){
                bat.setNoAi(false);bat.setPermanentlyInvulnerable(false);
                NexusMobGenerator.properties(bat,RandomSource.create(seed));
                require(!bat.isNoAi()&&!bat.isInvulnerable(),"generic property rolls cannot randomly disable AI or grant invulnerability, seed="+seed);
                bat.removeAllEffects();
            }
            bat.setNoAi(true);bat.setPermanentlyInvulnerable(true);NexusMobGenerator.properties(bat,RandomSource.create(8123));
            require(bat.isNoAi()&&bat.isInvulnerable(),"generic property generation must preserve explicit native/custom AI and invulnerability flags");
            checks.add("Mob property policy:512 native bat property rolls never introduce NoAI/Invulnerable, while explicit existing flags are preserved");
        }finally{bat.discard();}
    }

    private static void audit(Mob mob,NexusProfile profile,RandomSource random){
        var saved=new EnumMap<EquipmentSlot,ItemStack>(EquipmentSlot.class);
        for(var slot:EquipmentSlot.values())saved.put(slot,mob.getItemBySlot(slot).copy());
        NexusMobEquipment.generate(mob,profile,random,.7);
        for(var slot:EquipmentSlot.values()){
            var before=saved.get(slot);var stack=mob.getItemBySlot(slot);
            if(!before.isEmpty())require(ItemStack.isSameItemSameComponents(before,stack)&&before.getCount()==stack.getCount(),"reserved native/custom gear replaced for "+mob.getType()+" "+slot);
            else if(!stack.isEmpty()){
                require(stack.getCount()==1&&NexusMobEquipment.accepts(mob,slot,stack),"generated gear is not native-usable on "+mob.getType()+" "+slot);
                checkProgram(mob,stack);
                for(var enchantment:stack.getOrDefault(DataComponents.ENCHANTMENTS,net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY).keySet())
                    require(NexusEnchantmentDiscovery.allowed(enchantment.unwrapKey().orElseThrow().identifier(),profile.dimension().identifier()),"gear acquired foreign Nexus enchantment");
            }
        }
        var output=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,mob.level().registryAccess());mob.saveWithoutId(output);
        var restored=(Mob)mob.getType().create(mob.level(),EntitySpawnReason.LOAD);
        require(restored!=null,"native gear restore creation");
        try{
            restored.load(TagValueInput.create(ProblemReporter.DISCARDING,mob.level().registryAccess(),output.buildResult()));
            for(var slot:EquipmentSlot.values()){
                var before=mob.getItemBySlot(slot);var after=restored.getItemBySlot(slot);
                if(!ItemStack.isSameItemSameComponents(before,after)||before.getCount()!=after.getCount()){
                    var ops=mob.level().registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
                    var encoded=ItemStack.OPTIONAL_CODEC.encodeStart(ops,before).getOrThrow();
                    var decoded=ItemStack.OPTIONAL_CODEC.parse(ops,encoded).getOrThrow();
                    var changed=new LinkedHashMap<String,Object>();var keys=new LinkedHashSet<>(before.getComponents().keySet());keys.addAll(after.getComponents().keySet());
                    for(var key:keys)if(!Objects.equals(before.get(key),after.get(key)))changed.put(key.toString(),List.of(cut(before.get(key)),cut(after.get(key))));
                    throw new AssertionError("gear count/components/ability/enchant lost through native NBT "+mob.getType()+" "+slot
                            +" before="+before+" after="+after+" changes="+changed
                            +" item_codec_equal="+ItemStack.isSameItemSameComponents(before,decoded)+" item_nbt="+cut(encoded));
                }
            }
        }finally{NexusEntitySpawning.discardGraph(restored);}
    }
    private static void stackLimits(ServerLevel level,NexusProfile profile,Vec3 at,List<String> checks){
        var mob=EntityTypes.ARMADILLO.create(level,EntitySpawnReason.COMMAND);mob.setPos(at);
        var ops=level.registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
        try{
            var ordinary=Items.TOTEM_OF_UNDYING.getDefaultInstance();
            require(ordinary.getMaxStackSize()==64,"ordinary server totem default must remain64");
            var decoded=ItemStack.CODEC.parse(ops,ItemStack.CODEC.encodeStart(ops,ordinary).getOrThrow()).getOrThrow();
            require(ItemStack.isSameItemSameComponents(ordinary,decoded)&&decoded.getMaxStackSize()==64,"ordinary totem64 native codec regression");
            int plain=0,relic=0,namedPlain=0;var seeds=new SplittableRandom(0x544f54454d535441L);
            for(int seed=0;seed<48;seed++){
                var gear=NexusMobEquipment.create(mob,EquipmentSlot.MAINHAND,Items.TOTEM_OF_UNDYING,profile,RandomSource.create(seeds.nextLong()),.7);
                if(!NexusArtifacts.isArtifact(gear)&&namedPlain==0)gear.set(DataComponents.CUSTOM_NAME,
                        net.minecraft.network.chat.Component.translatable("item.govnoshevanie2.nexus_ability.name",gear.getHoverName()).withStyle(style->style.withItalic(false)));
                require(!gear.isEmpty()&&gear.getCount()==1&&gear.getMaxStackSize()==64,"nondurable generated totem keeps native64 limit while creation still yields exactly one item");
                decoded=ItemStack.CODEC.parse(ops,ItemStack.CODEC.encodeStart(ops,gear).getOrThrow()).getOrThrow();
                if(!ItemStack.isSameItemSameComponents(gear,decoded)||gear.getCount()!=decoded.getCount()){
                    var changed=new LinkedHashMap<String,Object>();var keys=new LinkedHashSet<>(gear.getComponents().keySet());keys.addAll(decoded.getComponents().keySet());
                    for(var key:keys)if(!Objects.equals(gear.get(key),decoded.get(key)))changed.put(key.toString(),List.of(cut(gear.get(key)),cut(decoded.get(key))));
                    throw new AssertionError("generated totem component patch survives native codec seed="+seed+" relic="+NexusArtifacts.isArtifact(gear)+" changes="+changed+" count="+gear.getCount()+"/"+decoded.getCount()+" patch="+cut(gear.getComponentsPatch())+"/"+cut(decoded.getComponentsPatch()));
                }
                require(ItemStack.isSameItemSameComponents(gear,ItemStackTemplate.fromStack(gear).create()),"generated totem limit survives native item-template projection");
                if(NexusArtifacts.isArtifact(gear))relic++;else{plain++;if(gear.has(DataComponents.CUSTOM_NAME))namedPlain++;}
            }
            require(plain>0&&relic>0&&namedPlain>0,"stack-limit regression exercised plain, named plain and actual relic totems");
            checks.add("Mob gear stack-limit regression: ordinary totem64, named component-generated nonrelic64 and relic64 all preserve exact native item-codec/template components; generated count remains one");
        }finally{mob.discard();}
    }
    private static String cut(Object value){String text=String.valueOf(value);return text.length()>3072?text.substring(0,3072)+" [truncated]":text;}

    private static void roles(ServerLevel level,NexusProfile profile,Vec3 at,List<String> checks){
        var zombie=EntityTypes.ZOMBIE.create(level,EntitySpawnReason.COMMAND);var skeleton=EntityTypes.SKELETON.create(level,EntitySpawnReason.COMMAND);
        var pillager=EntityTypes.PILLAGER.create(level,EntitySpawnReason.COMMAND);var drowned=EntityTypes.DROWNED.create(level,EntitySpawnReason.COMMAND);
        var horse=EntityTypes.HORSE.create(level,EntitySpawnReason.COMMAND);var wolf=EntityTypes.WOLF.create(level,EntitySpawnReason.COMMAND);
        var allay=EntityTypes.ALLAY.create(level,EntitySpawnReason.COMMAND);
        try{
            require(!NexusMobEquipment.accepts(zombie,EquipmentSlot.MAINHAND,Items.BOW.getDefaultInstance())&&!NexusMobEquipment.accepts(zombie,EquipmentSlot.MAINHAND,Items.CROSSBOW.getDefaultInstance()),"melee zombie cannot acquire an unusable bow/crossbow");
            require(NexusMobEquipment.accepts(skeleton,EquipmentSlot.MAINHAND,Items.BOW.getDefaultInstance())&&NexusMobEquipment.accepts(pillager,EquipmentSlot.MAINHAND,Items.CROSSBOW.getDefaultInstance())
                    &&NexusMobEquipment.accepts(drowned,EquipmentSlot.MAINHAND,Items.TRIDENT.getDefaultInstance()),"native bow/crossbow/trident AI retains its real weapon family");
            skeleton.setItemSlot(EquipmentSlot.MAINHAND,Items.BOW.getDefaultInstance());
            require(NexusMobEquipment.candidates(skeleton,EquipmentSlot.OFFHAND).containsAll(List.of(Items.ARROW,Items.TIPPED_ARROW,Items.SPECTRAL_ARROW)),"native supported held projectile predicate supplies every arrow variant");
            require(NexusMobEquipment.accepts(zombie,EquipmentSlot.OFFHAND,Items.TOTEM_OF_UNDYING.getDefaultInstance()),"native mob death-protection hand item omitted");
            horse.setTamed(true);horse.setAge(0);
            require(NexusMobEquipment.accepts(horse,EquipmentSlot.SADDLE,Items.SADDLE.getDefaultInstance())&&NexusMobEquipment.accepts(horse,EquipmentSlot.BODY,Items.DIAMOND_HORSE_ARMOR.getDefaultInstance()),"native tame adult horse saddle/body armor slots omitted");
            require(NexusMobEquipment.accepts(wolf,EquipmentSlot.BODY,Items.WOLF_ARMOR.getDefaultInstance())&&!NexusMobEquipment.accepts(horse,EquipmentSlot.BODY,Items.WOLF_ARMOR.getDefaultInstance()),"native allowedEntities body-armor restriction ignored");
            require(NexusMobEquipment.candidates(allay,EquipmentSlot.MAINHAND).containsAll(List.of(Items.COMPASS,Items.BOW,Items.DIRT)),"native allay item-collecting hand lost full registry item diversity");
            var armorCandidates=NexusMobEquipment.candidates(zombie,EquipmentSlot.CHEST);
            var meleeCandidates=NexusMobEquipment.candidates(zombie,EquipmentSlot.MAINHAND);
            for(var item:BuiltInRegistries.ITEM){var wearable=item.components().get(DataComponents.EQUIPPABLE);
                if(wearable!=null&&wearable.slot()==EquipmentSlot.CHEST&&wearable.canBeEquippedBy(zombie.typeHolder()))require(armorCandidates.contains(item),"registered armor missing from eligible gear pool: "+item);
                if(!(item instanceof ProjectileWeaponItem)&&item.components().getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS,net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY).modifiers().stream()
                        .anyMatch(entry->entry.attribute().equals(Attributes.ATTACK_DAMAGE)&&entry.slot().test(EquipmentSlot.MAINHAND)&&entry.modifier().amount()>0))
                    require(meleeCandidates.contains(item),"registered intrinsic melee weapon missing from gear pool: "+item);
            }
            int changed=0,enchanted=0,relics=0;var roleSeeds=new SplittableRandom(0x48454c4d45545331L);
            for(int seed=0;seed<48;seed++){
                var stack=NexusMobEquipment.create(zombie,EquipmentSlot.HEAD,Items.DIAMOND_HELMET,profile,RandomSource.create(roleSeeds.nextLong()),1);
                require(!stack.isEmpty()&&stack.getCount()==1,"generated gear stack creation failed");checkProgram(zombie,stack);
                if(!ItemStack.isSameItemSameComponents(stack,Items.DIAMOND_HELMET.getDefaultInstance()))changed++;
                if(!stack.getOrDefault(DataComponents.ENCHANTMENTS,net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY).isEmpty())enchanted++;
                if(NexusArtifacts.isArtifact(stack))relics++;
            }
            require(changed>24&&enchanted>0&&relics>0,"gear remained plain newItemStack instead of generating components, enchantments and usable relics");
            for(int seed=0;seed<16;seed++){
                var saddle=NexusMobEquipment.create(horse,EquipmentSlot.SADDLE,Items.SADDLE,profile,RandomSource.create(seed),1);
                for(var entry:saddle.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS,net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY).modifiers())
                    if(entry.modifier().id().getNamespace().equals(Govnoshevanie2.ID)&&entry.modifier().id().getPath().startsWith("artifact/"))require(entry.slot().test(EquipmentSlot.SADDLE),"generated saddle attribute incorrectly remained MAINHAND");
            }
            checks.add("Mob equipment roles: actual native ranged capability, all arrow ammunition, totems, horse/wolf armor+saddles and full registry/custom armor; 48 actual helmet rolls include components, enchants and mob-usable relics");
        }finally{for(var entity:List.of(zombie,skeleton,pillager,drowned,horse,wolf,allay))if(entity!=null)entity.discard();}
    }

    private static void programs(ServerLevel level,NexusProfile profile,Vec3 at,List<String> checks){
        var owner=EntityTypes.ZOMBIE.create(level,EntitySpawnReason.COMMAND);var target=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);
        owner.setPos(at);target.setPos(at.add(1,0,0));owner.setNoAi(true);
        var health=target.getAttribute(Attributes.MAX_HEALTH);health.addTransientModifier(new AttributeModifier(Govnoshevanie2.id("ability/probe/mob_gear_health"),10000,AttributeModifier.Operation.ADD_VALUE));target.setHealth(target.getMaxHealth());
        try{
            var unaffordable=Items.SHIELD.getDefaultInstance();unaffordable.set(Content.NEXUS_ABILITY,healing("tick_held"));
            require(!NexusArtifacts.calibrateGenerated(unaffordable,Items.SHIELD.getDefaultInstance(),level.getServer(),0)&&NexusArtifacts.appraisedQuality(unaffordable,level.getServer())>0,"strict zero-budget rejection must not pretend meaningful shield HEAL minimum is free");
            ItemStack gear=ItemStack.EMPTY;
            for(int seed=0;seed<32;seed++){
                var candidate=NexusMobEquipment.create(owner,EquipmentSlot.OFFHAND,Items.SHIELD,profile,RandomSource.create(8123L+seed*104729L),100);
                if(NexusArtifacts.isArtifact(candidate)&&candidate.has(Content.NEXUS_ABILITY)){gear=candidate;break;}
                require(candidate.getCount()==1&&ItemStack.isSameItemSameComponents(candidate,ItemStackTemplate.fromStack(Items.SHIELD.getDefaultInstance()).create()),"rejected shield candidate must remain exact ordinary native shield");
            }
            require(!gear.isEmpty()&&NexusArtifacts.isArtifact(gear)&&gear.has(Content.NEXUS_ABILITY),"adequately funded native shield generation must retain nonzero usable passive coverage");
            for(String event:List.of("tick_held","hit_entity","hurt")){
                gear.set(Content.NEXUS_ABILITY,healing(event));owner.setItemSlot(EquipmentSlot.OFFHAND,gear);owner.setHealth(5);owner.damageCooldownTime=0;
                if(event.equals("tick_held")){for(int tick=1;tick<=20;tick++){owner.tickCount=tick;owner.tick();}}
                else if(event.equals("hit_entity"))owner.doHurtTarget(level,target);
                else owner.hurtServer(level,level.damageSources().generic(),1);
                require(owner.getHealth()>5,"actual native Mob "+event+" did not dispatch an equipped item program");
            }
            gear.set(Content.NEXUS_ABILITY,healing("tick_held"));
            var output=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());owner.saveWithoutId(output);
            var restored=EntityTypes.ZOMBIE.create(level,EntitySpawnReason.LOAD);
            try{restored.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),output.buildResult()));restored.setPos(at);restored.setHealth(5);
                for(int tick=1;tick<=20;tick++){restored.tickCount=tick;restored.tick();}
                require(restored.getHealth()>5,"native NBT-restored mob gear program stopped executing");
            }finally{restored.discard();}
            checks.add("Equipped mob relic runtime: real LivingEntity.tick timer, actual native melee hit and hurtServer each execute held item heal; saved/loaded gear still executes without player-only hooks");
        }finally{owner.discard();target.discard();}
    }

    private static NexusAbility healing(String event){return new NexusAbility(event,Conditions.ALWAYS,List.of(new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,0),new TargetSpec(Target.SELF,Filter.LIVING),
            new ActionSpec(Kind.HEAL,Identifier.withDefaultNamespace("stone"),new Parameters(2,40,0,1)))),40);}
    private static void contextualFallback(ServerLevel level,NexusProfile profile,Vec3 at,List<String> checks){
        var rabbit=EntityTypes.RABBIT.create(level,EntitySpawnReason.COMMAND);require(rabbit!=null,"native contextual rabbit fixture");
        try{
            rabbit.setPos(at);var leggings=Items.COPPER_LEGGINGS.getDefaultInstance();
            var original=new NexusAbility("tick_powder_snow",new Conditions(.9402248286434697,0,1,0,Flag.ANY),healing("tick_held").effects(),31);
            require(!NexusAbilityMetrics.possible(original.effects().getFirst(),original.trigger(),leggings),"reported rabbit/copper leggings powder-snow heal must reproduce incompatible action");
            var repaired=NexusMobEquipment.prepareMobProgram(rabbit,leggings,EquipmentSlot.LEGS,original);
            require(repaired.trigger().equals("tick_equipped")&&repaired.cooldownTicks()==31&&repaired.conditions().equals(original.conditions()),"rejected contextual action must become an actual equipment timer without losing chance/cooldown");
            leggings.set(Content.NEXUS_ABILITY,repaired);checkProgram(rabbit,leggings);
            // The exact native registry audit stream also reaches the originally failing item.
            audit(rabbit,profile,RandomSource.create(0x47454152L+Identifier.withDefaultNamespace("rabbit").hashCode()));
            checks.add("Mob gear contextual regression: native rabbit copper leggings rejects powder-snow HEAL, replaces trigger with usable equipped timer preserving chance/cooldown; actual original audit stream has no impossible item effects");
        }finally{NexusEntitySpawning.discardGraph(rabbit);}
    }
    private static void checkProgram(Mob mob,ItemStack stack){var program=stack.get(Content.NEXUS_ABILITY);if(program==null)return;
        require(NexusAbilityTriggers.mobCandidates(mob).contains(program.trigger())&&NexusAbilityTriggers.compatible(program.trigger(),stack),"generated equipped artifact has player-only/impossible trigger "+program.trigger()+" on "+mob.getType());
        for(var effect:program.effects())require(NexusAbilityMetrics.possible(effect,program.trigger(),stack),
                "generated equipped item retained an impossible effect: mob="+mob.getType()+" item="+BuiltInRegistries.ITEM.getKey(stack.getItem())
                        +" trigger="+program.trigger()+" effect="+effect+" conditions="+program.conditions()+" cooldown="+program.cooldownTicks()
                        +" max_damage="+stack.get(DataComponents.MAX_DAMAGE)+" damage="+stack.get(DataComponents.DAMAGE)
                        +" count="+stack.getCount()+" relic="+NexusArtifacts.isArtifact(stack));
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
