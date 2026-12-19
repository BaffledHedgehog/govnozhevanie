package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.item.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.effect.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.Vec3;
import net.minecraft.sounds.*;
import java.util.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Typed native actions; large requests complete through fair resumable jobs. */
public final class NexusAbilityEffects {
    private record ModifierKey(ServerLevel level,UUID actor,Holder<Attribute> attribute,Identifier modifier) {}
    private record Timed(ModifierKey key,long expiry,long sequence) {}
    private static long sequence;
    private static final NavigableSet<Timed> TEMPORARY=new TreeSet<>(Comparator.comparingLong(Timed::expiry).thenComparingLong(Timed::sequence));
    private static final Map<ModifierKey,Timed> LATEST=new HashMap<>();
    private NexusAbilityEffects() {}
    public static void initialize(){
        ServerTickEvents.END_SERVER_TICK.register(server->expire(server.overworld().getGameTime()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{TEMPORARY.clear();LATEST.clear();sequence=0;});
    }
    static void trackExpiry(ServerLevel level,LivingEntity actor,Holder<Attribute> attribute,Identifier modifier,long expiry){
        var key=new ModifierKey(level,actor.getUUID(),attribute,modifier);
        var ticket=new Timed(key,expiry,sequence++);var previous=LATEST.put(key,ticket);
        if(previous!=null)TEMPORARY.remove(previous);
        TEMPORARY.add(ticket);
    }
    static void expire(long tick){
        int work=0;
        while(!TEMPORARY.isEmpty()&&TEMPORARY.first().expiry()<=tick&&work++<32){
            var ticket=TEMPORARY.pollFirst();var key=ticket.key();
            if(!LATEST.remove(key,ticket))continue;
            var entity=key.level().getEntity(key.actor());
            if(entity instanceof LivingEntity living){var attribute=living.getAttribute(key.attribute());if(attribute!=null)attribute.removeModifier(key.modifier());}
        }
    }
    public static void apply(ActionSpec action,LivingEntity actor,Entity target,Vec3 at,ItemStack item){
        if(!(actor.level() instanceof ServerLevel level)||!level.hasChunkAt(BlockPos.containing(at)))return;
        Entity victim=target==null?actor:target;LivingEntity living=victim instanceof LivingEntity l?l:null;
        var p=action.parameters();float power=(float)Math.min(Float.MAX_VALUE,p.power());int ticks=p.duration();
        if(action.kind().block()&&!loadedArea(level,at,2))return;
        var pos=BlockPos.containing(at);var view=new LoadedCollisionView(level);var block=view.getBlockState(pos);
        switch(action.kind()){
            // Furnace ratings are consumed by the native cooking/XP hooks, before result retrieval.
            case SMELT_OUTPUT,SMELT_EXPERIENCE,SMELT_SPEED -> {}
            case ACTIVE_ACTION->NexusActiveActions.cast(action,actor,at,item);
            case HEAL->{if(living!=null)living.heal(power);}
            case DAMAGE,MAGIC_DAMAGE->{if(living!=null)living.hurtServer(level,action.kind()==Kind.MAGIC_DAMAGE?level.damageSources().indirectMagic(actor,actor):level.damageSources().mobAttack(actor),power);}
            case FIRE->victim.igniteForSeconds(ticks/20f);
            case EXTINGUISH->victim.clearFire();
            case FREEZE->victim.setTicksFrozen(ticks);
            case CLEAR_FREEZE->victim.setTicksFrozen(0);
            case AIR->victim.setAirSupply((int)Math.min(victim.getMaxAirSupply(),victim.getAirSupply()+p.power()));
            case FOOD->{if(living instanceof Player player)player.getFoodData().eat(new net.minecraft.world.food.FoodProperties(integer(p.power()),power,true));}
            case SATURATION->{if(living instanceof Player player)player.getFoodData().setSaturation(Math.min(player.getFoodData().getFoodLevel(),player.getFoodData().getSaturationLevel()+power));}
            case EXHAUSTION->{if(living instanceof Player player)player.getFoodData().addExhaustion(power);}
            case XP->{if(living instanceof Player player)player.giveExperiencePoints((int)Math.min(Integer.MAX_VALUE,p.power()));}
            case REPAIR->{if(item.isDamageableItem())item.setDamageValue((int)Math.max(0,item.getDamageValue()-p.power()));}
            case DAMAGE_ITEM->{if(item.isDamageableItem())item.setDamageValue((int)Math.min(item.getMaxDamage()-1,item.getDamageValue()+p.power()));}
            case PUSH,PULL,LAUNCH,DASH,VORTEX->{Vec3 direction=action.kind()==Kind.DASH?actor.getLookAngle():victim.position().subtract(actor.position()).normalize();if(action.kind()==Kind.PULL||action.kind()==Kind.VORTEX)direction=direction.scale(-1);if(action.kind()==Kind.LAUNCH)direction=new Vec3(0,1,0);victim.push(direction.x*power,direction.y*power,direction.z*power);victim.syncVelocity=true;}
            case TELEPORT,BLINK->{if(living!=null&&LoadedCollisionView.isClear(level,living,living.getBoundingBox().move(at.subtract(living.position()))))living.randomTeleport(at.x,at.y,at.z,true,state->state.canOcclude());}
            case SWAP->{if(living!=null&&living!=actor){Vec3 old=actor.position(),destination=living.position();
                if(LoadedCollisionView.isClear(level,actor,actor.getBoundingBox().move(destination.subtract(old)))&&LoadedCollisionView.isClear(level,living,living.getBoundingBox().move(old.subtract(destination)))){
                    boolean first=actor.teleportTo(level,destination.x,destination.y,destination.z,Set.of(),actor.getYRot(),actor.getXRot(),true);
                    if(first&&!living.teleportTo(level,old.x,old.y,old.z,Set.of(),living.getYRot(),living.getXRot(),true))actor.teleportTo(level,old.x,old.y,old.z,Set.of(),actor.getYRot(),actor.getXRot(),true);
                }
            }}
            case LOOK->{if(victim instanceof Mob mob)mob.getLookControl().setLookAt(actor,60,60);}
            case MOB_EFFECT->{if(living!=null)BuiltInRegistries.MOB_EFFECT.get(action.registryId()).ifPresent(effect->living.addEffect(new MobEffectInstance(effect,ticks,integer(p.power()))));}
            case CLEAR_EFFECT->{if(living!=null)BuiltInRegistries.MOB_EFFECT.get(action.registryId()).ifPresent(living::removeEffect);}
            case CLEAR_ALL_EFFECTS->{if(living!=null)living.removeAllEffects();}
            case ATTRIBUTE->{if(living!=null)BuiltInRegistries.ATTRIBUTE.get(action.registryId()).ifPresent(attribute->{var instance=living.getAttribute(attribute);if(instance==null)return;var id=Govnoshevanie2.id("ability/"+Integer.toUnsignedString(action.hashCode(),36));if(instance.hasModifier(id))return;instance.addTransientModifier(new AttributeModifier(id,p.power(),AttributeModifier.Operation.ADD_MULTIPLIED_BASE));trackExpiry(level,living,attribute,id,level.getServer().overworld().getGameTime()+ticks);});}
            case PROJECTILE,ENTITY->{var profile=NexusEntitySpawning.profile(level,level.getSeed());repeat(level,p.count(),()->{
                var spawned=NexusEntitySpawning.create(level,action.registryId(),at,profile);if(spawned==null)return;
                if(action.kind()==Kind.PROJECTILE){var look=actor.getLookAngle();if(spawned instanceof net.minecraft.world.entity.projectile.Projectile projectile){projectile.setOwner(actor);projectile.shoot(look.x,look.y,look.z,(float)Math.min(Float.MAX_VALUE,p.power()),0);}else spawned.setDeltaMovement(look.scale(p.power()));}
                if(spawned instanceof net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball)NexusArtifactProjectiles.mark(spawned,actor,action);NexusEntitySpawning.addExplicit(level,spawned,action.registryId());});}
            case ITEM->{var type=BuiltInRegistries.ITEM.getValue(action.registryId());if(type!=null&&type!=Items.AIR){int[] remaining={p.count()};NexusAbilityJobs.submit(level,()->{if(remaining[0]<=0)return true;int amount=Math.min(remaining[0],type.getDefaultMaxStackSize());remaining[0]-=amount;var entity=new ItemEntity(level,at.x,at.y,at.z,new ItemStack(type,amount));NexusEntitySpawning.addExplicit(level,entity,Identifier.withDefaultNamespace("item"));return remaining[0]==0;});}}
            case LIGHTNING->repeat(level,p.count(),()->{var bolt=EntityTypes.LIGHTNING_BOLT.create(level,EntitySpawnReason.TRIGGERED);if(bolt!=null){bolt.snapTo(at);NexusEntitySpawning.addExplicit(level,bolt,Identifier.withDefaultNamespace("lightning_bolt"));}});

            case EXPLOSION->NexusAbilityJobs.explosion(actor,at,p.radius(),p.power());
            case BREAK_BLOCK->{if(!block.hasBlockEntity()&&block.getDestroySpeed(view,pos)>=0)level.destroyBlock(pos,true,actor);}
            case PLACE_BLOCK->{var type=BuiltInRegistries.BLOCK.getValue(action.registryId());if(type!=null&&block.canBeReplaced())replaceBlock(level,pos,type.defaultBlockState(),actor,item);}
            case FALLING_BLOCK->{if(!block.isAir()&&!block.hasBlockEntity()&&block.getDestroySpeed(view,pos)>=0&&loadedArea(level,at,2)){var falling=EntityTypes.FALLING_BLOCK.create(level,EntitySpawnReason.TRIGGERED);if(falling!=null){var data=new net.minecraft.nbt.CompoundTag();data.put("BlockState",net.minecraft.nbt.NbtUtils.writeBlockState(block));data.putInt("Time",1);falling.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess(),data));falling.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+.5);falling.setDeltaMovement(actor.getLookAngle().scale(p.power()));level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);if(!NexusEntitySpawning.addExplicit(level,falling,Identifier.withDefaultNamespace("falling_block")))level.setBlock(pos,block,3);}}}
            case GROW->{if(block.getBlock() instanceof CropBlock crop)level.setBlock(pos,crop.getStateForAge(crop.getMaxAge()),3);}
            case HARVEST->{if(block.getBlock() instanceof CropBlock crop&&crop.isMaxAge(block))level.destroyBlock(pos,true,actor);}
            case DRAIN_LIQUID->{if(!block.getFluidState().isEmpty()&&!block.hasBlockEntity())level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);}
            case FILL_LIQUID->{if(block.canBeReplaced())replaceBlock(level,pos,action.registryId().getPath().equals("lava")?Blocks.LAVA.defaultBlockState():Blocks.WATER.defaultBlockState(),actor,item);}
            case WEBBREAK->{if(block.is(Blocks.COBWEB))level.destroyBlock(pos,true,actor);}
            case THAW->{if(block.is(Blocks.ICE)||block.is(Blocks.FROSTED_ICE))level.setBlock(pos,Blocks.WATER.defaultBlockState(),3);}
            case FROSTPATH->{if(block.is(Blocks.WATER))level.setBlock(pos,Blocks.FROSTED_ICE.defaultBlockState(),3);}
            case RAIN,THUNDER->{var weather=level.getWeatherData();weather.setClearWeatherTime(0);weather.setRaining(true);weather.setRainTime(ticks);if(action.kind()==Kind.THUNDER){weather.setThundering(true);weather.setThunderTime(ticks);}}
            case TIME->level.dimensionType().defaultClock().ifPresent(clock->level.clockManager().addTicks(clock,(int)Math.min(Integer.MAX_VALUE,p.power())));
            case SOUND->{var sound=BuiltInRegistries.SOUND_EVENT.getValue(action.registryId());if(sound!=null)level.playSound(null,pos,sound,SoundSource.PLAYERS,.6f,.5f+Math.min(1.5f,power));}
            case PARTICLES->repeat(level,p.count(),()->level.sendParticles(ParticleTypes.ENCHANT,at.x,at.y,at.z,1,p.radius(),.5,p.radius(),.03));
            case SLOW_FALL,SHIELD,TOTEM,GLOW,BLIND,WEAKEN,SPEED->{if(living!=null){var effect=switch(action.kind()){case SLOW_FALL->MobEffects.SLOW_FALLING;case SHIELD->MobEffects.RESISTANCE;case TOTEM->MobEffects.ABSORPTION;case GLOW->MobEffects.GLOWING;case BLIND->MobEffects.BLINDNESS;case WEAKEN->MobEffects.WEAKNESS;default->MobEffects.SPEED;};living.addEffect(new MobEffectInstance(effect,ticks,integer(p.power())));}}
            case FANGS->repeat(level,p.count(),()->{var fang=new net.minecraft.world.entity.projectile.EvokerFangs(level,at.x,at.y,at.z,actor.getYRot(),0,actor);NexusArtifactProjectiles.mark(fang,actor,action);NexusEntitySpawning.addExplicit(level,fang,Identifier.withDefaultNamespace("evoker_fangs"));});
            case SET_HEALTH->{if(living!=null)living.setHealth(power);}
            case ABSORPTION->{if(living!=null){var attribute=living.getAttribute(Attributes.MAX_ABSORPTION);if(attribute!=null){var id=Govnoshevanie2.id("ability/absorption");attribute.removeModifier(id);attribute.addTransientModifier(new AttributeModifier(id,p.power(),AttributeModifier.Operation.ADD_VALUE));trackExpiry(level,living,Attributes.MAX_ABSORPTION,id,level.getServer().overworld().getGameTime()+ticks);}living.setAbsorptionAmount(power);}}
            case FEED_FULL->{if(living instanceof Player player)player.getFoodData().eat(new net.minecraft.world.food.FoodProperties(20,power,true));}
            case REMOVE_FIRE_RESISTANCE->{if(living!=null)living.removeEffect(MobEffects.FIRE_RESISTANCE);}
            case ATTR_ADD,ATTR_MULTIPLY_TOTAL->{if(living!=null)BuiltInRegistries.ATTRIBUTE.get(action.registryId()).ifPresent(attribute->{var instance=living.getAttribute(attribute);if(instance!=null){var id=Govnoshevanie2.id("ability/"+Integer.toUnsignedString(action.hashCode(),36));instance.removeModifier(id);instance.addTransientModifier(new AttributeModifier(id,p.power(),action.kind()==Kind.ATTR_ADD?AttributeModifier.Operation.ADD_VALUE:AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));trackExpiry(level,living,attribute,id,level.getServer().overworld().getGameTime()+ticks);}});}
            case INVERT_MOTION->{victim.setDeltaMovement(victim.getDeltaMovement().scale(-1));victim.syncVelocity=true;}
            case STOP_MOTION->{victim.setDeltaMovement(Vec3.ZERO);victim.syncVelocity=true;}
            case VELOCITY_LOOK->{victim.setDeltaMovement(actor.getLookAngle().scale(p.power()));victim.syncVelocity=true;}
            case DISMOUNT->victim.stopRiding();
            case MOUNT->{if(victim!=actor)actor.startRiding(victim,true,false);}
            case LEASH->{if(victim instanceof Leashable leash&&victim!=actor&&leash.canHaveALeashAttachedTo(actor))leash.setLeashedTo(actor,true);}
            case UNLEASH->{if(victim instanceof Leashable leash)leash.dropLeash();}
            case ANGER->{if(victim instanceof Mob mob&&mob!=actor){mob.setTarget(actor);if(mob instanceof NeutralMob neutral){neutral.startPersistentAngerTimer();neutral.setPersistentAngerEndTime(level.getGameTime()+ticks);}}}
            case AGE->{if(victim instanceof AgeableMob ageable)ageable.setAge(-integer(p.power()));}
            case LOVE->{if(victim instanceof net.minecraft.world.entity.animal.Animal animal)animal.setInLoveTime(ticks);}
            case SHEAR->{if(victim instanceof Shearable shearable&&shearable.readyForShearing())shearable.shear(level,SoundSource.PLAYERS,item);}
            case CROP_REPLANT->{if(block.getBlock() instanceof CropBlock crop&&crop.isMaxAge(block)){level.destroyBlock(pos,true,actor);level.setBlock(pos,crop.getStateForAge(0),3);}}
            case FERTILIZE->{if(block.getBlock() instanceof net.minecraft.world.level.block.BonemealableBlock growable&&growable.isValidBonemealTarget(level,pos,block,net.minecraft.world.level.block.BonemealSource.INTERACTION))growable.performBonemeal(level,level.getRandom(),pos,block,net.minecraft.world.level.block.BonemealSource.INTERACTION);}
            case TRANSMUTE_BLOCK->{var type=BuiltInRegistries.BLOCK.getValue(action.registryId());if(type!=null)replaceBlock(level,pos,type.defaultBlockState(),actor,item);}

        }
    }
    private static void replaceBlock(ServerLevel level,BlockPos pos,net.minecraft.world.level.block.state.BlockState replacement,LivingEntity actor,ItemStack tool){
        var old=level.getBlockState(pos);
        if(old.equals(replacement)||old.hasBlockEntity()||replacement.hasBlockEntity()||old.getDestroySpeed(level,pos)<0)return;
        // Emit old-state loot only after a successful change. Never destroy first:
        // failed placement must retain the old block and must not mint its drops.
        if(level.setBlock(pos,replacement,3)&&!old.isAir())Block.dropResources(old,level,pos,null,actor,tool);
    }
    private static int integer(double value){return (int)Math.min(Integer.MAX_VALUE,value);}
    private static void repeat(ServerLevel level,int count,Runnable action){if(count<=4){for(int i=0;i<count;i++)action.run();return;}NexusAbilityJobs.submit(level,new java.util.function.BooleanSupplier(){int remaining=count;public boolean getAsBoolean(){if(remaining--<=0)return true;action.run();return remaining==0;}});}
    private static boolean loadedArea(ServerLevel level,Vec3 at,double radius){for(int x=((int)Math.floor(at.x-radius))>>4;x<=((int)Math.floor(at.x+radius))>>4;x++)for(int z=((int)Math.floor(at.z-radius))>>4;z<=((int)Math.floor(at.z+radius))>>4;z++)if(level.getChunkSource().getChunkNow(x,z)==null)return false;return true;}
}
