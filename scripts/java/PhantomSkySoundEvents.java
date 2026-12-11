package dev.govnoshevanie2.probe;

import java.util.ArrayList;
import java.util.List;

/** Bounded test-only capture of native stone hit playback. */
public final class PhantomSkySoundEvents {
    private static int stoneHitCount;
    private static final ArrayList<String> soundIdentifiers = new ArrayList<>();
    private PhantomSkySoundEvents() {}

    public static void record(String identifier) {
        if (soundIdentifiers.size() < 32) soundIdentifiers.add(identifier);
        if (identifier.equals("minecraft:block.stone.hit")) stoneHitCount++;
    }
    public static int stoneHitCount() { return stoneHitCount; }
    public static List<String> soundIdentifiers() { return List.copyOf(soundIdentifiers); }
}
