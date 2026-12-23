package dev.govnoshevanie2;

import com.mojang.serialization.*;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.projectile.EvokerFangs;
import net.minecraft.world.effect.*;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import java.util.Set;

/** Native bounded programs replace generated mcfunctions; no command interpreter or selectors. */
public record NexusEnchantmentEffect(List<Operation> operations,float chance) {
    private static final Set<String> KINDS=Set.of("blink","vortex","shove","second_wind","heal","poison","slow","weakness","flash","glow","awakening","self_buff","march","totem","fire","extinguish","lightning","thunder","fangs","fang_arc","fang_wall","xp","xp_rain","harvest","webbreak","thaw","frostpath","echo","whisper","chord","choir","duet","rain","dome","aura","rings","crosses","stars","downspiral","gamma","shards","firework","cloud","flavor","recolor","oath","farewell");
    public record Operation(String kind,float power,int duration) {
        static final Codec<Operation> CODEC=RecordCodecBuilder.create(i->i.group(Codec.STRING.validate(k->KINDS.contains(k)?DataResult.success(k):DataResult.error(()->"Unknown Nexus operation: "+k)).fieldOf("kind").forGetter(Operation::kind),
                Codec.floatRange(0,Float.MAX_VALUE).fieldOf("power").forGetter(Operation::power),Codec.intRange(1,Integer.MAX_VALUE).fieldOf("duration").forGetter(Operation::duration)).apply(i,Operation::new));
    }
    public static final MapCodec<NexusEnchantmentEffect> CODEC=RecordCodecBuilder.mapCodec(i->i.group(
            Operation.CODEC.listOf().validate(ops->ops.isEmpty()?DataResult.error(()->"Empty Nexus program"):DataResult.success(ops)).fieldOf("operations").forGetter(NexusEnchantmentEffect::operations),
            Codec.floatRange(0,1).fieldOf("chance").forGetter(NexusEnchantmentEffect::chance)).apply(i,NexusEnchantmentEffect::new));
    private static final ThreadLocal<Boolean> ACTIVE=ThreadLocal.withInitial(()->false);
    public void apply(ServerLevel level,int enchantmentLevel,EnchantedItemInUse item,Entity target,Vec3 at){
        if(ACTIVE.get()||target.isRemoved()||level.getRandom().nextFloat()>=chance)return;
        ACTIVE.set(true);try{for(var op:operations)run(level,item.owner(),target,at,op,enchantmentLevel,1);NexusAbilityFeedback.play(level,item.owner(),feedbackPosition(item.owner(),target,at),hashCode());}finally{ACTIVE.remove();}
    }
    /** Applies a saved item action through the same bounded native operations as enchantments. */
    public void applyAction(ServerLevel level,LivingEntity owner,Entity target,Vec3 at){applyAction(level,owner,target,at,1);}
    public void applyAction(ServerLevel level,LivingEntity owner,Entity target,Vec3 at,double strength){
        if(ACTIVE.get()||target.isRemoved()||level.getRandom().nextFloat()>=chance)return;
        ACTIVE.set(true);try{for(var op:operations)run(level,owner,target,at,op,1,strength);NexusAbilityFeedback.play(level,owner,feedbackPosition(owner,target,at),hashCode());}finally{ACTIVE.remove();}
    }
    private Vec3 feedbackPosition(LivingEntity owner,Entity target,Vec3 at){
        for(var op:operations)switch(op.kind()){
            case "heal","second_wind","self_buff","march","totem","xp","xp_rain" -> {return owner==null?at:owner.position();}
            case "blink","vortex","shove","poison","slow","weakness","flash","glow","awakening","fire","extinguish" -> {return target.position();}
            case "lightning","thunder","fangs","fang_arc","fang_wall","harvest","webbreak","thaw","frostpath" -> {return at;}
            default -> { }
        }
        return at;
    }
    private static void run(ServerLevel level,LivingEntity owner,Entity target,Vec3 at,Operation op,int enchantmentLevel,double strength){
        float power=(float)Math.min(Float.MAX_VALUE,Math.max(0,op.power()*(1+.1*(enchantmentLevel-1))*strength));
        int ticks=(int)Math.min(Integer.MAX_VALUE,Math.max(0,op.duration()*strength));
        float resistance=AdvancedEnchantmentResistance.scale(target);
        int duration=(int)(ticks*resistance);
        var random=level.getRandom();
        switch(op.kind()){
            case "blink" -> {if(target instanceof LivingEntity living&&resistance>0){
                Vec3 origin=target.position();
                for(int attempt=0;attempt<16;attempt++){
                    var destination=origin.add((random.nextDouble()*power*2-power)*resistance,
                            (random.nextInt(9)-4)*resistance,(random.nextDouble()*power*2-power)*resistance);
                    if(destination.distanceToSqr(origin)>1e-8&&NexusTeleports.grounded(level,living,destination))break;
                }
            }}
            case "vortex","shove" -> {if(owner!=null&&resistance>0){var delta=owner.position().subtract(target.position()).normalize().scale(power*.12*resistance*(op.kind().equals("shove")?-1:1));target.push(delta.x,.15*resistance,delta.z);target.syncVelocity=true;}}
            case "second_wind","heal" -> {if(owner!=null)owner.heal(power);}
            case "poison" -> effect(target,MobEffects.POISON,duration,(int)power/8);
            case "slow" -> effect(target,MobEffects.SLOWNESS,duration,(int)power/5);
            case "weakness" -> effect(target,MobEffects.WEAKNESS,duration,(int)power/8);
            case "flash" -> effect(target,MobEffects.BLINDNESS,(int)(ticks*resistance),0);
            case "glow","awakening" -> effect(target,MobEffects.GLOWING,duration,0);
            case "self_buff","march" -> {if(owner!=null)effect(owner,MobEffects.SPEED,ticks,Math.max(0,(int)Math.min(Integer.MAX_VALUE,power/8d)));}
            case "totem" -> {if(owner!=null){effect(owner,MobEffects.ABSORPTION,ticks,Math.max(0,(int)Math.min(Integer.MAX_VALUE,power/8d)));level.broadcastEntityEvent(owner,(byte)35);}}
            case "fire" -> {if(resistance>0)target.igniteForSeconds((ticks/20f)*resistance);}
            case "extinguish" -> target.clearFire();
            case "lightning","thunder" -> {var bolt=EntityTypes.LIGHTNING_BOLT.create(level,EntitySpawnReason.TRIGGERED);if(bolt!=null){bolt.snapTo(at);bolt.setVisualOnly(true);level.addFreshEntity(bolt);}if(resistance>0)target.hurtServer(level,level.damageSources().lightningBolt(),power*resistance);}
            case "fangs","fang_arc","fang_wall" -> {
                int count=(int)Math.min(Integer.MAX_VALUE,1d+power/3d);
                NexusAbilityJobs.submit(level,new java.util.function.BooleanSupplier(){int index;
                    public boolean getAsBoolean(){
                        int i=index++;double angle=i*Math.PI/4;var p=at.add(Math.cos(angle)*2,0,Math.sin(angle)*2);
                        if(level.hasChunkAt(BlockPos.containing(p))){
                            var fang=new EvokerFangs(level,p.x,p.y,p.z,(float)angle,0,owner);
                            fang.addTag("gv2.nexus_enchantment");level.addFreshEntity(fang);
                        }
                        return index>=count;
                    }});
            }
            case "xp","xp_rain" -> {if(owner!=null){var orb=new ExperienceOrb(level,owner.getX(),owner.getY(),owner.getZ(),(int)Math.min(Integer.MAX_VALUE,1d+power));level.addFreshEntity(orb);}}
            case "harvest","webbreak","thaw","frostpath" -> terrain(level,BlockPos.containing(at),op.kind());
            case "echo","whisper","chord","choir","duet" -> level.playSound(null,BlockPos.containing(at),SoundEvents.AMETHYST_BLOCK_CHIME,SoundSource.PLAYERS,.6f,.5f+random.nextFloat()*1.5f);
            case "rain","dome","aura","rings","crosses","stars","downspiral","gamma","shards","firework","cloud","flavor","recolor","oath","farewell" -> particles(level,at,op.kind(),power);
            default -> throw new IllegalStateException("Unknown native Nexus enchantment operation: "+op.kind());
        }
    }
    private static void effect(Entity target,net.minecraft.core.Holder<MobEffect> effect,int ticks,int strength){if(ticks>0&&target instanceof LivingEntity living)living.addEffect(new MobEffectInstance(effect,ticks,strength));}
    private static void particles(ServerLevel level,Vec3 at,String kind,float power){
        // Cosmetic magnitude never justifies an unbounded particle job.
        int count=(int)Math.min(32,8d+power);
        var type=kind.equals("firework")?ParticleTypes.FIREWORK:kind.equals("shards")?ParticleTypes.END_ROD:ParticleTypes.ENCHANT;
        NexusAbilityJobs.submit(level,new java.util.function.BooleanSupplier(){int index;
            public boolean getAsBoolean(){int i=index++;double angle=i*Math.PI*2/count,r=Math.min(2.5,1+power*.08);
                double y=kind.equals("downspiral")?i*.08:kind.equals("dome")?Math.sin(angle)*r:.2;
                Vec3 p=NexusAbilityRuntime.bounded(at.add(Math.cos(angle)*r,y,Math.sin(angle)*r),level);
                level.sendParticles(type,p.x,p.y,p.z,1,0,0,0,0);
                return index>=count;
            }});
    }
    private static void terrain(ServerLevel level,BlockPos center,String kind){
        for(int z=-1;z<=1;z++)for(int x=-1;x<=1;x++){
            var pos=center.offset(x,-1,z);if(!level.hasChunkAt(pos))continue;var state=level.getBlockState(pos);
            if(kind.equals("webbreak")&&state.is(Blocks.COBWEB))level.destroyBlock(pos,true);
            if(kind.equals("thaw")&&(state.is(Blocks.ICE)||state.is(Blocks.FROSTED_ICE)))level.setBlock(pos,Blocks.WATER.defaultBlockState(),3);
            if(kind.equals("frostpath")&&state.is(Blocks.WATER))level.setBlock(pos,Blocks.FROSTED_ICE.defaultBlockState(),3);
            if(kind.equals("harvest")&&state.getBlock() instanceof net.minecraft.world.level.block.CropBlock crop&&crop.isMaxAge(state))level.destroyBlock(pos,true);
        }
    }
}
