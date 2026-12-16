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

/** Typed native actions. Numeric strength never increases target counts or scanned area. */
public final class NexusAbilityEffects {
    private record Timed(ServerLevel level,UUID actor,Holder<Attribute> attribute,Identifier modifier,long expiry) {}
    private static final PriorityQueue<Timed> TEMPORARY=new PriorityQueue<>(Comparator.comparingLong(Timed::expiry));
    private NexusAbilityEffects() {}
    public static void initialize(){
        ServerTickEvents.END_SERVER_TICK.register(server->{int work=0;while(!TEMPORARY.isEmpty()&&TEMPORARY.peek().expiry()<=server.getTickCount()&&work++<32){var t=TEMPORARY.poll();var e=t.level().getEntity(t.actor());if(e instanceof LivingEntity living){var a=living.getAttribute(t.attribute());if(a!=null)a.removeModifier(t.modifier());}}});
        ServerLifecycleEvents.SERVER_STOPPED.register(server->TEMPORARY.clear());
    }
    public static void apply(ActionSpec action,LivingEntity actor,Entity target,Vec3 at,ItemStack item){
        if(!(actor.level() instanceof ServerLevel level)||!level.hasChunkAt(BlockPos.containing(at)))return;
        Entity victim=target==null?actor:target;LivingEntity living=victim instanceof LivingEntity l?l:null;
        var p=action.parameters();float power=(float)Math.min(Float.MAX_VALUE,p.power());int ticks=p.duration();
        if(action.kind().block()&&!loadedArea(level,at,2))return;
        var pos=BlockPos.containing(at);var view=new LoadedCollisionView(level);var block=view.getBlockState(pos);
        switch(action.kind()){
            case HEAL->{if(living!=null)living.heal(power);}
            case DAMAGE,MAGIC_DAMAGE->{if(living!=null)living.hurtServer(level,action.kind()==Kind.MAGIC_DAMAGE?level.damageSources().indirectMagic(actor,actor):level.damageSources().mobAttack(actor),power);}
            case FIRE->victim.igniteForSeconds(ticks/20f);
            case EXTINGUISH->victim.clearFire();
            case FREEZE->victim.setTicksFrozen(Math.min(1400,ticks));
            case AIR->victim.setAirSupply((int)Math.min(victim.getMaxAirSupply(),victim.getAirSupply()+p.power()));
            case FOOD,SATURATION->{if(living instanceof Player player)player.getFoodData().eat(new net.minecraft.world.food.FoodProperties(action.kind()==Kind.FOOD?(int)Math.min(20,p.power()):0,Math.min(20,power),true));}
            case EXHAUSTION->{if(living instanceof Player player)player.getFoodData().addExhaustion(power);}
            case XP->{if(living instanceof Player player)player.giveExperiencePoints((int)Math.min(Integer.MAX_VALUE,p.power()));}
            case REPAIR->{if(item.isDamageableItem())item.setDamageValue((int)Math.max(0,item.getDamageValue()-p.power()));}
            case DAMAGE_ITEM->{if(item.isDamageableItem())item.setDamageValue((int)Math.min(item.getMaxDamage()-1,item.getDamageValue()+p.power()));}
            case PUSH,PULL,LAUNCH,DASH,VORTEX->{Vec3 direction=action.kind()==Kind.DASH?actor.getLookAngle():victim.position().subtract(actor.position()).normalize();if(action.kind()==Kind.PULL||action.kind()==Kind.VORTEX)direction=direction.scale(-1);if(action.kind()==Kind.LAUNCH)direction=new Vec3(0,1,0);victim.push(direction.x*Math.min(4,power),direction.y*Math.min(4,power),direction.z*Math.min(4,power));victim.syncVelocity=true;}
            case TELEPORT,BLINK->{if(living!=null&&LoadedCollisionView.isClear(level,living,living.getBoundingBox().move(at.subtract(living.position()))))living.randomTeleport(at.x,at.y,at.z,true,state->state.canOcclude());}
            case SWAP->{if(living!=null&&living!=actor){Vec3 old=actor.position(),destination=living.position();
                if(LoadedCollisionView.isClear(level,actor,actor.getBoundingBox().move(destination.subtract(old)))&&LoadedCollisionView.isClear(level,living,living.getBoundingBox().move(old.subtract(destination)))){
                    boolean first=actor.teleportTo(level,destination.x,destination.y,destination.z,Set.of(),actor.getYRot(),actor.getXRot(),true);
                    if(first&&!living.teleportTo(level,old.x,old.y,old.z,Set.of(),living.getYRot(),living.getXRot(),true))actor.teleportTo(level,old.x,old.y,old.z,Set.of(),actor.getYRot(),actor.getXRot(),true);
                }
            }}
            case LOOK->{if(victim instanceof Mob mob)mob.getLookControl().setLookAt(actor,60,60);}
            case MOB_EFFECT->{if(living!=null)BuiltInRegistries.MOB_EFFECT.get(action.registryId()).ifPresent(effect->living.addEffect(new MobEffectInstance(effect,ticks,(int)Math.min(255,p.power()))));}
            case CLEAR_EFFECT->{if(living!=null)BuiltInRegistries.MOB_EFFECT.get(action.registryId()).ifPresent(living::removeEffect);}
            case CLEAR_ALL_EFFECTS->{if(living!=null)living.removeAllEffects();}
            case ATTRIBUTE->{if(living!=null&&TEMPORARY.size()<1024)BuiltInRegistries.ATTRIBUTE.get(action.registryId()).ifPresent(attribute->{var instance=living.getAttribute(attribute);if(instance==null)return;var id=Govnoshevanie2.id("ability/"+Integer.toUnsignedString(action.hashCode(),36));if(instance.hasModifier(id))return;instance.addTransientModifier(new AttributeModifier(id,p.power(),AttributeModifier.Operation.ADD_MULTIPLIED_BASE));TEMPORARY.add(new Timed(level,living.getUUID(),attribute,id,(long)level.getServer().getTickCount()+ticks));});}
            case PROJECTILE,ENTITY->{var profile=NexusEntitySpawning.profile(level,level.getSeed());for(int i=0;i<Math.min(2,p.count());i++){if(!NexusEcology.canSpawn(level,action.registryId(),at))break;var spawned=NexusEntitySpawning.create(level,action.registryId(),at,profile);if(spawned==null)break;if(!NexusEntitySpawning.clear(level,spawned)){NexusEntitySpawning.discardGraph(spawned);break;}if(action.kind()==Kind.PROJECTILE){if(spawned instanceof net.minecraft.world.entity.projectile.Projectile projectile)projectile.setOwner(actor);var look=actor.getLookAngle();if(spawned instanceof net.minecraft.world.entity.projectile.Projectile projectile)projectile.shoot(look.x,look.y,look.z,(float)Math.min(5,Math.max(1,p.power())),0);else spawned.setDeltaMovement(look.scale(Math.min(5,Math.max(1,p.power()))));}NexusEntitySpawning.addManaged(level,spawned,action.registryId());}}
            case ITEM->{var type=BuiltInRegistries.ITEM.getValue(action.registryId());if(type!=null&&type!=Items.AIR){var id=Identifier.withDefaultNamespace("item");if(NexusEcology.canSpawn(level,id,at)){var entity=new ItemEntity(level,at.x,at.y,at.z,new ItemStack(type,Math.min(p.count(),type.getDefaultMaxStackSize())));NexusEcology.mark(level,entity,id);level.addFreshEntity(entity);}}}
            case LIGHTNING->{var id=Identifier.withDefaultNamespace("lightning_bolt");if(NexusEcology.canSpawn(level,id,at)){var bolt=EntityTypes.LIGHTNING_BOLT.create(level,EntitySpawnReason.TRIGGERED);if(bolt!=null){bolt.snapTo(at);NexusEcology.mark(level,bolt,id);level.addFreshEntity(bolt);}}}
            case EXPLOSION->{double radius=Math.min(4,Math.max(.1,p.radius()));if(loadedArea(level,at,radius+2))level.explode(actor,at.x,at.y,at.z,(float)radius,Level.ExplosionInteraction.NONE);}
            case BREAK_BLOCK->{if(!block.hasBlockEntity()&&block.getDestroySpeed(view,pos)>=0)level.destroyBlock(pos,true,actor);}
            case PLACE_BLOCK->{var type=BuiltInRegistries.BLOCK.getValue(action.registryId());if(type!=null&&!type.defaultBlockState().hasBlockEntity()&&block.canBeReplaced())level.setBlock(pos,type.defaultBlockState(),3);}
            case FALLING_BLOCK->{if(!block.isAir()&&!block.hasBlockEntity()&&block.getDestroySpeed(view,pos)>=0&&loadedArea(level,at,2)&&NexusEcology.canSpawn(level,Identifier.withDefaultNamespace("falling_block"),at)){var falling=EntityTypes.FALLING_BLOCK.create(level,EntitySpawnReason.TRIGGERED);if(falling!=null){var data=new net.minecraft.nbt.CompoundTag();data.put("BlockState",net.minecraft.nbt.NbtUtils.writeBlockState(block));data.putInt("Time",1);falling.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess(),data));falling.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+.5);NexusEcology.mark(level,falling,Identifier.withDefaultNamespace("falling_block"));falling.setDeltaMovement(actor.getLookAngle().scale(Math.min(2,p.power())));level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);level.addFreshEntity(falling);}}}
            case GROW->{if(block.getBlock() instanceof CropBlock crop)level.setBlock(pos,crop.getStateForAge(crop.getMaxAge()),3);}
            case HARVEST->{if(block.getBlock() instanceof CropBlock crop&&crop.isMaxAge(block))level.destroyBlock(pos,true,actor);}
            case DRAIN_LIQUID->{if(!block.getFluidState().isEmpty()&&!block.hasBlockEntity())level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);}
            case FILL_LIQUID->{if(block.canBeReplaced())level.setBlock(pos,action.registryId().getPath().equals("lava")?Blocks.LAVA.defaultBlockState():Blocks.WATER.defaultBlockState(),3);}
            case WEBBREAK->{if(block.is(Blocks.COBWEB))level.destroyBlock(pos,true,actor);}
            case THAW->{if(block.is(Blocks.ICE)||block.is(Blocks.FROSTED_ICE))level.setBlock(pos,Blocks.WATER.defaultBlockState(),3);}
            case FROSTPATH->{if(block.is(Blocks.WATER))level.setBlock(pos,Blocks.FROSTED_ICE.defaultBlockState(),3);}
            case RAIN,THUNDER->{var weather=level.getWeatherData();weather.setClearWeatherTime(0);weather.setRaining(true);weather.setRainTime(ticks);if(action.kind()==Kind.THUNDER){weather.setThundering(true);weather.setThunderTime(ticks);}}
            case TIME->level.dimensionType().defaultClock().ifPresent(clock->level.clockManager().addTicks(clock,(int)Math.min(24000,p.power())));
            case SOUND->{var sound=BuiltInRegistries.SOUND_EVENT.getValue(action.registryId());if(sound!=null)level.playSound(null,pos,sound,SoundSource.PLAYERS,.6f,.5f+Math.min(1.5f,power));}
            case PARTICLES->level.sendParticles(ParticleTypes.ENCHANT,at.x,at.y,at.z,Math.min(24,4+p.count()*4),p.radius(),.5,p.radius(),.03);
            case SLOW_FALL,SHIELD,TOTEM,GLOW,BLIND,WEAKEN,SPEED->{if(living!=null){var effect=switch(action.kind()){case SLOW_FALL->MobEffects.SLOW_FALLING;case SHIELD->MobEffects.RESISTANCE;case TOTEM->MobEffects.ABSORPTION;case GLOW->MobEffects.GLOWING;case BLIND->MobEffects.BLINDNESS;case WEAKEN->MobEffects.WEAKNESS;default->MobEffects.SPEED;};living.addEffect(new MobEffectInstance(effect,ticks,(int)Math.min(255,p.power())));}}
            case FANGS->new NexusEnchantmentEffect(List.of(new NexusEnchantmentEffect.Operation("fangs",Math.min(32,power),Math.min(1200,ticks))),1).applyAction(level,actor,victim,at);
        }
    }
    private static boolean loadedArea(ServerLevel level,Vec3 at,double radius){for(int x=((int)Math.floor(at.x-radius))>>4;x<=((int)Math.floor(at.x+radius))>>4;x++)for(int z=((int)Math.floor(at.z-radius))>>4;z<=((int)Math.floor(at.z+radius))>>4;z++)if(level.getChunkSource().getChunkNow(x,z)==null)return false;return true;}
}
