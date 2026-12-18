package dev.govnoshevanie2.probe;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;

/** Copies main-target input and output around one end-of-frame post-chain invocation. */
public final class OrdinarySkyFrameCapture {
    private static volatile boolean active;
    private static volatile boolean complete;
    private static volatile String name;
    private static boolean beforeQueued;
    private static boolean afterQueued;
    private static int callbacks;
    private static boolean pairMode;
    private static Runnable singleCallback;

    private OrdinarySkyFrameCapture() {}

    public static synchronized void begin(String captureName) {
        name = captureName;
        pairMode = true;
        singleCallback = null;
        beforeQueued = false;
        afterQueued = false;
        callbacks = 0;
        complete = false;
        active = true;
    }

    public static synchronized void beginAfter(String captureName, Runnable callback) {
        name = captureName;
        pairMode = false;
        singleCallback = callback;
        beforeQueued = false;
        afterQueued = false;
        callbacks = 0;
        complete = false;
        active = true;
    }

    public static synchronized void capture(GameRenderer renderer, boolean after) {
        if (!active) return;
        if (!pairMode) {
            if (!after || afterQueued) return;
            afterQueued = true;
            Screenshot.grab(Minecraft.getInstance().gameDirectory, name,
                    renderer.mainRenderTarget(), 1, (Component ignored) -> Minecraft.getInstance().execute(() -> {
                        Runnable callback;
                        synchronized (OrdinarySkyFrameCapture.class) {
                            active = false;
                            complete = true;
                            callback = singleCallback;
                            singleCallback = null;
                        }
                        if (callback != null) callback.run();
                    }));
            return;
        }
        if (after) {
            if (!beforeQueued || afterQueued) return;
            afterQueued = true;
        } else {
            if (beforeQueued) return;
            beforeQueued = true;
        }
        String path = name + (after ? "-after.png" : "-before.png");
        Screenshot.grab(Minecraft.getInstance().gameDirectory, path,
                renderer.mainRenderTarget(), 1, (Component ignored) -> completedOne());
    }

    public static synchronized boolean complete() { boolean ready = complete; complete = false; return ready; }
    public static synchronized String beforeName() { return name + "-before.png"; }
    public static synchronized String bridgeCaptureName() { return active && !beforeQueued ? name : null; }
    public static synchronized String sceneCaptureName() { return active && !afterQueued ? name : null; }
    public static synchronized String afterName() { return name + "-after.png"; }

    private static synchronized void completedOne() {
        if (++callbacks == 2) {
            active = false;
            complete = true;
        }
    }
}
