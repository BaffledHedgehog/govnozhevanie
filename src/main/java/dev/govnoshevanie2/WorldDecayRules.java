package dev.govnoshevanie2;

/** Stateless world-coordinate rules: no per-chunk random, caches or quantized terrain bands. */
public final class WorldDecayRules {
    public static final int METEOR_MIN_DISTANCE=200_000;
    public static final int EXTREME_TERRAIN_DISTANCE=20_000_000;
    private WorldDecayRules() {}

    public static double distance(double x, double z, double originX, double originZ) {
        return Math.hypot(x - originX, z - originZ);
    }

    public static double meteorProbability(double distance) {
        return distance >= METEOR_MIN_DISTANCE ? Math.min(1, (distance - 30_000) / 1_000_000_000) / 100 : 0;
    }

    public static int lightningBound(double distance) {
        return Math.max(1, (int) (100_000 / (1 + distance / 10_000)));
    }

    public static int bonusLootRolls(double distance) { return (int) (distance / 8_000); }
    public static double extraJigsawDepth(double distance) { return distance / 5_000; }
    public static double carverScale(double distance) { return Math.min(16, 1 + .02 * Math.max(0, distance) / 1_500_000); }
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
        double volumetric=volumetricBlend(distance);
        if (volumetric==0) return 0;
        // Fade only into the sky. A bottom taper would restore a horizontal
        // vanilla stone floor after the distant bedrock has been removed.
        double envelope = smooth(Math.clamp((maxY - 1 - y) / 32.0, 0, 1));
        // A dimensionless distortion, applied relative to native density below.
        // A fixed additive density would fill the weak native sky band above Y256
        // long before it could alter the denser negative band immediately below it.
        double roughness = 8.0 * -Math.expm1(-distance / 40_000_000.0);
        double terrain = noise(seed, x / 48.0, y / 40.0, z / 48.0)
                + .35 * noise(seed ^ 0x24af957dd71e9c03L, x / 12.0, y / 16.0, z / 12.0);
        return volumetric * envelope * roughness * terrain;
    }

    public static double volumetricBlend(double distance){
        return smooth(Math.clamp((distance-EXTREME_TERRAIN_DISTANCE)/2_000_000.0,0,1));
    }

    public static double islandBlend(double distance,int y,int seaLevel){
        double radial=smooth(Math.clamp((distance-EXTREME_TERRAIN_DISTANCE)/20_000_000.0,0,1));
        double underground=smooth(Math.clamp((seaLevel+8-y)/32.0,0,1));
        return radial*underground;
    }

    public static double terrainDensity(long seed,int x,int y,int z,double distance,int minY,int maxY,int seaLevel,double vanilla){
        // A broad, height-bounded surface component gives ordinary hills more amplitude
        // before distant volumetric distortion starts replacing underground terrain.
        double surface=surfaceOffset(seed,x,y,z,distance,seaLevel);
        double normal=vanilla+surface+Math.abs(vanilla)*densityOffset(seed,x,y,z,distance,minY,maxY);
        double blend=islandBlend(distance,y,seaLevel);
        if(blend==0)return normal;
        double islands=(.75*noise(seed^0x73c7d167efecab39L,x/64.0,y/24.0,z/64.0)
                +.25*noise(seed^0x31ab4d17c8c0f69dL,x/24.0,y/9.0,z/24.0)-.08)*.35;
        return lerp(normal,islands,blend);
    }

    public static double surfaceOffset(long seed,int x,int y,int z,double distance,int seaLevel){
        if(distance<=0)return 0;
        double progress=Math.clamp(distance/EXTREME_TERRAIN_DISTANCE,0,1);
        // Keep ordinary surface relief through 20M, then hand over smoothly to 3D terrain.
        double ordinary=1-volumetricBlend(distance);
        double reach=y<seaLevel?32:32+96*progress;
        double height=1-smooth(Math.clamp(Math.abs(y-seaLevel)/reach,0,1));
        if(ordinary==0 || height==0)return 0;
        double broad=noise(seed^0x5e2a41f32c5076bdL,x/384.0,0,z/384.0);
        double sharp=noise(seed^0x1af354923b814d79L,x/96.0,0,z/96.0);
        return ordinary*height*progress*(.18*broad+.06*progress*sharp);
    }

    /** Bounded smooth coordinate warp: local derivatives enlarge or shrink biome patches. */
    public static double biomeWarp(long seed,double x,double z,boolean xAxis){
        double distance=Math.hypot(x,z);
        double strength=1-Math.exp(-distance/2_000_000.0);
        long salt=xAxis?0x5d720fc4b16a439eL:0x280e47ac9b175fd3L;
        return strength*(192*noise(seed^salt,x/1024,0,z/1024)
                +64*noise(seed^Long.rotateLeft(salt,23),x/256,0,z/256));
    }
}
