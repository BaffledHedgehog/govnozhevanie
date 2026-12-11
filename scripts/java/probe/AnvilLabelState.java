package dev.govnoshevanie2.probe;

/** Shared state between the test mixin and its client probe. */
public final class AnvilLabelState {
    private static boolean tooExpensiveRendered;

    private AnvilLabelState() {}

    public static boolean tooExpensiveRendered() { return tooExpensiveRendered; }
    public static void clearTooExpensiveRendered() { tooExpensiveRendered = false; }
    public static void markTooExpensiveRendered() { tooExpensiveRendered = true; }
}
