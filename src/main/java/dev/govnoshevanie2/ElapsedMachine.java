package dev.govnoshevanie2;

/** Implemented only by machines whose state can be advanced across unloaded game ticks. */
public interface ElapsedMachine {
    /** Processes prior missing ticks before an external inventory or block-state mutation. */
    void catchUpBeforeInteraction();
}
