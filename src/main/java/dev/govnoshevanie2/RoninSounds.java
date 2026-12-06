package dev.govnoshevanie2;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.phys.Vec3;

/** Directional attack cues with a minimum audible gain throughout the attack area. */
final class RoninSounds {
    static final double ATTACK_RANGE = 64;
    private RoninSounds() {}
    static Vec3 audibleOrigin(Vec3 source, Vec3 listener) {
        Vec3 delta = source.subtract(listener);
        // Native attenuation is linear over 16 blocks: an 8-block cap keeps at least half the gain.
        return delta.lengthSqr() <= 64 ? source : listener.add(delta.normalize().scale(8));
    }
    static void play(Enderman owner, SoundEvent sound) {
        if (owner.isSilent() || !(owner.level() instanceof ServerLevel level)) return;
        long seed = owner.getRandom().nextLong();
        for (ServerPlayer listener : level.players()) {
            if (listener.distanceToSqr(owner) > ATTACK_RANGE * ATTACK_RANGE) continue;
            Vec3 at = audibleOrigin(owner.position(), listener.position());
            listener.connection.send(new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound),
                    SoundSource.HOSTILE, at.x, at.y, at.z, 1, 1, seed));
        }
        SoundVibrations.entity(owner, sound);
    }
}
