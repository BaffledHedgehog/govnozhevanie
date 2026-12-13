package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.function.Consumer;

/** Native loaded ammunition and spawn callbacks, spaced without duplicating inventory stacks. */
public final class Machinegun {
    public static final String ARROW_TAG="gv2_machinegun";
    private static final ThreadLocal<Volley> SHOOTING=new ThreadLocal<>();
    private static final ArrayDeque<Volley> ACTIVE=new ArrayDeque<>();
    private static final Map<LivingEntity,Integer> FIRING=new IdentityHashMap<>();
    private record Shot(Projectile projectile,ItemStack weapon,Consumer<Projectile> initialize,Vec3 eyeOffset){}
    private static final class Volley {
        final LivingEntity owner;final ServerLevel level;final ArrayList<Shot> shots=new ArrayList<>();
        int seen,next;long due;
        Volley(ServerLevel level,LivingEntity owner){this.level=level;this.owner=owner;due=level.getGameTime()+5;}
    }
    private Machinegun(){}
    public static void initialize(){
        ServerTickEvents.END_SERVER_TICK.register(server->{
            // Spawn callbacks may kill/unload an owner or start another volley.
            // Pop work before invoking them; never retain an iterator across it.
            for(int work=ACTIVE.size();work>0;work--){
                var volley=ACTIVE.pollFirst();if(volley==null)break;
                if(!volley.owner.isAlive() || volley.owner.isRemoved() || volley.owner.level()!=volley.level){finished(volley.owner);continue;}
                if(volley.level.getGameTime()<volley.due){ACTIVE.addLast(volley);continue;}
                var shot=volley.shots.get(volley.next++);
                shot.projectile.setPos(volley.owner.getEyePosition().add(shot.eyeOffset));
                Projectile.spawnProjectile(shot.projectile,volley.level,shot.weapon,shot.initialize);
                volley.due=volley.level.getGameTime()+5;
                if(volley.next<volley.shots.size() && volley.owner.isAlive() && !volley.owner.isRemoved()
                        && volley.owner.level()==volley.level)ACTIVE.addLast(volley);
                else finished(volley.owner);
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity,level)->{ACTIVE.removeIf(v->v.owner==entity);FIRING.remove(entity);});
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{ACTIVE.clear();FIRING.clear();SHOOTING.remove();});
    }
    private static void finished(LivingEntity owner){FIRING.computeIfPresent(owner,(key,count)->count<=1?null:count-1);}
    public static boolean firing(LivingEntity owner){
        var current=SHOOTING.get();return FIRING.containsKey(owner) || current!=null && current.owner==owner;
    }
    public static int level(ItemStack weapon,ServerLevel world){
        if(!(weapon.getItem() instanceof CrossbowItem))return 0;
        return EnchantmentHelper.getItemEnchantmentLevel(world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(Content.MACHINEGUN),weapon);
    }
    public static int projectileCount(int nativeCount,ItemStack weapon,net.minecraft.world.entity.Entity owner){
        return owner.level() instanceof ServerLevel world?Math.addExact(nativeCount,level(weapon,world)):nativeCount;
    }
    public static void shooting(ServerLevel world,LivingEntity owner,ItemStack weapon,Runnable nativeShoot){
        if(level(weapon,world)==0){nativeShoot.run();return;}
        var player=owner instanceof net.minecraft.server.level.ServerPlayer serverPlayer?serverPlayer:null;
        var cooldownGroup=player==null?null:player.getCooldowns().getCooldownGroup(weapon);
        var previous=SHOOTING.get();var volley=new Volley(world,owner);SHOOTING.set(volley);
        try{nativeShoot.run();}
        finally{
            if(previous==null)SHOOTING.remove();else SHOOTING.set(previous);
            if(!volley.shots.isEmpty()){
                ACTIVE.add(volley);FIRING.merge(owner,1,Integer::sum);
                // Native cooldown keeps the client from predicting an early
                // charge. Held use is retried normally when the burst ends.
                if(player!=null)player.getCooldowns().addCooldown(cooldownGroup,Math.multiplyExact(volley.shots.size(),5)+1);
            }
        }
    }
    public static boolean defer(Projectile projectile,ServerLevel world,ItemStack weapon,Consumer<Projectile> initialize){
        var volley=SHOOTING.get();
        if(volley==null)return false;
        projectile.addTag(ARROW_TAG);
        if(volley.seen++==0)return false;
        volley.shots.add(new Shot(projectile,weapon.copy(),initialize,projectile.position().subtract(volley.owner.getEyePosition())));
        return true;
    }
}
