package dev.govnoshevanie2;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import dev.govnoshevanie2.mixin.MinecraftServerRegistriesAccessor;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.clock.ClockState;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.timeline.Timeline;
import java.util.List;

/** A disposable native Nexus level with controlled atmosphere and empty terrain for render comparisons. */
final class NexusSkyFixture {
    static NexusServerLevel open(MinecraftServer server,String skybox,float cloudHeight) {
        var type=DimensionType.Skybox.valueOf(skybox.toUpperCase(java.util.Locale.ROOT));
        long id=770_001+type.ordinal();
        var random=NexusProfile.create(id,7331+type.ordinal(),id,0);
        var profile=new NexusProfile(id,random.seed(),id,0,-64,384,63,NexusProfile.Geometry.OPEN,
                random.terrain(),1,64,16,5,0,96,7,6000,0,true,2);
        var folder=DimensionType.getStorageFolder(profile.dimension(),server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT));
        var marker=folder.getParent().resolve(".gv2-sky-fixture");
        try {
            if(java.nio.file.Files.exists(folder)&&!java.nio.file.Files.isRegularFile(marker))
                throw new IllegalStateException("Reserved sky fixture directory is occupied: "+folder);
            java.nio.file.Files.createDirectories(marker.getParent());
            java.nio.file.Files.writeString(marker,"native-nexus-sky-fixture");
        }catch(java.io.IOException error){throw new IllegalStateException(error);}
        var batch=NexusRegistries.begin(server);
        var clock=batch.edit(Registries.WORLD_CLOCK).register(ResourceKey.create(Registries.WORLD_CLOCK,profile.key("clock")),
                WorldClock.DIRECT_CODEC.parse(JsonOps.INSTANCE,new JsonObject()).getOrThrow(),RegistrationInfo.BUILT_IN);
        var timelineIds=new JsonArray();
        for(var original:batch.original(Registries.TIMELINE).listElements().toList()) {
            var value=Timeline.DIRECT_CODEC.encodeStart(batch.ops(),original.value()).getOrThrow().getAsJsonObject();
            if(!value.has("clock")||!value.get("clock").getAsString().equals("minecraft:overworld"))continue;
            var key=profile.key("timeline/"+original.key().identifier().getPath());
            value.addProperty("clock",profile.key("clock").toString());
            batch.edit(Registries.TIMELINE).register(ResourceKey.create(Registries.TIMELINE,key),
                    Timeline.DIRECT_CODEC.parse(batch.ops(),value).getOrThrow(),RegistrationInfo.BUILT_IN);
            timelineIds.add(key.toString());
        }
        var plain=batch.original(Registries.BIOME).getOrThrow(Biomes.PLAINS).value();
        var biome=Biome.DIRECT_CODEC.encodeStart(batch.ops(),plain).getOrThrow().getAsJsonObject();
        var biomeAttrs=biome.has("attributes")?biome.getAsJsonObject("attributes"):new JsonObject();
        biomeAttrs.addProperty("minecraft:visual/sky_color","#a72f86");
        biomeAttrs.addProperty("minecraft:visual/fog_color","#356c48");
        biome.add("attributes",biomeAttrs);
        var biomeKey=profile.key("biome/0");
        batch.edit(Registries.BIOME).register(ResourceKey.create(Registries.BIOME,biomeKey),
                Biome.DIRECT_CODEC.parse(batch.ops(),biome).getOrThrow(),RegistrationInfo.BUILT_IN);
        var prototype=type==DimensionType.Skybox.END?server.getLevel(Level.END):
                type==DimensionType.Skybox.NONE?server.getLevel(Level.NETHER):server.overworld();
        var dimension=DimensionType.DIRECT_CODEC.encodeStart(batch.ops(),prototype.dimensionType()).getOrThrow().getAsJsonObject();
        dimension.addProperty("min_y",-64);dimension.addProperty("height",384);dimension.addProperty("logical_height",384);
        dimension.addProperty("default_clock",profile.key("clock").toString());dimension.add("timelines",timelineIds);
        dimension.addProperty("has_ender_dragon_fight",false);
        var attrs=dimension.has("attributes")?dimension.getAsJsonObject("attributes"):new JsonObject();
        attrs.addProperty("minecraft:visual/cloud_height",cloudHeight);
        attrs.addProperty("minecraft:visual/cloud_color","#ffffffff");
        dimension.add("attributes",attrs);
        var holder=batch.edit(Registries.DIMENSION_TYPE).register(ResourceKey.create(Registries.DIMENSION_TYPE,profile.key("type")),
                DimensionType.DIRECT_CODEC.parse(batch.ops(),dimension).getOrThrow(),RegistrationInfo.BUILT_IN);
        var flat=new JsonObject();flat.addProperty("type","minecraft:flat");
        var settings=new JsonObject();settings.addProperty("biome",biomeKey.toString());settings.add("layers",new JsonArray());
        settings.addProperty("features",false);settings.addProperty("lakes",false);settings.add("structure_overrides",new JsonArray());flat.add("settings",settings);
        var generator=ChunkGenerator.CODEC.parse(batch.ops(),flat).getOrThrow();
        batch.finish();
        var original=(PrimaryLevelData)server.getWorldData();
        var data=new PrimaryLevelData(original.getLevelSettings(),PrimaryLevelData.SpecialWorldProperty.NONE,Lifecycle.stable());
        data.setGameTime(server.overworld().getGameTime());
        var level=new NexusServerLevel(server,((MinecraftServerRegistriesAccessor)server).nexus$getStorage(),data,profile,
                new LevelStem(holder,generator),new ClockState(6000,0,0,true));
        level.getChunkSource().setViewDistance(server.getPlayerList().getViewDistance());
        level.getChunkSource().setSimulationDistance(server.getPlayerList().getSimulationDistance());
        ((MinecraftServerRegistriesAccessor)server).nexus$getLevels().put(profile.dimension(),level);
        ServerLevelEvents.LOAD.invoker().onLevelLoad(server,level);
        return level;
    }
    static void close(MinecraftServer server,NexusServerLevel level) {
        if(level==null)return;
        ServerLevelEvents.UNLOAD.invoker().onLevelUnload(server,level);
        ((MinecraftServerRegistriesAccessor)server).nexus$getLevels().remove(level.dimension(),level);
        try {level.close();}catch(java.io.IOException error){throw new IllegalStateException(error);}
    }
}
