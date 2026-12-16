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
        int gatewaySalt, long initialTime, float timeRate, boolean pausedTime, int generatorVersion) {
    public NexusProfile(long id,long seed,long root,int depth,int minY,int height,int seaLevel,Geometry geometry,Terrain terrain,
            int biomeCount,int strongholdSpacing,int strongholdSeparation,int strongholdSalt,int portalBiome,int gatewaySpacing,
            int gatewaySalt,long initialTime,float timeRate,boolean pausedTime){
        this(id,seed,root,depth,minY,height,seaLevel,geometry,terrain,biomeCount,strongholdSpacing,strongholdSeparation,
            strongholdSalt,portalBiome,gatewaySpacing,gatewaySalt,initialTime,timeRate,pausedTime,1);
    }
    public enum Geometry { OPEN, CAVERN, ISLANDS }
    public enum Terrain { ROLLING, MOUNTAINS, CHAOS, TERRACES, SPIRES, PROCEDURAL }
    public Identifier key(String suffix) { return Govnoshevanie2.id("nexus/" + Long.toUnsignedString(id,36) + "/" + suffix); }
    public ResourceKey<Level> dimension() { return ResourceKey.create(Registries.DIMENSION, key("world")); }
    /** Player-facing progression: first Nexus is one, independent of world ID or branch. */
    public int qualityDepth(){return depth==Integer.MAX_VALUE?Integer.MAX_VALUE:depth+1;}
    public static boolean isNexus(ResourceKey<Level> key) {
        return key.identifier().getNamespace().equals(Govnoshevanie2.ID) && key.identifier().getPath().startsWith("nexus/");
    }
    public static NexusProfile create(long id, long seed, long root, int depth) {
        var r = new SplittableRandom(seed);
        double style = r.nextDouble();
        boolean fork=NexusAtlasRules.overworldFork(seed);
        Geometry geometry = fork?Geometry.OPEN:style < .5 ? Geometry.CAVERN : Geometry.ISLANDS;
        int height;
        if(r.nextDouble()<.9)height=384;
        else{
            int sections = Math.min(127, 8 + (int)(-Math.log(Math.max(1e-12,r.nextDouble())) * 15));
            height = Math.max(sections * 16,((NexusAtlasRules.layerCount(seed)*36+192+15)/16)*16);
        }
        int minY = -16 * r.nextInt(0, Math.min(127, (4064-height)/16)+1);
        if(fork)minY=-64; // Native Overworld vegetation/ore anchors must remain inside the world.
        int biomes = r.nextInt(2,101);
        int spacing = r.nextInt(40,113);
        return new NexusProfile(id,seed,root,depth,minY,height,minY+(int)(height*.78),geometry,
                Terrain.PROCEDURAL,biomes,spacing,spacing/4,
                r.nextInt(Integer.MAX_VALUE),r.nextInt(biomes),r.nextInt(56,97),r.nextInt(Integer.MAX_VALUE),
                r.nextLong(192000), fork?1:(float)Math.exp(r.nextDouble(Math.log(.15),Math.log(5))),!fork&&r.nextDouble()<.12,2);
    }
    public BlockPos arrival() { return new BlockPos(8,minY+Math.max(20,Math.min(height-20,height/2)),8); }
    public JsonObject json() {
        var j=new JsonObject();j.addProperty("version",generatorVersion);j.addProperty("id",id);j.addProperty("seed",seed);
        j.addProperty("root",root);j.addProperty("depth",depth);j.addProperty("min_y",minY);j.addProperty("height",height);
        j.addProperty("sea_level",seaLevel);j.addProperty("geometry",geometry.name());j.addProperty("terrain",terrain.name());
        j.addProperty("biomes",biomeCount);j.addProperty("stronghold_spacing",strongholdSpacing);
        j.addProperty("stronghold_separation",strongholdSeparation);j.addProperty("stronghold_salt",strongholdSalt);
        j.addProperty("portal_biome",portalBiome);j.addProperty("gateway_spacing",gatewaySpacing);
        j.addProperty("gateway_salt",gatewaySalt);j.addProperty("initial_time",initialTime);j.addProperty("time_rate",timeRate);
        j.addProperty("paused_time",pausedTime);return j;
    }
    public static NexusProfile read(JsonObject j) {
        int version=j.get("version").getAsInt();
        if(version<1||version>2)throw new IllegalArgumentException("Unsupported Nexus profile version");
        return new NexusProfile(j.get("id").getAsLong(),j.get("seed").getAsLong(),j.get("root").getAsLong(),
                j.get("depth").getAsInt(),j.get("min_y").getAsInt(),j.get("height").getAsInt(),j.get("sea_level").getAsInt(),
                Geometry.valueOf(j.get("geometry").getAsString()),Terrain.valueOf(j.get("terrain").getAsString()),
                j.get("biomes").getAsInt(),j.get("stronghold_spacing").getAsInt(),j.get("stronghold_separation").getAsInt(),
                j.get("stronghold_salt").getAsInt(),j.get("portal_biome").getAsInt(),j.get("gateway_spacing").getAsInt(),
                j.get("gateway_salt").getAsInt(),j.get("initial_time").getAsLong(),j.get("time_rate").getAsFloat(),j.get("paused_time").getAsBoolean(),version);
    }
}
