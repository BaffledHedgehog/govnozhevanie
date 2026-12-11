package dev.govnoshevanie2;

/** Stateless world-coordinate rules: no per-chunk random, caches or quantized terrain bands. */
public final class WorldDecayRules {
    public static final int METEOR_MIN_DISTANCE=200_000;
    private WorldDecayRules() {}

    public static double distance(double x, double z, double originX, double originZ) {
        return Math.hypot(x - originX, z - originZ);
    }

    public static double meteorProbability(double distance) {
        return distance >= METEOR_MIN_DISTANCE ? Math.min(1, (distance - 30_000) / 1_000_000_000) : 0;
    }

    public static int lightningBound(double distance) {
        return Math.max(1, (int) (100_000 / (1 + distance / 10_000)));
    }

    public static int bonusLootRolls(double distance) { return (int) (distance / 8_000); }
    public static double extraJigsawDepth(double distance) { return distance / 5_000; }
    public static double spawnerProbability(double distance) { return Math.min(1, distance / 400_000); }
    public static boolean lavaWater(double distance) { return false; }
    public static boolean removeBedrock(double distance) { return distance > 100_000; }
    public static boolean zombieVillage(double distance) { return distance > 300_000; }
    public static double tntVeinProbability(double distance) {
        return distance > 50_000 ? Math.min(1, .01 + (distance - 50_000) / 1_000_000) : 0;
    }

    public static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }

    private static double smooth(double value) { return value * value * value * (value * (value * 6 - 15) + 10); }
    private static double lerp(double a, double b, double t) { return a + (b - a) * t; }
    private static double corner(long seed, int x, int y, int z) {
        long hash = mix(seed ^ x * 0x632be59bd9b4e019L ^ y * 0x9e3779b97f4a7c15L ^ z * 0xc6bc279692b5cc83L);
        return (hash >>> 11) * 0x1.0p-52 - 1;
    }

    /** C2-continuous seeded value noise, stable on both sides of any chunk/band boundary. */
    public static double noise(long seed, double x, double y, double z) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y), iz = (int) Math.floor(z);
        double fx = smooth(x - ix), fy = smooth(y - iy), fz = smooth(z - iz);
        double a = lerp(corner(seed, ix, iy, iz), corner(seed, ix + 1, iy, iz), fx);
        double b = lerp(corner(seed, ix, iy + 1, iz), corner(seed, ix + 1, iy + 1, iz), fx);
        double c = lerp(corner(seed, ix, iy, iz + 1), corner(seed, ix + 1, iy, iz + 1), fx);
        double d = lerp(corner(seed, ix, iy + 1, iz + 1), corner(seed, ix + 1, iy + 1, iz + 1), fx);
        return lerp(lerp(a, b, fy), lerp(c, d, fy), fz);
    }

    public static double densityOffset(long seed, int x, int y, int z, double distance, int minY, int maxY) {
        if (distance <= 0) return 0;
        // Fade only into the sky. A bottom taper would restore a horizontal
        // vanilla stone floor after the distant bedrock has been removed.
        double envelope = smooth(Math.clamp((maxY - 1 - y) / 32.0, 0, 1));
        // A dimensionless distortion, applied relative to native density below.
        // A fixed additive density would fill the weak native sky band above Y256
        // long before it could alter the denser negative band immediately below it.
        double roughness = 8.0 * -Math.expm1(-distance / 400_000.0);
        double terrain = noise(seed, x / 48.0, y / 40.0, z / 48.0)
                + .35 * noise(seed ^ 0x24af957dd71e9c03L, x / 12.0, y / 16.0, z / 12.0);
        return envelope * roughness * terrain;
    }

    public static double islandBlend(double distance,int y,int seaLevel){
        double radial=smooth(Math.clamp((distance-200_000)/200_000,0,1));
        double underground=smooth(Math.clamp((seaLevel+8-y)/32.0,0,1));
        return radial*underground;
    }

    public static double terrainDensity(long seed,int x,int y,int z,double distance,int minY,int maxY,int seaLevel,double vanilla){
        double normal=vanilla+Math.abs(vanilla)*densityOffset(seed,x,y,z,distance,minY,maxY);
        double blend=islandBlend(distance,y,seaLevel);
        if(blend==0)return normal;
        double islands=(.75*noise(seed^0x73c7d167efecab39L,x/64.0,y/24.0,z/64.0)
                +.25*noise(seed^0x31ab4d17c8c0f69dL,x/24.0,y/9.0,z/24.0)-.08)*.35;
        return lerp(normal,islands,blend);
    }
}
