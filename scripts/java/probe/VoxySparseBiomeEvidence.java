package dev.govnoshevanie2.probe;

import java.util.concurrent.atomic.AtomicInteger;

/** Test-only evidence from the sparse-biome Voxy model-baking regression. */
public final class VoxySparseBiomeEvidence {
    public static final AtomicInteger seeded = new AtomicInteger();
    public static final AtomicInteger completed = new AtomicInteger();
    public static final AtomicInteger negativeControlNpes = new AtomicInteger();

    private VoxySparseBiomeEvidence() {}
}
