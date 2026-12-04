package dev.govnoshevanie2;

import net.fabricmc.fabric.api.attachment.v1.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;

/** Sound packets carry no vibration; emit a native event at the actual sound source. */
public final class SoundVibrations {
    private static final AttachmentType<Long> LAST_SOUND_TICK=AttachmentRegistry.create(Govnoshevanie2.id("sound_vibration_tick"));
    private SoundVibrations(){}

    public static boolean audible(SoundEvent sound,float volume){
        return volume>0 && sound.location().getNamespace().equals(Govnoshevanie2.ID);
    }

    public static void at(ServerLevel level,Vec3 position,Entity source,SoundEvent sound,float volume){
        if(!audible(sound,volume))return;
        level.gameEvent(GameEvent.ENTITY_ACTION,position,GameEvent.Context.of(source));
    }

    /** Recipient-specific presentations may send the same source sound to several players. */
    public static void entity(Entity source,SoundEvent sound){
        if(!(source.level() instanceof ServerLevel level) || !sound.location().getNamespace().equals(Govnoshevanie2.ID))return;
        var data=(AttachmentTarget)source;long now=level.getGameTime();
        if(data.getAttachedOrElse(LAST_SOUND_TICK,Long.MIN_VALUE)==now)return;
        data.setAttached(LAST_SOUND_TICK,now);
        at(level,source.position(),source,sound,1);
    }
}
