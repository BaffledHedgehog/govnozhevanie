package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Pinned player's spear through real native projectile damage and AFTER_DAMAGE callbacks. */
final class NexusReactiveDefenseChecks {
    static void run(ServerLevel level,List<String> checks){
        final NexusAbility saved;
        try(var stream=NexusReactiveDefenseChecks.class.getResourceAsStream("/nexus-projectile-defense.json")){
            require(stream!=null,"missing pinned spear regression fixture");
            var json=com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(stream,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            saved=NexusJson.decode(NexusAbility.CODEC,json.get("ability"),level.registryAccess());
        }catch(java.io.IOException failure){throw new RuntimeException(failure);}
        var profile=new GameProfile(UUID.randomUUID(),"GV2ArrowRelic");
        ProbeActors.create(level,profile).discard(); // Ledger identity; FakePlayer itself is invulnerable.
        var actor=new VulnerableProbePlayer(level,profile);new ProbePackets(actor);
        actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        actor.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(100);
        var pos=new Vec3(level.getRespawnData().pos().getX()+.5,level.getMaxY()-24,level.getRespawnData().pos().getZ()+.5);
        actor.setPos(pos);
        var animal=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);
        var skeleton=EntityTypes.SKELETON.create(level,EntitySpawnReason.COMMAND);
        var arrow=EntityTypes.ARROW.create(level,EntitySpawnReason.COMMAND);
        require(animal!=null&&skeleton!=null&&arrow!=null,"native skeleton arrow fixture");
        animal.setPos(pos.add(2,0,0));skeleton.setPos(pos.add(4,0,0));arrow.setOwner(skeleton);level.addFreshEntity(animal);
        long oldTime=level.getGameTime();var clock=(net.minecraft.world.level.storage.ServerLevelData)level.getLevelData();
        try{
            var stack=new ItemStack(Items.DIAMOND_SPEAR);stack.set(Content.NEXUS_ABILITY,saved);
            NexusArtifacts.applyArtifact(stack,new NexusArtifacts.Stats(0,0,0,0,1));
            require(loreCount(stack,"short_target")==1&&loreCount(stack,"short_range")==1,"search target/filter/range hidden in lore");
            actor.setItemSlot(EquipmentSlot.MAINHAND,stack);
            for(int i=0;i<16&&!animal.hasEffect(MobEffects.RESISTANCE);i++){
                clock.setGameTime(oldTime+i*40);hit(level,actor,arrow,skeleton);
            }
            require(!actor.hasEffect(MobEffects.RESISTANCE)&&animal.hasEffect(MobEffects.RESISTANCE),"pinned original spear no longer reproduces animal-target bug");
            animal.removeAllEffects();clock.setGameTime(oldTime+1000);
            NexusArtifacts.refreshLegacy(stack,level.getServer());
            var repaired=stack.get(Content.NEXUS_ABILITY);
            require(repaired.effects().getFirst().target().mode()==Target.SELF&&repaired.effects().getFirst().position().mode()==Position.SELF_FEET,"saved spear not repaired to bearer");
            require(repaired.effects().getFirst().action().equals(saved.effects().getFirst().action())&&repaired.conditions().equals(saved.conditions())&&repaired.cooldownTicks()==saved.cooldownTicks(),"repair changed chance/cooldown/power/duration");
            var lore=stack.get(DataComponents.LORE);
            for(int i=0;i<40;i++)NexusArtifacts.refreshLegacy(stack,level.getServer());
            require(lore.equals(stack.get(DataComponents.LORE))&&loreCount(stack,"short_owner")==1&&loreCount(stack,"short_target")==0,"repaired owner lore duplicates or remains stale");
            for(int i=0;i<16&&!actor.hasEffect(MobEffects.RESISTANCE);i++){
                clock.setGameTime(oldTime+1000+i*40);hit(level,actor,arrow,skeleton);
            }
            var effect=actor.getEffect(MobEffects.RESISTANCE);
            require(effect!=null&&effect.getAmplifier()==6&&effect.getDuration()==2070,"native skeleton arrow did not grant exact resistance6 for2070 ticks");
            require(!animal.hasEffect(MobEffects.RESISTANCE),"repaired protection still buffs nearby animal");
            reset(actor);float health=actor.getHealth();actor.hurtServer(level,level.damageSources().arrow(arrow,skeleton),4);
            require(actor.getHealth()==health,"native granted resistance does not mitigate the following arrow");
            actor.removeAllEffects();clock.setGameTime(oldTime+2000);reset(actor);
            actor.hurtServer(level,level.damageSources().mobAttack(skeleton),4);
            require(!actor.hasEffect(MobEffects.RESISTANCE),"projectile trigger also activates on melee");
            actor.setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);actor.getInventory().setItem(9,stack);
            clock.setGameTime(oldTime+2040);hit(level,actor,arrow,skeleton);
            require(!actor.hasEffect(MobEffects.RESISTANCE),"unequipped spear activates from inventory");
            actor.getInventory().setItem(9,ItemStack.EMPTY);actor.setItemSlot(EquipmentSlot.OFFHAND,stack);
            for(int i=0;i<16&&!actor.hasEffect(MobEffects.RESISTANCE);i++){
                clock.setGameTime(oldTime+2100+i*40);hit(level,actor,arrow,skeleton);
            }
            require(actor.hasEffect(MobEffects.RESISTANCE),"offhand defense cannot receive projectile trigger");
            var originalEffect=saved.effects().getFirst();
            var heal=new Effect(originalEffect.position(),originalEffect.target(),new ActionSpec(Kind.HEAL,Identifier.withDefaultNamespace("stone"),new Parameters(6,40,1,1)));
            var manual=new NexusAbility("use_air",saved.conditions(),List.of(heal),saved.cooldownTicks());
            require(NexusRelicPolicy.ownerProtection(manual)==manual,"manual animal support was changed into self protection");
            var harmful=new Effect(originalEffect.position(),originalEffect.target(),new ActionSpec(Kind.MOB_EFFECT,Identifier.withDefaultNamespace("poison"),new Parameters(1,200,1,1)));
            var attack=new NexusAbility("hurt_projectile",saved.conditions(),List.of(harmful),21);
            require(NexusRelicPolicy.ownerProtection(attack)==attack,"hostile retaliation redirected at owner");
            var prepared=NexusAbilityMetrics.prepare(saved,stack,false);
            require(prepared.effects().getFirst().target().mode()==Target.SELF,"new item generation still assigns defense to animals");
            checks.add("pinned saved spear: native skeleton-arrow damage reproduces resistance on nearby cow, then legacy repair grants bearer amplifier6 for2070 ticks at original96.2615% chance/cooldown21; real damage mitigation, offhand, wrong-damage/inventory guards, new preparation and idempotent explicit-target lore");
        }finally{actor.discard();animal.discard();skeleton.discard();arrow.discard();clock.setGameTime(oldTime);}
    }
    private static long loreCount(ItemStack stack,String suffix){return stack.getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines().stream().filter(c->c.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr&&tr.getKey().equals("item.govnoshevanie2.nexus_ability."+suffix)).count();}
    private static void reset(VulnerableProbePlayer actor){actor.setHealth(actor.getMaxHealth());actor.setInvulnerableTime(0);actor.damageCooldownTime=0;}
    private static void hit(ServerLevel level,VulnerableProbePlayer actor,net.minecraft.world.entity.projectile.arrow.AbstractArrow arrow,LivingEntity owner){
        reset(actor);require(actor.hurtServer(level,level.damageSources().arrow(arrow,owner),4),"native skeleton projectile damage was not accepted");
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
