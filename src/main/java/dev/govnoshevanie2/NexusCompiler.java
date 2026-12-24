package dev.govnoshevanie2;

import com.google.gson.*;
import com.mojang.serialization.Codec;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.timeline.Timeline;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.dimension.DimensionType;
import java.util.*;
import static dev.govnoshevanie2.NexusJson.*;

/** Compiles procedural Java inputs through the running version's native codecs.
 * Definitions are persisted, not regenerated after a mod update. No datapack or functions. */
final class NexusCompiler {
    record Result(RegistryAccess.Frozen access, JsonArray definitions) {}
    private final MinecraftServer server;
    private final NexusProfile p;
    private final SplittableRandom r;
    private final NexusRegistries.Batch batch;
    private final JsonArray definitions=new JsonArray();
    private final List<Block> solids=NexusPalette.solids().stream().map(net.minecraft.world.level.block.state.BlockState::getBlock).distinct().toList();
    private final List<Identifier> biomes=new ArrayList<>();
    private Block base;
    private NexusSpawnPools.Pool spawnPool;
    NexusCompiler(MinecraftServer server,NexusProfile profile) {
        this.server=server;p=profile;r=new SplittableRandom(p.seed());batch=NexusRegistries.begin(server);
    }
    static Result compile(MinecraftServer server,NexusProfile p,JsonArray saved) {
        var c=new NexusCompiler(server,p);
        c.spawnPool=saved==null?null:NexusSpawnPools.saved(saved);
        if(c.spawnPool==null)c.spawnPool=NexusSpawnPools.create(server,p);
        if(c.spawnPool.biomeIndexes().size()!=p.biomeCount())throw new IllegalArgumentException("Saved spawn pool biome count mismatch");
        c.definitions.add(NexusSpawnPools.definition(p,c.spawnPool));
        if(saved==null)c.generate();else c.restore(saved);
        NexusStructureTags.bind(c.batch,p,c.definitions);
        var access=c.batch.finish();
        NexusSpawnPools.install(server,p,c.spawnPool);
        for(var e:c.definitions){var j=e.getAsJsonObject();if(j.get("registry").getAsString().equals("govnoshevanie2:enchantment_program"))
            NexusPrograms.install(server,Identifier.parse(j.get("id").getAsString()),NexusPrograms.decode(j.get("value")));}
        NexusItemActions.restore(server,c.definitions);
        return new Result(access,c.definitions);
    }
    RegistryAccess access(){return batch.provisionalAccess();}
    MinecraftServer server(){return server;}
    void sourceDefinition(JsonObject definition){definitions.add(definition.deepCopy());}
    JsonArray definitionView(){return definitions;}
    NexusSpawnPools.Pool spawnPool(){return spawnPool;}
    void spawnEcology(JsonObject attrs,int biome){NexusSpawnPools.ecology(attrs,spawnPool,biome,server.overworld());}
    static Optional<NexusTerrainRules.Spec> savedTerrain(JsonArray definitions){
        var atlas=savedAtlas(definitions);if(atlas.isPresent())return Optional.of(atlas.get().anchor());
        for(var e:definitions){var j=e.getAsJsonObject();if(j.get("registry").getAsString().equals(Registries.NOISE_SETTINGS.identifier().toString())){
            var found=findTerrain(j.get("value"));if(found!=null)return Optional.of(NexusTerrainDensity.SPEC.codec().parse(com.mojang.serialization.JsonOps.INSTANCE,found).getOrThrow());
        }}return Optional.empty();
    }
    static Optional<NexusAtlasRules.Spec> savedAtlas(JsonArray definitions){
        for(var e:definitions){var j=e.getAsJsonObject();if(j.get("registry").getAsString().equals(Registries.NOISE_SETTINGS.identifier().toString())){
            var found=findAtlas(j.get("value"));if(found!=null)return Optional.of(NexusAtlasDensity.SPEC.codec().parse(com.mojang.serialization.JsonOps.INSTANCE,found).getOrThrow());
        }}return Optional.empty();
    }
    private static JsonObject findAtlas(JsonElement element){
        if(element.isJsonObject()){
            var j=element.getAsJsonObject();if(j.has("type")&&j.get("type").isJsonPrimitive()&&j.get("type").getAsString().equals(Govnoshevanie2.id("nexus_atlas").toString()))return j;
            for(var entry:j.entrySet()){var found=findAtlas(entry.getValue());if(found!=null)return found;}
        }else if(element.isJsonArray())for(var value:element.getAsJsonArray()){var found=findAtlas(value);if(found!=null)return found;}
        return null;
    }
    private static JsonObject findTerrain(JsonElement element){
        if(element.isJsonObject()){
            var j=element.getAsJsonObject();if(j.has("type")&&j.get("type").isJsonPrimitive()&&j.get("type").getAsString().equals(Govnoshevanie2.id("nexus_terrain").toString()))return j;
            for(var entry:j.entrySet()){var found=findTerrain(entry.getValue());if(found!=null)return found;}
        }else if(element.isJsonArray())for(var value:element.getAsJsonArray()){var found=findTerrain(value);if(found!=null)return found;}
        return null;
    }
    void sealEnchantments(){batch.seal(Registries.ENCHANTMENT);}
    <T> Holder.Reference<T> add(ResourceKey<? extends Registry<T>> registry,Codec<T> codec,Identifier id,JsonElement json) {
        T value=decode(codec,json,access());
        var h=batch.edit(registry).register(ResourceKey.create(registry,id),value,RegistrationInfo.BUILT_IN);
        definitions.add(object("registry",registry.identifier().toString(),"id",id.toString(),"value",json.deepCopy()));return h;
    }
    <T> List<Holder.Reference<T>> vanilla(ResourceKey<? extends Registry<T>> key) {
        return batch.original(key).listElements().filter(h->h.key().identifier().getNamespace().equals("minecraft")).toList();
    }
    private String block(Block b){return BuiltInRegistries.BLOCK.getKey(b).toString();}
    private Block randomBlock(){return solids.get(r.nextInt(solids.size()));}
    void template(Identifier id,net.minecraft.nbt.CompoundTag tag){
        definitions.add(object("registry","govnoshevanie2:template","id",id.toString(),"value",NexusTemplates.encode(tag)));
    }
    void enchantment(Identifier id,JsonObject json,Identifier source){
        var original=batch.original(Registries.ENCHANTMENT).get(source).orElseThrow();
        var generated=add(Registries.ENCHANTMENT,net.minecraft.world.item.enchantment.Enchantment.DIRECT_CODEC,id,json);
        definitions.get(definitions.size()-1).getAsJsonObject().addProperty("inherit_tags_from",source.toString());
        batch.original(Registries.ENCHANTMENT).getTags().filter(tag->tag.contains(original)).forEach(tag->batch.addTag(Registries.ENCHANTMENT,tag.key(),List.of(generated)));
    }
    /** Resolve compatibility from the bound original registry, never provisional named tags.
     * Later entries exclude earlier incompatible prototypes, so registration order is immaterial. */
    JsonArray enchantmentConflicts(Identifier source){
        var registry=batch.original(Registries.ENCHANTMENT);
        var prototype=registry.get(source).orElseThrow();
        var conflicts=new LinkedHashSet<String>();
        for(var candidate:registry.listElements().toList())if(enchantmentConflict(prototype,candidate))conflicts.add(candidate.key().identifier().toString());
        for(var element:definitions){
            var definition=element.getAsJsonObject();
            if(!definition.get("registry").getAsString().equals(Registries.ENCHANTMENT.identifier().toString())||!definition.has("inherit_tags_from"))continue;
            var previous=registry.get(Identifier.parse(definition.get("inherit_tags_from").getAsString())).orElseThrow();
            if(enchantmentConflict(prototype,previous))conflicts.add(definition.get("id").getAsString());
        }
        var result=new JsonArray();conflicts.forEach(result::add);return result;
    }
    private static boolean enchantmentConflict(Holder.Reference<net.minecraft.world.item.enchantment.Enchantment> first,Holder.Reference<net.minecraft.world.item.enchantment.Enchantment> second){
        // Published snapshots can contain equivalent keys with different reference identities.
        return first.key().equals(second.key())
                ||first.value().exclusiveSet().stream().anyMatch(holder->holder.is(second.key()))
                ||second.value().exclusiveSet().stream().anyMatch(holder->holder.is(first.key()));
    }
    void program(Identifier id,JsonObject json){NexusPrograms.decode(json);definitions.add(object("registry","govnoshevanie2:enchantment_program","id",id.toString(),"value",json));}
    void actionDefinition(JsonObject definition){definitions.add(definition.deepCopy());}
    private void biome(Identifier id,JsonObject json,Identifier source){
        var original=batch.original(Registries.BIOME).get(source).orElseThrow();
        var generated=add(Registries.BIOME,Biome.DIRECT_CODEC,id,json);
        definitions.get(definitions.size()-1).getAsJsonObject().addProperty("inherit_tags_from",source.toString());
        batch.original(Registries.BIOME).getTags().filter(tag->tag.contains(original)).forEach(tag->batch.addTag(Registries.BIOME,tag.key(),List.of(generated)));
    }
    private void generate() {
        boolean modern=p.generatorVersion()>=2,fork=modern&&NexusAtlasRules.overworldFork(p.seed());
        base=fork?Blocks.STONE:randomBlock();
        add(Registries.WORLD_CLOCK,WorldClock.DIRECT_CODEC,p.key("clock"),object());
        // Clone every native overworld timeline; retain 26.3's full environmental tracks.
        var timelines=new JsonArray();
        for(var h:vanilla(Registries.TIMELINE)) {
            var j=encode(Timeline.DIRECT_CODEC,h.value(),access()).getAsJsonObject();
            if(!j.has("clock")||!j.get("clock").getAsString().equals("minecraft:overworld"))continue;
            j.addProperty("clock",p.key("clock").toString());
            var id=p.key("timeline/"+h.key().identifier().getPath());
            add(Registries.TIMELINE,Timeline.DIRECT_CODEC,id,j);timelines.add(id.toString());
        }
        for(int i=0;i<8;i++) {
            int count=r.nextInt(2,10);var mods=new JsonArray();for(int n=0;n<count;n++)mods.add(r.nextDouble(.1,2.1));
            add(Registries.NOISE,NormalNoise.DIRECT_CODEC,p.key("noise/"+i),object("base_octave",r.nextInt(-12,-2),
                    "octave_count",count,"base_amplitude",log(r,.3,1.8),"amplitude_modifiers",mods));
        }
        var domains=new NexusDomains(this,p);
        domains.compile();
        var imported=NexusImportedSources.compile(this,p);
        var templates=modern?NexusBiomeStyles.templates(vanilla(Registries.BIOME),fork):vanilla(Registries.BIOME);
        if(templates.isEmpty())throw new IllegalStateException("No native Nexus biome prototypes");
        var shuffled=new ArrayList<>(templates);
        if(modern)for(int i=shuffled.size()-1;i>0;i--){int n=r.nextInt(i+1);var h=shuffled.get(i);shuffled.set(i,shuffled.get(n));shuffled.set(n,h);}
        var biomeTemplates=new ArrayList<Identifier>();
        // Native features are sampled from current registries, so additions in 26.3 participate.
        var placed=vanilla(Registries.PLACED_FEATURE);
        var featureStages=new HashMap<Identifier,Integer>();
        for(var biome:templates){var stages=biome.value().getGenerationSettings().features();
            for(int step=0;step<stages.size();step++)for(var feature:stages.get(step)){
                var key=feature.unwrapKey();if(key.isPresent())featureStages.putIfAbsent(key.get().identifier(),step);
            }
        }
        for(int i=0;i<p.biomeCount();i++) {
            var prototype=modern?shuffled.get(i%shuffled.size()):templates.get(r.nextInt(templates.size()));
            biomeTemplates.add(prototype.key().identifier());
            var j=encode(Biome.DIRECT_CODEC,prototype.value(),access()).getAsJsonObject();
            if(!fork){
            j.addProperty("temperature",r.nextDouble(-1,2));j.addProperty("downfall",r.nextDouble());
            j.addProperty("has_precipitation",r.nextDouble()<.7);
            var attrs=j.has("attributes")?j.getAsJsonObject("attributes"):object();
            attrs.addProperty("minecraft:visual/sky_color",color(r));
            attrs.addProperty("minecraft:visual/fog_color",color(r));
            var effects=j.has("effects")?j.getAsJsonObject("effects"):object();
            effects.addProperty("foliage_color",color(r));
            effects.addProperty("grass_color",color(r));j.add("effects",effects);
            j.add("attributes",attrs);
            }
            var spawnAttrs=j.has("attributes")?j.getAsJsonObject("attributes"):object();
            domains.ecology(spawnAttrs,i);j.add("attributes",spawnAttrs);
            j.add("carvers",domains.carvers(i));
            var features=new JsonArray();for(int step=0;step<11;step++)features.add(new JsonArray());
            int n=modern?Math.min(heavy(r,5,8,300),Math.max(6,600/p.biomeCount())):heavy(r,5,8,300);
            for(int f=0;f<n;f++) {
                var proto=placed.get(r.nextInt(placed.size()));
                var v=encode(PlacedFeature.DIRECT_CODEC,proto.value(),access()).getAsJsonObject();
                // Registry references stay references; vary the referenced feature independently.
                if(v.get("feature").isJsonPrimitive()) {
                    var original=batch.original(Registries.FEATURE).get(Identifier.parse(v.get("feature").getAsString())).orElseThrow();
                    var fj=encode(Feature.DIRECT_CODEC,original.value(),access()).deepCopy();
                    vary(fj);
                    varyFeatureMaterials(fj);
                    var fid=p.key("feature/"+i+"/"+f);
                    try {add(Registries.FEATURE,Feature.DIRECT_CODEC,fid,fj);v.addProperty("feature",fid.toString());}
                    catch(IllegalStateException|IllegalArgumentException ignored) { /* Valid native prototype remains available. */ }
                }
                vary(v.get("placement"));
                var id=p.key("placed/"+i+"/"+f);
                try {add(Registries.PLACED_FEATURE,PlacedFeature.DIRECT_CODEC,id,v);}
                catch(IllegalStateException|IllegalArgumentException ignored){continue;}
                // Preserve native stages: lakes/dungeons must precede the portal room.
                int step=Math.min(10,featureStages.getOrDefault(proto.key().identifier(),0));
                features.get(step).getAsJsonArray().add(id.toString());
            }
            imported.biome(features,p.seed(),i);
            j.add("features",features);
            var id=p.key("biome/"+i);if(modern)biome(id,j,prototype.key().identifier());else add(Registries.BIOME,Biome.DIRECT_CODEC,id,j);biomes.add(id);
        }
        var atlas=modern?NexusAtlasRules.create(p.seed(),p.minY(),p.height(),biomeTemplates.stream().map(Identifier::getPath).toList()):null;
        var settings=encode(NoiseGeneratorSettings.DIRECT_CODEC,
                batch.original(Registries.NOISE_SETTINGS).getValueOrThrow(NoiseGeneratorSettings.OVERWORLD),access()).getAsJsonObject();
        settings.add("noise",object("min_y",p.minY(),"height",p.height()));
        settings.addProperty("default_block",block(base));
        settings.addProperty("default_fluid",!fork&&r.nextDouble()<.15?"minecraft:lava":"minecraft:water");
        settings.addProperty("sea_level",p.geometry()==NexusProfile.Geometry.ISLANDS?p.minY():p.seaLevel());
        settings.remove("aquifers");settings.add("spawn_target",array());settings.add("debug_functions",array());
        var router=object("temperature",noise(1,.7,.4),"vegetation",noise(2,.8,.5),"continents",noise(3,.8,.1),
                "erosion",noise(4,.9,.4),"depth",gradient(p.minY(),p.minY()+p.height(),1,-1),
                "ridges",noise(5,1.2,.3),"chunk_surface_level",p.seaLevel());
        JsonElement shape=op("add",gradient(p.minY(),p.minY()+p.height(),1.6,-2.2),
                op("mul",noise(0,log(r,.3,2),log(r,.1,3)),p.terrain()==NexusProfile.Terrain.CHAOS?2.3:.9));
        if(p.terrain()==NexusProfile.Terrain.MOUNTAINS)
            shape=op("add",shape,op("mul",noise(6,.25,.03),1.6));
        if(p.geometry()!=NexusProfile.Geometry.OPEN) {
            var band=object("type","minecraft:abs","input",gradient(p.minY(),p.minY()+p.height(),-1,1));
            shape=op("add",op("mul",noise(0,1,1),1.2),op("mul",band,p.geometry()==NexusProfile.Geometry.CAVERN?2.5:-2.5));
        }
        if(p.terrain()==NexusProfile.Terrain.SPIRES)shape=op("add",shape,op("mul",object("type","minecraft:abs","input",noise(6,1.4,.02)),1.5));
        if(p.terrain()==NexusProfile.Terrain.TERRACES){
            // Continuous, shallow shelves rather than discontinuous section boundaries.
            int steps=r.nextInt(4,10);
            for(int i=1;i<steps;i++){
                int y=p.minY()+p.height()*i/steps;
                var band=op("min",gradient(y-5,y,0,.35),gradient(y,y+5,.35,0));
                shape=op("add",shape,band);
            }
        }
        // Smooth top/bottom fades cover the full chosen height, including negative Y.
        shape=object("type","minecraft:lerp","alpha",gradient(p.minY()+p.height()-24,p.minY()+p.height(),0,1),"first",shape,"second",-3);
        shape=object("type","minecraft:lerp","alpha",gradient(p.minY(),p.minY()+16,0,1),"first",p.geometry()==NexusProfile.Geometry.ISLANDS?-3:3,"second",shape);
        int xz=4,dy=8;
        if(modern){
            var custom=NexusAtlasDensity.SPEC.codec().encodeStart(com.mojang.serialization.JsonOps.INSTANCE,atlas).getOrThrow().getAsJsonObject();
            custom.addProperty("type",Govnoshevanie2.id("nexus_atlas").toString());shape=custom;xz=4;dy=4;
            settings.addProperty("sea_level",fork?p.seaLevel():p.minY());
        }else if(p.terrain()==NexusProfile.Terrain.PROCEDURAL){
            var terrain=NexusTerrainRules.create(p.seed(),p.minY(),p.height());
            var custom=NexusTerrainDensity.SPEC.codec().encodeStart(com.mojang.serialization.JsonOps.INSTANCE,terrain).getOrThrow().getAsJsonObject();
            custom.addProperty("type",Govnoshevanie2.id("nexus_terrain").toString());shape=custom;
            xz=terrain.horizontalStep();dy=terrain.verticalStep();
            settings.addProperty("sea_level",terrain.flooded()?p.seaLevel():p.minY());
        }
        router.add("final_density",op("add",object("type","minecraft:interpolated","cell_size_xz",xz,"cell_size_y",dy,"input",shape),object("type","minecraft:beardifier")));
        settings.add("noise_router",router);
        // Independent biome surfaces plus a per-world substrate. All custom blocks obey the whitelist.
        var rules=new JsonArray();
        if(modern){
            for(int i=0;i<biomes.size();i++){
                var rocks=new JsonArray();for(var rock:NexusBiomeStyles.geology(p.seed(),i,fork))rocks.add(block(rock.getBlock()));
                var strata=object("type",Govnoshevanie2.id("nexus_strata").toString(),"version",2,"seed",atlas.landforms().get(i).seed(),
                    "tilt_x",atlas.tiltX(),"tilt_z",atlas.tiltZ(),"width",6+i%23,"palette",rocks);
                rules.add(object("type","minecraft:condition","if_true",object("type","minecraft:biome","biome_is",array(biomes.get(i).toString())),
                    "then_run",object("type","minecraft:sequence","sequence",array(NexusBiomeStyles.surfaceRule(biomeTemplates.get(i),p.seed(),i,fork),strata))));
            }
            var palette=new JsonArray();
            var rock=fork?List.of(Blocks.STONE,Blocks.ANDESITE,Blocks.GRANITE,Blocks.DIORITE,Blocks.TUFF,Blocks.DEEPSLATE,Blocks.CALCITE):solids;
            for(int i=0;i<Math.min(12,rock.size());i++)palette.add(block(rock.get(Math.floorMod(i+(int)p.seed(),rock.size()))));
            rules.add(object("type",Govnoshevanie2.id("nexus_strata").toString(),"version",2,"seed",p.seed(),"tilt_x",atlas.tiltX(),"tilt_z",atlas.tiltZ(),"width",r.nextInt(6,33),"palette",palette));
        }else for(var biome:biomes)rules.add(object("type","minecraft:condition","if_true",object("type","minecraft:biome","biome_is",array(biome.toString())),
                "then_run",object("type","minecraft:condition","if_true",object("type","minecraft:stone_depth","offset",0,"add_surface_depth",false,"secondary_depth_range",0,"surface_type","floor"),
                "then_run",object("type","minecraft:block","result_state",block(randomBlock())))));
        rules.add(object("type","minecraft:block","result_state",block(base)));
        settings.add("material_rule",object("type","minecraft:sequence","sequence",rules));
        add(Registries.NOISE_SETTINGS,NoiseGeneratorSettings.DIRECT_CODEC,p.key("terrain"),settings);
        structures();
        imported.finish(this,p);
        if(p.generatorVersion()<3||NexusSourceSelection.legacyGeometry(p.seed()))NexusTemplates.generate(this,p);
        var types=vanilla(Registries.DIMENSION_TYPE);
        var prototypeType=fork?types.stream().filter(h->h.key().identifier().getPath().equals("overworld")).findFirst().orElseThrow():types.get(r.nextInt(types.size()));
        var type=encode(DimensionType.DIRECT_CODEC,prototypeType.value(),access()).getAsJsonObject();
        type.addProperty("min_y",p.minY());type.addProperty("height",p.height());type.addProperty("logical_height",p.height());
        type.addProperty("coordinate_scale",log(r,.125,8));type.addProperty("has_ceiling",p.geometry()==NexusProfile.Geometry.CAVERN);
        type.addProperty("has_skylight",fork||r.nextDouble()<.93);type.addProperty("ambient_light",fork?0:r.nextDouble()<.7?0:r.nextDouble());
        type.addProperty("default_clock",p.key("clock").toString());type.add("timelines",timelines);
        type.addProperty("has_ender_dragon_fight",false);
        var attrs=type.has("attributes")?type.getAsJsonObject("attributes"):object();if(!fork){attrs.addProperty("minecraft:visual/sky_color",color(r));
        attrs.addProperty("minecraft:visual/fog_color",color(r));}attrs.addProperty("minecraft:visual/cloud_height",p.minY()+p.height()*(modern?.94:.8));
        type.add("attributes",attrs);
        add(Registries.DIMENSION_TYPE,DimensionType.DIRECT_CODEC,p.key("type"),type);
    }
    private void structures() {
        var all=vanilla(Registries.STRUCTURE);
        var ids=new JsonArray();for(var id:biomes)ids.add(id.toString());
        int n=heavy(r,8,5,125);
        for(int i=0;i<n;i++) {
            var h=all.get(r.nextInt(all.size()));
            var j=encode(Structure.DIRECT_CODEC,h.value(),access()).getAsJsonObject();j.add("biomes",ids.deepCopy());
            var variation=NexusStructureVariation.forStructure(p.seed(),h.key().identifier());
            if(p.generatorVersion()>=2)variation.applyNativeSize(j);
            if(p.generatorVersion()>=2&&!j.get("type").getAsString().equals("minecraft:jigsaw")
                    &&!j.get("type").getAsString().equals("minecraft:stronghold")){
                var source=j.deepCopy();j.addProperty("type",Govnoshevanie2.id("nexus_cluster").toString());
                j.add("source",source);j.addProperty("buildings",1+(int)Math.floorMod(NexusTerrainRules.mix(p.seed()^h.key().identifier().hashCode()),4));
            }
            var id=p.key("structure/"+i);add(Registries.STRUCTURE,Structure.DIRECT_CODEC,id,j);
            var set=object("structures",array(object("structure",id.toString(),"weight",1)),"placement",object("type","minecraft:random_spread",
                    "spacing",p.generatorVersion()>=2?variation.spacing():r.nextInt(24,65),"separation",p.generatorVersion()>=2?variation.separation():8,"salt",r.nextInt(Integer.MAX_VALUE)));
            add(Registries.STRUCTURE_SET,StructureSet.DIRECT_CODEC,p.key("set/"+i),set);
        }
        var j=object("type","minecraft:stronghold","biomes",array(biomes.get(p.portalBiome()).toString()),"spawn_overrides",object(),"step","surface_structures","terrain_adaptation","bury");
        var stronghold=add(Registries.STRUCTURE,Structure.DIRECT_CODEC,p.key("stronghold"),j);
        batch.addTag(Registries.STRUCTURE,net.minecraft.tags.StructureTags.EYE_OF_ENDER_LOCATED,List.of(stronghold));
        add(Registries.STRUCTURE_SET,StructureSet.DIRECT_CODEC,p.key("set/stronghold"),object("structures",array(object("structure",p.key("stronghold").toString(),"weight",1)),
                "placement",object("type","minecraft:random_spread","spacing",p.strongholdSpacing(),"separation",p.strongholdSeparation(),"salt",p.strongholdSalt())));
    }
    private JsonObject noise(int i,double xz,double y){return object("type","minecraft:noise","noise",p.key("noise/"+i).toString(),"xz_scale",xz,"y_scale",y);}
    private static JsonObject gradient(int lo,int hi,double a,double b){return object("type","minecraft:gradient","axis","y","from_coordinate",lo,"to_coordinate",hi,"from_value",a,"to_value",b);}
    private static JsonObject op(String type,Object a,Object b){return object("type","minecraft:"+type,"left",a,"right",b);}
    /** Independent output states; selectors and replacement predicates retain their meaning. */
    private void varyFeatureMaterials(JsonElement element) {
        if(element.isJsonArray()){for(var child:element.getAsJsonArray())varyFeatureMaterials(child);return;}
        if(!element.isJsonObject())return;
        var object=element.getAsJsonObject();
        if(object.has("id")&&object.get("id").isJsonPrimitive()
                &&object.keySet().stream().allMatch(key->key.equals("id")||key.equals("properties"))) {
            var id=Identifier.tryParse(object.get("id").getAsString());
            if(id!=null&&BuiltInRegistries.BLOCK.getOptional(id).isPresent()) {
                var pool=NexusPalette.featureMaterials();
                var state=encode(net.minecraft.world.level.block.state.BlockState.CODEC,pool.get(r.nextInt(pool.size())),access());
                object.entrySet().clear();
                // Native BlockState codec may collapse default properties to a string;
                // provider constants accept the full {id,properties} representation too.
                if(state.isJsonObject())for(var entry:state.getAsJsonObject().entrySet())object.add(entry.getKey(),entry.getValue());
                else object.add("id",state);
                return;
            }
        }
        for(var entry:new ArrayList<>(object.entrySet())) {
            String key=entry.getKey();
            if(key.equals("predicate")||key.equals("target")||key.startsWith("can_")||key.equals("valid_base_block"))continue;
            varyFeatureMaterials(entry.getValue());
        }
    }
    /** Mutate only named native schemas; unrelated nested size/count fields remain intact. */
    private void vary(JsonElement e) {
        if(e==null)return;
        if(e.isJsonArray()){for(var v:e.getAsJsonArray())vary(v);return;}
        if(!e.isJsonObject())return;
        var j=e.getAsJsonObject();String type=j.has("type")&&j.get("type").isJsonPrimitive()?j.get("type").getAsString():"";
        switch(type){
            case "minecraft:ore","minecraft:scattered_ore" -> {j.addProperty("size",r.nextInt(1,33));j.addProperty("discard_chance_on_air_exposure",r.nextDouble());}
            case "minecraft:count" -> j.addProperty("count",r.nextInt(1,9));
            case "minecraft:rarity_filter" -> j.addProperty("chance",r.nextInt(2,81));
            case "minecraft:height_range" -> j.add("height",object("type","minecraft:uniform","min_inclusive",object("above_bottom",0),"max_inclusive",object("below_top",0)));
            // 26.3 tree feature codecs store these placers directly on the feature
            // object (including below_trunk_provider), not under a legacy config map.
            case "minecraft:tree" -> {
                for(String section:List.of("trunk_placer","foliage_placer"))if(j.has(section)&&j.get(section).isJsonObject()){
                    var placer=j.getAsJsonObject(section);
                    for(String key:List.of("base_height","height_rand_a","height_rand_b","radius","offset","height","trunk_height","foliage_height","leaf_placement_attempts","crown_height"))
                        if(placer.has(key)&&placer.get(key).isJsonPrimitive()&&placer.get(key).getAsJsonPrimitive().isNumber()){
                            int old=placer.get(key).getAsInt();int low=key.equals("base_height")||key.equals("height")||key.equals("trunk_height")||key.equals("foliage_height")||key.equals("leaf_placement_attempts")||key.equals("crown_height")?1:key.equals("offset")?-8:0;
                            int high=key.equals("base_height")||key.equals("trunk_height")||key.equals("crown_height")?32:key.equals("offset")?8:key.equals("radius")?8:key.equals("height")||key.equals("foliage_height")?8:key.equals("leaf_placement_attempts")?32:16;
                            placer.addProperty(key,Math.max(low,Math.min(high,old+r.nextInt(-1,2))));
                        }
                    for(String key:List.of("corner_hole_chance","hanging_leaves_chance","hanging_leaves_extension_chance","wide_bottom_layer_hole_chance"))
                        if(placer.has(key)&&placer.get(key).isJsonPrimitive()&&placer.get(key).getAsJsonPrimitive().isNumber())placer.addProperty(key,r.nextDouble());
                }
            }
            // Current vegetation_patch JSON uses a scalar or uniform-provider depth,
            // a uniform xz_radius, and these three probabilities.
            case "minecraft:vegetation_patch" -> {
                if(j.has("depth")&&j.get("depth").isJsonPrimitive()&&j.get("depth").getAsJsonPrimitive().isNumber())j.addProperty("depth",r.nextInt(1,4));
                else if(j.has("depth")&&j.get("depth").isJsonObject()){
                    var depth=j.getAsJsonObject("depth");if(depth.has("min_inclusive")&&depth.has("max_inclusive")){depth.addProperty("min_inclusive",r.nextInt(1,3));depth.addProperty("max_inclusive",r.nextInt(3,5));}
                }
                if(j.has("xz_radius")&&j.get("xz_radius").isJsonObject()){
                    var radius=j.getAsJsonObject("xz_radius");if(radius.has("min_inclusive")&&radius.has("max_inclusive")){radius.addProperty("min_inclusive",r.nextInt(2,5));radius.addProperty("max_inclusive",r.nextInt(5,10));}
                }
                if(j.has("vertical_range")&&j.get("vertical_range").isJsonPrimitive())j.addProperty("vertical_range",r.nextInt(3,11));
                for(String key:List.of("extra_bottom_block_chance","extra_edge_column_chance","vegetation_chance"))if(j.has(key)&&j.get(key).isJsonPrimitive())j.addProperty(key,r.nextDouble());
            }
            // These are current 26.3 overlay selectors used by native coral decorations.
            case "minecraft:random_block" -> {
                if(j.has("blocks")&&j.get("blocks").isJsonPrimitive()&&j.get("blocks").getAsString().equals("#minecraft:corals")&&r.nextBoolean())j.addProperty("blocks","#minecraft:coral_plants");
            }
            case "minecraft:lake" -> {
                if(j.has("barrier")&&j.get("barrier").isJsonObject())j.add("barrier",object("id",block(randomBlock())));
                if(j.has("fluid")&&j.get("fluid").isJsonObject()){
                    var fluid=j.getAsJsonObject("fluid");if(fluid.has("id")&&fluid.get("id").isJsonPrimitive()){
                        String id=fluid.get("id").getAsString();if(id.equals("minecraft:water")||id.equals("minecraft:lava"))fluid.addProperty("id",id.equals("minecraft:water")?"minecraft:lava":"minecraft:water");
                    }
                }
            }
            case "minecraft:random_chance" -> j.addProperty("chance",r.nextDouble(.05,.81));
        }
        if(j.has("predicate_type")&&j.get("predicate_type").getAsString().equals("minecraft:tag_match")&&j.has("tag")) {
            String tag=j.get("tag").getAsString();
            if(tag.contains("ore_replaceables")||tag.contains("base_stone")){
                j.remove("tag");j.addProperty("predicate_type","minecraft:block_match");j.addProperty("block",block(base));
            }
        }
        for(var v:new ArrayList<>(j.entrySet()))vary(v.getValue());
    }
    @SuppressWarnings({"rawtypes","unchecked"}) private void restore(JsonArray saved) {
        // Keep shipped IDs and non-defense mechanics. Known v3 defenses are balanced
        // once; a v4 universal catalogue is appended and unopened loot redirected.
        boolean upgrade=true;
        for(var e:saved){var j=e.getAsJsonObject();if(j.has("artifact_generator")&&j.get("artifact_generator").getAsInt()>=4){upgrade=false;break;}}
        var freshEnchantments=new ArrayList<String>();
        var lootEnchantmentAliases=new LinkedHashMap<String,String>();
        if(upgrade) {
            NexusEnchantmentGenerator.generate(this,p,freshEnchantments,"v4/");
            int oldIndex=0;
            for(var e:saved){var j=e.getAsJsonObject();
                if(j.get("registry").getAsString().equals(Registries.ENCHANTMENT.identifier().toString())&&
                        j.get("id").getAsString().startsWith(p.key("enchantment/").toString()))
                    lootEnchantmentAliases.put(j.get("id").getAsString(),freshEnchantments.get(oldIndex++%freshEnchantments.size()));
            }
        }
        boolean freshProvidersPending=upgrade;
        Map<String,Codec<?>> codecs=Map.ofEntries(Map.entry("world_clock",WorldClock.DIRECT_CODEC),Map.entry("worldgen/processor_list",net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType.DIRECT_CODEC),Map.entry("worldgen/template_pool",net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool.DIRECT_CODEC),Map.entry("worldgen/carver",net.minecraft.world.level.levelgen.carver.WorldCarver.DIRECT_CODEC),Map.entry("enchantment",net.minecraft.world.item.enchantment.Enchantment.DIRECT_CODEC),Map.entry("enchantment_provider",net.minecraft.world.item.enchantment.providers.EnchantmentProvider.DIRECT_CODEC),Map.entry("loot_table",net.minecraft.world.level.storage.loot.LootTable.DIRECT_CODEC),Map.entry("timeline",Timeline.DIRECT_CODEC),Map.entry("worldgen/noise",NormalNoise.DIRECT_CODEC),
                Map.entry("worldgen/feature",Feature.DIRECT_CODEC),Map.entry("worldgen/placed_feature",PlacedFeature.DIRECT_CODEC),Map.entry("worldgen/biome",Biome.DIRECT_CODEC),
                Map.entry("worldgen/noise_settings",NoiseGeneratorSettings.DIRECT_CODEC),Map.entry("worldgen/structure",Structure.DIRECT_CODEC),Map.entry("worldgen/structure_set",StructureSet.DIRECT_CODEC),Map.entry("dimension_type",DimensionType.DIRECT_CODEC));
        for(var e:saved){var j=e.getAsJsonObject();if(j.get("registry").getAsString().equals(Registries.ENCHANTMENT.identifier().toString()))j=NexusEnchantmentBalance.restore(j);var registry=Identifier.parse(j.get("registry").getAsString());var codec=codecs.get(registry.getPath());
            if(registry.toString().equals(NexusSpawnPools.REGISTRY))continue;
            if(registry.toString().equals(NexusImportedSources.REGISTRY)){sourceDefinition(j);continue;}
            if(registry.equals(Registries.BIOME.identifier())){
                j=j.deepCopy();var biomeJson=j.getAsJsonObject("value");
                var attrs=biomeJson.has("attributes")?biomeJson.getAsJsonObject("attributes"):object();
                String path=Identifier.parse(j.get("id").getAsString()).getPath();
                spawnEcology(attrs,Integer.parseInt(path.substring(path.lastIndexOf('/')+1)));
                biomeJson.add("attributes",attrs);
            }
            if(registry.equals(Govnoshevanie2.id("nexus_item_action"))){actionDefinition(j);continue;}
            if(registry.equals(Govnoshevanie2.id("enchantment_program"))){program(Identifier.parse(j.get("id").getAsString()),j.getAsJsonObject("value"));continue;}
            if(registry.equals(Govnoshevanie2.id("template"))){
                // Validate with the same bounded native reader, but retain the
                // shipped bytes. Compound-key iteration is not stable across JVMs;
                // recompressing an unchanged template needlessly rewrites chains.
                NexusTemplates.decode(j.get("value").getAsString());
                definitions.add(j.deepCopy());continue;
            }
            if(registry.equals(Registries.LOOT_TABLE.identifier())||registry.equals(Registries.ENCHANTMENT_PROVIDER.identifier())){
                sealEnchantments();
                if(freshProvidersPending){NexusEnchantmentGenerator.providers(this,p,freshEnchantments,"v4/");freshProvidersPending=false;}
            }
            if(registry.equals(Registries.ENCHANTMENT.identifier())&&j.has("inherit_tags_from")){
                if(upgrade&&j.has("artifact_generator")&&j.get("artifact_generator").getAsInt()==3&&java.util.Set.of("minecraft:loyalty","minecraft:riptide").contains(j.get("inherit_tags_from").getAsString())){
                    var exclusions=j.getAsJsonObject("value").has("exclusive_set")?j.getAsJsonObject("value").getAsJsonArray("exclusive_set").deepCopy():new JsonArray();
                    for(var exclusion:enchantmentConflicts(Identifier.parse(j.get("inherit_tags_from").getAsString())))if(!exclusions.asList().contains(exclusion))exclusions.add(exclusion);
                    j.getAsJsonObject("value").add("exclusive_set",exclusions);
                }
                enchantment(Identifier.parse(j.get("id").getAsString()),j.getAsJsonObject("value"),Identifier.parse(j.get("inherit_tags_from").getAsString()));
                var restored=definitions.get(definitions.size()-1).getAsJsonObject();
                for(String metadata:List.of("artifact_quality","artifact_utility","artifact_category","artifact_profile","artifact_generator","artifact_balance"))if(j.has(metadata))restored.add(metadata,j.get(metadata).deepCopy());
                continue;
            }
            if(registry.equals(Registries.BIOME.identifier())&&j.has("inherit_tags_from")){
                biome(Identifier.parse(j.get("id").getAsString()),j.getAsJsonObject("value"),Identifier.parse(j.get("inherit_tags_from").getAsString()));continue;
            }
            if(codec==null)throw new IllegalStateException("Unsupported Nexus registry: "+registry);
            JsonElement value=j.get("value");
            if(upgrade&&(registry.equals(Registries.LOOT_TABLE.identifier())||registry.equals(Registries.ENCHANTMENT_PROVIDER.identifier())))value=redirectLootEnchantments(value,lootEnchantmentAliases);
            add((ResourceKey)ResourceKey.createRegistryKey(registry),(Codec)codec,Identifier.parse(j.get("id").getAsString()),value);}
        if(freshProvidersPending){sealEnchantments();NexusEnchantmentGenerator.providers(this,p,freshEnchantments,"v4/");}
        var h=batch.edit(Registries.STRUCTURE).get(p.key("stronghold")).orElseThrow();
        batch.addTag(Registries.STRUCTURE,net.minecraft.tags.StructureTags.EYE_OF_ENDER_LOCATED,List.of(h));
    }

    private static JsonElement redirectLootEnchantments(JsonElement value,Map<String,String> aliases) {
        if(value.isJsonObject()) {
            var result=new JsonObject();
            for(var e:value.getAsJsonObject().entrySet())result.add(aliases.getOrDefault(e.getKey(),e.getKey()),redirectLootEnchantments(e.getValue(),aliases));
            return result;
        }
        if(value.isJsonArray()) {
            var result=new JsonArray();for(var e:value.getAsJsonArray())result.add(redirectLootEnchantments(e,aliases));return result;
        }
        if(value.isJsonPrimitive()&&value.getAsJsonPrimitive().isString())return NexusJson.value(aliases.getOrDefault(value.getAsString(),value.getAsString()));
        return value.deepCopy();
    }
}
