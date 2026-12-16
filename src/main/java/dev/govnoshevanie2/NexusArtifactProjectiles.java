package dev.govnoshevanie2;

import net.fabricmc.fabric.api.attachment.v1.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.world.entity.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Artifact impact payloads survive native entity saves; natural projectiles stay native. */
public final class NexusArtifactProjectiles {
    private static final AttachmentType<NexusAbility.ActionSpec> ACTION=AttachmentRegistry.createPersistent(Govnoshevanie2.id("artifact_projectile_action"),NexusAbility.ActionSpec.CODEC);
    private static final Map<Entity,LivingEntity> OWNERS=new WeakHashMap<>();
    private NexusArtifactProjectiles(){}
    static void initialize(){ServerEntityEvents.ENTITY_UNLOAD.register((entity,level)->OWNERS.remove(entity));ServerLifecycleEvents.SERVER_STOPPED.register(server->OWNERS.clear());}
    public static void mark(Entity projectile,LivingEntity owner,NexusAbility.ActionSpec action){((AttachmentTarget)projectile).setAttached(ACTION,action);if(owner!=null)OWNERS.put(projectile,owner);}
    public static boolean hasPayload(Entity projectile){return ((AttachmentTarget)projectile).getAttached(ACTION)!=null;}
    static void reflected(Entity projectile,LivingEntity owner){if(hasPayload(projectile))OWNERS.put(projectile,owner);}
    public static boolean impact(Entity projectile,Vec3 point){
        var action=((AttachmentTarget)projectile).getAttached(ACTION);if(action==null||!(projectile.level() instanceof ServerLevel level))return false;
        LivingEntity owner=OWNERS.get(projectile);
        if(owner==null&&projectile instanceof net.minecraft.world.entity.projectile.Projectile nativeProjectile&&nativeProjectile.getOwner() instanceof LivingEntity living)owner=living;
        NexusAbilityJobs.explosion(level,projectile,owner,point,action.parameters().radius(),action.parameters().power());projectile.discard();return true;
    }
    public static float fangDamage(Entity fang,float nativeDamage){var action=((AttachmentTarget)fang).getAttached(ACTION);return action==null?nativeDamage:(float)Math.min(Float.MAX_VALUE,action.parameters().power());}
}
