package dev.govnoshevanie2;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** One-time repair of saved generated bonuses, using the original sampled budget when available. */
final class RelicBalanceMigration {
    static final int VERSION=1;
    static final double MINIMUM_QUALITY=1_000;
    private static final String MARKER="gv2_nexus_artifact";
    private RelicBalanceMigration() {}

    static boolean repair(ItemStack stack,MinecraftServer server) {
        if(server==null||!server.isSameThread()||!NexusArtifacts.isArtifact(stack))return false;
        var saved=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty(MARKER);
        if(saved.getIntOr("legacy_balance_version",0)>=VERSION)return false;
        if(saved.getBooleanOr("budget_within",false)){
            mark(stack);return true; // Already produced by the complete, tested creation budget.
        }
        if(NexusArtifacts.appraisedQuality(stack,server)<MINIMUM_QUALITY){
            mark(stack);return true; // User requested correcting only the largest existing outliers.
        }
        var source=stack.copy();
        var candidate=source.copy();
        // Keep a reversible native snapshot, excluding cargo and presentation. Nested cargo is
        // repaired independently by the existing bounded native container walk.
        var backup=source.copy();backup.remove(DataComponents.CONTAINER);backup.remove(DataComponents.BUNDLE_CONTENTS);
        backup.remove(DataComponents.CHARGED_PROJECTILES);backup.remove(DataComponents.LORE);
        var receipt=ItemStack.CODEC.encodeStart(server.registryAccess().createSerializationContext(NbtOps.INSTANCE),backup).getOrThrow();
        double desired=saved.getDoubleOr("sampled_budget",Double.NaN);
        if(!Double.isFinite(desired)||desired<0){
            // Older items have no recoverable roll. Use a stable fingerprint, never the player's
            // current dimension or a fresh random draw when a menu is opened.
            // Encoded tag hashes contain registry identifiers, not JVM-local component/holder identities.
            long seed=31L*source.getItem().toString().hashCode()+receipt.hashCode();
            int depth=Math.max(1,saved.getIntOr("quality_depth",1));
            var action=source.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty("gv2_nexus_item_action");
            var origin=NexusWorlds.itemProfile(server,net.minecraft.resources.Identifier.tryParse(action.getStringOr("program","")));
            if(origin!=null)depth=Math.max(depth,origin.qualityDepth());
            for(var type:java.util.List.of(DataComponents.ENCHANTMENTS,DataComponents.STORED_ENCHANTMENTS)){
                var enchants=source.get(type);if(enchants==null)continue;
                for(var holder:enchants.keySet()){
                    var profile=NexusWorlds.itemProfile(server,holder.unwrapKey().map(key->key.identifier()).orElse(null));
                    if(profile!=null)depth=Math.max(depth,profile.qualityDepth());
                }
            }
            desired=NexusArtifactQuality.sample(new java.util.SplittableRandom(seed),depth);
        }
        var intrinsic=NexusRelicBudget.intrinsic(source);
        var scaler=new NexusRelicBudget(candidate,intrinsic);
        double ceiling=Math.max(desired,NexusArtifacts.appraisedQuality(intrinsic,server));
        var calibrated=NexusRelicAppraisal.calibrate(candidate,ceiling,
                item->NexusArtifacts.appraisedQuality(item,server),scaler::apply);
        // Some historical catalogue enchantments are already excessive at level1. They cannot
        // be represented as a fractional native level. Retain vanilla enchants and the receipt;
        // remove only these generated enchantments when even the zero-strength floor cannot fit.
        if(NexusArtifacts.appraisedQuality(candidate,server)>ceiling+1e-6*Math.max(1,ceiling)){
            for(var type:java.util.List.of(DataComponents.ENCHANTMENTS,DataComponents.STORED_ENCHANTMENTS)){
                var existing=candidate.get(type);if(existing==null)continue;
                var kept=new net.minecraft.world.item.enchantment.ItemEnchantments.Mutable(existing);
                for(var holder:existing.keySet())if(NexusArtifacts.generated(holder.unwrapKey().map(key->key.identifier()).orElse(null)))kept.set(holder,0);
                candidate.set(type,kept.toImmutable());
            }
            var ability=candidate.get(Content.NEXUS_ABILITY);
            if(ability!=null&&!java.util.Objects.equals(ability,intrinsic.get(Content.NEXUS_ABILITY))){
                var condition=ability.conditions();
                NexusRelicAppraisal.calibrate(candidate,ceiling,item->NexusArtifacts.appraisedQuality(item,server),scale->{
                    var c=new NexusAbility.Conditions(condition.chance()*scale,condition.minHealth(),condition.maxHealth(),condition.minAmount(),condition.flag());
                    candidate.set(Content.NEXUS_ABILITY,new NexusAbility(ability.trigger(),c,ability.effects(),ability.cooldownTicks()));
                });
            }
        }
        if(NexusArtifacts.appraisedQuality(candidate,server)>ceiling+1e-6*Math.max(1,ceiling)){
            // Last resort for an indivisible historical action: retain the carrier, authored
            // components, cargo and count, with the original generated state in the receipt.
            ((dev.govnoshevanie2.mixin.ItemStackComponentsAccess)(Object)candidate).gv2$components()
                    .restorePatch(intrinsic.getComponentsPatch());
        }
        final double budget=desired;
        CustomData.update(DataComponents.CUSTOM_DATA,candidate,root->{
            var tag=root.getCompoundOrEmpty(MARKER).copy();
            tag.putInt("legacy_balance_version",VERSION);
            tag.put("balance_backup",receipt);
            tag.putDouble("sampled_budget",budget);
            tag.putDouble("legacy_balance_scale",calibrated.scale());
            tag.putDouble("legacy_balance_floor",calibrated.floorQuality());
            root.put(MARKER,tag);
        });
        NexusArtifacts.refreshMarked(candidate,server);
        ((dev.govnoshevanie2.mixin.ItemStackComponentsAccess)(Object)stack).gv2$components()
                .restorePatch(candidate.getComponentsPatch());
        return true;
    }

    static void mark(ItemStack stack){
        CustomData.update(DataComponents.CUSTOM_DATA,stack,root->{
            var tag=root.getCompoundOrEmpty(MARKER).copy();tag.putInt("legacy_balance_version",VERSION);root.put(MARKER,tag);
        });
    }
}
