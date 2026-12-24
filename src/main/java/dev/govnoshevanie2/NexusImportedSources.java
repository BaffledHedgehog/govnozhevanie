package dev.govnoshevanie2;

import com.google.gson.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.Identifier;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import static dev.govnoshevanie2.NexusJson.*;

/** Offline source assets become ordinary persisted native definitions, never chunk-time IO.
 * The small index is read first; only selected project payloads are opened. */
final class NexusImportedSources {
    static final String REGISTRY="govnoshevanie2:imported_sources";
    private static final long INDEX_BYTES=4_000_000,ASSET_BYTES=16_000_000;
    record Placed(Identifier id,int stage) {}
    record Pending(String source,JsonObject asset,JsonObject report,long seed) {}
    record Selection(List<Placed> features,List<Pending> structures,JsonObject receipt) {
        Selection { features=List.copyOf(features);structures=List.copyOf(structures); }
        void biome(JsonArray stages,long seed,int biome) {
            for(int i=0;i<features.size();i++)if(NexusSourceSelection.biomeFeature(seed,biome,i,features.size())) {
                var placed=features.get(i);stages.get(placed.stage()).getAsJsonArray().add(placed.id().toString());
            }
        }
        void finish(NexusCompiler compiler,NexusProfile profile) {
            int ordinal=0;
            long templateBytes=0;
            for(var pending:structures) {
                Identifier id=profile.key("import/"+pending.source()+"/structure/"+ordinal++);
                try {
                    var budget=new TemplateBudget(Math.min(32_000_000L,96_000_000L-templateBytes));
                    if(pending.asset().has("value"))NexusImportedStructures.register(compiler,profile,id,pending.asset(),pending.seed(),budget);
                    else {
                        var tag=adaptTemplate(compiler,profile,pending.asset(),Map.of(),budget);
                        registerStructure(compiler,profile,id,tag,pending.seed());
                    }
                    templateBytes+=budget.used();
                    pending.report().addProperty("structures",pending.report().get("structures").getAsInt()+1);
                    pending.report().getAsJsonArray("accepted_structures").add(object("source_id",pending.asset().get("id"),"id",id.toString()));
                }catch(RuntimeException failure){reject(receipt.getAsJsonArray("rejected"),pending.source(),"structure",pending.asset().get("id").getAsString(),failure);}
            }
            receipt.addProperty("template_accounted_bytes",templateBytes);
            compiler.sourceDefinition(object("registry",REGISTRY,"id",profile.key("source_pool").toString(),"value",receipt));
            if(!receipt.getAsJsonArray("rejected").isEmpty())System.err.println("[Govnoshevanie2] Nexus import rejected "+receipt.getAsJsonArray("rejected").size()+" source assets; details saved in source_pool definitions");
        }
    }
    private NexusImportedSources() {}
    static final class TemplateBudget {
        private final long maximum;
        private long remaining;
        TemplateBudget(){this(32_000_000L);}
        TemplateBudget(long maximum){this.maximum=Math.max(0,maximum);remaining=this.maximum;}
        long used(){return maximum-remaining;}
        CompoundTag decode(String text) {
            var decoded=NexusTemplates.decodeMeasured(text,Math.min(8_000_000L,remaining));
            remaining-=decoded.accountedBytes();return decoded.tag();
        }
    }
    static Selection compile(NexusCompiler compiler,NexusProfile profile) {
        var features=new ArrayList<Placed>();
        var pendingStructures=new ArrayList<Pending>();
        var projects=new JsonArray();var failures=new JsonArray();
        var receipt=object("schema",1,"projects",projects,"rejected",failures);
        if(profile.generatorVersion()<3)return new Selection(features,pendingStructures,receipt);
        Path index=Path.of(System.getProperty("gv2.nexusSourceCatalog",
                FabricLoader.getInstance().getConfigDir().resolve("govnoshevanie2/nexus-import/catalog.json").toString())).toAbsolutePath().normalize();
        boolean bundled=!Files.exists(index)&&System.getProperty("gv2.nexusSourceCatalog")==null;
        try {
            byte[] indexData;
            if(bundled) {
                try(var stream=NexusImportedSources.class.getResourceAsStream("/govnoshevanie2/nexus_sources/catalog.json")) {
                    if(stream==null)return new Selection(features,pendingStructures,receipt);
                    indexData=bytes(stream,INDEX_BYTES);
                }
            }else indexData=bytes(index,INDEX_BYTES);
            var catalog=JsonParser.parseString(new String(indexData,StandardCharsets.UTF_8)).getAsJsonObject();
            if(catalog.get("schema").getAsInt()!=1)throw new IllegalArgumentException("Unsupported import index schema");
            if(!Boolean.getBoolean("gv2.nexusLegacySourceImports")&&(!catalog.has("native_data_version")
                    ||catalog.get("native_data_version").getAsInt()!=net.minecraft.SharedConstants.getCurrentVersion().dataVersion().version()))
                throw new IllegalArgumentException("Source catalogue requires offline native preparation for this Minecraft version");
            var sources=new TreeMap<String,JsonObject>();
            for(var entry:catalog.getAsJsonArray("sources")) {
                var source=entry.getAsJsonObject();String id=source.get("id").getAsString();
                if(!id.matches("[a-z0-9][a-z0-9_.-]{0,95}")||sources.putIfAbsent(id,source)!=null)
                    throw new IllegalArgumentException("Invalid or duplicate import source "+id);
                if(sources.size()>10000)throw new IllegalArgumentException("Import index exceeds 10000 source projects");
            }
            var featureSources=sources.values().stream().filter(j->j.get("features").getAsInt()>0).toList();
            var structureSources=sources.values().stream().filter(j->j.get("structures").getAsInt()>0).toList();
            var selected=new TreeMap<String,JsonObject>();
            for(var source:NexusSourceSelection.sample(featureSources,profile.seed()^0x46454154535243L,16))selected.put(source.get("id").getAsString(),source);
            for(var source:NexusSourceSelection.sample(structureSources,profile.seed()^0x53545255535243L,8))selected.put(source.get("id").getAsString(),source);
            for(var source:selected.values()) {
                String sourceId=source.get("id").getAsString();
                var report=object("id",sourceId,"sha256",source.get("sha256"),"revision",source.get("revision"),"url",source.get("url"),"license",source.get("license"));
                report.add("accepted_features",new JsonArray());report.add("accepted_structures",new JsonArray());
                int featureCount=0;
                try {
                    String assetName=source.get("asset").getAsString();
                    if(!assetName.matches("[a-z0-9][a-z0-9_.-]{0,127}\\.json"))throw new IllegalArgumentException("Invalid import asset file name");
                    byte[] bytes;
                    if(bundled) {
                        try(var stream=NexusImportedSources.class.getResourceAsStream("/govnoshevanie2/nexus_sources/"+assetName)) {
                            if(stream==null)throw new IOException("Missing bundled source asset "+assetName);
                            bytes=bytes(stream,ASSET_BYTES);
                        }
                    }else {
                        Path asset=index.getParent().resolve(assetName).normalize();
                        if(!asset.startsWith(index.getParent())||Files.isSymbolicLink(asset))throw new IllegalArgumentException("Import asset escapes catalogue directory");
                        bytes=bytes(asset,ASSET_BYTES);
                    }
                    String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
                    if(!hash.equals(source.get("sha256").getAsString()))throw new IllegalArgumentException("Import asset hash mismatch");
                    var payload=JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();
                    if(payload.get("schema").getAsInt()!=1||!payload.get("id").getAsString().equals(sourceId))throw new IllegalArgumentException("Import asset identity mismatch");
                    long seed=profile.seed()^sourceId.hashCode();
                    for(var entry:sample(payload,"features",seed,4)) {
                        if(features.size()>=48)break;
                        var feature=entry.getAsJsonObject();String key=feature.get("id").getAsString();
                        try {
                            int stage=feature.get("stage").getAsInt();
                            if(stage<0||stage>10)throw new IllegalArgumentException("Invalid native feature stage");
                            var id=profile.key("import/"+sourceId+"/placed/"+featureCount);
                            var normalized=NexusImportFormats.forWorld(feature.get("value"),profile);
                            NexusImportFormats.requireAdditivePlaced(normalized);
                            compiler.add(Registries.PLACED_FEATURE,PlacedFeature.DIRECT_CODEC,id,normalized);
                            report.getAsJsonArray("accepted_features").add(object("source_id",key,"id",id.toString(),"stage",stage));
                            features.add(new Placed(id,stage));featureCount++;
                        }catch(RuntimeException failure){reject(failures,sourceId,"feature",key,failure);}
                    }
                    for(var entry:sample(payload,"structures",seed^0x535452L,2)) {
                        if(pendingStructures.size()>=16)break;
                        var structure=entry.getAsJsonObject();String key=structure.get("id").getAsString();
                        pendingStructures.add(new Pending(sourceId,structure,report,seed^key.hashCode()));
                    }
                    report.addProperty("features",featureCount);report.addProperty("structures",0);projects.add(report);
                }catch(IOException|GeneralSecurityException|RuntimeException failure){reject(failures,sourceId,"project",sourceId,failure);}
            }
        }catch(IOException|RuntimeException failure){reject(failures,"catalog","index",index.getFileName().toString(),failure);}
        return new Selection(features,pendingStructures,receipt);
    }
    private static List<JsonElement> sample(JsonObject payload,String key,long seed,int maximum) {
        if(!payload.has(key))return List.of();
        return NexusSourceSelection.sample(payload.getAsJsonArray(key).asList(),seed,maximum);
    }
    private static void reject(JsonArray failures,String source,String kind,String id,Exception failure) {
        if(failures.size()>=128)return;
        String message=String.valueOf(failure.getMessage());
        failures.add(object("source",source,"kind",kind,"id",id,"reason",message.substring(0,Math.min(500,message.length()))));
    }
    private static byte[] bytes(Path path,long maximum)throws IOException {
        if(Files.size(path)>maximum)throw new IOException("Import asset exceeds byte limit");
        try(var stream=Files.newInputStream(path)) {
            return bytes(stream,maximum);
        }
    }
    private static byte[] bytes(InputStream stream,long maximum)throws IOException {
        byte[] data=stream.readNBytes((int)maximum+1);
        if(data.length>maximum)throw new IOException("Import asset exceeds byte limit");return data;
    }
    static CompoundTag adaptTemplate(NexusCompiler compiler,NexusProfile profile,JsonObject source) {
        return adaptTemplate(compiler,profile,source,Map.of());
    }
    static CompoundTag adaptTemplate(NexusCompiler compiler,NexusProfile profile,JsonObject source,Map<String,String> pools) {
        return adaptTemplate(compiler,profile,source,pools,new TemplateBudget());
    }
    static CompoundTag adaptTemplate(NexusCompiler compiler,NexusProfile profile,JsonObject source,Map<String,String> pools,TemplateBudget budget) {
        var tag=budget.decode(source.get("template").getAsString());
        validateTemplateLimits(tag);
        int current=net.minecraft.SharedConstants.getCurrentVersion().dataVersion().version();
        if(tag.getIntOr("DataVersion",500)!=current) {
            if(!Boolean.getBoolean("gv2.nexusLegacySourceImports"))throw new IllegalArgumentException("Structure template requires offline native upgrade");
            tag=upgradeTemplate(compiler.server().getFixerUpper(),tag);
        }
        var size=tag.getListOrEmpty("size");
        var remap=source.has("block_remap")?source.getAsJsonObject("block_remap"):new JsonObject();
        if(tag.contains("palettes")) {
            for(var palette:tag.getListOrEmpty("palettes"))adaptPalette((ListTag)palette,remap);
        }else adaptPalette(tag.getListOrEmpty("palette"),remap);
        var blocks=tag.getListOrEmpty("blocks");if(blocks.size()>262144)throw new IllegalArgumentException("Template has too many blocks");
        for(var block:blocks) {
            var data=(CompoundTag)block;
            var pos=data.getListOrEmpty("pos");
            if(pos.size()!=3)throw new IllegalArgumentException("Template block needs three coordinates");
            for(int axis=0;axis<3;axis++)if(pos.getIntOr(axis,-1)<0||pos.getIntOr(axis,-1)>=size.getIntOr(axis,0))throw new IllegalArgumentException("Template block outside footprint");
            int state=data.getIntOr("state",-1);
            if(tag.contains("palettes")) {
                for(var palette:tag.getListOrEmpty("palettes"))if(state<0||state>=((ListTag)palette).size())throw new IllegalArgumentException("Template state index outside palette");
            }else if(state<0||state>=tag.getListOrEmpty("palette").size())throw new IllegalArgumentException("Template state index outside palette");
            if(!data.contains("nbt"))continue;
            var nbt=data.getCompoundOrEmpty("nbt");
            var entityId=Identifier.tryParse(nbt.getStringOr("id",""));
            var entityType=entityId==null?Optional.<net.minecraft.world.level.block.entity.BlockEntityType<?>>empty():BuiltInRegistries.BLOCK_ENTITY_TYPE.getOptional(entityId);
            if(entityType.isEmpty())throw new IllegalArgumentException("Missing template block-entity type "+entityId);
            if(tag.contains("palettes")) {
                for(var palette:tag.getListOrEmpty("palettes"))validateBlockEntity(compiler,entityType.get(),((ListTag)palette).getCompoundOrEmpty(state));
            }else validateBlockEntity(compiler,entityType.get(),tag.getListOrEmpty("palette").getCompoundOrEmpty(state));
            if(nbt.getStringOr("id","").equals("minecraft:jigsaw")) {
                String pool=nbt.getStringOr("pool","");
                if(pools.containsKey(pool))nbt.putString("pool",pools.get(pool));
                else {
                    var poolId=Identifier.tryParse(pool);
                    if(poolId==null||compiler.access().lookupOrThrow(Registries.TEMPLATE_POOL).get(poolId).isEmpty())
                        throw new IllegalArgumentException("Unresolved jigsaw pool "+pool);
                }
                String finalState=nbt.getStringOr("final_state","minecraft:air");
                int end=finalState.length();
                for(char marker:new char[]{'[','{'}){int at=finalState.indexOf(marker);if(at>=0)end=Math.min(end,at);}
                String blockId=finalState.substring(0,end);
                if(remap.has(blockId))finalState=remap.get(blockId).getAsString()+finalState.substring(end);
                try {
                    net.minecraft.commands.arguments.blocks.BlockStateParser.parseForBlock(
                            compiler.access().lookupOrThrow(Registries.BLOCK),finalState,false);
                }catch(com.mojang.brigadier.exceptions.CommandSyntaxException invalid) {
                    throw new IllegalArgumentException("Unresolved jigsaw final_state "+finalState,invalid);
                }
                nbt.putString("final_state",finalState);
            }
            if(nbt.contains("LootTable")) {
                var id=Identifier.tryParse(nbt.getStringOr("LootTable",""));
                if(id==null||compiler.access().lookupOrThrow(Registries.LOOT_TABLE).get(id).isEmpty())
                    nbt.putString("LootTable",profile.key("loot/"+Math.floorMod(nbt.hashCode(),8)).toString());
            }
            if(nbt.contains("Command")){nbt.putString("Command","");nbt.putBoolean("auto",false);}
            // Legacy inventories may contain another mod's items. Keep slot/count and
            // replace those explicit missing items with a usable vanilla material.
            for(var item:nbt.getListOrEmpty("Items")) {
                var stack=(CompoundTag)item;var itemId=Identifier.tryParse(stack.getStringOr("id",""));
                if(itemId!=null&&BuiltInRegistries.ITEM.getOptional(itemId).isEmpty()) {
                    stack.putString("id","minecraft:emerald");stack.remove("components");stack.remove("tag");
                }
            }
            data.put("nbt",nbt);
        }
        tag.putInt("DataVersion",net.minecraft.SharedConstants.getCurrentVersion().dataVersion().version());
        int[] entityCount={0};
        for(var entity:tag.getListOrEmpty("entities"))validateEntity(compiler,profile,((CompoundTag)entity).getCompoundOrEmpty("nbt"),0,entityCount);
        return tag;
    }
    /** Pure NBT upgrade for the offline preparer. Never called by normal world creation. */
    static CompoundTag upgradeTemplate(com.mojang.datafixers.DataFixer fixer,CompoundTag tag) {
        validateTemplateLimits(tag);
        int current=net.minecraft.SharedConstants.getCurrentVersion().dataVersion().version();
        int version=tag.getIntOr("DataVersion",500);
        if(version>current)throw new IllegalArgumentException("Structure template is from a newer Minecraft version");
        if(version<current)tag=DataFixTypes.STRUCTURE.updateToCurrentVersion(fixer,tag,version);
        tag.putInt("DataVersion",current);validateTemplateLimits(tag);return tag;
    }
    private static void validateTemplateLimits(CompoundTag tag) {
        var size=tag.getListOrEmpty("size");
        if(size.size()!=3||size.getIntOr(0,0)<1||size.getIntOr(1,0)<1||size.getIntOr(2,0)<1
                ||size.getIntOr(0,0)>96||size.getIntOr(1,0)>128||size.getIntOr(2,0)>96
                ||(long)size.getIntOr(0,0)*size.getIntOr(1,0)*size.getIntOr(2,0)>262144)
            throw new IllegalArgumentException("Template exceeds native local structure bounds");
        if(tag.getListOrEmpty("blocks").size()>262144)throw new IllegalArgumentException("Template has too many blocks");
        int[] count={0};
        for(var entry:tag.getListOrEmpty("entities"))validateEntityBudget(((CompoundTag)entry).getCompoundOrEmpty("nbt"),0,count);
    }
    private static void validateEntityBudget(CompoundTag entity,int depth,int[] count) {
        if(depth>16||++count[0]>128)throw new IllegalArgumentException("Template entity/passenger tree exceeds budget");
        for(var child:entity.getListOrEmpty("Passengers"))validateEntityBudget((CompoundTag)child,depth+1,count);
        if(entity.contains("Riding"))validateEntityBudget(entity.getCompoundOrEmpty("Riding"),depth+1,count);
    }
    private static void validateBlockEntity(NexusCompiler compiler,net.minecraft.world.level.block.entity.BlockEntityType<?> type,CompoundTag state) {
        var parsed=NbtUtils.readBlockState(compiler.access().lookupOrThrow(Registries.BLOCK),state);
        if(!type.isValid(parsed))throw new IllegalArgumentException("Template block-entity does not match palette block "+state.getStringOr("id",""));
    }
    private static void validateEntity(NexusCompiler compiler,NexusProfile profile,CompoundTag entity,int depth,int[] count) {
        if(depth>16||++count[0]>128)throw new IllegalArgumentException("Template entity/passenger tree exceeds budget");
        var id=Identifier.tryParse(entity.getStringOr("id",""));
        if(id==null||BuiltInRegistries.ENTITY_TYPE.getOptional(id).isEmpty())throw new IllegalArgumentException("Missing template entity "+id);
        // A command-block minecart is an entity, so the block-entity pass above
        // does not cover it. Imported structures never execute source commands.
        if(entity.contains("Command")){entity.putString("Command","");entity.putBoolean("TrackOutput",false);}
        for(String key:List.of("DeathLootTable","death_loot_table"))if(entity.contains(key)) {
            var loot=Identifier.tryParse(entity.getStringOr(key,""));
            if(loot==null||compiler.access().lookupOrThrow(Registries.LOOT_TABLE).get(loot).isEmpty())
                entity.putString(key,profile.key("loot/"+Math.floorMod(entity.hashCode(),8)).toString());
        }
        for(var child:entity.getListOrEmpty("Passengers"))validateEntity(compiler,profile,(CompoundTag)child,depth+1,count);
    }
    private static void adaptPalette(ListTag palette,JsonObject remap) {
        if(palette.isEmpty()||palette.size()>4096)throw new IllegalArgumentException("Invalid structure palette");
        for(var entry:palette) {
            var state=(CompoundTag)entry;String name=state.getStringOr("id",state.getStringOr("Name",""));
            boolean changed=remap.has(name);if(changed)name=remap.get(name).getAsString();
            var id=Identifier.tryParse(name);
            if(id==null||BuiltInRegistries.BLOCK.getOptional(id).isEmpty())throw new IllegalArgumentException("Missing structure block "+name+" (add block_remap)");
            state.putString("id",name);state.remove("Name");
            var block=BuiltInRegistries.BLOCK.getValue(id);var properties=state.contains("properties")?state.getCompoundOrEmpty("properties"):state.getCompoundOrEmpty("Properties");
            for(String key:List.copyOf(properties.keySet())) {
                var property=block.getStateDefinition().getProperty(key);
                if(property==null||property.getValue(properties.getStringOr(key,"")).isEmpty()) {
                    if(!changed)throw new IllegalArgumentException("Unsupported block property "+id+"/"+key);
                    properties.remove(key);
                }
            }
            state.remove("Properties");
            if(!properties.isEmpty())state.put("properties",properties);else state.remove("properties");
        }
    }
    private static void registerStructure(NexusCompiler c,NexusProfile p,Identifier id,CompoundTag tag,long seed) {
        // Validate with the actual template loader before publishing a registry definition.
        var template=new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate();
        template.load(c.access().lookupOrThrow(Registries.BLOCK),tag);
        Identifier templateId=Identifier.fromNamespaceAndPath(id.getNamespace(),id.getPath()+"/template");
        Identifier poolId=Identifier.fromNamespaceAndPath(id.getNamespace(),id.getPath()+"/pool");
        c.template(templateId,tag);
        c.add(Registries.TEMPLATE_POOL,StructureTemplatePool.DIRECT_CODEC,poolId,object("fallback","minecraft:empty","elements",array(
                object("weight",1,"element",object("element_type","minecraft:single_pool_element","location",templateId.toString(),"processors","minecraft:empty","projection","rigid")))));
        var biomes=new JsonArray();for(int i=0;i<p.biomeCount();i++)biomes.add(p.key("biome/"+i).toString());
        c.add(Registries.STRUCTURE,Structure.DIRECT_CODEC,id,object("type","minecraft:jigsaw","biomes",biomes,"start_pool",poolId.toString(),"size",0,
                "start_height",object("absolute",0),"project_start_to_heightmap","WORLD_SURFACE_WG","max_distance_from_center",96,
                "use_expansion_hack",false,"spawn_overrides",object(),"step","surface_structures","terrain_adaptation","beard_thin"));
        var random=new SplittableRandom(seed);int spacing=random.nextInt(20,97);
        c.add(Registries.STRUCTURE_SET,StructureSet.DIRECT_CODEC,Identifier.fromNamespaceAndPath(id.getNamespace(),id.getPath()+"/set"),
                object("structures",array(object("structure",id.toString(),"weight",1)),"placement",object("type","minecraft:random_spread",
                        "spacing",spacing,"separation",spacing/4,"salt",random.nextInt(Integer.MAX_VALUE))));
    }
}
