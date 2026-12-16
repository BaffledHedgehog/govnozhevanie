package dev.govnoshevanie2;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownSplashPotion;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.EntityHitResult;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;

/** Native potion API checks for drink and owner-thrown amplifier strength. */
public final class ArtifactSurvivalChecks {
    private ArtifactSurvivalChecks() {}

    public static void check(ServerPlayer player, ServerPlayer target, BiConsumer<Boolean, String> require) {
        float playerHealth = player.getHealth();
        float targetHealth = target.getHealth();
        ItemStack artifact = artifact();
        TestSplash splash = null;
        try {
            ArtifactPassives.refresh(player, List.of(artifact), true);
            player.setHealth(10);
            PotionContents healing = new PotionContents(Optional.empty(), Optional.empty(),
                    List.of(new MobEffectInstance(MobEffects.INSTANT_HEALTH, 1, 0)), Optional.empty());
            healing.applyToLivingEntity(player, 1);
            require.accept(player.getHealth() == 18,
                    "drinking path applies the consumer's potion strength once to instant healing");
            player.setHealth(1);
            new PotionContents(Optional.empty(),Optional.empty(),List.of(new MobEffectInstance(MobEffects.INSTANT_HEALTH,1,1)),Optional.empty()).applyToLivingEntity(player,1);
            require.accept(player.getHealth()==17,"strong healing is doubled rather than quadrupled by potion strength");

            target.removeEffect(MobEffects.STRENGTH);
            target.setHealth(10);
            ItemStack thrownStack = new ItemStack(Items.SPLASH_POTION);
            thrownStack.set(DataComponents.POTION_CONTENTS, new PotionContents(Optional.empty(), Optional.empty(),
                    List.of(new MobEffectInstance(MobEffects.INSTANT_HEALTH, 1, 0)), Optional.empty()));
            splash = new TestSplash(player, thrownStack);
            var cowType=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.get(net.minecraft.resources.Identifier.withDefaultNamespace("cow")).orElseThrow().value();
            var mob=(net.minecraft.world.entity.LivingEntity)cowType.create(player.level(),net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            if(mob==null)throw new AssertionError("cow fixture creation failed");
            mob.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(20);
            mob.setPos(player.position());mob.setHealth(10);
            var manager=((dev.govnoshevanie2.fixture.ArtifactLevelAccess)player.level()).gv2$entities();
            var chunk=new net.minecraft.world.level.ChunkPos(player.blockPosition().getX()>>4,player.blockPosition().getZ()>>4);
            var oldVisibility=((dev.govnoshevanie2.fixture.ArtifactVisibilityAccess)manager).gv2$visibility()
                    .getOrDefault(chunk.pack(),net.minecraft.world.level.entity.Visibility.HIDDEN);
            manager.updateChunkStatus(chunk,net.minecraft.world.level.entity.Visibility.TRACKED);
            player.level().addFreshEntity(mob);
            try {
                require.accept(player.level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,mob.getBoundingBox().inflate(4)).contains(mob),"splash fixture is visible to native spatial entity lookup");
                splash.hit(mob);
                require.accept(splash.appliedAmplifier==1,"native thrown-potion application receives the owner's boosted contents once");
                require.accept(mob.getHealth()==18,"splash path applies the throwing owner's potion strength once to instant healing");
            } finally {mob.discard();manager.updateChunkStatus(chunk,oldVisibility);}
        } finally {
            if (splash != null) splash.discard();
            player.setHealth(Math.min(playerHealth, player.getMaxHealth()));
            target.setHealth(Math.min(targetHealth, target.getMaxHealth()));
            player.removeEffect(MobEffects.INSTANT_HEALTH);
            target.removeEffect(MobEffects.INSTANT_HEALTH);
            ArtifactPassives.refresh(player, List.of(), false);
        }
    }

    private static ItemStack artifact() {
        ItemStack stack = ArtifactItems.create(4, 5147);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            var tag = root.getCompoundOrEmpty("gv2_passive_artifact").copy();
            tag.putInt("substats", 2);
            tag.putString("stat_0", "potion_strength"); tag.putDouble("base_0", 1); tag.putBoolean("relative_0", false);
            tag.putString("stat_1", "max_health"); tag.putDouble("base_1", 0); tag.putBoolean("relative_1", false);
            tag.putString("stat_2", "protection"); tag.putDouble("base_2", 0); tag.putBoolean("relative_2", false);
            root.put("gv2_passive_artifact", tag);
        });
        ArtifactItems.refresh(stack);
        return stack;
    }

    private static final class TestSplash extends ThrownSplashPotion {
        int appliedAmplifier=-1;
        TestSplash(ServerPlayer owner, ItemStack stack) { super(owner.level(), owner, stack); }
        void hit(Entity target) { super.onHit(new EntityHitResult(target)); }
        @Override public void onHitAsPotion(net.minecraft.server.level.ServerLevel level,ItemStack stack,net.minecraft.world.phys.HitResult hit) {
            for(var effect:stack.getOrDefault(DataComponents.POTION_CONTENTS,PotionContents.EMPTY).getAllEffects())appliedAmplifier=effect.getAmplifier();
            super.onHitAsPotion(level,stack,hit);
        }
    }
}
