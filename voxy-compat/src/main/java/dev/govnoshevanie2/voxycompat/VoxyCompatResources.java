package dev.govnoshevanie2.voxycompat;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;

public final class VoxyCompatResources {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Identifier SKY_ADAPTER = Identifier.fromNamespaceAndPath(
            "govnoshevanie2", "shaders/voxy/sky_lod.glsl");
    private static final ThreadLocal<Boolean> FINAL_BLIT_PATCHED = new ThreadLocal<>();
    private static volatile boolean finalBlitSupported;

    private VoxyCompatResources() {}

    public static boolean skyAdapterPresent() {
        return Minecraft.getInstance().getResourceManager().getResource(SKY_ADAPTER).isPresent();
    }

    public static void beginPipelineConstruction() {
        FINAL_BLIT_PATCHED.set(false);
        finalBlitSupported = false;
    }

    public static void recordFinalBlitPatch() {
        FINAL_BLIT_PATCHED.set(true);
        finalBlitSupported = true;
    }

    public static boolean consumeFinalBlitPatch() {
        boolean patched = Boolean.TRUE.equals(FINAL_BLIT_PATCHED.get());
        FINAL_BLIT_PATCHED.remove();
        return patched;
    }

    public static void reportPipelineBlendMode(boolean dualSource) {
        LOGGER.info("Voxy sky adapter pipeline: final blit patched={}, dual-source blend captured={}",
                dualSource, dualSource);
    }

    public static boolean finalBlitSupported() {
        return finalBlitSupported;
    }

    public static void resetForResourceReload() {
        FINAL_BLIT_PATCHED.remove();
        finalBlitSupported = false;
    }
}
