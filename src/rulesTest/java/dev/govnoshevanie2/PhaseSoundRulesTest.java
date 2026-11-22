package dev.govnoshevanie2;

import static dev.govnoshevanie2.PhaseSoundGate.Sound.*;

public final class PhaseSoundRulesTest {
    private PhaseSoundRulesTest() {}
    public static void run() {
        if (!LegacyNamespace.upgrade("serenoteny:serenotenous_ore").equals("govnoshevanie2:serenotenous_ore")) {
            throw new AssertionError("Legacy saved block ID was not migrated");
        }
        String vanillaId = "minecraft:zombie";
        if (LegacyNamespace.upgrade(vanillaId) != vanillaId
                || !LegacyNamespace.upgrade("serenoteny_other:item").equals("serenoteny_other:item")) {
            throw new AssertionError("Namespace migration affected unrelated IDs");
        }
        var gate = new PhaseSoundGate(8);
        expect(gate, 6.2, NONE);
        expect(gate, 5.8, APPEAR);
        for (int i = 0; i < 1000; i++) expect(gate, i % 2 == 0 ? 6.1 : 5.9, NONE);
        expect(gate, 7.5, NONE); // Appearance never completed: do not arm the opposite sound.
        expect(gate, 5, NONE);
        expect(gate, 6, DISAPPEAR);
        for (int i = 0; i < 1000; i++) expect(gate, i % 2 == 0 ? 6.1 : 5.9, NONE);
        expect(gate, 4, NONE); // Fade never completed: returning cannot play appearance yet.
        expect(gate, 7, NONE);
        expect(gate, 6, APPEAR);
        expect(gate, 4, NONE);
        expect(gate, 8, DISAPPEAR); // Teleport skips the whole transition in one update.
        expect(gate, 4, APPEAR);
        expect(gate, 8, DISAPPEAR);
        System.out.println("PhaseSoundRulesTest PASS: threshold jitter, endpoint arming, alternating sounds, teleport jumps.");
    }
    private static void expect(PhaseSoundGate gate, double distance, PhaseSoundGate.Sound expected) {
        var actual = gate.update(distance, 0);
        if (actual != expected) throw new AssertionError(distance + ": " + actual + " expected " + expected);
    }
}
