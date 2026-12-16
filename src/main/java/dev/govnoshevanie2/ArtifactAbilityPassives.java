package dev.govnoshevanie2;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.item.ItemCooldowns;
import java.lang.ref.WeakReference;
import java.util.*;

/** Action-owned state: no world scans, chunk loads or item component mutations. */
public final class ArtifactAbilityPassives {
    private static final Map<ServerPlayer,State> STATES=new WeakHashMap<>();
    private static final Map<ItemCooldowns,WeakReference<ServerPlayer>> OWNERS=new WeakHashMap<>();
    private static final Identifier ABSORPTION=Govnoshevanie2.id("artifact/kill_absorption");
    private static final class State {
        UUID victim;long hitAt,absorptionUntil;int combo;
        double refundTicks;
        final Map<Object,Charges> charges=new HashMap<>();
    }
    private static final class Charges {long refillAt;int remaining;}
    private ArtifactAbilityPassives() {}
    public static void forget(ServerPlayer player) { clearAbsorption(player);STATES.remove(player);OWNERS.remove(player.getCooldowns()); }
    public static void clearAbsorption(ServerPlayer player) {
        var attribute=player.getAttribute(Attributes.MAX_ABSORPTION);
        if(attribute!=null)attribute.removeModifier(ABSORPTION);
        player.setAbsorptionAmount(Math.min(player.getAbsorptionAmount(),player.getMaxAbsorption()));
    }
    public static void track(ServerPlayer player) { OWNERS.put(player.getCooldowns(),new WeakReference<>(player)); }
    public static int cooldown(ItemCooldowns cooldowns,Identifier group,int ticks) {
        var reference=OWNERS.get(cooldowns);var player=reference==null?null:reference.get();
        return player==null?ticks:spend(player,group,ticks);
    }
    public static int spend(ServerPlayer player,Object key,int ticks) {
        double recovery=ArtifactPassives.value(player,"ability_recovery");
        double extra=ArtifactPassives.value(player,"ability_charges");
        double preserve=ArtifactPassives.probability(ArtifactPassives.value(player,"ability_charge_preservation"));
        if(recovery<=0&&extra<=0&&preserve<=0)return ticks;
        int duration=ticks<=0?0:recovery<=0?ticks:Math.max(1,ArtifactPassives.fractional(player,ticks/(1+recovery)));
        if(preserve>0&&player.getRandom().nextDouble()<preserve)return 0;
        if(extra<=0 || ticks<=0)return duration;
        var state=STATES.computeIfAbsent(player,k->new State());
        var charge=state.charges.computeIfAbsent(key,k->new Charges());
        long now=player.level().getGameTime();
        state.charges.values().removeIf(c->c!=charge&&c.refillAt<=now);
        if(charge.refillAt<=now) {
            charge.remaining=(int)Math.min(Integer.MAX_VALUE,1L+ArtifactPassives.fractional(player,extra));
            charge.refillAt=now+duration;
        }
        if(charge.remaining>0)charge.remaining--;
        return charge.remaining>0?0:duration;
    }
    public static void tick(ServerPlayer player) {
        track(player);
        var state=STATES.get(player);if(state==null)return;
        if(!player.isAlive() || player.isSpectator()){forget(player);return;}
        if(state.absorptionUntil>0&&state.absorptionUntil<=player.level().getGameTime()) {
            clearAbsorption(player);state.absorptionUntil=0;
        }
        if(state.refundTicks>0) {
            boolean cooling=false;
            for(int i=0;i<player.getInventory().getContainerSize();i++)
                if(player.getCooldowns().isOnCooldown(player.getInventory().getItem(i))) {cooling=true;break;}
            if(!cooling)state.refundTicks=0;
        }
        int ticks=(int)Math.min(64,Math.floor(state.refundTicks));
        for(int i=0;i<ticks;i++)player.getCooldowns().tick();
        state.refundTicks-=ticks;
    }
    public static double outgoing(LivingEntity victim,DamageSource source,double damage) {
        if(!(source.getEntity() instanceof ServerPlayer player) || player==victim
                || !(source.is(DamageTypeTags.IS_PROJECTILE)||source.getDirectEntity()==player))return damage;
        double bonus=0;
        if(source.is(DamageTypeTags.IS_PROJECTILE))bonus+=player.distanceTo(victim)/16d*ArtifactPassives.value(player,"range_damage");
        var direction=victim.position().subtract(player.position()).normalize();
        if(direction.dot(victim.getLookAngle())>.5)bonus+=ArtifactPassives.value(player,"backstab_damage");
        if(victim.getHealth()>=victim.getMaxHealth())bonus+=ArtifactPassives.value(player,"first_hit_damage");
        bonus+=(1-victim.getHealth()/Math.max(.001,victim.getMaxHealth()))*ArtifactPassives.value(player,"low_health_damage");
        var state=STATES.get(player);
        if(state!=null&&victim.getUUID().equals(state.victim)&&player.level().getGameTime()-state.hitAt<=100)
            bonus+=state.combo*ArtifactPassives.value(player,"combo_damage");
        double crowd=ArtifactPassives.value(player,"crowd_damage");
        if(crowd>0) {
            final int[] count={0};
            player.level().getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(LivingEntity.class),player.getBoundingBox().inflate(8),
                    e->{if(e!=player&&e.isAlive()&&e instanceof net.minecraft.world.entity.monster.Enemy)count[0]++;return false;},new ArrayList<LivingEntity>(0),1);
            bonus+=crowd*count[0];
        }
        return ArtifactPassives.finite(damage*(1+bonus));
    }
    public static void dealt(LivingEntity victim,DamageSource source) {
        if(!(source.getEntity() instanceof ServerPlayer player)||player==victim)return;
        var state=STATES.computeIfAbsent(player,k->new State());long now=player.level().getGameTime();
        if(victim.getUUID().equals(state.victim)&&now-state.hitAt<=100)state.combo=Math.min(Integer.MAX_VALUE-1,state.combo+1);
        else {state.victim=victim.getUUID();state.combo=1;}
        state.hitAt=now;
    }
    public static void killed(LivingEntity victim,DamageSource source) {
        ServerPlayer player=source.getEntity() instanceof ServerPlayer p?p:victim.getKillCredit() instanceof ServerPlayer p?p:null;
        if(player==null||player==victim)return;
        var state=STATES.computeIfAbsent(player,k->new State());long now=player.level().getGameTime();
        double absorption=ArtifactPassives.value(player,"kill_absorption");
        var attribute=player.getAttribute(Attributes.MAX_ABSORPTION);
        if(absorption>0&&attribute!=null) {
            attribute.removeModifier(ABSORPTION);
            attribute.addTransientModifier(new AttributeModifier(ABSORPTION,absorption,AttributeModifier.Operation.ADD_VALUE));
            player.setAbsorptionAmount(Math.min(player.getMaxAbsorption(),player.getAbsorptionAmount()+ArtifactPassives.number(absorption)));
            state.absorptionUntil=now+200;
        }
        double refund=20*ArtifactPassives.value(player,"kill_cooldown_refund");
        state.refundTicks=ArtifactPassives.finite(state.refundTicks+refund);
        NexusAbilityRuntime.refund(player,(long)Math.min(Long.MAX_VALUE,refund));
    }
}
