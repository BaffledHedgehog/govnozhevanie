package dev.govnoshevanie2;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import java.util.*;

/** Crafted passive artifacts have their own marker, separate from historical relics. */
public final class ArtifactItems {
    private static final String MARKER = "gv2_passive_artifact";
    private static final int BALANCE_VERSION=2;
    private static final int CRITICAL_DAMAGE_VERSION=1;
    private static final int VALUE_CURVE_VERSION=1;
    private static final int ECONOMY_VERSION=1;
    static final double LEGACY_REBALANCE_THRESHOLD=1_000_000;
    private ArtifactItems() {}
    private static CompoundTag data(ItemStack stack) { return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompoundOrEmpty(MARKER); }
    public static boolean isArtifact(ItemStack stack) {
        if (stack.isEmpty() || !stack.is(Content.NEXUS_ARTIFACT)) return false;
        var tag = data(stack);
        double original = tag.getDoubleOr("original", -1), value = tag.getDoubleOr("value", -1);
        if (tag.getIntOr("version", 0) != 1 || !Double.isFinite(original) || original < 0
                || !Double.isFinite(value)
                || value < original || value > ArtifactProgression.maximum(original)) return false;
        double invested=tag.getDoubleOr("invested",value);
        if(!Double.isFinite(invested)||invested<original||invested>value)return false;
        int count = tag.getIntOr("substats", 0);
        if (count < 2 || count > 4) return false;
        Set<String> seen = new HashSet<>();
        for (int i = 0; i <= count; i++) {
            String id = tag.getStringOr("stat_" + i, "");
            double base = tag.getDoubleOr("base_" + i, -1);
            if (ArtifactStats.find(id) == null || !seen.add(id) || !Double.isFinite(base) || base < 0) return false;
        }
        return true;
    }
    public static double value(ItemStack stack) { return isArtifact(stack) ? data(stack).getDoubleOr("value", 0) : 0; }
    public static double original(ItemStack stack) { return data(stack).getDoubleOr("original", 0); }
    /** Raw consumed value, excluding credited high-value upgrade bonuses. */
    public static double invested(ItemStack stack){return isArtifact(stack)?data(stack).getDoubleOr("invested",value(stack)):0;}
    public static int level(ItemStack stack) { return ArtifactProgression.level(original(stack), value(stack)); }
    public static int substatCount(ItemStack stack) {
        return ArtifactProgression.substatCount(data(stack).getIntOr("substats", 2), level(stack));
    }
    /** Seal future substats once; their names and bases then survive catalogue changes. */
    private static CompoundTag plannedData(ItemStack stack) {
        var saved = data(stack);
        var planned = saved.copy();
        var seen = new HashSet<String>();
        int initial = saved.getIntOr("substats", 2);
        for (int i = 0; i <= initial; i++) seen.add(saved.getStringOr("stat_" + i, ""));
        var random = new Random(saved.getLongOr("seed", 0) ^ 0x4D4F524553544154L);
        var candidates = new ArrayList<>(ArtifactStats.catalog());
        Collections.shuffle(candidates, random);
        for(int i=0;i<=initial;i++) {
            String id=saved.getStringOr("stat_"+i,"");
            if(ArtifactStats.active(id))continue;
            seen.remove(id);
            var replacement=candidates.stream().filter(candidate->!seen.contains(candidate.id())).findFirst().orElseThrow();
            seen.add(replacement.id());
            boolean relative=random.nextBoolean()&&(i>0||ArtifactPassives.relativeUsefulAlone(replacement.id()));
            planned.putString("stat_"+i,replacement.id());planned.putBoolean("relative_"+i,relative);
            planned.putDouble("base_"+i,replacement.rolledBase(saved.getDoubleOr("original",0),relative)*(i==0?1.8:.45+random.nextDouble()*.30));
        }
        for (int i = initial + 1; i <= 4; i++) {
            String id = saved.getStringOr("stat_" + i, "");
            double base = saved.getDoubleOr("base_" + i, -1);
            if (ArtifactStats.active(id) && !seen.contains(id) && Double.isFinite(base) && base >= 0) {
                seen.add(id); continue;
            }
            var stat = candidates.stream().filter(candidate -> !seen.contains(candidate.id())).findFirst().orElseThrow();
            seen.add(stat.id());
            planned.putString("stat_" + i, stat.id());
            boolean relative=random.nextBoolean();planned.putBoolean("relative_"+i,relative);
            planned.putDouble("base_" + i, stat.rolledBase(saved.getDoubleOr("original", 0),relative) * (.45 + random.nextDouble() * .30));
        }
        if (!planned.equals(saved)) CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> root.put(MARKER, planned));
        return planned;
    }
    public static Map<String,Double> bonuses(ItemStack stack) {
        if (!isArtifact(stack)) return Map.of();
        rebalance(stack);
        var tag = plannedData(stack);
        int initial = Math.clamp(tag.getIntOr("substats", 2), 2, 4);
        int count = ArtifactProgression.substatCount(initial, level(stack));
        double[] factors = ArtifactProgression.multipliers(tag.getLongOr("seed", 0), level(stack), initial);
        Map<String,Double> result = new LinkedHashMap<>();
        for (int i = 0; i <= count; i++) {
            String id = tag.getStringOr("stat_" + i, "");
            var stat = ArtifactStats.find(id);
            if (stat != null) result.put(relative(tag,i)?id+"%":id, Math.min(Double.MAX_VALUE, tag.getDoubleOr("base_" + i, stat.base()) * factors[i]));
        }
        return Collections.unmodifiableMap(result);
    }
    public static ItemStack create(double value, long seed) {
        if (value < 0 || !Double.isFinite(value)) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(Content.NEXUS_ARTIFACT);
        Random random = new Random(seed);
        var stats = new ArrayList<>(ArtifactStats.catalog());
        Collections.shuffle(stats, random);
        int count = 2 + random.nextInt(3);
        CompoundTag tag = new CompoundTag();
        tag.putInt("version", 1);
        tag.putInt("balance_version",BALANCE_VERSION);
        tag.putInt("critical_damage_version",CRITICAL_DAMAGE_VERSION);
        tag.putInt("value_curve_version",VALUE_CURVE_VERSION);
        tag.putInt("economy_version",ECONOMY_VERSION);
        tag.putLong("seed", seed);
        tag.putDouble("original", value);
        tag.putDouble("value", value);
        tag.putDouble("invested",value);
        tag.putInt("substats", count); // Initial count; milestones reveal the sealed remaining stats.
        for (int i = 0; i <= 4; i++) {
            var stat = stats.get(i);
            tag.putString("stat_" + i, stat.id());
            boolean relative=random.nextBoolean() && (i>0||ArtifactPassives.relativeUsefulAlone(stat.id()));tag.putBoolean("relative_"+i,relative);
            tag.putDouble("base_" + i, stat.rolledBase(value,relative) * (i == 0 ? 1.8 : .45 + random.nextDouble() * .30));
        }
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> root.put(MARKER, tag));
        refresh(stack);
        return stack;
    }
    /** Keep the deterministic roll sealed while the native result slot owns it. */
    public static ItemStack craftingPreview(double value,long seed) {
        ItemStack stack=create(value,seed);
        hideCraftingPreview(stack);
        return stack;
    }
    public static boolean isCraftingPreview(ItemStack stack) {
        return isArtifact(stack)&&data(stack).getBooleanOr("crafting_preview",false);
    }
    public static void hideCraftingPreview(ItemStack stack) {
        if(!isArtifact(stack))return;
        CustomData.update(DataComponents.CUSTOM_DATA,stack,root->{
            var tag=root.getCompoundOrEmpty(MARKER).copy();tag.putBoolean("crafting_preview",true);root.put(MARKER,tag);
        });
        refresh(stack);
    }
    public static void revealCrafted(ItemStack stack) {
        if(!isCraftingPreview(stack))return;
        CustomData.update(DataComponents.CUSTOM_DATA,stack,root->{
            var tag=root.getCompoundOrEmpty(MARKER).copy();tag.remove("crafting_preview");root.put(MARKER,tag);
        });
        refresh(stack);
    }
    public static ItemStack merge(ItemStack target, ItemStack donor) {
        if (!isArtifact(target) || !isArtifact(donor)) return ItemStack.EMPTY;
        rebalance(target);rebalance(donor);
        double maximum = ArtifactProgression.maximum(original(target));
        if (value(target) >= maximum) return ItemStack.EMPTY;
        double raw=invested(donor);
        if(!(raw>0))return ItemStack.EMPTY;
        ItemStack result = target.copyWithCount(1);
        CompoundTag tag = data(target).copy();
        double next=Math.min(maximum,value(target)+Math.min(Double.MAX_VALUE,raw*ArtifactProgression.upgradeMultiplier(original(target))));
        if(next<=value(target))return ItemStack.EMPTY;
        tag.putDouble("value",next);
        tag.putDouble("invested",Math.min(next,Math.min(Double.MAX_VALUE,invested(target)+raw)));
        CustomData.update(DataComponents.CUSTOM_DATA, result, root -> root.put(MARKER, tag));
        refresh(result);
        return result;
    }
    public static void refresh(ItemStack stack) {
        if (!isArtifact(stack)) return;
        rebalance(stack);
        var tag = data(stack);
        var tintRandom=new Random(tag.getLongOr("seed",0)^0x415254434F4C4F52L);
        int color=(96+tintRandom.nextInt(160))<<16 | (96+tintRandom.nextInt(160))<<8 | 96+tintRandom.nextInt(160);
        var model=stack.getOrDefault(DataComponents.CUSTOM_MODEL_DATA,net.minecraft.world.item.component.CustomModelData.EMPTY);
        var colors=new ArrayList<>(model.colors());if(colors.isEmpty())colors.add(color);else colors.set(0,color);
        stack.set(DataComponents.CUSTOM_MODEL_DATA,new net.minecraft.world.item.component.CustomModelData(model.floats(),model.flags(),model.strings(),colors));
        var lines = new ArrayList<Component>();
        lines.add(Content.description("artifact.value", number(value(stack)), number(ArtifactProgression.maximum(original(stack)))));
        if(isCraftingPreview(stack)) {
            stack.set(DataComponents.LORE,new ItemLore(lines));
            stack.set(DataComponents.MAX_STACK_SIZE,12);
            stack.remove(DataComponents.MAX_DAMAGE);
            stack.remove(DataComponents.DAMAGE);
            return;
        }
        lines.add(Content.description("artifact.level", level(stack)));
        lines.add(Content.description("artifact.activation"));
        var bonuses = bonuses(stack);
        var shown=new HashSet<String>();
        String main=data(stack).getStringOr("stat_0","");
        for(var id:bonuses.keySet()){
            String stat=ArtifactStats.canonical(id);
            if(shown.add(stat))lines.add(ArtifactStatLore.row(stat,bonuses.get(stat),bonuses.get(stat+"%"),stat.equals(main)));
        }
        double multiplier=ArtifactProgression.upgradeMultiplier(original(stack));
        if(multiplier>1)lines.add(Content.description("artifact.upgrade_bonus",number(multiplier)));
        if (value(stack) < ArtifactProgression.maximum(original(stack)) && level(stack) < 20)
            lines.add(Content.description(multiplier>1?"artifact.progress_boosted":"artifact.progress",
                    number(ArtifactProgression.rawNeeded(original(stack),value(stack),level(stack)+1))));
        stack.set(DataComponents.LORE, new ItemLore(lines));
        stack.set(DataComponents.MAX_STACK_SIZE, 12);
        stack.remove(DataComponents.MAX_DAMAGE);
        stack.remove(DataComponents.DAMAGE);
    }
    /** Scale sealed rolls once, before any missing/retired rolls are planned at current strength. */
    private static void rebalance(ItemStack stack) {
        var saved=data(stack);
        boolean oldBalance=saved.getIntOr("balance_version",0)<BALANCE_VERSION;
        boolean oldCritical=saved.getIntOr("critical_damage_version",0)<CRITICAL_DAMAGE_VERSION;
        boolean oldCurve=saved.getIntOr("value_curve_version",0)<VALUE_CURVE_VERSION;
        boolean oldInvestment=!saved.contains("invested");
        boolean oldEconomy=saved.getIntOr("economy_version",0)<ECONOMY_VERSION;
        if(!oldBalance&&!oldCritical&&!oldCurve&&!oldInvestment&&!oldEconomy)return;
        var balanced=saved.copy();
        for(int i=0;i<=4;i++){
            String id=saved.getStringOr("stat_"+i,"");double base=saved.getDoubleOr("base_"+i,-1);
            if(ArtifactStats.find(id)==null||!Double.isFinite(base)||base<0)continue;
            double scale=oldBalance?(relative(saved,i)?5:ArtifactStats.flatScale(id)):1;
            // Convert only the old flat critical-damage unit (a fraction of
            // reference seven damage) into HP. Saved percentages keep their unit.
            if(oldCritical&&ArtifactStats.canonical(id).equals("critical_bonus")&&!relative(saved,i))scale*=7;
            if(oldCurve)scale*=ArtifactStats.highValueScale(saved.getDoubleOr("original",0));
            balanced.putDouble("base_"+i,Math.min(Double.MAX_VALUE,base*scale));
        }
        balanced.putInt("balance_version",BALANCE_VERSION);
        balanced.putInt("critical_damage_version",CRITICAL_DAMAGE_VERSION);
        balanced.putInt("value_curve_version",VALUE_CURVE_VERSION);
        if(oldInvestment)balanced.putDouble("invested",saved.getDoubleOr("value",0));
        if(oldEconomy){
            double oldOriginal=saved.getDoubleOr("original",0);
            double corrected=legacyOriginal(oldOriginal);
            if(corrected<oldOriginal){
                // Provenance of the nine consumed relics was never stored. Keep the sealed
                // stat choices, roll factors, level, fractional progress and spent-value ratio.
                // Only the largest legacy artifacts are eligible; ordinary saved rolls stay intact.
                double ratio=corrected/oldOriginal;
                balanced.put("economy_backup",saved.copy());
                balanced.putDouble("original",corrected);
                balanced.putDouble("value",Math.clamp(saved.getDoubleOr("value",oldOriginal)*ratio,corrected,ArtifactProgression.maximum(corrected)));
                balanced.putDouble("invested",Math.clamp(saved.getDoubleOr("invested",saved.getDoubleOr("value",oldOriginal))*ratio,corrected,balanced.getDoubleOr("value",corrected)));
                for(int i=0;i<=4;i++){
                    var stat=ArtifactStats.find(saved.getStringOr("stat_"+i,""));
                    if(stat==null||!saved.contains("base_"+i))continue;
                    double oldBase=stat.rolledBase(oldOriginal,relative(saved,i));
                    double factor=oldBase>0?stat.rolledBase(corrected,relative(saved,i))/oldBase:0;
                    balanced.putDouble("base_"+i,balanced.getDoubleOr("base_"+i,0)*factor);
                }
            }
            balanced.putInt("economy_version",ECONOMY_VERSION);
        }
        CustomData.update(DataComponents.CUSTOM_DATA,stack,root->root.put(MARKER,balanced));
    }
    /** Targeted legacy repair only; values below one million are preserved verbatim. */
    static double legacyOriginal(double value){
        return value<LEGACY_REBALANCE_THRESHOLD?value:64+9/Math.log(5)*Math.log1p((value-64)/9*Math.log(5));
    }
    private static boolean relative(CompoundTag tag,int index) {
        String id=tag.getStringOr("stat_"+index,"");
        boolean legacy=switch(id){case "attack_speed","movement_speed","block_break_speed","fall_damage_reduction","burning_time_reduction","gravity_reduction" -> true;default -> false;};
        return tag.getBooleanOr("relative_"+index,legacy);
    }
    private static String number(double value) {
        return NexusRelicLore.n(Math.min(Double.MAX_VALUE,value));
    }
}
