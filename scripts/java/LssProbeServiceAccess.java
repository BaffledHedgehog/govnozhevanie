package dev.govnoshevanie2.lssprobe.mixin;

import dev.vox.lss.networking.server.PlayerRequestState;
import dev.vox.lss.networking.server.RequestProcessingService;
import java.util.Map;
import java.util.UUID;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(RequestProcessingService.class)
public interface LssProbeServiceAccess {
    @Accessor("players") Map<UUID,PlayerRequestState> gv2$players();
}
