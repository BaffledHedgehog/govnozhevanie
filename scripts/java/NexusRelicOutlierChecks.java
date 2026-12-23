package dev.govnoshevanie2;

import com.mojang.serialization.Lifecycle;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static dev.govnoshevanie2.NexusJson.*;

/** Real completed relics with a native enchantment floor far above their sampled budget. */
final class NexusRelicOutlierChecks {
    static void run(MinecraftServer server,List<String> checks){
        var sharpness=server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS);
        var value=encode(Enchantment.DIRECT_CODEC,sharpness.value(),server.registryAccess()).getAsJsonObject();
        value.add("supported_items",array("minecraft:diamond_sword"));value.addProperty("max_level",1);
        value.add("effects",object("minecraft:damage",array(object("effect",object("type","minecraft:add","value",60_000)))));
        var id=Govnoshevanie2.id("nexus/outlier_fixture/enchantment/native_floor");
        var definition=object("registry",Registries.ENCHANTMENT.identifier().toString(),"id",id.toString(),"value",value,"artifact_generator",4);
        // A native holder with direct supported items is sufficient. No global publication,
        // extra world, clock registration, loot-table recursion or gameplay entity is needed.
        var registry=new MappedRegistry<Enchantment>(Registries.ENCHANTMENT,Lifecycle.stable());
        var holder=registry.register(ResourceKey.create(Registries.ENCHANTMENT,id),decode(Enchantment.DIRECT_CODEC,value,server.registryAccess()),RegistrationInfo.BUILT_IN);
        NexusArtifacts.registerDefinitions(server,array(definition));
        int admitted=0,ordinary=0,created=0;double greatest=0;
        for(int i=0;i<10;i++){
            var raw=Items.DIAMOND_SWORD.getDefaultInstance();
            var enchants=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);enchants.set(holder,1);raw.set(DataComponents.ENCHANTMENTS,enchants.toImmutable());
            var template=raw.copy();var gates=new AtomicInteger();double admission=(i+.5)/10;
            var result=NexusArtifacts.rollLoot(raw,server,60,(i+.5)/16,0,70_000,()->{gates.incrementAndGet();return admission;});
            require(result==raw&&result.getCount()==1&&result.is(Items.DIAMOND_SWORD),"creation always retains one item of its actual carrier, including fallback");created++;
            require(gates.get()==1,"final native floor receives one admission chance despite rerolls");
            if(NexusArtifacts.isArtifact(result)){
                double quality=NexusArtifacts.storedQuality(result);greatest=Math.max(greatest,quality);
                require(quality>60_000&&NexusArtifacts.appraisedQuality(result,server)>60_000,"admitted native practical floor is not clamped to budget or threshold");
                require(result.get(DataComponents.ENCHANTMENTS).keySet().equals(template.get(DataComponents.ENCHANTMENTS).keySet()),"accepted native enchantment topology retained");
                var before=result.get(DataComponents.ENCHANTMENTS);var ability=result.get(Content.NEXUS_ABILITY);
                NexusArtifacts.refreshLegacy(result,server);
                require(result.get(DataComponents.ENCHANTMENTS).equals(before)&&java.util.Objects.equals(result.get(Content.NEXUS_ABILITY),ability)
                        &&NexusArtifacts.storedQuality(result)>60_000,"found outlier remains intact during ordinary item refresh");
                admitted++;
            }else{
                require(ItemStack.isSameItemSameComponents(result,Items.DIAMOND_SWORD.getDefaultInstance()),"all-OP exhaustion is the ordinary native carrier, without generated bonus remnants");
                require(result.get(Content.NEXUS_ABILITY)==null&&result.getOrDefault(DataComponents.ENCHANTMENTS,ItemEnchantments.EMPTY).isEmpty(),"fallback has no new ability/enchantment state");
                ordinary++;
            }
        }
        require(created==10&&admitted==1&&ordinary==9,"all-OP native source yields one unbounded relic and nine ordinary carriers, zero deleted items");
        var nativeSword=Items.DIAMOND_SWORD.getDefaultInstance();
        var removed=nativeSword.copy();
        var defaults=List.of(DataComponents.MAX_DAMAGE,DataComponents.ATTRIBUTE_MODIFIERS,DataComponents.ITEM_MODEL);
        for(var component:defaults){
            require(nativeSword.has(component),"native sword fixture lacks expected prototype component: "+component);
            removed.remove(component);require(!removed.has(component),"fixture did not remove prototype component: "+component);
        }
        var removedEnchants=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);removedEnchants.set(holder,1);
        removed.set(DataComponents.ENCHANTMENTS,removedEnchants.toImmutable());
        var restored=NexusArtifacts.rollLoot(removed,server,60,.412345,0,.6,()->.9);
        require(restored==removed&&restored.getCount()==1&&!NexusArtifacts.isArtifact(restored),"forced exhaustion retains one ordinary carrier with removed prototype fields");
        require(restored.getComponentsPatch().equals(nativeSword.getComponentsPatch()),"ordinary fallback must exactly restore native default patch, including removed durability/attributes/model tombstones");
        require(ItemStack.isSameItemSameComponents(restored,nativeSword),"restored fallback differs from its native carrier components");
        for(var component:defaults)require(java.util.Objects.equals(restored.get(component),nativeSword.get(component)),"fallback failed to restore removed native component: "+component);
        var ops=server.registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
        var rejected=Items.DIAMOND_SWORD.getDefaultInstance();
        var fixedEnchants=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);fixedEnchants.set(holder,1);rejected.set(DataComponents.ENCHANTMENTS,fixedEnchants.toImmutable());
        var invalidGate=new AtomicInteger();
        var lowBudget=NexusArtifacts.rollLoot(rejected,server,1,.273,0,.6,()->{invalidGate.incrementAndGet();return 0;});
        require(!NexusArtifacts.isArtifact(lowBudget)&&lowBudget.getCount()==1&&invalidGate.get()==0,"over-budget fixed generated floor is rejected even when OP admission would succeed");
        require(lowBudget.getComponentsPatch().equals(nativeSword.getComponentsPatch()),"over-budget generated floor falls back to one exact ordinary native carrier");
        var generatedBook=Items.ENCHANTED_BOOK.getDefaultInstance();generatedBook.set(DataComponents.STORED_ENCHANTMENTS,fixedEnchants.toImmutable());
        var plainBook=NexusArtifacts.rollLoot(generatedBook,server,1,.273,0,.6,()->0);
        require(plainBook.is(Items.BOOK)&&plainBook.getCount()==1&&!NexusArtifacts.isArtifact(plainBook),"exhausted generated-only enchanted book must become one ordinary book, never blank enchanted book");
        var authoredBook=Items.ENCHANTED_BOOK.getDefaultInstance();var authoredValues=new ItemEnchantments.Mutable(fixedEnchants.toImmutable());
        var mending=server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.MENDING);authoredValues.set(mending,1);authoredBook.set(DataComponents.STORED_ENCHANTMENTS,authoredValues.toImmutable());
        var keptBook=NexusArtifacts.rollLoot(authoredBook,server,1,.273,0,.6,()->0);
        require(keptBook==authoredBook&&keptBook.is(Items.ENCHANTED_BOOK)&&keptBook.getCount()==1&&!NexusArtifacts.isArtifact(keptBook),"authored vanilla enchantment keeps one ordinary enchanted-book carrier");
        require(keptBook.get(DataComponents.STORED_ENCHANTMENTS).size()==1&&keptBook.get(DataComponents.STORED_ENCHANTMENTS).getLevel(mending)==1,"ordinary enchanted-book fallback must preserve authored vanilla Mending and remove generated enchantments");
        checks.add("Strict exhaustion books: generated-only content becomes one ordinary BOOK instead of a blank enchanted book; vanilla Mending survives on one clean ENCHANTED_BOOK, without generated artifact state");
        for(int i=0;i<16;i++){
            var source=Items.SPYGLASS.getDefaultInstance();
            require(Integer.valueOf(64).equals(source.getComponentsPatch().get(net.minecraft.core.component.DataComponentMap.EMPTY,DataComponents.MAX_STACK_SIZE)),"spyglass fixture must start with explicit native wire stack-size override");
            var accepted=NexusArtifacts.rollLoot(source,server,1,(i+.5)/32,0,100,()->0);
            require(accepted==source&&NexusArtifacts.isArtifact(accepted)&&accepted.getCount()==1,"accepted spyglass creation preserves its original reference and one carrier");
            var copied=accepted.copy();
            var encoded=ItemStack.CODEC.encodeStart(ops,copied).getOrThrow();
            var decoded=ItemStack.CODEC.parse(ops,encoded).getOrThrow();
            require(accepted.getComponentsPatch().equals(decoded.getComponentsPatch()),"accepted spyglass exact patch differs after copy/native NBT, including redundant MAX_STACK_SIZE override");
            require(ItemStack.isSameItemSameComponents(accepted,decoded),"accepted spyglass native NBT changed effective components");
        }
        checks.add("Final-quality outliers: native fixed enchantment floor60000 at sufficient budget70000; one .1 admission per original drop; 1/10 admitted, 9/10 ordinary fallback, 10/10 original carriers retained; greatest admitted="+greatest+"; found-item refresh unchanged; fixed floor60000 at budget0.6 rejected before OP admission");
        checks.add("Ordinary fallback: forced all-OP exhaustion after explicit removal of MAX_DAMAGE, ATTRIBUTE_MODIFIERS and ITEM_MODEL restores the exact native default component patch and one carrier item");
        checks.add("Accepted relic patch replacement: 16 spyglass templates with explicit MAX_STACK_SIZE64 retain exact selected patches through copy/native NBT, without weakening component equality");
    }
    private static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
}
