package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;

/** Fake player that remains damageable for native combat probes. */
public final class VulnerableProbePlayer extends FakePlayer {
    public VulnerableProbePlayer(ServerLevel level, GameProfile profile) {
        super(level, profile);
        getAbilities().invulnerable = false;
    }

    @Override public boolean isInvulnerableTo(ServerLevel level, DamageSource source) {
        return false;
    }

    /** Fabric's base fake player deliberately returns no team; use native scoreboard membership here. */
    @Override public net.minecraft.world.scores.PlayerTeam getTeam() {
        return level().getScoreboard().getPlayersTeam(getScoreboardName());
    }
}
