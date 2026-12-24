package dev.govnoshevanie2;

import com.google.gson.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import java.util.*;
import static dev.govnoshevanie2.NexusJson.*;

/** Preserves authored jigsaw graphs, including the pool references inside template NBT. */
final class NexusImportedStructures {
    private NexusImportedStructures() {}
    static void register(NexusCompiler c,NexusProfile p,Identifier root,JsonObject source,long seed) {
        register(c,p,root,source,seed,new NexusImportedSources.TemplateBudget());
    }
    static void register(NexusCompiler c,NexusProfile p,Identifier root,JsonObject source,long seed,NexusImportedSources.TemplateBudget templateBudget) {
        if(source.has("missing_dependencies")&&!source.getAsJsonArray("missing_dependencies").isEmpty())
            throw new IllegalArgumentException("Unresolved source graph: "+source.get("missing_dependencies"));
        var templates=section(source,"templates");var pools=section(source,"pools");var processors=section(source,"processors");
        var featureDefinitions=section(source,"feature_definitions");
        if(templates.size()>256||pools.size()>128||processors.size()>128)throw new IllegalArgumentException("Structure graph exceeds per-root dependency budget");
        if(featureDefinitions.size()>256)throw new IllegalArgumentException("Structure graph has too many embedded features");
        var templateIds=ids(root,"template",templates);var poolIds=ids(root,"pool",pools);var processorIds=ids(root,"processor",processors);
        if(source.has("pool_remap"))for(var repair:source.getAsJsonObject("pool_remap").entrySet()) {
            String target=repair.getValue().getAsString();
            if(poolIds.containsKey(target))poolIds.put(repair.getKey(),poolIds.get(target));
            else if(c.access().lookupOrThrow(Registries.TEMPLATE_POOL).get(Identifier.parse(target)).isPresent())poolIds.put(repair.getKey(),target);
            else throw new IllegalArgumentException("Pool repair target is unavailable: "+target);
        }
        var tags=new LinkedHashMap<Identifier,CompoundTag>();
        long encodedBytes=0;
        for(var entry:templates.entrySet()) {
            var asset=object("template",entry.getValue());
            if(source.has("block_remap"))asset.add("block_remap",source.get("block_remap"));
            encodedBytes+=entry.getValue().getAsString().length();if(encodedBytes>12_000_000)throw new IllegalArgumentException("Structure graph exceeds template byte budget");
            var tag=NexusImportedSources.adaptTemplate(c,p,asset,poolIds,templateBudget);
            var nativeTemplate=new StructureTemplate();nativeTemplate.load(c.access().lookupOrThrow(Registries.BLOCK),tag);
            tags.put(Identifier.parse(templateIds.get(entry.getKey())),tag);
        }
        var processorDefinitions=new LinkedHashMap<Identifier,JsonElement>();
        for(var entry:processors.entrySet()) {
            var json=NexusImportFormats.normalize(entry.getValue());
            decode(StructureProcessorType.DIRECT_CODEC,json,c.access());
            processorDefinitions.put(Identifier.parse(processorIds.get(entry.getKey())),json);
        }
        // A pool's fallback is the only holder dependency; template NBT links are
        // strings resolved by the native placement engine after compilation.
        var ordered=poolOrder(pools,poolIds);
        var structure=NexusImportFormats.normalize(rewrite(source.get("value"),templateIds,poolIds,processorIds)).getAsJsonObject();
        var biomes=new JsonArray();for(int i=0;i<p.biomeCount();i++)biomes.add(p.key("biome/"+i).toString());
        structure.add("biomes",biomes);
        if((!structure.has("project_start_to_heightmap")||structure.get("project_start_to_heightmap").isJsonNull())&&structure.has("start_height"))
            structure.add("start_height",NexusImportFormats.absoluteHeightForWorld(structure.get("start_height"),p));
        String sourceType=Identifier.parse(structure.get("type").getAsString()).toString();structure.addProperty("type",sourceType);
        // Several loader-specific jigsaw wrappers expose the complete native
        // graph/schema. Keep that authored graph and let native validation decide
        // compatibility; non-jigsaw algorithms still require their own adapter.
        if(!sourceType.startsWith("minecraft:")&&structure.has("start_pool")&&!pools.isEmpty())structure.addProperty("type","minecraft:jigsaw");
        boolean jigsaw=structure.get("type").getAsString().equals("minecraft:jigsaw");
        if(!structure.get("type").getAsString().startsWith("minecraft:"))
            throw new IllegalArgumentException("Imported root requires a native structure adapter: "+sourceType);
        if(jigsaw) {
            String startPool=structure.has("start_pool")?structure.get("start_pool").getAsString():"";
            if(startPool.equals("minecraft:empty"))throw new IllegalArgumentException("Empty start pool does not add Nexus content");
            var startPoolId=Identifier.tryParse(startPool);
            if(startPoolId==null||(!poolIds.containsValue(startPool)
                    &&c.access().lookupOrThrow(Registries.TEMPLATE_POOL).get(startPoolId).isEmpty()))
                throw new IllegalArgumentException("Unresolved structure start pool "+startPool);
        }else if(structure.has("height"))
            structure.add("height",NexusImportFormats.absoluteHeightForWorld(structure.get("height"),p));
        if(structure.has("max_distance_from_center")&&structure.get("max_distance_from_center").getAsInt()>128)
            throw new IllegalArgumentException("Structure graph exceeds native reference neighborhood");
        if(structure.has("size")&&structure.get("size").getAsInt()>20)throw new IllegalArgumentException("Structure graph exceeds native jigsaw depth");
        // Validate the entire graph before adding anything to the compiler batch.
        // Use existing empty holders solely for not-yet-registered local holder
        // references; validate their actual processors independently above.
        var emptyStructure=structure.deepCopy();if(jigsaw)emptyStructure.addProperty("start_pool","minecraft:empty");
        decode(Structure.DIRECT_CODEC,emptyStructure,c.access());
        var poolDefinitions=new LinkedHashMap<Identifier,JsonElement>();
        for(String key:ordered) {
            var json=NexusImportFormats.forWorld(rewrite(expandFeatures(pools.get(key),featureDefinitions,new HashSet<>(),0),templateIds,poolIds,processorIds),p);
            validateExternalTemplates(json,new HashSet<>(templateIds.values()),c);
            var validation=localProcessorPlaceholders(json,new HashSet<>(processorIds.values())).getAsJsonObject();
            validation.addProperty("fallback","minecraft:empty");
            decode(StructureTemplatePool.DIRECT_CODEC,validation,c.access());
            poolDefinitions.put(Identifier.parse(poolIds.get(key)),json);
        }
        tags.forEach(c::template);
        processorDefinitions.forEach((id,json)->c.add(Registries.PROCESSOR_LIST,StructureProcessorType.DIRECT_CODEC,id,json));
        poolDefinitions.forEach((id,json)->c.add(Registries.TEMPLATE_POOL,StructureTemplatePool.DIRECT_CODEC,id,json));
        c.add(Registries.STRUCTURE,Structure.DIRECT_CODEC,root,structure);
        var random=new SplittableRandom(seed);int spacing=random.nextInt(20,97);
        c.add(Registries.STRUCTURE_SET,StructureSet.DIRECT_CODEC,Identifier.fromNamespaceAndPath(root.getNamespace(),root.getPath()+"/set"),
                object("structures",array(object("structure",root.toString(),"weight",1)),"placement",object("type","minecraft:random_spread",
                        "spacing",spacing,"separation",spacing/4,"salt",random.nextInt(Integer.MAX_VALUE))));
    }
    private static JsonElement expandFeatures(JsonElement value,JsonObject definitions,Set<String> stack,int depth) {
        if(depth>128)throw new IllegalArgumentException("Embedded feature graph exceeds depth budget");
        if(value.isJsonArray()){var result=new JsonArray();for(var child:value.getAsJsonArray())result.add(expandFeatures(child,definitions,stack,depth+1));return result;}
        if(!value.isJsonObject())return value.deepCopy();
        var result=new JsonObject();
        for(var entry:value.getAsJsonObject().entrySet()) {
            var child=entry.getValue();
            if(entry.getKey().equals("feature")&&child.isJsonPrimitive()&&child.getAsJsonPrimitive().isString()&&definitions.has(child.getAsString())) {
                String key=child.getAsString();if(!stack.add(key))throw new IllegalArgumentException("Cyclic embedded feature "+key);
                result.add(entry.getKey(),expandFeatures(definitions.get(key),definitions,stack,depth+1));stack.remove(key);
            }else result.add(entry.getKey(),expandFeatures(child,definitions,stack,depth+1));
        }
        return result;
    }
    private static JsonElement localProcessorPlaceholders(JsonElement value,Set<String> local) {
        if(value.isJsonArray()){var result=new JsonArray();for(var child:value.getAsJsonArray())result.add(localProcessorPlaceholders(child,local));return result;}
        if(!value.isJsonObject())return value.deepCopy();
        var result=new JsonObject();
        for(var entry:value.getAsJsonObject().entrySet()) {
            if(entry.getKey().equals("processors")&&entry.getValue().isJsonPrimitive()&&local.contains(entry.getValue().getAsString()))result.addProperty(entry.getKey(),"minecraft:empty");
            else result.add(entry.getKey(),localProcessorPlaceholders(entry.getValue(),local));
        }
        return result;
    }
    private static void validateExternalTemplates(JsonElement value,Set<String> local,NexusCompiler compiler) {
        if(value.isJsonArray()){for(var child:value.getAsJsonArray())validateExternalTemplates(child,local,compiler);return;}
        if(!value.isJsonObject())return;
        var object=value.getAsJsonObject();
        String type=object.has("element_type")&&object.get("element_type").isJsonPrimitive()?object.get("element_type").getAsString():"";
        if(type.equals("minecraft:single_pool_element")||type.equals("minecraft:legacy_single_pool_element")
                ||type.equals("single_pool_element")||type.equals("legacy_single_pool_element")) {
            var location=object.get("location");
            if(location!=null&&location.isJsonPrimitive()&&location.getAsJsonPrimitive().isString()&&!local.contains(location.getAsString())) {
                var id=Identifier.tryParse(location.getAsString());
                if(id==null||compiler.server().getStructureTemplateManager().get(id).isEmpty())
                    throw new IllegalArgumentException("Unresolved external structure template "+location.getAsString());
            }
        }
        for(var child:object.asMap().values())validateExternalTemplates(child,local,compiler);
    }
    private static JsonObject section(JsonObject source,String key){return source.has(key)?source.getAsJsonObject(key):new JsonObject();}
    private static Map<String,String> ids(Identifier root,String kind,JsonObject entries) {
        var result=new LinkedHashMap<String,String>();
        for(String key:entries.keySet()) {
            var id=Identifier.parse(key);
            result.put(key,Identifier.fromNamespaceAndPath(root.getNamespace(),root.getPath()+"/"+kind+"/"+id.getNamespace()+"/"+id.getPath()).toString());
        }
        return result;
    }
    private static List<String> poolOrder(JsonObject pools,Map<String,String> ids) {
        var pending=new TreeSet<>(pools.keySet());var result=new ArrayList<String>();
        var originalById=new HashMap<String,String>();for(String key:pools.keySet())originalById.put(ids.get(key),key);
        while(!pending.isEmpty()) {
            boolean progress=false;
            for(String key:List.copyOf(pending)) {
                var json=pools.getAsJsonObject(key);String fallback=json.has("fallback")?json.get("fallback").getAsString():"minecraft:empty";
                fallback=originalById.getOrDefault(ids.get(fallback),fallback);
                if(pending.contains(fallback))continue;
                result.add(key);pending.remove(key);progress=true;
            }
            if(!progress)throw new IllegalArgumentException("Cyclic source pool fallbacks: "+pending);
        }
        return result;
    }
    private static JsonElement rewrite(JsonElement value,Map<String,String> templates,Map<String,String> pools,Map<String,String> processors) {
        if(value.isJsonArray()){var result=new JsonArray();for(var child:value.getAsJsonArray())result.add(rewrite(child,templates,pools,processors));return result;}
        if(!value.isJsonObject())return value.deepCopy();
        var result=new JsonObject();
        for(var entry:value.getAsJsonObject().entrySet()) {
            var child=entry.getValue();Map<String,String> map=switch(entry.getKey()) {
                case "location" -> templates;
                case "pool","fallback","start_pool" -> pools;
                case "processors" -> processors;
                default -> Map.of();
            };
            if(child.isJsonPrimitive()&&child.getAsJsonPrimitive().isString()&&map.containsKey(child.getAsString()))result.addProperty(entry.getKey(),map.get(child.getAsString()));
            else result.add(entry.getKey(),rewrite(child,templates,pools,processors));
        }
        return result;
    }
}
