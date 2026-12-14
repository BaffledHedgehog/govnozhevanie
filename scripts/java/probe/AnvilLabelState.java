package dev.govnoshevanie2.probe;

/** Shared state between the test mixin and its client probe. */
public final class AnvilLabelState {
    private static boolean tooExpensiveRendered;
    private static String expensiveLabel;

    private AnvilLabelState() {}

    public static boolean tooExpensiveRendered() { return tooExpensiveRendered; }
    public static String expensiveLabel() { return expensiveLabel; }
    public static void clearTooExpensiveRendered() { tooExpensiveRendered = false; expensiveLabel = null; }
    public static void markTooExpensiveRendered(String text) { tooExpensiveRendered = true; expensiveLabel = text; }
}
