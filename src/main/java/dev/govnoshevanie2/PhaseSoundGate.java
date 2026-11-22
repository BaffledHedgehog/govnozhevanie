package dev.govnoshevanie2;

/** Per-viewer hysteresis: opposite sound is armed only after reaching the far endpoint. */
public final class PhaseSoundGate {
    public enum Sound { NONE, APPEAR, DISAPPEAR }
    private enum State { VISIBLE, HIDDEN, WAIT_VISIBLE, WAIT_HIDDEN }
    private State state;
    private long lastSeen;

    public PhaseSoundGate(double distance) {
        state = distance >= 6 ? State.HIDDEN : State.VISIBLE;
    }

    public Sound update(double distance, long tick) {
        lastSeen = tick;
        if (state == State.WAIT_VISIBLE && distance <= 5) state = State.VISIBLE;
        if (state == State.WAIT_HIDDEN && distance >= 7) state = State.HIDDEN;
        if (state == State.VISIBLE && distance >= 6) {
            state = distance >= 7 ? State.HIDDEN : State.WAIT_HIDDEN;
            return Sound.DISAPPEAR;
        }
        if (state == State.HIDDEN && distance <= 6) {
            state = distance <= 5 ? State.VISIBLE : State.WAIT_VISIBLE;
            return Sound.APPEAR;
        }
        return Sound.NONE;
    }

    public boolean stale(long tick) { return tick - lastSeen > 40; }
}
