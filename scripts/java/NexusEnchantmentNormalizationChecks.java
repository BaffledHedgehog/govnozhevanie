package dev.govnoshevanie2;

import com.google.gson.*;
import java.util.*;
import net.minecraft.network.chat.contents.TranslatableContents;
import static dev.govnoshevanie2.NexusAbility.*;

/** Counterexamples for ordered composition and condition-preserving tooltip normalization. */
final class NexusEnchantmentNormalizationChecks {
    static void run(List<String> checks){
        var add=op("add","value",1);var mul=op("multiply","factor",1.05);
        var exponential=NexusJson.object("type","minecraft:exponential","base",2,"exponent",3);
        var nativeExponential=new net.minecraft.world.item.enchantment.effects.ScaleExponentially(
                new net.minecraft.world.item.enchantment.LevelBasedValue.Constant(2),new net.minecraft.world.item.enchantment.LevelBasedValue.Constant(3));
        near(NexusEnchantmentNormalization.affine(exponential,1).apply(5),nativeExponential.process(1,net.minecraft.util.RandomSource.create(1),5));
        var values=NexusJson.array(entry(add),entry(mul),entry(add));var before=values.deepCopy();
        var normalized=NexusEnchantmentNormalization.project("trident_return_acceleration",values,1).getAsJsonArray();
        require(normalized.size()==1&&values.equals(before),"published operations must remain unchanged");
        var affine=normalized.get(0).getAsJsonObject().getAsJsonObject("effect");
        require(affine.get("type").getAsString().equals("govnoshevanie2:affine_lore"),"mixed operation must be one affine row");
        near(affine.get("factor").getAsDouble(),1.05);near(affine.get("offset").getAsDouble(),2.05);
        for(double input:new double[]{0,1,7,100})near(input*affine.get("factor").getAsDouble()+affine.get("offset").getAsDouble(),(input+1)*1.05+1);
        var def=NexusJson.object("effects",NexusJson.object("minecraft:trident_return_acceleration",values));
        var rows=NexusEnchantmentLore.describe(def,1,id->null);
        require(rows.size()==2&&NexusRelicLore.key(rows.getFirst()).equals(NexusRelicLore.PREFIX+"enchantment_passive")
                &&rows.get(1).getContents() instanceof TranslatableContents tr&&tr.getKey().equals(NexusEnchantmentLore.PREFIX+"affine"),"one mixed-stat description under a passive heading");
        var conditional=entry(mul);conditional.add("requirements",NexusJson.object("type","minecraft:random_chance","chance",.5));
        var interleaved=NexusJson.array(entry(add),conditional,entry(add));
        require(NexusEnchantmentNormalization.project("trident_return_acceleration",interleaved,1).getAsJsonArray().size()==3,"do not move operations across conditions");
        require(NexusEnchantmentNormalization.project("damage",NexusJson.array(conditional,conditional.deepCopy()),1).getAsJsonArray().size()==2,"identical requirements still roll independently");
        var targets=entry(mul);targets.addProperty("affected","victim");
        require(NexusEnchantmentNormalization.project("damage",NexusJson.array(entry(add),targets),1).getAsJsonArray().size()==2,"do not merge different targets");
        var set=NexusEnchantmentNormalization.project("damage",NexusJson.array(entry(add),entry(op("set","value",4)),entry(op("multiply","factor",2))),1).getAsJsonArray().get(0).getAsJsonObject().getAsJsonObject("effect");
        require(set.get("type").getAsString().equals("minecraft:set"),"SET must discard previous dependency");near(set.get("value").getAsDouble(),8);
        var random=NexusJson.array(entry(op("remove_binomial","chance",.5)),entry(op("remove_binomial","chance",.5)));
        require(NexusEnchantmentNormalization.project("ammo_use",random,1).equals(random),"independent random rolls must remain distinct");
        var attributes=NexusJson.array(attribute("a",2,"add_value"),attribute("b",3,"add_value"),attribute("c",.1,"add_multiplied_total"),attribute("d",.2,"add_multiplied_total"));
        var original=attributes.deepCopy();var projected=NexusEnchantmentNormalization.attributes(attributes,1);
        require(projected.size()==1&&attributes.equals(original),"passive same-attribute entries merge only in projection");
        var parts=projected.get(0).getAsJsonObject();near(parts.get("gv2_add").getAsDouble(),5);near(parts.get("gv2_total").getAsDouble(),.32);
        var attributeRows=NexusEnchantmentLore.describe(NexusJson.object("effects",NexusJson.object("minecraft:attributes",attributes)),1,id->null);
        require(attributeRows.size()==2&&!attributeRows.get(1).toString().contains("attribute.part.base"),"mixed attribute row omits absent zero operation");
        var eventFirst=NexusJson.object("effects",NexusJson.object("minecraft:post_attack",NexusJson.array(entry(NexusJson.object("type","minecraft:damage_entity","damage_type","minecraft:thorns","min_damage",.5,"max_damage",.5))),"minecraft:attributes",attributes));
        var eventBefore=eventFirst.deepCopy();
        var grouped=NexusRelicLore.enchantmentRows(NexusEnchantmentLore.describe(eventFirst,1,id->null));
        require(NexusRelicLore.key(grouped.get(0)).equals(NexusRelicLore.PREFIX+"enchantment_passive")
                &&NexusRelicLore.key(grouped.get(2)).equals(NexusEnchantmentLore.PREFIX+"event")
                &&NexusRelicLore.key(grouped.get(3)).equals(NexusEnchantmentLore.PREFIX+"damage.compact")
                &&eventFirst.equals(eventBefore),"passive attack attributes cannot appear under post-attack event headings");
        var repeatedId=NexusEnchantmentNormalization.attributes(NexusJson.array(attribute("a",2,"add_value"),attribute("a",7,"add_value")),1);
        near(repeatedId.get(0).getAsJsonObject().get("amount").getAsDouble(),7);
        var nativeAttributes=new net.minecraft.world.entity.ai.attributes.AttributeMap(net.minecraft.world.entity.ai.attributes.DefaultAttributes.getSupplier(net.minecraft.world.entity.EntityTypes.PLAYER));
        var mods=com.google.common.collect.LinkedHashMultimap.<net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute>,net.minecraft.world.entity.ai.attributes.AttributeModifier>create();
        var modifier=net.minecraft.resources.Identifier.parse("govnoshevanie2:test/duplicate");
        mods.put(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE,new net.minecraft.world.entity.ai.attributes.AttributeModifier(modifier,2,net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
        mods.put(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE,new net.minecraft.world.entity.ai.attributes.AttributeModifier(modifier,7,net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
        nativeAttributes.addTransientAttributeModifiers(mods);
        near(nativeAttributes.getInstance(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE).getModifier(modifier).amount(),7);
        var p=new PositionSpec(Position.SELF_FEET,0,0,0,0);var target=new TargetSpec(Target.SELF,Filter.LIVING);
        var first=new Effect(p,target,new ActionSpec(Kind.HEAL,net.minecraft.resources.Identifier.withDefaultNamespace("stone"),new Parameters(2,20,1,1)));
        var second=new Effect(p,target,new ActionSpec(Kind.HEAL,net.minecraft.resources.Identifier.withDefaultNamespace("stone"),new Parameters(4,40,2,2)));
        var other=new Effect(p,new TargetSpec(Target.DIRECT,Filter.LIVING),second.action());
        require(NexusItemAbilityGenerator.uniqueGenerated(List.of(first,second,other)).equals(List.of(first,other)),"new numeric-only action repeats removed without losing distinct targets");
        var disguised=new Effect(new PositionSpec(Position.ABOVE,2,3,4,99),target,new ActionSpec(Kind.HEAL,net.minecraft.resources.Identifier.withDefaultNamespace("dirt"),second.action().parameters()));
        require(NexusItemAbilityGenerator.uniqueGenerated(List.of(first,disguised)).equals(List.of(first)),"unused self position/range/registry must not disguise an identical heal");
        var randomSource=new java.util.Random(512975);
        for(int i=0;i<10000;i++){
            var a=new net.minecraft.world.item.enchantment.effects.AddValue(new net.minecraft.world.item.enchantment.LevelBasedValue.Constant(randomSource.nextInt(8)));
            float factor=1+randomSource.nextInt(8)/8f;
            var b=new net.minecraft.world.item.enchantment.effects.MultiplyValue(new net.minecraft.world.item.enchantment.LevelBasedValue.Constant(factor));
            var c=new net.minecraft.world.item.enchantment.effects.SetValue(new net.minecraft.world.item.enchantment.LevelBasedValue.Constant(randomSource.nextInt(8)));
            var ops=i%2==0?NexusJson.array(op("add","value",a.value().calculate(1)),op("multiply","factor",factor)):NexusJson.array(op("set","value",c.value().calculate(1)),op("multiply","factor",factor));
            float input=randomSource.nextInt(64);var rng=net.minecraft.util.RandomSource.create(i);
            float expected=b.process(1,rng,i%2==0?a.process(1,rng,input):c.process(1,rng,input));
            near(NexusEnchantmentNormalization.affine(ops,1).apply(input),expected);
        }
        checks.add("semantic enchant normalization: ordered affine, SET, condition/target boundaries, published preservation and fresh action identities");
    }
    private static JsonObject op(String type,String key,double n){return NexusJson.object("type","minecraft:"+type,key,n);}
    private static JsonObject attribute(String id,double amount,String operation){return NexusJson.object("id","govnoshevanie2:test/"+id,"attribute","minecraft:attack_damage","amount",amount,"operation",operation);}
    private static JsonObject entry(JsonObject effect){return NexusJson.object("effect",effect);}
    private static void near(double a,double b){require(Math.abs(a-b)<1e-8,"composition mismatch "+a+" != "+b);}
    private static void require(boolean good,String message){if(!good)throw new AssertionError(message);}
}
