package dev.govnoshevanie2;

import com.google.gson.*;
import dev.govnoshevanie2.probe.NexusRuntimeProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import static dev.govnoshevanie2.NexusJson.*;

/** Console-only import codec, dependency rejection, selection and restore probe. */
public final class NexusImportedSourcesProbe implements ModInitializer {
    private boolean done;
    private final List<String> checks=new ArrayList<>();
    private final List<String> failures=new ArrayList<>();
    @Override public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(server->{
        if(done||NexusRuntimeProbeAccess.nexus$servers().get(server)==null)return;
        done=true;String error="";
        try {run(server);}catch(Throwable failure){failure.printStackTrace();error=failure.toString();}
        try {
            JsonObject report=object("status",error.isEmpty()?"PASS":"FAIL","checks",new Gson().toJsonTree(checks),
                    "failures",new Gson().toJsonTree(failures),"error",error.length()>1000?error.substring(0,1000):error,
                    "details",new Gson().toJsonTree(details));
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(report));
        }
        catch(Exception failure){throw new RuntimeException(failure);}
    });}

    private void run(MinecraftServer server)throws Exception {
        String phase=System.getProperty("gv2.nexusImportPhase","compile");
        Path persisted=Path.of(System.getProperty("gv2.nexusImportFixture"));
        if(phase.equals("restore")) {restorePhase(server,persisted);return;}
        Path original=Path.of(System.getProperty("gv2.nexusSourceCatalog")).toAbsolutePath().normalize();
        JsonObject catalog=JsonParser.parseString(Files.readString(original)).getAsJsonObject();
        JsonArray sources=catalog.getAsJsonArray("sources");
        require(!sources.isEmpty(),"source index contains at least one pinned project");
        int featureProjects=0,structureProjects=0;
        for(var item:sources){var source=item.getAsJsonObject();if(source.get("features").getAsInt()>0)featureProjects++;if(source.get("structures").getAsInt()>0)structureProjects++;}
        long base=System.nanoTime()&0x3fffffffL;
        NexusProfile one=threeBiomeProfile(base+410000,0x651eL);
        NexusCompiler.Result first=NexusCompiler.compile(server,one,null);
        JsonObject firstReceipt=receipt(first.definitions());
        List<String> firstFeatures=importIds(first.definitions(),"worldgen/placed_feature");
        List<String> firstStructures=importIds(first.definitions(),"worldgen/structure");
        details.put("compile_receipt",firstReceipt);
        details.put("imported_feature_count",firstFeatures.size());
        details.put("imported_structure_count",firstStructures.size());
        require(!firstFeatures.isEmpty(),"first version-3 profile imports at least one native-codec feature; imported="+firstFeatures.size());
        require(!firstStructures.isEmpty(),"first version-3 profile imports at least one native-codec structure; imported="+firstStructures.size());
        require(firstReceipt.getAsJsonArray("rejected").size()<=128,"rejection receipts remain bounded");
        verifyActualTemplatePlacement(server,first.definitions());
        verifyNonJigsawStructure(server,base+419999);
        JsonArray initial=new JsonArray();initial.addAll(first.definitions());
        JsonObject saved=object("profile",one.json(),"definitions",initial,
                "features",new Gson().toJsonTree(firstFeatures),"structures",new Gson().toJsonTree(firstStructures),
                "templates",new Gson().toJsonTree(importTemplates(first.definitions())),"receipt",firstReceipt);
        Files.writeString(persisted,saved.toString());

        if(featureProjects>16||structureProjects>8) {
            NexusProfile two=threeBiomeProfile(base+410001,0x7f4aL);
            JsonObject other=receipt(NexusCompiler.compile(server,two,null).definitions());
            require(!projectIds(firstReceipt).equals(projectIds(other)),"independent seeds select a different project pool when source-project count exceeds the configured sample cap");
        } else checks.add("different-seed project-pool assertion skipped: source-project count does not exceed per-kind sample caps");

        Path fixtures=Files.createTempDirectory("gv2-nexus-import-probe-");
        String old=System.getProperty("gv2.nexusSourceCatalog");
        try {
            JsonObject source=null;
            for(var item:sources)if(item.getAsJsonObject().get("id").getAsString().equals("snowy-ruins"))source=item.getAsJsonObject().deepCopy();
            if(source==null)for(var item:sources)if(item.getAsJsonObject().get("structures").getAsInt()>0){source=item.getAsJsonObject().deepCopy();break;}
            if(source==null)throw new AssertionError("catalogue has no structural source for rejection fixtures");
            JsonObject index=object("schema",1);JsonArray only=new JsonArray();only.add(source);index.add("sources",only);
            Path payload=original.getParent().resolve(source.get("asset").getAsString());
            JsonObject data=JsonParser.parseString(Files.readString(payload)).getAsJsonObject();
            String payloadName=source.get("asset").getAsString();
            verifyLegacyImportPolicy(server,source,data,payloadName,fixtures,base);

            Path badHash=fixtures.resolve("bad-hash");Files.createDirectories(badHash);
            Files.writeString(badHash.resolve(source.get("asset").getAsString()),data.toString());
            JsonObject corrupt=source.deepCopy();corrupt.addProperty("sha256","0".repeat(64));
            writeSingleIndex(badHash.resolve("catalog.json"),corrupt);
            System.setProperty("gv2.nexusSourceCatalog",badHash.resolve("catalog.json").toString());
            var rejectedHash=NexusCompiler.compile(server,threeBiomeProfile(base+410002,0x9141L),null);
            JsonObject hashReceipt=receipt(rejectedHash.definitions());
            require(hasReject(hashReceipt,"project","Import asset hash mismatch"),"tampered payload hash is rejected with a receipt");
            require(importIds(rejectedHash.definitions(),"worldgen/placed_feature").isEmpty()
                    &&importIds(rejectedHash.definitions(),"worldgen/structure").isEmpty(),"hash failure publishes no imported holders");

            Path badGraph=fixtures.resolve("bad-graph");Files.createDirectories(badGraph);
            JsonObject broken=data.deepCopy();JsonArray structures=broken.getAsJsonArray("structures");
            if(structures.isEmpty())throw new AssertionError("selected source asset has no structure group for graph-rejection fixture");
            JsonObject firstStructure=structures.get(0).getAsJsonObject();JsonArray missing=new JsonArray();missing.add("pool:probe:missing_dependency");
            firstStructure.add("missing_dependencies",missing);JsonArray oneStructure=new JsonArray();oneStructure.add(firstStructure.deepCopy());
            broken.add("structures",oneStructure);
            Path brokenPayload=badGraph.resolve(payloadName);
            Files.writeString(brokenPayload,broken.toString());
            JsonObject graphSource=source.deepCopy();graphSource.addProperty("sha256",hex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(brokenPayload))));
            graphSource.addProperty("structures",1);writeSingleIndex(badGraph.resolve("catalog.json"),graphSource);
            System.setProperty("gv2.nexusSourceCatalog",badGraph.resolve("catalog.json").toString());
            var rejectedGraph=NexusCompiler.compile(server,threeBiomeProfile(base+410003,0xa7d9L),null);
            JsonObject graphReceipt=receipt(rejectedGraph.definitions());
            require(hasReject(graphReceipt,"structure","Unresolved source graph"),"explicit missing graph dependency is rejected and recorded");
            require(noImportedStructureDefinitions(rejectedGraph.definitions()),"dependency-rejected graph leaves no template, pool, processor or structure holder");

            Path badStartPool=fixtures.resolve("bad-start-pool");Files.createDirectories(badStartPool);
            JsonObject missingPool=data.deepCopy();JsonArray missingPoolGroups=missingPool.getAsJsonArray("structures");
            if(missingPoolGroups.isEmpty())throw new AssertionError("source fixture has no structure group for missing start-pool rejection");
            JsonObject missingPoolGroup=missingPoolGroups.get(0).getAsJsonObject();
            missingPoolGroup.add("missing_dependencies",new JsonArray());
            JsonObject rootValue=missingPoolGroup.getAsJsonObject("value");rootValue.addProperty("start_pool","nexus_probe:missing_start_pool");
            JsonArray onlyMissingPoolGroup=new JsonArray();onlyMissingPoolGroup.add(missingPoolGroup.deepCopy());missingPool.add("structures",onlyMissingPoolGroup);
            Path missingPoolPayload=badStartPool.resolve(payloadName);Files.writeString(missingPoolPayload,missingPool.toString());
            JsonObject missingPoolSource=source.deepCopy();missingPoolSource.addProperty("sha256",hex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(missingPoolPayload))));
            missingPoolSource.addProperty("structures",1);writeSingleIndex(badStartPool.resolve("catalog.json"),missingPoolSource);
            System.setProperty("gv2.nexusSourceCatalog",badStartPool.resolve("catalog.json").toString());
            var rejectedStartPool=NexusCompiler.compile(server,threeBiomeProfile(base+410005,0x923bL),null);
            JsonObject startPoolReceipt=receipt(rejectedStartPool.definitions());
            require(hasReject(startPoolReceipt,"structure","Unresolved structure start pool nexus_probe:missing_start_pool"),
                    "missing root start_pool is rejected even with an empty missing_dependencies list");
            require(noImportedStructureDefinitions(rejectedStartPool.definitions()),"missing root start_pool leaves no orphan template, pool, processor or structure holder");

            Path commandMinecart=fixtures.resolve("command-minecart");Files.createDirectories(commandMinecart);
            JsonObject commandData=data.deepCopy();JsonArray commandGroups=commandData.getAsJsonArray("structures");
            if(commandGroups.isEmpty())throw new AssertionError("source fixture has no structure group for command-minecart sanitation");
            JsonObject commandGroup=commandGroups.get(0).getAsJsonObject();JsonObject templates=commandGroup.getAsJsonObject("templates");
            if(templates.isEmpty())throw new AssertionError("source fixture group has no template for command-minecart sanitation");
            String commandTemplateKey=templates.keySet().iterator().next();
            var commandTemplate=NexusTemplates.decode(templates.get(commandTemplateKey).getAsString());
            var commandEntities=commandTemplate.getListOrEmpty("entities");
            var entityNbt=new net.minecraft.nbt.CompoundTag();entityNbt.putString("id","minecraft:command_block_minecart");
            entityNbt.putString("Command","say imported source command must not execute");entityNbt.putBoolean("TrackOutput",true);
            var pos=new net.minecraft.nbt.ListTag();pos.add(net.minecraft.nbt.DoubleTag.valueOf(.5));pos.add(net.minecraft.nbt.DoubleTag.valueOf(.5));pos.add(net.minecraft.nbt.DoubleTag.valueOf(.5));
            var blockPos=new net.minecraft.nbt.ListTag();blockPos.add(net.minecraft.nbt.IntTag.valueOf(0));blockPos.add(net.minecraft.nbt.IntTag.valueOf(0));blockPos.add(net.minecraft.nbt.IntTag.valueOf(0));
            var entityEntry=new net.minecraft.nbt.CompoundTag();entityEntry.put("pos",pos);entityEntry.put("blockPos",blockPos);entityEntry.put("nbt",entityNbt);
            commandEntities.add(entityEntry);commandTemplate.put("entities",commandEntities);
            templates.addProperty(commandTemplateKey,NexusTemplates.encode(commandTemplate));
            JsonArray oneCommandGroup=new JsonArray();oneCommandGroup.add(commandGroup.deepCopy());commandData.add("structures",oneCommandGroup);
            Path commandPayload=commandMinecart.resolve(payloadName);Files.writeString(commandPayload,commandData.toString());
            JsonObject commandSource=source.deepCopy();commandSource.addProperty("sha256",hex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(commandPayload))));
            commandSource.addProperty("structures",1);writeSingleIndex(commandMinecart.resolve("catalog.json"),commandSource);
            System.setProperty("gv2.nexusSourceCatalog",commandMinecart.resolve("catalog.json").toString());
            var sanitizedCommands=NexusCompiler.compile(server,threeBiomeProfile(base+410006,0x6a91L),null);
            boolean commandCleared=false;
            for(var definition:sanitizedCommands.definitions()) {
                JsonObject item=definition.getAsJsonObject();if(!item.get("registry").getAsString().equals("govnoshevanie2:template"))continue;
                var tag=NexusTemplates.decode(item.get("value").getAsString());
                for(var savedEntity:tag.getListOrEmpty("entities")) {
                    var savedNbt=((net.minecraft.nbt.CompoundTag)savedEntity).getCompoundOrEmpty("nbt");
                    if(savedNbt.getStringOr("id","").equals("minecraft:command_block_minecart")) {
                        require(savedNbt.getStringOr("Command","not-cleared").isEmpty()&&!savedNbt.getBooleanOr("TrackOutput",true),
                                "imported command-block minecart commands and output tracking are cleared");commandCleared=true;
                    }
                }
            }
            require(commandCleared,"command-block minecart fixture survives as a sanitized native template entity");

            Path badCodec=fixtures.resolve("bad-pool-codec");Files.createDirectories(badCodec);
            JsonObject invalid=data.deepCopy();JsonArray invalidGroups=invalid.getAsJsonArray("structures");
            if(invalidGroups.isEmpty())throw new AssertionError("structure source fixture has no root group");
            JsonObject group=invalidGroups.get(0).getAsJsonObject();JsonObject groupPools=group.getAsJsonObject("pools");
            if(groupPools.isEmpty())throw new AssertionError("structure source fixture has no pool definitions");
            JsonObject pool=groupPools.getAsJsonObject(groupPools.keySet().iterator().next());
            JsonObject element=pool.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("element");
            element.addProperty("element_type","minecraft:invalid_probe_pool_element");
            JsonArray justGroup=new JsonArray();justGroup.add(group.deepCopy());invalid.add("structures",justGroup);
            Path invalidPayload=badCodec.resolve(payloadName);Files.writeString(invalidPayload,invalid.toString());
            JsonObject codecSource=source.deepCopy();codecSource.addProperty("sha256",hex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(invalidPayload))));
            codecSource.addProperty("structures",1);writeSingleIndex(badCodec.resolve("catalog.json"),codecSource);
            System.setProperty("gv2.nexusSourceCatalog",badCodec.resolve("catalog.json").toString());
            var rejectedCodec=NexusCompiler.compile(server,threeBiomeProfile(base+410004,0xf181L),null);
            JsonObject codecReceipt=receipt(rejectedCodec.definitions());
            require(hasKindReject(codecReceipt,"structure"),"invalid native pool element fails codec preflight");
            require(noImportedStructureDefinitions(rejectedCodec.definitions()),"codec-rejected graph leaves no orphan template, pool, processor or structure holder");
            details.put("hash_rejection_receipt",hashReceipt);
            details.put("graph_rejection_receipt",graphReceipt);
            details.put("start_pool_rejection_receipt",startPoolReceipt);
            details.put("pool_codec_rejection_receipt",codecReceipt);
        } finally {
            if(old==null)System.clearProperty("gv2.nexusSourceCatalog");else System.setProperty("gv2.nexusSourceCatalog",old);
            deleteTree(fixtures);
        }
    }
    private final Map<String,Object> details=new LinkedHashMap<>();
    private void restorePhase(MinecraftServer server,Path persisted)throws Exception {
        JsonObject saved=JsonParser.parseString(Files.readString(persisted)).getAsJsonObject();
        NexusProfile profile=NexusProfile.read(saved.getAsJsonObject("profile"));
        JsonArray definitions=saved.getAsJsonArray("definitions");
        details.put("saved_receipt",saved.getAsJsonObject("receipt"));
        NexusCompiler.Result restored=NexusCompiler.compile(server,profile,definitions);
        List<String> features=importIds(restored.definitions(),"worldgen/placed_feature");
        List<String> structures=importIds(restored.definitions(),"worldgen/structure");
        require(features.equals(saved.getAsJsonArray("features").asList().stream().map(JsonElement::getAsString).toList()),"fresh-JVM restore retains identical imported feature IDs");
        require(structures.equals(saved.getAsJsonArray("structures").asList().stream().map(JsonElement::getAsString).toList()),"fresh-JVM restore retains identical imported structure IDs");
        require(importTemplates(restored.definitions()).equals(jsonStringMap(saved.getAsJsonObject("templates"))),"fresh-JVM restore retains identical imported template definitions");
        JsonObject restoredReceipt=receipt(restored.definitions());
        details.put("restore_receipt",restoredReceipt);
        require(restoredReceipt.toString().equals(saved.getAsJsonObject("receipt").toString()),"fresh-JVM restore retains source receipt JSON");
    }
    private static NexusProfile threeBiomeProfile(long id,long seed) {
        NexusProfile p=NexusProfile.create(id,seed,id,0);
        return new NexusProfile(p.id(),p.seed(),p.root(),p.depth(),p.minY(),p.height(),p.seaLevel(),p.geometry(),p.terrain(),3,
                p.strongholdSpacing(),p.strongholdSeparation(),p.strongholdSalt(),p.portalBiome()%3,p.gatewaySpacing(),p.gatewaySalt(),
                p.initialTime(),p.timeRate(),p.pausedTime(),3);
    }
    private void verifyNonJigsawStructure(MinecraftServer server,long id) {
        NexusProfile profile=threeBiomeProfile(id,0x1a770L);
        NexusCompiler scratch=new NexusCompiler(server,profile);addProbeBiomePrototypes(scratch,profile);
        var vanilla=server.registryAccess().lookupOrThrow(Registries.STRUCTURE)
                .get(Identifier.fromNamespaceAndPath("minecraft","igloo"))
                .orElseThrow(()->new AssertionError("minecraft:igloo structure prototype is unavailable"));
        JsonObject group=object("id","minecraft:igloo","value",encode(Structure.DIRECT_CODEC,vanilla.value(),server.registryAccess()),
                "templates",new JsonObject(),"pools",new JsonObject(),"processors",new JsonObject(),"feature_definitions",new JsonObject());
        Identifier imported=profile.key("import-probe/igloo");
        NexusImportedStructures.register(scratch,profile,imported,group,profile.seed());
        JsonArray definitions=scratch.definitionView();JsonObject root=null;int templateCount=0;
        for(JsonElement item:definitions) {
            JsonObject definition=item.getAsJsonObject();
            if(definition.get("registry").getAsString().equals(Registries.STRUCTURE.identifier().toString())
                    &&definition.get("id").getAsString().equals(imported.toString()))root=definition.getAsJsonObject("value");
            if(definition.get("registry").getAsString().equals("govnoshevanie2:template")
                    &&definition.get("id").getAsString().startsWith(imported.toString()+"/template/"))templateCount++;
        }
        require(root!=null,"transient non-jigsaw fixture registers its native root structure");
        require(root.get("type").getAsString().equals("minecraft:igloo"),"non-jigsaw root retains its authored native structure type");
        require(templateCount==0,"non-jigsaw root with empty dependency maps registers no synthetic templates");
        details.put("non_jigsaw_transient_probe",object("type",root.get("type").getAsString(),"template_count",templateCount,
                "private_compiler_definitions",definitions.size(),"published_server_registries",false));
    }
    private static void addProbeBiomePrototypes(NexusCompiler compiler,NexusProfile profile) {
        var prototypes=compiler.vanilla(Registries.BIOME);String[] paths={"plains","forest","desert"};
        for(int i=0;i<paths.length;i++) {
            final String path=paths[i];final int ordinal=i;
            var prototype=prototypes.stream().filter(holder->holder.key().identifier().getNamespace().equals("minecraft")
                    &&holder.key().identifier().getPath().equals(path)).findFirst()
                    .orElseGet(()->prototypes.get(ordinal%prototypes.size()));
            compiler.add(Registries.BIOME,Biome.DIRECT_CODEC,profile.key("biome/"+i),
                    encode(Biome.DIRECT_CODEC,prototype.value(),compiler.access()));
        }
    }
    private static JsonObject receipt(JsonArray definitions) {
        for(var entry:definitions) {var d=entry.getAsJsonObject();if(d.get("registry").getAsString().equals(NexusImportedSources.REGISTRY))return d.getAsJsonObject("value");}
        throw new AssertionError("compiled definitions omit imported-source receipt");
    }
    private static List<String> importIds(JsonArray definitions,String registry) {
        var result=new ArrayList<String>();
        String registryId=registry.contains(":")?registry:"minecraft:"+registry;
        for(var entry:definitions) {var d=entry.getAsJsonObject();if(d.get("registry").getAsString().equals(registryId)) {
            String id=d.get("id").getAsString();if(id.contains("/import/"))result.add(id);
        }}
        Collections.sort(result);return result;
    }
    private static Set<String> projectIds(JsonObject receipt) {
        var ids=new TreeSet<String>();for(var p:receipt.getAsJsonArray("projects"))ids.add(p.getAsJsonObject().get("id").getAsString());return ids;
    }
    private static Map<String,String> importTemplates(JsonArray definitions) {
        var result=new TreeMap<String,String>();
        for(var entry:definitions) {var d=entry.getAsJsonObject();if(d.get("registry").getAsString().equals("govnoshevanie2:template")) {
            String id=d.get("id").getAsString();if(id.contains("/import/"))result.put(id,d.get("value").toString());
        }}
        return result;
    }
    private void verifyActualTemplatePlacement(MinecraftServer server,JsonArray definitions) {
        String suffix="/template/unwrecked_ships/ship/glass/black_glass";
        JsonElement encoded=null;
        for(var entry:definitions) {
            var d=entry.getAsJsonObject();
            if(d.get("registry").getAsString().equals("govnoshevanie2:template")
                    &&d.get("id").getAsString().contains("/import/unwrecked-ships/structure/")
                    &&d.get("id").getAsString().endsWith(suffix)) {encoded=d.get("value");break;}
        }
        if(encoded==null)throw new AssertionError("small imported Unwrecked Ships NBT template was not registered");
        var tag=NexusTemplates.decode(encoded.getAsString());
        var blocks=tag.getListOrEmpty("blocks");var palette=tag.getListOrEmpty("palette");
        if(blocks.isEmpty()||palette.isEmpty()||blocks.size()>16)throw new AssertionError("glass placement fixture exceeds its 16-block budget");
        var expected=new ArrayList<BlockState>(blocks.size());
        for(var value:blocks) {
            int state=((net.minecraft.nbt.CompoundTag)value).getIntOr("state",-1);
            if(state<0||state>=palette.size())throw new AssertionError("imported palette state index is outside the saved palette");
            expected.add(NbtUtils.readBlockState(server.registryAccess().lookupOrThrow(Registries.BLOCK),palette.getCompoundOrEmpty(state)));
        }
        var world=server.overworld();var size=tag.getListOrEmpty("size");
        var origin=new BlockPos(8,Math.min(300,world.getMaxY()-8),8);
        if(size.getIntOr(0,-1)>16||size.getIntOr(1,-1)>16||size.getIntOr(2,-1)>16)
            throw new AssertionError("imported placement fixture footprint exceeds 16 blocks per axis");
        var before=new ArrayList<BlockState>(expected.size());
        for(var value:blocks) {
            var pos=((net.minecraft.nbt.CompoundTag)value).getListOrEmpty("pos");
            before.add(world.getBlockState(origin.offset(pos.getIntOr(0,0),pos.getIntOr(1,0),pos.getIntOr(2,0))));
        }
        try {
            var template=new StructureTemplate();template.load(server.registryAccess().lookupOrThrow(Registries.BLOCK),tag);
            require(template.placeInWorld(world,origin,origin,new StructurePlaceSettings().setKnownShape(true).setIgnoreEntities(true),RandomSource.create(81231),2),
                    "native StructureTemplate.placeInWorld accepts imported NBT template");
            for(int i=0;i<blocks.size();i++) {
                var pos=((net.minecraft.nbt.CompoundTag)blocks.get(i)).getListOrEmpty("pos");
                BlockState placed=world.getBlockState(origin.offset(pos.getIntOr(0,0),pos.getIntOr(1,0),pos.getIntOr(2,0)));
                require(placed.equals(expected.get(i)),"actual placement preserves converted imported palette state "+i+
                        " expected="+expected.get(i)+" actual="+placed);
            }
        } finally {
            for(int i=0;i<blocks.size();i++) {
                var pos=((net.minecraft.nbt.CompoundTag)blocks.get(i)).getListOrEmpty("pos");
                world.setBlock(origin.offset(pos.getIntOr(0,0),pos.getIntOr(1,0),pos.getIntOr(2,0)),before.get(i),2);
            }
        }
    }
    private static boolean noImportedStructureDefinitions(JsonArray definitions) {
        return importTemplates(definitions).isEmpty()
                &&importIds(definitions,"worldgen/template_pool").isEmpty()
                &&importIds(definitions,"worldgen/processor_list").isEmpty()
                &&importIds(definitions,"worldgen/structure").isEmpty()
                &&importIds(definitions,"worldgen/structure_set").isEmpty();
    }
    private static Map<String,String> jsonStringMap(JsonObject value) {
        var result=new TreeMap<String,String>();value.entrySet().forEach(e->result.put(e.getKey(),e.getValue().getAsString()));return result;
    }
    private static boolean hasReject(JsonObject receipt,String kind,String reason) {
        for(var item:receipt.getAsJsonArray("rejected")) {var r=item.getAsJsonObject();if(r.get("kind").getAsString().equals(kind)&&r.get("reason").getAsString().contains(reason))return true;}return false;
    }
    private static boolean hasKindReject(JsonObject receipt,String kind) {
        for(var item:receipt.getAsJsonArray("rejected"))if(item.getAsJsonObject().get("kind").getAsString().equals(kind))return true;return false;
    }
    private static void writeSingleIndex(Path path,JsonObject source)throws Exception {writeSingleIndex(path,source,true);}
    private static void writeSingleIndex(Path path,JsonObject source,boolean includeNativeVersion)throws Exception {
        JsonObject idx=object("schema",1);
        if(includeNativeVersion)idx.addProperty("native_data_version",net.minecraft.SharedConstants.getCurrentVersion().dataVersion().version());
        JsonArray list=new JsonArray();list.add(source);idx.add("sources",list);Files.writeString(path,idx.toString());
    }
    private void verifyLegacyImportPolicy(MinecraftServer server,JsonObject source,JsonObject sourceData,
            String payloadName,Path fixtures,long base)throws Exception {
        String oldLegacy=System.getProperty("gv2.nexusLegacySourceImports");
        try {
            System.clearProperty("gv2.nexusLegacySourceImports");
            JsonObject rawSource=source.deepCopy();rawSource.addProperty("features",0);rawSource.addProperty("structures",1);
            Path rawIndexDir=fixtures.resolve("raw-index-rejected");Files.createDirectories(rawIndexDir);
            writeSingleIndex(rawIndexDir.resolve("catalog.json"),rawSource,false);
            System.setProperty("gv2.nexusSourceCatalog",rawIndexDir.resolve("catalog.json").toString());
            JsonArray rawDefinitions=NexusCompiler.compile(server,threeBiomeProfile(base+410007,0x4231L),null).definitions();
            JsonObject rawReceipt=receipt(rawDefinitions);
            require(hasReject(rawReceipt,"index","offline native preparation"),"normal source import rejects an index without current native_data_version");
            require(importIds(rawDefinitions,"worldgen/placed_feature").isEmpty()&&noImportedStructureDefinitions(rawDefinitions),
                    "raw-index policy rejection publishes no imported feature or structure holders");
            details.put("raw_index_policy_receipt",rawReceipt);

            JsonObject oldData=sourceData.deepCopy();JsonArray roots=oldData.getAsJsonArray("structures");
            if(roots.isEmpty())throw new AssertionError("source fixture has no structure group for spoofed native version check");
            JsonObject group=roots.get(0).getAsJsonObject();JsonObject templates=group.getAsJsonObject("templates");
            if(templates.isEmpty())throw new AssertionError("source fixture has no template for spoofed native version check");
            String templateKey=templates.keySet().iterator().next();var tag=NexusTemplates.decode(templates.get(templateKey).getAsString());
            int current=net.minecraft.SharedConstants.getCurrentVersion().dataVersion().version();
            tag.putInt("DataVersion",Math.max(0,current-1));templates.addProperty(templateKey,NexusTemplates.encode(tag));
            JsonArray oneRoot=new JsonArray();oneRoot.add(group.deepCopy());oldData.add("structures",oneRoot);
            Path spoofDir=fixtures.resolve("spoofed-native-version-old-nbt");Files.createDirectories(spoofDir);
            Path oldPayload=spoofDir.resolve(payloadName);Files.writeString(oldPayload,oldData.toString());
            JsonObject spoofSource=source.deepCopy();spoofSource.addProperty("features",0);spoofSource.addProperty("structures",1);
            spoofSource.addProperty("sha256",hex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(oldPayload))));
            JsonObject spoofIndex=object("schema",1,"native_data_version",current);JsonArray spoofSources=new JsonArray();spoofSources.add(spoofSource);spoofIndex.add("sources",spoofSources);
            Files.writeString(spoofDir.resolve("catalog.json"),spoofIndex.toString());
            System.setProperty("gv2.nexusSourceCatalog",spoofDir.resolve("catalog.json").toString());
            JsonArray spoofDefinitions=NexusCompiler.compile(server,threeBiomeProfile(base+410008,0x5c83L),null).definitions();
            JsonObject spoofReceipt=receipt(spoofDefinitions);
            require(hasReject(spoofReceipt,"structure","requires offline native upgrade"),
                    "current-version index cannot disguise a pre-native-upgrade structure template");
            require(noImportedStructureDefinitions(spoofDefinitions),"spoofed template version rejection leaves no orphan structure definitions");
            details.put("spoofed_native_version_old_nbt_receipt",spoofReceipt);
        } finally {
            if(oldLegacy==null)System.clearProperty("gv2.nexusLegacySourceImports");
            else System.setProperty("gv2.nexusLegacySourceImports",oldLegacy);
        }
    }
    private static String hex(byte[] bytes){return HexFormat.of().formatHex(bytes);}
    private static void deleteTree(Path path)throws Exception {if(!Files.exists(path))return;try(var stream=Files.walk(path)){for(Path p:stream.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    private void require(boolean valid,String message){if(!valid){failures.add(message);throw new AssertionError(message);}checks.add(message);}
}
