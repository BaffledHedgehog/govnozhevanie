package dev.govnoshevanie2;

import java.util.*;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.entity.ai.attributes.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Actual complete creation rolls: independent full appraisal, no cached/display-only score. */
final class NexusRelicBudgetChecks {
    private static final String MARKER="gv2_nexus_artifact",ACTION="gv2_nexus_item_action";
    static void run(MinecraftServer server,List<String> checks){
        pinned(server,checks);
        oldHolders(server,checks);
        componentFamilies(server,checks);
        var registry=server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        int total=0,accepted=0,fallback=0,enchanted=0,actions=0;
        var random=new SplittableRandom(0x4245444745543234L);
        for(int world:new int[]{9131,9132,9133}){
            String prefix=NexusProfile.create(world,1,world,0).key("").toString();
            var holders=registry.listElements().filter(h->h.key().identifier().toString().startsWith(prefix))
                    .filter(h->NexusArtifacts.generated(h.key().identifier()))
                    .filter(h->h.value().getSupportedItems().stream().anyMatch(i->!i.value().getDefaultInstance().isEmpty())).toList();
            require(!holders.isEmpty(),"mass fixture requires restored actual native catalogue "+prefix);
            var program=Identifier.parse(prefix+"program/budget_check_heal");
            var action=Identifier.parse(prefix+"item_action/budget_check_heal");
            NexusPrograms.install(server,program,new NexusEnchantmentEffect(List.of(new NexusEnchantmentEffect.Operation("heal",7.3643708054892505F,90)),1));
            NexusItemActions.restore(server,NexusJson.array(NexusItemActions.savedDefinition(action,program,NexusItemActions.Trigger.USE,292)));
            for(int depth:new int[]{1,11,15,37,60}){
                int marked=0,ordinary=0;double sum=0,max=0,sumBudget=0,maxFloor=0,maxIntrinsic=0;
                for(int i=0;i<160;i++){
                    var holder=holders.get(i%holders.size());ItemStack template;
                    if(i%4==0){template=holder.value().getSupportedItems().stream().filter(h->!h.value().getDefaultInstance().isEmpty()).findFirst().orElseThrow().value().getDefaultInstance();enchant(template,holder,DataComponents.ENCHANTMENTS);enchanted++;}
                    else if(i%4==1){template=Items.ENCHANTED_BOOK.getDefaultInstance();enchant(template,holder,DataComponents.STORED_ENCHANTMENTS);enchanted++;}
                    else if(i%4==2){template=action(action,program);actions++;}
                    else template=List.of(Items.DIAMOND_SWORD,Items.DIAMOND_PICKAXE,Items.TRIDENT,Items.COOKED_BEEF,Items.SPLASH_POTION,Items.DIAMOND_CHESTPLATE,Items.SHIELD,Items.OAK_LOG).get(i/4%8).getDefaultInstance();
                    var original=template.copy();var raw=template.copy();double unit=random.nextDouble();
                    double intrinsic=NexusArtifacts.appraisedQuality(NexusRelicBudget.intrinsic(original),server);
                    var rolled=NexusArtifacts.rollLoot(raw,server,depth,unit,0);
                    require(rolled.getCount()==1&&((rolled==raw&&rolled.is(original.getItem()))||original.is(Items.ENCHANTED_BOOK)&&rolled.is(Items.BOOK)&&!NexusArtifacts.isArtifact(rolled)),"mass creation retains one same carrier or ordinary book instead of empty enchanted book");
                    require(ItemStack.isSameItemSameComponents(template,original),"generation mutated its saved source template");
                    double actual=NexusArtifacts.appraisedQuality(rolled,server);
                    if(NexusArtifacts.isArtifact(rolled)){
                        var marker=rolled.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty(MARKER);
                        double budget=marker.getDoubleOr("sampled_budget",-1),savedIntrinsic=marker.getDoubleOr("budget_intrinsic_floor",-1);
                        require(marker.getBooleanOr("budget_within",false)&&budget>=0,"accepted candidate is missing strict-budget admission");
                        near(savedIntrinsic,intrinsic,"intrinsic floor is not the independent original carrier appraisal");
                        require(actual<=Math.max(budget,intrinsic)+1e-4*Math.max(1,Math.max(budget,intrinsic)),"actual complete candidate exceeded sampled/intrinsic budget: world="+world+" depth="+depth+" actual="+actual+" budget="+budget+" intrinsic="+intrinsic);
                        near(actual,NexusArtifacts.storedQuality(rolled),"stored quality differs from uncached complete practical appraisal");
                        sumBudget+=budget;maxFloor=Math.max(maxFloor,marker.getDoubleOr("appraisal_floor",0));maxIntrinsic=Math.max(maxIntrinsic,intrinsic);marked++;accepted++;
                    }else{require(ItemStack.isSameItemSameComponents(rolled,rolled.getItem().getDefaultInstance()),"exhausted candidate must be ordinary actual native carrier");ordinary++;fallback++;}
                    require(Double.isFinite(actual),"mass practical quality must be finite");sum+=actual;max=Math.max(max,actual);total++;
                }
                checks.add("Strict relic budget world="+world+" depth="+depth+" rolls160 marked="+marked+" ordinary="+ordinary+" actualMean="+(sum/160)+" actualMax="+max+" acceptedBudgetMean="+(marked==0?0:sumBudget/marked)+" intrinsicMax="+maxIntrinsic+" generatedMinimumMax="+maxFloor);
            }
        }
        require(total==2400&&accepted>0&&enchanted==1200&&actions==600,"mass fixture coverage incomplete");
        checks.add("Strict final practical budget: "+total+" complete native rolls, 3 persisted world catalogues x depths1/11/15/37/60, enchanted carriers="+enchanted+", legacy action carriers="+actions+", accepted="+accepted+", ordinary exhaustion="+fallback+"; every accepted actual score <= sampled budget or independently measured original native/authored floor");
    }
    private static void componentFamilies(MinecraftServer server,List<String> checks){
        var base=Items.DIAMOND_PICKAXE.getDefaultInstance();var source=base.copy();var tool=source.get(DataComponents.TOOL);
        source.set(DataComponents.TOOL,new Tool(tool.rules(),1_000_000,tool.damagePerBlock(),tool.canDestroyBlocksInCreative()));
        source.set(DataComponents.MAX_DAMAGE,Integer.MAX_VALUE);source.set(DataComponents.DAMAGE,0);
        require(NexusArtifacts.calibrateGenerated(source,base,server,3)&&NexusArtifacts.appraisedQuality(source,server)<=3.0001,"native mining speed and durability must share one final budget");
        require(source.getMaxDamage()>=base.getMaxDamage()&&source.get(DataComponents.TOOL).rules().equals(tool.rules()),"component calibration broke native durability or tool topology");
        base=Items.COOKED_BEEF.getDefaultInstance();source=base.copy();var food=source.get(DataComponents.FOOD);var consume=source.get(DataComponents.CONSUMABLE);
        source.set(DataComponents.FOOD,new net.minecraft.world.food.FoodProperties(100000,100000,food.canAlwaysEat()));
        source.set(DataComponents.CONSUMABLE,new Consumable(.001F,consume.animation(),consume.sound(),consume.hasConsumeParticles(),consume.onConsumeEffects()));
        require(NexusArtifacts.calibrateGenerated(source,base,server,.1)&&NexusArtifacts.appraisedQuality(source,server)<=.10001,"food and faster consumption must share strict budget");
        base=Items.DIAMOND_CHESTPLATE.getDefaultInstance();source=base.copy();var equip=source.get(DataComponents.EQUIPPABLE);
        source.set(DataComponents.EQUIPPABLE,new net.minecraft.world.item.equipment.Equippable(equip.slot(),equip.equipSound(),equip.assetId(),equip.cameraOverlay(),equip.allowedEntities(),equip.dispensable(),equip.swappable(),false,equip.equipOnInteract(),equip.canBeSheared(),equip.shearingSound()));
        require(NexusArtifacts.calibrateGenerated(source,base,server,.1)&&source.get(DataComponents.EQUIPPABLE).damageOnHurt(),"fixed native durability-immunity quantum must revert when budget cannot afford it");
        base=Items.POTION.getDefaultInstance();source=base.copy();var potion=base.get(DataComponents.POTION_CONTENTS);
        source.set(DataComponents.POTION_CONTENTS,new net.minecraft.world.item.alchemy.PotionContents(potion.potion(),potion.customColor(),List.of(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SPEED,1000000,10000)),potion.customName()));
        require(NexusArtifacts.calibrateGenerated(source,base,server,.1)&&NexusArtifacts.appraisedQuality(source,server)<=.10001,"generated potion amplifier/duration escaped strict budget");
        base=Items.STICK.getDefaultInstance();source=base.copy();
        source.set(DataComponents.ATTRIBUTE_MODIFIERS,new ItemAttributeModifiers(List.of(new ItemAttributeModifiers.Entry(Attributes.FALL_DAMAGE_MULTIPLIER,new AttributeModifier(Govnoshevanie2.id("artifact/negative_benefit"),-.99,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL),net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND))));
        require(NexusArtifacts.calibrateGenerated(source,base,server,.01)&&NexusArtifacts.appraisedQuality(source,server)<=.01001,"negative lower-is-better attribute bonus was mistaken for a curse and left unscaled");
        checks.add("Generated mutable component families: native TOOL mining speed+rules, max durability, food+saturation, consumption time, equippable damageOnHurt quantum, potion amplifier+duration, beneficial negative relative attributes all share final practical budget and preserve carrier constraints");
    }
    private static void oldHolders(MinecraftServer server,List<String> checks){
        var registry=server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        String prefix=NexusProfile.create(9132,1,9132,0).key("enchantment/").toString();
        var legacy=registry.listElements().filter(h->h.key().identifier().toString().startsWith(prefix)&&!h.key().identifier().toString().contains("/v4/")).findFirst().orElseThrow();
        var vanilla=registry.getOrThrow(Enchantments.MENDING);var book=Items.ENCHANTED_BOOK.getDefaultInstance();
        var values=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);values.set(legacy,1);values.set(vanilla,1);book.set(DataComponents.STORED_ENCHANTMENTS,values.toImmutable());
        var found=book.copy();boolean replaced=false;
        for(int i=0;i<16&&!replaced;i++){
            var fresh=NexusArtifacts.rollLoot(book.copy(),server,37,(i+.5)/32,0,1000,()->0);
            if(!NexusArtifacts.isArtifact(fresh))continue;
            var after=fresh.get(DataComponents.STORED_ENCHANTMENTS);
            require(after.getLevel(vanilla)==1,"new catalogue replacement stripped an authored vanilla enchantment");
            require(after.getLevel(legacy)==0,"supported legacy generated holder survived new creation despite available latest catalogue");
            replaced=after.keySet().stream().anyMatch(h->h.unwrapKey().orElseThrow().identifier().toString().startsWith(prefix+"v4/"));
        }
        require(replaced,"new native book creation did not acquire the latest compatible generated holder");
        require(ItemStack.isSameItemSameComponents(book,found)&&book.get(DataComponents.STORED_ENCHANTMENTS).getLevel(legacy)==1,"new generation replacement changed the existing saved holder/item");
        checks.add("New creation replaces even supported legacy generated holders with latest same-world compatible v4 catalogue; authored vanilla Mending and existing found book stay unchanged");
    }
    private static void pinned(MinecraftServer server,List<String> checks){
        var id=Govnoshevanie2.id("nexus/budget_pinned/program/reported_heal");var action=Govnoshevanie2.id("nexus/budget_pinned/item_action/reported_heal");
        NexusPrograms.install(server,id,new NexusEnchantmentEffect(List.of(new NexusEnchantmentEffect.Operation("heal",7.3643708054892505F,90)),1));
        NexusItemActions.restore(server,NexusJson.array(NexusItemActions.savedDefinition(action,id,NexusItemActions.Trigger.USE,292)));
        var combined=action(action,id);combined.set(DataComponents.USE_COOLDOWN,new UseCooldown(.49688977003097534F));
        CustomData.update(DataComponents.CUSTOM_DATA,combined,root->{var m=new CompoundTag();m.putBoolean("action_cooldown_from_item",true);root.put(MARKER,m);});
        var registry=server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var combinedHolder=registry.listElements().filter(h->h.key().identifier().toString().startsWith(NexusProfile.create(9131,1,9131,0).key("enchantment/").toString())).filter(h->{var bare=Items.ENCHANTED_BOOK.getDefaultInstance();enchant(bare,h,DataComponents.STORED_ENCHANTMENTS);return NexusArtifacts.appraisedQuality(bare,server)<10;}).findFirst().orElseThrow();
        combined=combined.transmuteCopy(Items.ENCHANTED_BOOK);enchant(combined,combinedHolder,DataComponents.STORED_ENCHANTMENTS);
        var enchOnly=Items.ENCHANTED_BOOK.getDefaultInstance();enchant(enchOnly,combinedHolder,DataComponents.STORED_ENCHANTMENTS);
        double combinedTarget=NexusArtifacts.appraisedQuality(enchOnly,server)+1;
        require(!combined.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty(MARKER).contains("action_scale"),"mixed legacy-action fixture must start with effective default scalar1");
        require(NexusArtifacts.appraisedQuality(combined,server)>combinedTarget&&NexusArtifacts.calibrateGenerated(combined,Items.ENCHANTED_BOOK.getDefaultInstance(),server,combinedTarget),"mixed native enchantment + implicit-scale legacy HEAL should calibrate, not falsely become irreducible");
        require(NexusArtifacts.appraisedQuality(combined,server)<=combinedTarget+1e-4,"mixed action/enchantment final budget exceeded");
        checks.add("Mixed legacy ACTION + native generated enchantment with implicit action_scale1 is fully scalable and retains both topologies instead of false floor rejection");
        var carrier=Items.AMETHYST_SHARD.getDefaultInstance();var source=action(action,id);source.set(DataComponents.USE_COOLDOWN,new UseCooldown(.49688977003097534F));
        CustomData.update(DataComponents.CUSTOM_DATA,source,tag->{var m=new CompoundTag();m.putDouble("action_scale",111258.92006257403);m.putBoolean("action_cooldown_from_item",true);tag.put(MARKER,m);});
        source.set(Content.NEXUS_ABILITY,new NexusAbility("swim_stop",new Conditions(.6059297,0,1,0,Flag.ANY),List.of(new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,1),new TargetSpec(Target.SELF,Filter.PLAYER),new ActionSpec(Kind.HEAL,Identifier.withDefaultNamespace("stone"),new Parameters(2,20,1,1)))),2));
        var found=source.copy();var savedFound=found.copy();double before=NexusArtifacts.appraisedQuality(source,server);require(before>1_000_000&&NexusItemActions.cooldownTicks(source,server)==9,"reported legacy HEAL/action_scale fixture must appraise actual native cadence");
        boolean fits=NexusArtifacts.calibrateGenerated(source,carrier,server,9.465568618095674);
        // A meaningful typed HEAL minimum can itself exceed this budget: rejection is valid,
        // but the legacy million-point action must be scaled instead of hidden in a display score.
        require(!fits||NexusArtifacts.appraisedQuality(source,server)<=9.46567,"reported HEAL calibration exceeded budget");
        require(ItemStack.isSameItemSameComponents(found,savedFound)&&NexusArtifacts.appraisedQuality(found,server)==before,"existing saved item changed during creation-only calibration");
        require(source.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty(ACTION).getStringOr("program","").equals(id.toString()),"legacy action topology was removed instead of calibrated");
        var stone=Items.STONE_HOE.getDefaultInstance();var raw=stone.copy();var nativeAttrs=stone.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS,ItemAttributeModifiers.EMPTY);
        var attrs=new ArrayList<>(nativeAttrs.modifiers());attrs.add(new ItemAttributeModifiers.Entry(Attributes.MINING_EFFICIENCY,new AttributeModifier(Govnoshevanie2.id("artifact/pinned_66412"),66412,AttributeModifier.Operation.ADD_VALUE),net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND));
        raw.set(DataComponents.ATTRIBUTE_MODIFIERS,new ItemAttributeModifiers(attrs));double attrBefore=NexusArtifacts.appraisedQuality(raw,server);
        require(attrBefore>1000&&NexusArtifacts.calibrateGenerated(raw,stone,server,10),"direct component +66412 must calibrate to ordinary budget");
        require(NexusArtifacts.appraisedQuality(raw,server)<=10.0001,"direct component bonus escaped final budget");
        require(raw.get(DataComponents.ATTRIBUTE_MODIFIERS).modifiers().containsAll(nativeAttrs.modifiers()),"native carrier damage/speed modifiers were scaled");
        var huge=stone.copy();huge.set(DataComponents.ATTRIBUTE_MODIFIERS,new ItemAttributeModifiers(attrs));require(NexusArtifacts.calibrateGenerated(huge,stone,server,1_000_000)&&NexusArtifacts.appraisedQuality(huge,server)>1000,"very large sampled budgets remain uncapped");
        checks.add("Pinned creation calibration: HEAL7.364370805 x action_scale111258.920 at native9ticks before="+before+", budget9.465568618 fits="+fits+"; direct artifact mining_efficiency+66412 before="+attrBefore+" -> "+NexusArtifacts.appraisedQuality(raw,server)+"; native authored damage/speed preserved, existing source unchanged and large budgets uncapped");
    }
    private static ItemStack action(Identifier action,Identifier program){var stack=Items.AMETHYST_SHARD.getDefaultInstance();CustomData.update(DataComponents.CUSTOM_DATA,stack,root->{var m=new CompoundTag();m.putString("id",action.toString());m.putString("program",program.toString());m.putString("trigger","use");root.put(ACTION,m);});return stack;}
    private static void enchant(ItemStack stack,Holder<Enchantment> holder,net.minecraft.core.component.DataComponentType<ItemEnchantments> type){var values=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);values.set(holder,1);stack.set(type,values.toImmutable());}
    private static void near(double a,double b,String reason){require(Math.abs(a-b)<=1e-6*Math.max(1,Math.max(a,b)),reason+": "+a+" != "+b);}
    private static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
}
