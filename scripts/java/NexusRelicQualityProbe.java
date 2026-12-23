package dev.govnoshevanie2;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.parameters.*;

/** Fixed, unfiltered sample of forty final appraised relics at player-facing depth sixty. */
public final class NexusRelicQualityProbe implements ModInitializer {
    public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(server->{
        var report=new JsonObject();var rows=new JsonArray();var checks=new JsonArray();String error="";
        long seed=0x3230323631323233L;int depth=60;
        try{
            var random=new SplittableRandom(seed);var level=server.overworld();
            var params=new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN,
                    net.minecraft.world.phys.Vec3.atCenterOf(level.getRespawnData().pos())).create(LootContextParamSets.CHEST);
            for(int world=0;world<4;world++){
                long id=986000L+world;
                var profile=NexusProfile.create(id,random.nextLong(),id,depth-1);
                var catalog=NexusRelicExamplesProbe.prepare(server,profile);
                int accepted=0;long lootSeed=random.nextLong();
                for(int roll=0;accepted<10&&roll<10000;roll++){
                    long current=lootSeed+roll;int tableIndex=roll%8;
                    var key=ResourceKey.create(Registries.LOOT_TABLE,profile.key("loot/"+tableIndex));
                    var table=catalog.access().lookupOrThrow(Registries.LOOT_TABLE).getOrThrow(key).value();
                    var drops=ScopedValue.where(NexusRelicExamplesProbe.CONTEXT,new NexusRelicExamplesProbe.Context(level,profile))
                            .call(()->table.getRandomItems(params,current));
                    for(var item:drops)if(NexusArtifacts.isArtifact(item)&&accepted<10){
                        double quality=NexusArtifacts.storedQuality(item);
                        if(!Double.isFinite(quality)||quality<0)throw new AssertionError("Invalid final quality");
                        var row=new JsonObject();row.addProperty("world_seed",profile.seed());row.addProperty("loot_seed",current);
                        row.addProperty("table",tableIndex);row.addProperty("quality",quality);
                        row.addProperty("carrier",net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item.getItem()).toString());
                        var marker=item.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty("gv2_nexus_artifact");
                        row.addProperty("sampled_budget",marker.getDoubleOr("sampled_budget",0));
                        rows.add(row);accepted++;
                    }
                }
                if(accepted!=10)throw new AssertionError("Insufficient native relic drops");
            }
            double[] values=new double[rows.size()];for(int i=0;i<values.length;i++)values[i]=rows.get(i).getAsJsonObject().get("quality").getAsDouble();
            Arrays.sort(values);
            report.addProperty("mean",Arrays.stream(values).average().orElseThrow());
            report.addProperty("median",(values[19]+values[20])/2);report.addProperty("maximum",values[39]);
            report.addProperty("base_distribution_mean",NexusArtifactQuality.depthMultiplier(depth)/Math.log(5));
            report.addProperty("base_distribution_median",NexusArtifactQuality.depthMultiplier(depth)*Math.log(2)/Math.log(5));
            checks.add("40 final appraised native loot relics, four independent depth60 profiles, first ten marked drops each, all eight chest tables cycled");
            checks.add("no filtering by carrier, ability, quality or sampled strength budget; no generated terrain or gameplay entities");
        }catch(Throwable failure){error=failure.toString();failure.printStackTrace();}
        report.addProperty("status",error.isEmpty()?"PASS":"FAIL");report.addProperty("error",error);
        report.addProperty("depth",depth);report.addProperty("seed",seed);report.add("samples",rows);report.add("checks",checks);
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(report));}
        catch(Exception failure){throw new RuntimeException(failure);}
    });}
}
