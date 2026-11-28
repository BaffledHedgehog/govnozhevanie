package dev.govnoshevanie2.async;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.structure.StructureStart;

/** Ordinary probe state, kept separate from the Mixin class itself. */
public final class AsyncStructureReferenceState {
    private static volatile StructureStart watched;
    private static volatile MinecraftServer server;
    private static volatile boolean observedServerThread;
    private static volatile int observedCalls;
    private static volatile int referencesAtHead = -1;
    private static volatile int referencesAtTail = -1;

    private AsyncStructureReferenceState() {}

    public static void watch(MinecraftServer owner, StructureStart start) {
        server = owner;
        watched = start;
        observedServerThread = false;
        observedCalls = 0;
        referencesAtHead = -1;
        referencesAtTail = -1;
    }

    public static boolean observedServerThread() {
        return observedServerThread;
    }

    public static int observedCalls() {
        return observedCalls;
    }

    public static int referencesAtHead() { return referencesAtHead; }
    public static int referencesAtTail() { return referencesAtTail; }

    public static void clear() {
        watched = null;
        server = null;
    }

    public static void observe(StructureStart start, boolean atTail) {
        if (start == watched) {
            MinecraftServer owner = server;
            observedServerThread = owner != null && owner.isSameThread();
            int references = start.getReferences();
            if (atTail) referencesAtTail = references;
            else {
                observedCalls++;
                referencesAtHead = references;
            }
        }
    }
}
