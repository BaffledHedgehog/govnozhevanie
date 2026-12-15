package dev.govnoshevanie2;

import com.google.gson.JsonObject;
import net.minecraft.resources.Identifier;

import java.util.SplittableRandom;

/** Seeded, bounded structure variety used only while compiling new Nexus worlds. */
final class NexusStructureVariation {
    private static final int MAX_SPACING = 320;

    private final int spacing;
    private final int separation;
    private final int jigsawDepth;
    private final int maxDistance;

    private NexusStructureVariation(long seed) {
        var random = new SplittableRandom(seed);
        int roll = random.nextInt(100);
        if (roll < 10) {
            spacing = random.nextInt(8, 21);       // Dense, small ruins.
            jigsawDepth = random.nextInt(1, 4);
            maxDistance = random.nextInt(32, 65);
        } else if (roll < 75) {
            spacing = random.nextInt(24, 65);
            jigsawDepth = random.nextInt(3, 8);
            maxDistance = random.nextInt(64, 129);
        } else if (roll < 98) {
            spacing = random.nextInt(80, 193);
            jigsawDepth = random.nextInt(7, 11);
            maxDistance = random.nextInt(112, 177);
        } else {
            spacing = random.nextInt(192, MAX_SPACING + 1); // Rare giant cities.
            jigsawDepth = random.nextInt(9, 11);
            maxDistance = random.nextInt(128, 161);
        }
        separation = Math.max(2, Math.min(spacing - 1, spacing / 4));
    }

    static NexusStructureVariation forStructure(long worldSeed, Identifier structureId) {
        long seed = mix(worldSeed ^ 0x4e45585553545255L ^ structureId.toString().hashCode());
        return new NexusStructureVariation(seed);
    }

    /** A separate deterministic scale for the procedural room network in this world. */
    static RoomScale rooms(long worldSeed) {
        var r = new SplittableRandom(mix(worldSeed ^ 0x524f4f4d5343414cL));
        int scale = r.nextInt(100);
        if (scale < 10) return new RoomScale(r.nextInt(3, 7), 9, 4, 7, 2, 4, r.nextInt(40, 65), r.nextInt(40, 65));
        if (scale < 75) return new RoomScale(r.nextInt(4, 10), 13, 6, 11, 3, 7, r.nextInt(64, 129), r.nextInt(64, 129));
        if (scale < 98) return new RoomScale(r.nextInt(7, 14), 17, 10, 15, 7, 10, r.nextInt(112, 177), r.nextInt(112, 177));
        return new RoomScale(r.nextInt(10, 17), 19, 12, 17, 8, 10, r.nextInt(128, 161), r.nextInt(128, 161));
    }

    int spacing() { return spacing; }
    int separation() { return separation; }

    /** Mutates only recognized native size/chance fields, leaving unrelated codec data intact. */
    void applyNativeSize(JsonObject structure) {
        String type = structure.has("type") ? structure.get("type").getAsString() : "";
        if (type.equals("minecraft:jigsaw") && structure.has("size")) {
            structure.addProperty("size", jigsawDepth);
            if (structure.has("max_distance_from_center")) {
                structure.addProperty("max_distance_from_center", Math.min(112,maxDistance));
            }
        } else if (type.equals("minecraft:mineshaft") && structure.has("probability")) {
            // Denser placements get smaller mines; rare placements can produce broad networks.
            structure.addProperty("probability", Math.min(.025, Math.max(.001,
                    .0015 + (spacing / (double) MAX_SPACING) * .018)));
        } else if (type.equals("minecraft:ocean_ruin")) {
            // Keep total placement controlled by the structure set; vary ruin cluster scale.
            if (structure.has("large_probability")) {
                structure.addProperty("large_probability", Math.min(.65, .12 + jigsawDepth * .035));
            }
            if (structure.has("cluster_probability")) {
                structure.addProperty("cluster_probability", Math.min(.8, .25 + jigsawDepth * .045));
            }
        }
    }

    record RoomScale(int roomCount, int maxSide, int minHeight, int maxHeight,
                     int minDepth, int maxDepth, int spacing, int maxDistance) {
        int roomSide(SplittableRandom random) { return 7 + random.nextInt((maxSide - 7) / 2 + 1) * 2; }
        int roomHeight(SplittableRandom random) { return random.nextInt(minHeight, maxHeight + 1); }
        int jigsawDepth(SplittableRandom random) { return random.nextInt(minDepth, maxDepth + 1); }
        public int maxDistance() { return Math.min(112,maxDistance); }
        int separation() { return Math.max(2, spacing() / 4); }
    }

    private static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
        z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
        return z ^ (z >>> 31);
    }
}
