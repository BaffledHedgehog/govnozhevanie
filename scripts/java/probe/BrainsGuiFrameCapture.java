package dev.govnoshevanie2.probe;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;

/** Captures the full rendered frame, including the GUI and HUD, after rendering returns. */
public final class BrainsGuiFrameCapture {
    private static boolean active;
    private static String name;
    private static Runnable callback;

    private BrainsGuiFrameCapture() {}

    public static synchronized void begin(String captureName, Runnable afterCapture) {
        name = captureName;
        callback = afterCapture;
        active = true;
    }

    public static void capture(GameRenderer renderer) {
        final String captureName;
        final Runnable afterCapture;
        synchronized (BrainsGuiFrameCapture.class) {
            if (!active) return;
            active = false;
            captureName = name;
            afterCapture = callback;
            callback = null;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Screenshot.grab(minecraft.gameDirectory, captureName, renderer.mainRenderTarget(), 1,
                (Component ignored) -> minecraft.execute(() -> {
                    if (afterCapture != null) afterCapture.run();
                }));
    }
}
