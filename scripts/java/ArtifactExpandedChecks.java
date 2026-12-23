package dev.govnoshevanie2;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.effect.*;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.alchemy.*;
import java.util.*;
import java.util.function.BiConsumer;

/** Real attribute aggregation, consume, effect, cooldown and damage paths. */
public final class ArtifactExpandedChecks {
    private static ItemStack artifact(String[] ids,double[] values) {
        var stack=ArtifactItems.create(4,7782);
        CustomData.update(DataComponents.CUSTOM_DATA,stack,root->{
            var tag=root.getCompoundOrEmpty("gv2_passive_artifact").copy();tag.putInt("substats",2);tag.putInt("balance_version",2);
            for(int i=0;i<3;i++){tag.putString("stat_"+i,ids[i]);tag.putDouble("base_"+i,values[i]);tag.putBoolean("relative_"+i,false);}
            root.put("gv2_passive_artifact",tag);
        });ArtifactItems.refresh(stack);return stack;
    }
    public static void check(ServerPlayer player,ServerPlayer other,BiConsumer<Boolean,String> check) {
        var food=player.getFoodData();int oldFood=food.getFoodLevel();float oldSaturation=food.getSaturationLevel();
        try {
            ArtifactPassives.refresh(player,List.of(),false);double base=player.getAttributeValue(Attributes.MAX_HEALTH);
            var flat=artifact(new String[]{"max_health","protection","regeneration"},new double[]{4,1,0});
            var percentage=artifact(new String[]{"max_health","protection","regeneration"},new double[]{.5,.5,0});
            CustomData.update(DataComponents.CUSTOM_DATA,percentage,root->{var tag=root.getCompoundOrEmpty("gv2_passive_artifact").copy();tag.putBoolean("relative_0",true);tag.putBoolean("relative_1",true);root.put("gv2_passive_artifact",tag);});
            ArtifactItems.refresh(percentage);ArtifactPassives.refresh(player,List.of(flat,percentage),true);
            check.accept(Math.abs(player.getAttributeValue(Attributes.MAX_HEALTH)-(base+4)*1.5)<.0001,"native flat health is added before summed relative health");
            check.accept(Math.abs(ArtifactPassives.value(player,"protection")-1.5)<.0001,"custom rating flat and relative modifiers compose on native attribute");
            check.accept(ArtifactItems.bonuses(percentage).containsKey("max_health%"),"percentage roll preserves a distinct persistent bonus mode");
            check.accept(ArtifactStats.catalog().stream().noneMatch(s->Set.of("max_absorption","silk_touch","frost_walker").contains(s.id())),"retired absorption cap, silk chance and frost walker cannot roll");
            ArtifactPassives.refresh(player,List.of(artifact(new String[]{"potion_strength","food_nutrition","beneficial_duration"},new double[]{1,.5,1})),true);
            food.setFoodLevel(0);food.setSaturation(0);var bread=new ItemStack(Items.BREAD);
            new FoodProperties(4,1,false).onConsume(player.level(),player,bread,bread.get(DataComponents.CONSUMABLE));
            check.accept(food.getFoodLevel()==6,"native food consume applies nutrition multiplier");
            player.removeAllEffects();new PotionContents(Potions.STRONG_STRENGTH).applyToLivingEntity(player,1);
            var effect=player.getEffect(MobEffects.STRENGTH);
            check.accept(effect!=null&&effect.getAmplifier()==3,"native drinking doubles effect strength levels at potion rating one");
            player.removeAllEffects();player.addEffect(new MobEffectInstance(MobEffects.SPEED,100,0));
            check.accept(player.getEffect(MobEffects.SPEED).getDuration()==200,"native beneficial duration multiplier is applied once");
            player.removeAllEffects();
            ArtifactPassives.refresh(player,List.of(artifact(new String[]{"harmful_duration_reduction","ability_recovery","ability_charges"},new double[]{1,1,0})),true);
            player.addEffect(new MobEffectInstance(MobEffects.POISON,100,0));
            check.accept(player.getEffect(MobEffects.POISON).getDuration()==50,"native harmful duration reduction is active");player.removeAllEffects();
            var katana=new ItemStack(Content.RONIN_KATANA);var group=player.getCooldowns().getCooldownGroup(katana);
            ArtifactAbilityPassives.track(player);player.getCooldowns().addCooldown(katana,160);
            for(int i=0;i<80;i++)player.getCooldowns().tick();
            check.accept(!player.getCooldowns().isOnCooldown(katana),"native item cooldown recovery halves 160 ticks at rating one");
            ArtifactPassives.refresh(player,List.of(artifact(new String[]{"ability_charges","ability_recovery","ability_charge_preservation"},new double[]{1,0,0})),true);
            player.getCooldowns().addCooldown(katana,160);
            check.accept(!player.getCooldowns().isOnCooldown(katana),"first of two active ability charges leaves next cast available");
            player.getCooldowns().addCooldown(katana,160);
            check.accept(player.getCooldowns().isOnCooldown(katana),"last active ability charge starts native cooldown");player.getCooldowns().removeCooldown(group);
            ArtifactPassives.refresh(player,List.of(artifact(new String[]{"critical_chance","critical_bonus","jump_critical_bonus"},new double[]{1e100,.5,3})),true);ArtifactPassives.refresh(other,List.of(),false);
            float critical=ArtifactPassives.damage(other,other.damageSources().playerAttack(player),4);
            check.accept(Math.abs(critical-4.5)<.001,"chance critical adds its flat half-HP bonus independently of jumping critical bonus");
        } finally {player.removeAllEffects();food.setFoodLevel(oldFood);food.setSaturation(oldSaturation);ArtifactPassives.refresh(player,List.of(),false);ArtifactPassives.refresh(other,List.of(),false);}
    }
    public static void chests(ServerPlayer player,BiConsumer<Boolean,String> check) {
        var world=player.level();var pos=new net.minecraft.core.BlockPos(4,70,4);
        var before=world.getBlockState(pos);
        if(world.getBlockEntity(pos)!=null)throw new AssertionError("chest fixture must not replace an existing block entity");
        net.minecraft.world.level.block.entity.ChestBlockEntity chest=null;
        try {
            world.setBlock(pos,net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState(),2);
            chest=(net.minecraft.world.level.block.entity.ChestBlockEntity)world.getBlockEntity(pos);
            if(chest==null)throw new AssertionError("native chest creation failed");
            var table=net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.LOOT_TABLE,
                    net.minecraft.resources.Identifier.fromNamespaceAndPath("gv2_test","artifact_chest"));
            ArtifactPassives.refresh(player,List.of(artifact(new String[]{"chest_loot","max_health","protection"},new double[]{2.3,0,0})),true);
            int total=0;boolean wholeRolls=true,reopenStable=true;
            for(int seed=1;seed<=256;seed++) {
                chest.clearContent();chest.setLootTable(table,seed*0x9E3779B97F4A7C15L);chest.unpackLootTable(player);
                int first=count(chest);
                wholeRolls&=first==3||first==4;
                chest.unpackLootTable(player);
                reopenStable&=count(chest)==first;
                total+=first;
            }
            check.accept(wholeRolls,"all 256 native chests receive two whole bonus rolls and at most one fractional roll");
            check.accept(reopenStable,"reopening all 256 native chests never repeats bonus loot generation");
            check.accept(total>256*3.2&&total<256*3.4,"native fractional chest roll frequency is approximately thirty percent");
        } finally {
            if(chest!=null)chest.clearContent();world.setBlock(pos,before,2);
            ArtifactPassives.refresh(player,List.of(),false);
        }
    }
    private static int count(net.minecraft.world.Container container) {
        int result=0;for(int i=0;i<container.getContainerSize();i++)result+=container.getItem(i).getCount();return result;
    }
    public static void shields(ServerPlayer player,ServerPlayer other,BiConsumer<Boolean,String> check) {
        var old=player.getOffhandItem();float yaw=player.getYRot(),head=player.getYHeadRot();
        var arrow=new net.minecraft.world.entity.projectile.arrow.Arrow(player.level(),other,new ItemStack(Items.ARROW),new ItemStack(Items.BOW));
        try {
            player.setYRot(0);player.setYHeadRot(0);
            ArtifactPassives.refresh(player,List.of(),false);
            player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,new ItemStack(Items.SHIELD));
            player.startUsingItem(net.minecraft.world.InteractionHand.OFF_HAND);
            check.accept(player.getItemBlockingWith()==null,"zero artifact shield speed preserves the native activation delay");
            player.stopUsingItem();
            ArtifactPassives.refresh(player,List.of(artifact(new String[]{"shield_raise_speed","shield_angle","shield_reflect"},new double[]{1e100,0,0})),true);
            player.startUsingItem(net.minecraft.world.InteractionHand.OFF_HAND);
            check.accept(player.getItemBlockingWith()!=null,"native shield can activate immediately with a sufficiently strong raise-speed bonus");
            double angle=Math.toRadians(110);
            arrow.setPos(player.position().add(2*Math.sin(angle),0,2*Math.cos(angle)));
            var source=player.damageSources().arrow(arrow,other);
            float vanilla=player.applyItemBlocking(player.level(),source,4);
            check.accept(vanilla==0,"zero shield-angle bonus preserves native rejection outside the front arc");
            ArtifactPassives.refresh(player,List.of(artifact(new String[]{"shield_raise_speed","shield_angle","shield_reflect"},new double[]{1e100,.5,1e100})),true);
            float widened=player.applyItemBlocking(player.level(),source,4);
            check.accept(widened==4,"native shield blocking arc widens with the angle attribute");
            arrow.setDeltaMovement(-Math.sin(angle),0,-Math.cos(angle));
            ((dev.govnoshevanie2.fixture.ArtifactProjectileAccess)arrow).gv2$hit(new net.minecraft.world.phys.EntityHitResult(player));
            check.accept(arrow.getOwner()==player,"a successfully reflected native arrow changes ownership to the defender");
            check.accept(arrow.isAlive()&&arrow.getDeltaMovement().x>0,"reflected arrow survives without executing its impact handler");
            shieldBypass(player,other,arrow,net.minecraft.world.damagesource.DamageTypes.ARROW,check);
            for(String type:new String[]{"small_fireball","ender_pearl"}) {
                var entityType=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.get(net.minecraft.resources.Identifier.withDefaultNamespace(type)).orElseThrow().value();
                var projectile=(net.minecraft.world.entity.projectile.Projectile)entityType.create(player.level(),net.minecraft.world.entity.EntitySpawnReason.COMMAND);
                if(projectile==null)throw new AssertionError("projectile fixture creation failed: "+type);
                try {
                    projectile.setOwner(other);projectile.setPos(arrow.position());projectile.setDeltaMovement(-Math.sin(angle),0,-Math.cos(angle));
                    float health=player.getHealth();
                    ((dev.govnoshevanie2.fixture.ArtifactProjectileAccess)projectile).gv2$hit(new net.minecraft.world.phys.EntityHitResult(player));
                    check.accept(projectile.isAlive()&&projectile.getDeltaMovement().x>0&&player.getHealth()==health,"native "+type+" is reflected before its impact effects");
                    check.accept(projectile.getOwner()==(type.equals("ender_pearl")?other:player),"native "+type+" keeps the correct reflected ownership");
                    if(type.equals("small_fireball"))shieldBypass(player,other,projectile,net.minecraft.world.damagesource.DamageTypes.FIREBALL,check);
                } finally {projectile.discard();}
            }
        } finally {
            arrow.discard();player.stopUsingItem();player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,old);
            player.setYRot(yaw);player.setYHeadRot(head);ArtifactPassives.refresh(player,List.of(),false);
        }
    }
    private static void shieldBypass(ServerPlayer player,ServerPlayer other,net.minecraft.world.entity.projectile.Projectile projectile,
            net.minecraft.resources.ResourceKey<net.minecraft.world.damagesource.DamageType> type,BiConsumer<Boolean,String> check) {
        var shield=player.getUseItem();var attacks=shield.get(DataComponents.BLOCKS_ATTACKS);
        var excluded=player.level().registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE).getOrThrow(type);
        try {
            shield.set(DataComponents.BLOCKS_ATTACKS,new net.minecraft.world.item.component.BlocksAttacks(attacks.blockDelaySeconds(),attacks.disableCooldownScale(),
                    attacks.damageReductions(),attacks.itemDamage(),java.util.Optional.of(net.minecraft.core.HolderSet.direct(excluded)),attacks.blockSound(),attacks.disableSound()));
            projectile.setOwner(other);
            check.accept(!ArtifactSurvival.reflect(projectile,new net.minecraft.world.phys.EntityHitResult(player)),
                    "native shield bypass excludes reflection of "+type.identifier().getPath());
        } finally {shield.set(DataComponents.BLOCKS_ATTACKS,attacks);}
    }
}
