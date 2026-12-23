package dev.govnoshevanie2;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.*;

/** Custom variants keep their own loot and receive one native rare-relic opportunity. */
public final class NexusCustomMobRelics {
    private static final String ROLLED="gv2_nexus_custom_relic_death";
    private NexusCustomMobRelics() {}
    public static boolean custom(Entity entity){
        if(!(entity instanceof Mob)||Ronin.isClone(entity))return false;
        return Ronin.isRonin(entity)||HellTower.isTower(entity)||Darkst.isDarkst(entity)||Inverman.isInverman(entity)
                ||BedrockZombifiedPiglin.isBedrock(entity)||PhaseleonZombie.isPhase(entity)||ResonantCreeper.isResonant(entity)
                ||CrimsonWitherSkeleton.isCrimson(entity)||LostEngineer.isEngineer(entity)||RottenVillagers.isRotten(entity)
                ||entity instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon dragon&&EndDragonMechanics.isPhantom(dragon)
                ||EndDragonMechanics.isDragonMite(entity);
    }
    public static void onDeath(Mob mob,ServerLevel level,DamageSource source){
        var profile=NexusWorlds.profile(level);
        if(profile==null||!custom(mob)||mob.getHealth()>0||!level.getGameRules().get(GameRules.MOB_DROPS)||!mob.addTag(ROLLED))return;
        var table=level.getServer().reloadableRegistries().getLootTable(NexusLoot.table(profile,mob.blockPosition(),true));
        var params=new LootParams.Builder(level).withParameter(LootContextParams.THIS_ENTITY,mob)
                .withParameter(LootContextParams.ORIGIN,mob.position()).withParameter(LootContextParams.DAMAGE_SOURCE,source)
                .withOptionalParameter(LootContextParams.ATTACKING_ENTITY,source.getEntity())
                .withOptionalParameter(LootContextParams.DIRECT_ATTACKING_ENTITY,source.getDirectEntity())
                .create(LootContextParamSets.ENTITY);
        // Stable entity identity prevents restart/re-entry rerolls; native loot owns the chance.
        long seed=mob.getUUID().getMostSignificantBits()^mob.getUUID().getLeastSignificantBits()^profile.seed();
        if(seed==0)seed=0x4e5852454c49434cL;
        for(ItemStack drop:table.getRandomItems(params,seed))if(NexusArtifacts.isArtifact(drop)){
            mob.spawnAtLocation(level,drop.copyWithCount(1));return;
        }
    }
}
