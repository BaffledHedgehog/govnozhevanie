package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import java.nio.file.*;
import java.util.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Real saved-component calibration and native nested-container persistence. */
public final class RelicBalanceMigrationProbe implements ModInitializer {
    private final List<String> checks=new ArrayList<>();
    private final Map<String,Object> metrics=new LinkedHashMap<>();
    @Override public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(server->{
        String error="";try{run(server);}catch(Throwable failure){error=failure.toString();failure.printStackTrace();}
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"metrics",metrics,"error",error)));}
        catch(Exception failure){throw new RuntimeException(failure);}
    });}
    private void run(MinecraftServer server){
        var hoe=hoe();var nativeAttrs=Items.STONE_HOE.getDefaultInstance().get(DataComponents.ATTRIBUTE_MODIFIERS).modifiers();
        double before=NexusArtifacts.appraisedQuality(hoe,server);
        check(before>1000,"reported +883.91 mining-speed carrier reproduces excessive practical quality");
        check(RelicBalanceMigration.repair(hoe,server),"legacy carrier migrates once");
        double after=NexusArtifacts.appraisedQuality(hoe,server);
        check(after<=8.659173,"actual bonuses fit the saved8.659172548 budget, not just the lore");
        check(hoe.getCount()==1&&hoe.is(Items.STONE_HOE)&&hoe.get(DataComponents.ATTRIBUTE_MODIFIERS).modifiers().containsAll(nativeAttrs),"carrier/count and authored melee modifiers survive");
        var marker=hoe.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty("gv2_nexus_artifact");
        var restored=ItemStack.CODEC.parse(server.registryAccess().createSerializationContext(NbtOps.INSTANCE),marker.get("balance_backup")).getOrThrow();
        check(NexusArtifacts.appraisedQuality(restored,server)==before,"embedded native backup restores the original generated components exactly");
        var once=hoe.copy();check(!RelicBalanceMigration.repair(hoe,server)&&ItemStack.isSameItemSameComponents(hoe,once),"repeated migration is byte-stable and cannot reroll/weaken again");
        metrics.put("reported_hoe",Map.of("before",before,"after",after,"saved_budget",8.659172548133668));

        var shard=Items.AMETHYST_SHARD.getDefaultInstance();
        shard.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",new Conditions(1,0,1,0,Flag.ANY),List.of(new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,12),new TargetSpec(Target.SELF,Filter.PLAYER),new ActionSpec(Kind.ABSORPTION,net.minecraft.resources.Identifier.withDefaultNamespace("stone"),new Parameters(3930,720000,1,1)))),20));
        mark(shard,11);double shieldBefore=NexusArtifacts.appraisedQuality(shard,server);RelicBalanceMigration.repair(shard,server);
        check(shieldBefore>1000&&NexusArtifacts.appraisedQuality(shard,server)<=11.00001,"3930 renewable absorption is weakened to its original budget");
        check(shard.get(Content.NEXUS_ABILITY).effects().getFirst().action().parameters().power()<3930,"real absorption power is reduced");
        var shield=Items.AMETHYST_SHARD.getDefaultInstance();
        shield.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",new Conditions(1,0,1,0,Flag.ANY),List.of(new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,12),new TargetSpec(Target.SELF,Filter.PLAYER),new ActionSpec(Kind.SHIELD,net.minecraft.resources.Identifier.withDefaultNamespace("stone"),new Parameters(30,720000,1,1)))),20));
        mark(shield,.1);RelicBalanceMigration.repair(shield,server);
        check(NexusArtifacts.appraisedQuality(shield,server)<=.100001,"indivisible resistance floor reduces proc availability rather than preserving excessive defense");
        var noBudget=hoe();CustomData.update(DataComponents.CUSTOM_DATA,noBudget,root->{var tag=root.getCompoundOrEmpty("gv2_nexus_artifact");tag.remove("sampled_budget");tag.putInt("quality_depth",60);});
        var serialized=noBudget.copy();
        var nativeOps=server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        serialized=ItemStack.CODEC.parse(nativeOps,ItemStack.CODEC.encodeStart(nativeOps,serialized).getOrThrow()).getOrThrow();
        RelicBalanceMigration.repair(noBudget,server);RelicBalanceMigration.repair(serialized,server);
        check(ItemStack.isSameItemSameComponents(noBudget,serialized),"pre-budget fallback uses a stable encoded fingerprint through native save/load");

        var box=Items.SHULKER_BOX.getDefaultInstance();var slots=new ArrayList<ItemStack>(Collections.nCopies(27,ItemStack.EMPTY));slots.set(19,hoe());
        var bundle=Items.BUNDLE.getDefaultInstance();bundle.set(DataComponents.BUNDLE_CONTENTS,new BundleContents(List.of(ItemStackTemplate.fromStack(hoe()))));slots.set(26,bundle);
        box.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(slots));
        var ops=server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var loaded=ItemStack.CODEC.parse(ops,ItemStack.CODEC.encodeStart(ops,box).getOrThrow()).getOrThrow();
        check(LegacyLootEnchantments.repair(loaded),"native loaded shulker and nested bundle use the shared migration walk");
        var migrated=loaded.get(DataComponents.CONTAINER).itemCopies().toList();
        check(migrated.size()==27&&migrated.get(18).isEmpty()&&migrated.get(19).is(Items.STONE_HOE)&&migrated.get(26).is(Items.BUNDLE),"container slot indices and unrelated empty slots are preserved");
        check(NexusArtifacts.appraisedQuality(migrated.get(19),server)<=8.659173&&NexusArtifacts.appraisedQuality(migrated.get(26).get(DataComponents.BUNDLE_CONTENTS).itemCopies().findFirst().orElseThrow(),server)<=8.659173,"both direct and nested relic bonuses are repaired");
        check(!LegacyLootEnchantments.repair(loaded),"second recursive pass makes no component changes");
        var ordinary=Items.DIAMOND_PICKAXE.getDefaultInstance();var copy=ordinary.copy();
        check(!LegacyLootEnchantments.repair(ordinary)&&ItemStack.isSameItemSameComponents(ordinary,copy),"ordinary unmarked player gear remains unchanged");
        var moderate=Items.STONE_HOE.getDefaultInstance();
        moderate.set(DataComponents.ATTRIBUTE_MODIFIERS,moderate.get(DataComponents.ATTRIBUTE_MODIFIERS).withModifierAdded(Attributes.BLOCK_BREAK_SPEED,new AttributeModifier(Govnoshevanie2.id("artifact/moderate"),5,AttributeModifier.Operation.ADD_VALUE),EquipmentSlotGroup.MAINHAND));
        mark(moderate,.01);var attrsBefore=moderate.get(DataComponents.ATTRIBUTE_MODIFIERS);double moderateBefore=NexusArtifacts.appraisedQuality(moderate,server);
        RelicBalanceMigration.repair(moderate,server);
        check(moderateBefore<1000&&moderate.get(DataComponents.ATTRIBUTE_MODIFIERS).equals(attrsBefore)&&NexusArtifacts.appraisedQuality(moderate,server)==moderateBefore,"moderate legacy relic is preserved even if an old sampled budget was lower");
        artifactMigration();
        savedBag(server);
    }
    private void savedBag(MinecraftServer server){
        String path=System.getProperty("gv2.savedArtifactBag");if(path==null)return;
        try{
            var root=net.minecraft.nbt.NbtIo.readCompressed(Path.of(path),net.minecraft.nbt.NbtAccounter.create(8*1024*1024));
            var ops=server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var storage=ArtifactBags.Storage.CODEC.parse(ops,root.getCompoundOrEmpty("data")).getOrThrow();
            var before=storage.items().stream().map(ItemStack::copy).toList();
            check(storage.refreshArtifacts(),"actual downloaded owner bag migrates using native saved-data codec");
            var values=new ArrayList<Map<String,Object>>();
            for(int i=0;i<before.size();i++){
                var previous=before.get(i);if(previous.isEmpty())continue;var item=storage.inventory.getItem(i);
                check(previous.getCount()==item.getCount()&&previous.getItem()==item.getItem()&&ArtifactItems.level(previous)==ArtifactItems.level(item),"actual bag preserves occupied slot/count/carrier and level: slot="+i);
                double old=ArtifactItems.original(previous),now=ArtifactItems.original(item);
                check(Math.abs(now-ArtifactItems.legacyOriginal(old))<1e-8,"actual bag value follows declared curve: slot="+i);
                values.add(Map.of("slot",i,"original_before",old,"original_after",now,"level",ArtifactItems.level(item),"bonuses_after",ArtifactItems.bonuses(item)));
            }
            var restored=ArtifactBags.Storage.CODEC.parse(ops,ArtifactBags.Storage.CODEC.encodeStart(ops,storage).getOrThrow()).getOrThrow();
            check(!restored.refreshArtifacts(),"actual migrated owner bag is stable after native serialization/reload");
            metrics.put("actual_owner_bag",values);
        }catch(Exception failure){throw new RuntimeException(failure);}
    }
    private void artifactMigration(){
        var records=new ArrayList<Map<String,Object>>();
        for(double original:new double[]{4,45.4485773237064,64,943.5192512675936,999999,1000000,5530809.652967363,850064639985.3052,1e100}){
            long seed=2381;
            var artifact=ArtifactItems.create(original,seed);
            CustomData.update(DataComponents.CUSTOM_DATA,artifact,root->{
                var data=root.getCompoundOrEmpty("gv2_passive_artifact").copy();data.remove("economy_version");
                data.putDouble("value",original*(1+19*.371));data.putDouble("invested",original*2);
                root.put("gv2_passive_artifact",data);
            });
            int level=ArtifactItems.level(artifact);double progress=ArtifactProgression.progress(original,ArtifactItems.value(artifact));
            var before=artifact.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty("gv2_passive_artifact");
            ArtifactItems.refresh(artifact);double corrected=ArtifactItems.original(artifact);
            check(ArtifactItems.isArtifact(artifact)&&ArtifactItems.level(artifact)==level&&Math.abs(ArtifactProgression.progress(corrected,ArtifactItems.value(artifact))-progress)<1e-12,"legacy artifact preserves level and fractional progress: original="+original);
            check(original<ArtifactItems.LEGACY_REBALANCE_THRESHOLD?corrected==original:corrected<original&&corrected>64,"values below one million stay intact; only largest legacy values compress without a fixed cap");
            var fresh=ArtifactItems.create(corrected,seed);
            var expected=fresh.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty("gv2_passive_artifact");
            var after=artifact.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty("gv2_passive_artifact");
            for(int i=0;i<5;i++){
                double wanted=expected.getDoubleOr("base_"+i,0),actual=after.getDoubleOr("base_"+i,0);
                check(after.getStringOr("stat_"+i,"").equals(before.getStringOr("stat_"+i,""))&&Math.abs(actual-wanted)<=1e-10*Math.max(1,wanted),"sealed stat choice/roll factor retained at corrected strength: stat="+i);
            }
            check(Math.abs(ArtifactItems.invested(artifact)/corrected-2)<1e-10,"raw consumed value retains its normalized investment ratio");
            if(original>=ArtifactItems.LEGACY_REBALANCE_THRESHOLD)check(after.getCompoundOrEmpty("economy_backup").equals(before),"legacy artifact receipt retains exact original fields");
            var once=artifact.copy();ArtifactItems.refresh(artifact);
            check(ItemStack.isSameItemSameComponents(artifact,once),"artifact migration is idempotent");
            records.add(Map.of("original_before",original,"original_after",corrected,"level",level,"progress",progress));
        }
        metrics.put("legacy_artifacts",records);
        var donor=ArtifactItems.create(1e9,456);CustomData.update(DataComponents.CUSTOM_DATA,donor,root->root.getCompoundOrEmpty("gv2_passive_artifact").remove("economy_version"));
        var target=ArtifactItems.create(10000,991);var merged=ArtifactItems.merge(target,donor);
        check(!merged.isEmpty()&&ArtifactItems.invested(merged)<11000,"anvil repairs stale donor value before crediting upgrades");
    }
    private static ItemStack hoe(){
        var stack=Items.STONE_HOE.getDefaultInstance();
        var attrs=stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS,attrs.withModifierAdded(Attributes.BLOCK_BREAK_SPEED,new AttributeModifier(Govnoshevanie2.id("artifact/reported_883"),883.91,AttributeModifier.Operation.ADD_VALUE),EquipmentSlotGroup.MAINHAND));
        stack.set(DataComponents.MAX_DAMAGE,3342346);
        var tool=stack.get(DataComponents.TOOL);stack.set(DataComponents.TOOL,new Tool(tool.rules(),20826.92578125F,tool.damagePerBlock(),tool.canDestroyBlocksInCreative()));
        mark(stack,8.659172548133668);return stack;
    }
    private static void mark(ItemStack stack,double budget){CustomData.update(DataComponents.CUSTOM_DATA,stack,root->{var tag=new net.minecraft.nbt.CompoundTag();tag.putInt("version",2);tag.putDouble("quality",1109);tag.putDouble("sampled_budget",budget);root.put("gv2_nexus_artifact",tag);});}
    private void check(boolean okay,String message){if(!okay)throw new AssertionError(message);checks.add(message);}
}
