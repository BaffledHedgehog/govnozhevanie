package dev.govnoshevanie2;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.Level;
import java.util.SplittableRandom;

/** Immutable, versioned procedural inputs. Compiled native registry entries are saved alongside these. */
public record NexusProfile(long id, long seed, long root, int depth, int minY, int height,
        int seaLevel, Geometry geometry, Terrain terrain, int biomeCount, int strongholdSpacing,
        int strongholdSeparation, int strongholdSalt, int portalBiome, int gatewaySpacing,
        int gatewaySalt, long initialTime, float timeRate, boolean pausedTime) {
    public enum Geometry { OPEN, CAVERN, ISLANDS }
    public enum Terrain { ROLLING, MOUNTAINS, CHAOS, TERRACES, SPIRES }
    public Identifier key(String suffix) { return Govnoshevanie2.id("nexus/" + Long.toUnsignedString(id,36) + "/" + suffix); }
    public ResourceKey<Level> dimension() { return ResourceKey.create(Registries.DIMENSION, key("world")); }
    public static boolean isNexus(ResourceKey<Level> key) {
        return key.identifier().getNamespace().equals(Govnoshevanie2.ID) && key.identifier().getPath().startsWith("nexus/");
    }
    public static NexusProfile create(long id, long seed, long root, int depth) {
        var r = new SplittableRandom(seed);
        double style = r.nextDouble();
        Geometry geometry = style < .60 ? Geometry.OPEN : style < .73 ? Geometry.CAVERN : Geometry.ISLANDS;
        int sections = Math.min(127, 8 + (int)(-Math.log(Math.max(1e-12,r.nextDouble())) * 15));
        int height = sections * 16;
        int minY = -16 * r.nextInt(0, Math.min(127, (4064-height)/16)+1);
        int biomes = Math.min(50, Math.max(5, 5 + (int)(-Math.log(Math.max(1e-12,r.nextDouble()))*5)));
        int spacing = r.nextInt(40,113);
        return new NexusProfile(id,seed,root,depth,minY,height,minY+Math.max(32,height/3),geometry,
                Terrain.values()[r.nextInt(Terrain.values().length)],biomes,spacing,spacing/4,
                r.nextInt(Integer.MAX_VALUE),r.nextInt(biomes),r.nextInt(56,97),r.nextInt(Integer.MAX_VALUE),
                r.nextLong(192000), (float)Math.exp(r.nextDouble(Math.log(.15),Math.log(5))),r.nextDouble()<.12);
    }
    public BlockPos arrival() { return new BlockPos(8,minY+Math.max(20,Math.min(height-20,height/2)),8); }
    public JsonObject json() {
        var j=new JsonObject();j.addProperty("version",1);j.addProperty("id",id);j.addProperty("seed",seed);
        j.addProperty("root",root);j.addProperty("depth",depth);j.addProperty("min_y",minY);j.addProperty("height",height);
        j.addProperty("sea_level",seaLevel);j.addProperty("geometry",geometry.name());j.addProperty("terrain",terrain.name());
        j.addProperty("biomes",biomeCount);j.addProperty("stronghold_spacing",strongholdSpacing);
        j.addProperty("stronghold_separation",strongholdSeparation);j.addProperty("stronghold_salt",strongholdSalt);
        j.addProperty("portal_biome",portalBiome);j.addProperty("gateway_spacing",gatewaySpacing);
        j.addProperty("gateway_salt",gatewaySalt);j.addProperty("initial_time",initialTime);j.addProperty("time_rate",timeRate);
        j.addProperty("paused_time",pausedTime);return j;
    }
    public static NexusProfile read(JsonObject j) {
        if(j.get("version").getAsInt()!=1)throw new IllegalArgumentException("Unsupported Nexus profile version");
        return new NexusProfile(j.get("id").getAsLong(),j.get("seed").getAsLong(),j.get("root").getAsLong(),
                j.get("depth").getAsInt(),j.get("min_y").getAsInt(),j.get("height").getAsInt(),j.get("sea_level").getAsInt(),
                Geometry.valueOf(j.get("geometry").getAsString()),Terrain.valueOf(j.get("terrain").getAsString()),
                j.get("biomes").getAsInt(),j.get("stronghold_spacing").getAsInt(),j.get("stronghold_separation").getAsInt(),
                j.get("stronghold_salt").getAsInt(),j.get("portal_biome").getAsInt(),j.get("gateway_spacing").getAsInt(),
                j.get("gateway_salt").getAsInt(),j.get("initial_time").getAsLong(),j.get("time_rate").getAsFloat(),j.get("paused_time").getAsBoolean());
    }
}
