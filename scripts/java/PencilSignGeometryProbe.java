package dev.govnoshevanie2;

import net.minecraft.world.phys.Vec3;

/** Internal probe for line selection against the vanilla 26.3 sign text transforms. */
public final class PencilSignGeometryProbe {
    private PencilSignGeometryProbe() {}

    public static void main(String[] args) {
        int checks = 0;
        // Constants copied from StandingSignRenderer/HangingSignRenderer bytecode:
        // standing scale 1/96, offset (0, 1/3, .046666667); hanging scale .0140625,
        // offset (0, -.32, .073); AbstractSignRenderer uses 4 rows centered at i*10-20.
        for (boolean hanging : new boolean[]{false, true}) {
            double scale = hanging ? 0.0140625 : 0.010416667;
            double width = 90 * scale;
            double textY = hanging ? -0.32 : 0.33333334;
            double textZ = hanging ? 0.073 : 0.046666667;
            double centerY = hanging ? 0.9375 : 0.5;
            for (boolean wall : new boolean[]{false, true}) {
                for (int rotation = 0; rotation < 16; rotation++) {
                    double degrees = rotation * 22.5;
                    if (wall) degrees = switch (rotation % 4) {
                        case 0 -> 180;
                        case 1 -> 270;
                        case 2 -> 0;
                        default -> 90;
                    };
                    for (boolean front : new boolean[]{true, false}) {
                        double angle = Math.toRadians(-degrees + (front ? 0 : 180));
                        Vec3 right = new Vec3(Math.cos(angle), 0, -Math.sin(angle));
                        Vec3 normal = new Vec3(Math.sin(angle), 0, Math.cos(angle));
                        double wallY = !hanging && wall ? -0.3125 : 0;
                        double wallZ = hanging || wall ? (hanging ? -0.3125 : -0.4375) : 0;
                        double wallAngle = Math.toRadians(-degrees);
                        Vec3 plane = new Vec3(0.5 + wallZ * Math.sin(wallAngle) + textZ * Math.sin(angle),
                                centerY + wallY + textY,
                                0.5 + wallZ * Math.cos(wallAngle) + textZ * Math.cos(angle));
                        for (int line = 0; line < 4; line++) {
                            for (int glyphPixel : new int[]{1, 4, 8}) {
                                // Interior glyph pixels must stay in their row; expanded row
                                // bands can otherwise make the previous row win by order.
                                double fontY = line * 10.0 - 20.0 + glyphPixel;
                                Vec3 hit = plane.add(0, -fontY * scale, 0);
                                int picked = PencilSignLines.pickLine(hit, plane, normal, right, scale, 10, width);
                                if (picked != line) {
                                    throw new AssertionError("family=" + (hanging ? (wall ? "wall-hanging" : "hanging") : (wall ? "wall" : "standing"))
                                            + " rotation=" + rotation + " side=" + front + " line=" + line
                                            + " glyphPixel=" + glyphPixel + " picked=" + picked);
                                }
                                checks++;
                            }
                        }
                    }
                }
            }
        }
        System.out.println("PencilSignGeometryProbe passed " + checks + " native-transform line picks");
    }
}
