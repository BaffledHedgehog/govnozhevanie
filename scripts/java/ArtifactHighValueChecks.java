package dev.govnoshevanie2;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameType;
import java.util.*;
import java.util.function.BiConsumer;

/** Value-curve migration, conserved donor principal and real native anvil consumption. */
final class ArtifactHighValueChecks {
    private static final String KEY="gv2_passive_artifact";
    static void check(ServerPlayer player,BiConsumer<Boolean,String> check){
        near(ArtifactProgression.upgradeMultiplier(1),1);near(ArtifactProgression.upgradeMultiplier(64),1);
        near(ArtifactStats.highValueScale(1),1);near(ArtifactStats.highValueScale(64),1);
        double high=39600,curve=ArtifactStats.highValueScale(high),boost=ArtifactProgression.upgradeMultiplier(high);
        near(curve,2.6225711645856284);near(boost,24.8746859276655);
        near(ArtifactProgression.rawNeeded(high,high,1),1512.3809044020622);
        for(var stat:ArtifactStats.catalog())for(boolean relative:new boolean[]{false,true}){
            near(stat.rolledBase(64,relative),stat.rolledBase(1,relative)*8);
            near(stat.rolledBase(high,relative),stat.rolledBase(64,relative)*Math.sqrt(high/64)*curve);
        }
        check.accept(true,"Value curves: all active flat/relative rolls preserve values1/64 and gain x2.622571 at39600; donor progress x24.874686 and first level raw cost1512.380904");
        for(double original:new double[]{1,64,high}){
            var fresh=ArtifactItems.create(original,815577);var legacy=legacy(fresh,original);
            var before=tag(legacy);ArtifactItems.refresh(legacy);var migrated=tag(legacy);
            require(migrated.getIntOr("value_curve_version",0)==1,"old value curve not migrated");
            near(ArtifactItems.invested(legacy),original);
            require(migrated.getLongOr("seed",0)==before.getLongOr("seed",0)&&ArtifactItems.original(legacy)==original&&ArtifactItems.value(legacy)==original,
                    "curve migration rerolled seed or progress");
            sameRolls(tag(fresh),migrated);
            var once=legacy.copy();for(int i=0;i<20;i++)ArtifactItems.refresh(legacy);
            require(ItemStack.isSameItemSameComponents(once,legacy),"curve migration compounded across refreshes");
            var ops=player.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var restored=ItemStack.CODEC.parse(ops,ItemStack.CODEC.encodeStart(ops,legacy).getOrThrow()).getOrThrow();
            ArtifactItems.refresh(restored);require(ItemStack.isSameItemSameComponents(legacy,restored),"curve metadata changed on native item reload");
        }
        var retired=ArtifactItems.create(high,79214);
        CustomData.update(DataComponents.CUSTOM_DATA,retired,root->{var tag=root.getCompoundOrEmpty(KEY).copy();tag.putString("stat_0","flying_speed");tag.putDouble("base_0",.125);tag.putBoolean("relative_0",false);root.put(KEY,tag);});
        var retiredLegacy=legacy(retired,high);ArtifactItems.refresh(retired);ArtifactItems.refresh(retiredLegacy);sameRolls(tag(retired),tag(retiredLegacy));
        var missing=ArtifactItems.create(high,59271);
        CustomData.update(DataComponents.CUSTOM_DATA,missing,root->{var tag=root.getCompoundOrEmpty(KEY).copy();tag.putInt("substats",2);for(int i=3;i<=4;i++){tag.remove("stat_"+i);tag.remove("base_"+i);tag.remove("relative_"+i);}root.put(KEY,tag);});
        var missingLegacy=legacy(missing,high);ArtifactItems.refresh(missing);ArtifactItems.refresh(missingLegacy);sameRolls(tag(missing),tag(missingLegacy));
        check.accept(true,"Existing items: one-time value-curve migration preserves seed, original/current values, names/modes and sealed bases; native codec roundtrip, missing future rolls and retired replacements cannot double-boost");

        var target=ArtifactItems.create(high,815577);double raw=ArtifactProgression.rawNeeded(high,high,1);
        var donor=ArtifactItems.create(raw,98817);var targetBefore=target.copy();var donorBefore=donor.copy();
        var levelOne=ArtifactItems.merge(target,donor);
        require(ArtifactItems.level(levelOne)==1,"boosted donor did not reach exactly level one");
        near(ArtifactItems.value(levelOne),ArtifactProgression.threshold(high,1));near(ArtifactItems.invested(levelOne),high+raw);
        sameRolls(tag(target),tag(levelOne));
        require(ItemStack.isSameItemSameComponents(target,targetBefore)&&ItemStack.isSameItemSameComponents(donor,donorBefore),"merge changed input items");
        var rolling=levelOne;double principal=ArtifactItems.invested(rolling);
        for(int i=0;i<24;i++){
            var receiver=ArtifactItems.create(high,19000+i);double rawSum=principal+ArtifactItems.invested(receiver);
            var merged=ArtifactItems.merge(receiver,rolling);
            near(ArtifactItems.value(merged),Math.min(ArtifactProgression.maximum(high),high+principal*boost));
            near(ArtifactItems.invested(merged),Math.min(ArtifactItems.value(merged),rawSum));
            require(ArtifactItems.invested(merged)<=rawSum&&ArtifactItems.invested(merged)<=ArtifactItems.value(merged),"feeding a boosted donor created raw value");
            rolling=merged;principal=ArtifactItems.invested(merged);
        }
        var low=ArtifactItems.create(1,778);var lowFed=ArtifactItems.merge(low,levelOne);
        near(ArtifactItems.invested(lowFed),20);near(ArtifactItems.value(lowFed),20);
        var cross=ArtifactItems.merge(ArtifactItems.create(high,779),lowFed);
        near(ArtifactItems.value(cross),high+20*boost);near(ArtifactItems.invested(cross),high+20);
        var maxed=ArtifactItems.merge(target,ArtifactItems.create(10000000,9918));
        require(ArtifactItems.level(maxed)==20&&ArtifactItems.value(maxed)==ArtifactProgression.maximum(high)
                &&ArtifactItems.merge(maxed,donor).isEmpty(),"level twenty accepted additional donor value");
        require(ArtifactItems.merge(target,ArtifactItems.create(0,9919)).isEmpty(),"zero-progress donor should not consume an anvil operation");
        for(double original:new double[]{1,64}){
            var ordinary=ArtifactItems.create(original,7580);var result=ArtifactItems.merge(ordinary,ArtifactItems.create(1,7581));
            near(ArtifactItems.value(result),original+1);near(ArtifactItems.invested(result),original+1);
        }
        check.accept(true,"Donor conservation: high-value level1 credits only raw1512.38;24 recipient changes never amplify raw principal, low-value transfer cannot launder credit, weak items unchanged and level20/zero-progress guards hold");
        nativeAnvil(player,target,donor,check);
    }
    private static void nativeAnvil(ServerPlayer player,ItemStack target,ItemStack donor,BiConsumer<Boolean,String> check){
        int oldLevel=player.experienceLevel,oldTotal=player.totalExperience;float oldProgress=player.experienceProgress;
        var mode=player.gameMode.getGameModeForPlayer();var menu=new AnvilMenu(195,player.getInventory(),ContainerLevelAccess.NULL);
        try{
            player.setGameMode(GameType.SURVIVAL);player.experienceLevel=0;player.experienceProgress=0;player.totalExperience=0;player.giveExperiencePoints(1000);
            menu.getSlot(0).set(target.copyWithCount(2));menu.getSlot(1).set(donor.copyWithCount(3));
            var preview=menu.getSlot(2).getItem().copy();
            require(ArtifactItems.level(preview)==1,"native anvil preview missed high-value level one");
            for(int i=0;i<12;i++)menu.createResult();
            require(ItemStack.isSameItemSameComponents(preview,menu.getSlot(2).getItem()),"repeated native preview compounded curve or investment");
            long price=((AnvilExperience.Menu)menu).experiencePrice();require(price==AnvilExperience.pointsAtLevel(1),"high-value upgrade changed native one-level-base XP cost");
            double xp=AnvilExperience.available(player);menu.clicked(2,0,ContainerInput.PICKUP,player);
            var taken=menu.getCarried();require(ArtifactItems.level(taken)==1,"native anvil failed to return upgraded artifact");
            require(menu.getSlot(0).getItem().getCount()==1&&menu.getSlot(1).getItem().getCount()==2,"native anvil must consume exactly one target and one raw-value donor");
            near(ArtifactItems.value(taken),ArtifactProgression.threshold(39600,1));near(ArtifactItems.invested(taken),39600+ArtifactItems.invested(donor));
            require(Math.abs(xp-AnvilExperience.available(player)-price)<.001,"native anvil charged the wrong XP amount");
            menu.createResult();
            require(menu.getCarried().getCount()==1&&menu.getSlot(0).getItem().getCount()==1&&menu.getSlot(1).getItem().getCount()==2,"post-take preview consumed more donors");
            var single=new AnvilMenu(196,player.getInventory(),ContainerLevelAccess.NULL);
            single.getSlot(0).set(target.copy());single.getSlot(1).set(donor.copy());
            single.clicked(2,0,ContainerInput.PICKUP,player);single.clicked(2,0,ContainerInput.PICKUP,player);
            require(single.getCarried().getCount()==1&&single.getSlot(0).getItem().isEmpty()&&single.getSlot(1).getItem().isEmpty(),"repeated pickup with exhausted inputs duplicated output");
            single.setCarried(ItemStack.EMPTY);
            check.accept(true,"Actual native anvil: raw1512.380904 upgrades39600 tolevel1; deterministic12 previews, counted2/3 inputs consume exactly1+1, output keeps raw principal, one-level-base XP remains7 points and repeated pickup cannot duplicate");
        }finally{menu.setCarried(ItemStack.EMPTY);player.experienceLevel=oldLevel;player.experienceProgress=oldProgress;player.totalExperience=oldTotal;player.setGameMode(mode);}
    }
    private static ItemStack legacy(ItemStack fresh,double original){
        var legacy=fresh.copy();CustomData.update(DataComponents.CUSTOM_DATA,legacy,root->{
            var tag=root.getCompoundOrEmpty(KEY).copy();tag.remove("value_curve_version");tag.remove("invested");
            double factor=ArtifactStats.highValueScale(original);for(int i=0;i<=4;i++)if(tag.contains("base_"+i))tag.putDouble("base_"+i,tag.getDoubleOr("base_"+i,0)/factor);root.put(KEY,tag);
        });return legacy;
    }
    private static CompoundTag tag(ItemStack stack){return stack.get(DataComponents.CUSTOM_DATA).copyTag().getCompoundOrEmpty(KEY);}
    private static void sameRolls(CompoundTag expected,CompoundTag actual){
        for(int i=0;i<=4;i++){
            require(expected.getStringOr("stat_"+i,"").equals(actual.getStringOr("stat_"+i,""))&&expected.getBooleanOr("relative_"+i,false)==actual.getBooleanOr("relative_"+i,false),"migration rerolled a sealed stat/mode at index"+i);
            near(expected.getDoubleOr("base_"+i,0),actual.getDoubleOr("base_"+i,0));
        }
    }
    private static void near(double actual,double expected){require(Math.abs(actual-expected)<=1e-9*Math.max(1,Math.abs(expected)),"high-value mismatch "+actual+" != "+expected);}
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
