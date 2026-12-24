package dev.govnoshevanie2;

import com.google.gson.*;
import dev.govnoshevanie2.probe.NexusRuntimeProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.server.MinecraftServer;
import com.mojang.datafixers.DataFixer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.Structure;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static dev.govnoshevanie2.NexusJson.*;

/** Audits every local candidate through 26.3 native codecs without publishing its scratch registries. */
public final class NexusImportedCatalogAudit implements ModInitializer {
    private static final ExecutorService DATA_FIX_WORKER=Executors.newSingleThreadExecutor(task->{
        Thread thread=new Thread(task,"nexus-import-audit-datafix");thread.setDaemon(true);return thread;
    });
    private static final int AUDIT_SCHEMA=3;
    private boolean done;
    private MinecraftServer server;
    private Path indexPath,acceptedRoot,reportPath;
    private Path checkpointRoot;
    private NativeTemplateDiskCache nativeTemplateDiskCache;
    private JsonArray candidates,acceptedSources,sourceReports,globalErrors;
    private JsonObject acceptedIndex,beforeRegistries;
    private String catalogSha256;
    private String testedModSha256,auditValidatorSha256;
    private int currentDataVersion;
    private int templateUpgradeTaskCount,templateUpgradeCacheHits,templateUpgradeCacheMisses;
    private long templateUpgradeElapsedNanos;
    private net.minecraft.core.RegistryAccess serverAccess;
    private long registryVersion;
    private int candidateIndex,acceptedProjects,acceptedFeatures,acceptedStructures,rejectionCount,assignedRoleAccepted;
    private ProjectAudit current;
    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if(done||NexusRuntimeProbeAccess.nexus$servers().get(server)==null)return;
            try {
                if(this.server==null)initialize(server);
                tickAudit();
            }
            catch(Throwable failure) {
                failure.printStackTrace();
                writeFailure(failure);
                try {if(this.server!=null)writeProgress("failed",current);}catch(Exception progressFailure){progressFailure.printStackTrace();}
                done=true;
            }
        });
    }
    private void initialize(MinecraftServer server)throws Exception {
        this.server=server;
        indexPath=Path.of(System.getProperty("gv2.nexusAuditCatalog")).toAbsolutePath().normalize();
        acceptedRoot=Path.of(System.getProperty("gv2.nexusAuditAcceptedCatalog")).toAbsolutePath().normalize();
        reportPath=Path.of(System.getProperty("gv2.edgeReport")).toAbsolutePath().normalize();
        testedModSha256=requiredShaProperty("gv2.nexusAuditTestedModSha256");
        auditValidatorSha256=requiredShaProperty("gv2.nexusAuditValidatorSha256");
        checkpointRoot=acceptedRoot.resolve("checkpoints");
        serverAccess=server.registryAccess();registryVersion=NexusRegistries.version(server);
        beforeRegistries=registrySnapshot(serverAccess);
        byte[] catalogBytes=Files.readAllBytes(indexPath);
        catalogSha256=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(catalogBytes));
        JsonObject catalog=JsonParser.parseString(new String(catalogBytes,StandardCharsets.UTF_8)).getAsJsonObject();
        currentDataVersion=net.minecraft.SharedConstants.getCurrentVersion().dataVersion().version();
        nativeTemplateDiskCache=new NativeTemplateDiskCache(acceptedRoot.getParent().resolve("native-template-upgrades"),currentDataVersion);
        if(catalog.get("schema").getAsInt()!=1)throw new IllegalArgumentException("Unsupported audit catalogue schema");
        candidates=catalog.getAsJsonArray("sources");
        if(candidates.size()>10000)throw new IllegalArgumentException("Audit catalogue exceeds 10000 project limit");
        Files.createDirectories(acceptedRoot);
        acceptedIndex=object("schema",1,"native_data_version",currentDataVersion);acceptedSources=new JsonArray();acceptedIndex.add("sources",acceptedSources);
        sourceReports=new JsonArray();globalErrors=new JsonArray();
        Files.createDirectories(checkpointRoot);
        loadProjectCheckpoints();
        writeProgress("starting",null);
    }
    private void tickAudit()throws Exception {
        if(candidateIndex>=candidates.size()) {finishAudit();return;}
        if(current==null) {
            JsonObject source=candidates.get(candidateIndex).getAsJsonObject();
            try {current=new ProjectAudit(source,candidateIndex);}
            catch(Exception failure) {current=new ProjectAudit(source,candidateIndex,failure);}
        }
        current.step();
        writeProgress("auditing",current);
        if(current.complete()) {
            finishProject(current);
            current=null;candidateIndex++;
            if((candidateIndex&7)==0)System.gc();
            writeProgress(candidateIndex>=candidates.size()?"finishing":"project_complete",null);
            if(candidateIndex>=candidates.size())finishAudit();
        }
    }
    private void finishProject(ProjectAudit project)throws Exception {
        project.result.addProperty("accepted_features",project.featureAccepted);
        project.result.addProperty("accepted_structures",project.structureAccepted);
        project.result.addProperty("rejection_count",project.sourceErrorCount);
        project.result.add("errors",project.errors);sourceReports.add(project.result);
        rejectionCount+=project.sourceErrorCount;
        String assigned=project.source.has("assigned_role")?project.source.get("assigned_role").getAsString():"";
        boolean roleAccepted=assigned.equals("feature")?project.featureAccepted>0:assigned.equals("structure")&&project.structureAccepted>0;
        JsonObject acceptedSourceRecord=null;
        if(project.featureAccepted+project.structureAccepted>0) {
            acceptedProjects++;acceptedFeatures+=project.featureAccepted;acceptedStructures+=project.structureAccepted;
            byte[] filteredBytes=new Gson().toJson(project.filtered).getBytes(StandardCharsets.UTF_8);
            String id=project.source.get("id").getAsString();String filteredName=id+".json";
            Files.write(acceptedRoot.resolve(filteredName),filteredBytes,StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING);
            acceptedSourceRecord=project.source.deepCopy();acceptedSourceRecord.addProperty("asset",filteredName);
            acceptedSourceRecord.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(filteredBytes)));
            acceptedSourceRecord.addProperty("features",project.featureAccepted);acceptedSourceRecord.addProperty("structures",project.structureAccepted);
            acceptedSourceRecord.addProperty("assigned_role_ready",roleAccepted);acceptedSources.add(acceptedSourceRecord);
        }
        project.result.addProperty("assigned_role_ready",roleAccepted);
        if(roleAccepted)assignedRoleAccepted++;
        writeProjectCheckpoint(project,acceptedSourceRecord);
        // The scratch compiler is intentionally abandoned without Batch.finish().
        project.compiler=null;
    }
    private void writeProjectCheckpoint(ProjectAudit project,JsonObject acceptedSource)throws Exception {
        JsonObject checkpoint=object("schema",AUDIT_SCHEMA,"catalog_sha256",catalogSha256,
                "tested_mod_sha256",testedModSha256,"audit_validator_sha256",auditValidatorSha256,
                "material_analogs",Boolean.getBoolean("gv2.nexusAuditMaterialAnalogs"),
                "ordinal",candidateIndex,"source_id",project.source.has("id")?project.source.get("id"):"<invalid>",
                "source_asset_sha256",project.source.has("sha256")?project.source.get("sha256"):"",
                "result",project.result);
        if(acceptedSource!=null)checkpoint.add("accepted_source",acceptedSource);
        String identity=project.source.has("id")?project.source.get("id").getAsString():"<invalid>";
        String file=String.format(Locale.ROOT,"%05d-%s.json",candidateIndex,
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8))).substring(0,12));
        Path target=checkpointRoot.resolve(file);Path temporary=checkpointRoot.resolve(file+".tmp");
        Files.writeString(temporary,new Gson().toJson(checkpoint)+"\n",StandardCharsets.UTF_8);
        try {Files.move(temporary,target,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
        catch(AtomicMoveNotSupportedException unsupported){Files.move(temporary,target,StandardCopyOption.REPLACE_EXISTING);}
    }
    private void loadProjectCheckpoints()throws Exception {
        for(int ordinal=0;ordinal<candidates.size();ordinal++) {
            JsonObject source=candidates.get(ordinal).getAsJsonObject();
            String id=source.has("id")?source.get("id").getAsString():"<invalid>";
            String file=String.format(Locale.ROOT,"%05d-%s.json",ordinal,
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(id.getBytes(StandardCharsets.UTF_8))).substring(0,12));
            Path path=checkpointRoot.resolve(file);if(!Files.isRegularFile(path)||Files.isSymbolicLink(path))break;
            JsonObject checkpoint;
            try {checkpoint=JsonParser.parseString(Files.readString(path,StandardCharsets.UTF_8)).getAsJsonObject();}
            catch(RuntimeException malformed){break;}
            if(checkpoint.get("schema").getAsInt()!=AUDIT_SCHEMA||!checkpoint.get("catalog_sha256").getAsString().equals(catalogSha256)
                    ||!checkpoint.get("tested_mod_sha256").getAsString().equals(testedModSha256)
                    ||!checkpoint.get("audit_validator_sha256").getAsString().equals(auditValidatorSha256)
                    ||checkpoint.get("material_analogs").getAsBoolean()!=Boolean.getBoolean("gv2.nexusAuditMaterialAnalogs")
                    ||checkpoint.get("ordinal").getAsInt()!=ordinal||!checkpoint.get("source_id").getAsString().equals(id)
                    ||!checkpoint.get("source_asset_sha256").getAsString().equals(source.has("sha256")?source.get("sha256").getAsString():""))break;
            if(checkpoint.has("accepted_source")) {
                JsonObject acceptedSource=checkpoint.getAsJsonObject("accepted_source");
                String assetName=acceptedSource.get("asset").getAsString();
                if(!assetName.matches("[a-z0-9][a-z0-9_.-]{0,127}\\.json"))break;
                Path asset=acceptedRoot.resolve(assetName).normalize();
                if(!asset.startsWith(acceptedRoot)||Files.isSymbolicLink(asset)||!Files.isRegularFile(asset)||Files.size(asset)>16_000_000L)break;
                String actual=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(asset)));
                if(!actual.equals(acceptedSource.get("sha256").getAsString()))break;
                acceptedSources.add(acceptedSource.deepCopy());
                acceptedProjects++;acceptedFeatures+=acceptedSource.get("features").getAsInt();
                acceptedStructures+=acceptedSource.get("structures").getAsInt();
            }
            JsonObject result=checkpoint.getAsJsonObject("result");sourceReports.add(result.deepCopy());
            rejectionCount+=result.get("rejection_count").getAsInt();
            if(result.has("assigned_role_ready")&&result.get("assigned_role_ready").getAsBoolean())assignedRoleAccepted++;
            if(result.has("errors"))for(JsonElement error:result.getAsJsonArray("errors"))if(globalErrors.size()<128)globalErrors.add(error.deepCopy());
            candidateIndex++;
        }
    }
    private void finishAudit()throws Exception {
        Files.writeString(acceptedRoot.resolve("catalog.json"),new GsonBuilder().setPrettyPrinting().create().toJson(acceptedIndex)+"\n",StandardCharsets.UTF_8);
        JsonObject afterRegistries=registrySnapshot(server.registryAccess());
        boolean registryAccessUnchanged=server.registryAccess()==serverAccess;
        boolean registryIdsUnchanged=beforeRegistries.equals(afterRegistries);
        boolean registryVersionUnchanged=NexusRegistries.version(server)==registryVersion;
        boolean unchanged=registryAccessUnchanged&&registryIdsUnchanged&&registryVersionUnchanged;
        JsonObject tagFixture=testInlineTagExpansion(serverAccess);boolean tagFixturePassed=tagFixture.get("passed").getAsBoolean();
        JsonObject providerFixture=testTypedProviderRemapping(serverAccess);boolean providerFixturePassed=providerFixture.get("passed").getAsBoolean();
        JsonObject primitiveFixture=testPrimitiveBlockStateRemapping(serverAccess);boolean primitiveFixturePassed=primitiveFixture.get("passed").getAsBoolean();
        JsonObject effectFixture=testNoEffectGate();boolean effectFixturePassed=effectFixture.get("passed").getAsBoolean();
        JsonObject report=object("status",acceptedFeatures+acceptedStructures>0&&unchanged&&tagFixturePassed&&providerFixturePassed
                        &&primitiveFixturePassed&&effectFixturePassed?"PASS":"FAIL",
                "catalog",indexPath.toString(),"source_count",candidates.size(),"codec_accepted_source_count",acceptedProjects,
                "codec_accepted_feature_count",acceptedFeatures,"codec_accepted_structure_count",acceptedStructures,
                "assigned_role_accepted_source_count",assignedRoleAccepted,"rejection_count",rejectionCount,
                "tested_mod_sha256",testedModSha256,"audit_validator_sha256",auditValidatorSha256,
                "material_analogs_enabled",Boolean.getBoolean("gv2.nexusAuditMaterialAnalogs"),
                "physical_placement","not_checked","published_server_registries",false,
                "server_registry_access_identity_unchanged",registryAccessUnchanged,
                "server_registry_ids_and_counts_unchanged",registryIdsUnchanged,
                "server_registry_version_unchanged",registryVersionUnchanged);
        report.add("server_registry_snapshot_before",beforeRegistries);report.add("server_registry_snapshot_after",afterRegistries);
        report.add("inline_only_custom_block_tag_fixture",tagFixture);report.add("typed_provider_remapping_fixture",providerFixture);
        report.add("primitive_block_state_remapping_fixture",primitiveFixture);
        report.add("no_effect_asset_gate_fixture",effectFixture);
        report.add("sources",sourceReports);report.add("error_samples",globalErrors);
        writeReport(reportPath,report);writeProgress("complete",null);done=true;
    }
    private void writeProgress(String phase,ProjectAudit project)throws Exception {
        JsonObject progress=object("phase",phase,"processed_projects",candidateIndex,"total_projects",candidates.size(),
                "checkpoint_directory",checkpointRoot.toString(),"catalog_sha256",catalogSha256,"resumable_prefix",candidateIndex,
                "tested_mod_sha256",testedModSha256,"audit_validator_sha256",auditValidatorSha256,
                "accepted_features",acceptedFeatures,"accepted_structures",acceptedStructures,"rejections",rejectionCount,
                "template_datafix_tasks",templateUpgradeTaskCount,"template_datafix_cache_hits",templateUpgradeCacheHits,
                "template_datafix_cache_misses",templateUpgradeCacheMisses,
                "template_datafix_elapsed_ms",templateUpgradeElapsedNanos/1_000_000L,
                "last_completed_source",candidateIndex==0?"":candidates.get(candidateIndex-1).getAsJsonObject().get("id").getAsString());
        if(project!=null)progress.add("active_source",object("id",project.source.get("id"),
                "features_done",project.featureCursor,"features_total",project.inputFeatures.size(),
                "structures_done",project.structureCursor,"structures_total",project.inputStructures.size(),
                "structure_datafix_pending",project.pendingStructureUpgrade!=null&&!project.pendingStructureUpgrade.isDone(),
                "current_structure_datafix_elapsed_ms",project.pendingStructureStartedNanos==0?0:
                        (System.nanoTime()-project.pendingStructureStartedNanos)/1_000_000L));
        Path progressPath=reportPath.resolveSibling(reportPath.getFileName()+".progress.json");
        Files.writeString(progressPath,new Gson().toJson(progress)+"\n",StandardCharsets.UTF_8);
    }
    private final class ProjectAudit {
        final JsonObject source,result,filtered;
        final JsonArray errors,goodFeatures,goodStructures,inputFeatures,inputStructures;
        final NexusProfile profile;
        final boolean materialAnalogs;
        JsonObject blockRemap;
        JsonArray materialProvenance;
        Map<String,List<String>> blockTags=Map.of();
        Map<String,String> unresolvedBlockTags=Map.of();
        final Map<String,String> upgradedTemplateCache=new HashMap<>();
        long upgradedTemplateCacheChars;
        CompletableFuture<PreparedStructure> pendingStructureUpgrade;
        JsonObject pendingStructureSource;
        long pendingStructureStartedNanos;
        NexusCompiler compiler;
        int featureCursor,structureCursor,featureAccepted,structureAccepted,sourceErrorCount;
        boolean failed;
        ProjectAudit(JsonObject source,int ordinal)throws Exception {
            this.source=source;String id=source.get("id").getAsString();
            result=object("id",id,"revision",source.get("revision"),"assigned_role",source.get("assigned_role"),
                    "candidate_features",source.get("features"),"candidate_structures",source.get("structures"));
            errors=new JsonArray();filtered=object("schema",1,"id",id);
            goodFeatures=new JsonArray();goodStructures=new JsonArray();inputFeatures=new JsonArray();inputStructures=new JsonArray();
            filtered.add("features",goodFeatures);filtered.add("structures",goodStructures);
            if(!id.matches("[a-z0-9][a-z0-9_.-]{0,95}"))throw new IllegalArgumentException("Invalid canonical source ID");
            String assetName=source.get("asset").getAsString();
            if(!assetName.matches("[a-z0-9][a-z0-9_.-]{0,127}\\.json"))throw new IllegalArgumentException("Invalid source asset name");
            Path assetPath=indexPath.getParent().resolve(assetName).normalize();
            if(!assetPath.startsWith(indexPath.getParent())||Files.isSymbolicLink(assetPath)||Files.size(assetPath)>16_000_000)
                throw new IllegalArgumentException("Source asset is absent, escapes the catalogue directory, or exceeds byte limit");
            byte[] bytes=Files.readAllBytes(assetPath);
            String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            if(!hash.equals(source.get("sha256").getAsString()))throw new IllegalArgumentException("Source asset hash mismatch");
            JsonObject payload=JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();
            if(payload.get("schema").getAsInt()!=1||!payload.get("id").getAsString().equals(id))
                throw new IllegalArgumentException("Source asset identity mismatch");
            if(payload.has("features"))inputFeatures.addAll(payload.getAsJsonArray("features"));
            if(payload.has("structures"))inputStructures.addAll(payload.getAsJsonArray("structures"));
            profile=auditProfile(ordinal);compiler=new NexusCompiler(server,profile);addBiomePrototypes(compiler,profile);
            materialAnalogs=Boolean.getBoolean("gv2.nexusAuditMaterialAnalogs");
            blockRemap=payload.has("block_remap")?payload.getAsJsonObject("block_remap").deepCopy():new JsonObject();
            materialProvenance=new JsonArray();
            if(payload.has("material_remap_provenance"))materialProvenance.addAll(payload.getAsJsonArray("material_remap_provenance"));
            BlockTagResolution tagResolution=resolveBlockTags(payload,compiler,materialAnalogs,blockRemap,materialProvenance);
            blockTags=tagResolution.resolved();unresolvedBlockTags=tagResolution.unresolved();
            if(payload.has("block_tag_path_aliases"))filtered.add("block_tag_path_aliases",payload.get("block_tag_path_aliases").deepCopy());
            if(payload.has("resource_path_aliases"))filtered.add("resource_path_aliases",payload.get("resource_path_aliases").deepCopy());
        }
        private ProjectAudit(JsonObject source,int ordinal,Throwable failure) {
            this.source=source;String id=source.has("id")?source.get("id").getAsString():"<invalid>";
            result=object("id",id,"candidate_features",source.has("features")?source.get("features"):0,
                    "candidate_structures",source.has("structures")?source.get("structures"):0);
            errors=new JsonArray();filtered=object("schema",1,"id",id);
            goodFeatures=new JsonArray();goodStructures=new JsonArray();inputFeatures=new JsonArray();inputStructures=new JsonArray();
            filtered.add("features",goodFeatures);filtered.add("structures",goodStructures);
            profile=null;materialAnalogs=false;blockRemap=new JsonObject();materialProvenance=new JsonArray();failed=true;
            sourceErrorCount=1;recordError(errors,globalErrors,id,"project",id,failure);
        }
        void step() {
            if(failed)return;
            int featureEnd=Math.min(inputFeatures.size(),featureCursor+32);
            while(featureCursor<featureEnd) {
                JsonObject feature=inputFeatures.get(featureCursor++).getAsJsonObject();
                String featureId=feature.has("id")?feature.get("id").getAsString():"<invalid>";
                try {
                    int stage=feature.get("stage").getAsInt();
                    if(stage<0||stage>10)throw new IllegalArgumentException("Invalid native feature stage");
                    JsonObject adaptedFeature=feature.deepCopy();
                    if(materialAnalogs)adaptedFeature.add("value",adaptFeatureStates(feature.get("value"),null,blockRemap,materialProvenance,0));
                    boolean materialChanged=!adaptedFeature.get("value").equals(feature.get("value"));
                    ensureNoUnresolvedSourceBlockTags(adaptedFeature.get("value"),unresolvedBlockTags);
                    var expanded=NexusImportBlockTags.expand(adaptedFeature.get("value"),blockTags);
                    var normalized=NexusImportFormats.forWorld(expanded,profile);
                    NexusImportFormats.requireAdditivePlaced(normalized);
                    requireEffectfulFeature(normalized);
                    if(materialAnalogs&&materialChanged)NexusImportProviderChecks.validate(normalized,compiler.access());
                    decode(PlacedFeature.DIRECT_CODEC,normalized,compiler.access());
                    adaptedFeature.add("value",normalized.deepCopy());goodFeatures.add(adaptedFeature);featureAccepted++;
                }catch(RuntimeException failure){sourceErrorCount++;recordError(errors,globalErrors,source.get("id").getAsString(),"feature",featureId,failure);}
            }
            if(structureCursor<inputStructures.size()) {
                if(pendingStructureUpgrade==null) {
                    pendingStructureSource=inputStructures.get(structureCursor).getAsJsonObject().deepCopy();
                    Map<String,String> cacheSnapshot=new HashMap<>();
                    if(pendingStructureSource.has("templates"))for(var template:pendingStructureSource.getAsJsonObject("templates").entrySet()) {
                        String encoded=template.getValue().getAsString();String key=sha256(encoded.getBytes(StandardCharsets.UTF_8));
                        String cached=upgradedTemplateCache.get(key);if(cached!=null)cacheSnapshot.put(key,cached);
                    }
                    JsonObject immutableInput=pendingStructureSource;DataFixer fixer=server.getFixerUpper();
                    pendingStructureStartedNanos=System.nanoTime();
                    pendingStructureUpgrade=CompletableFuture.supplyAsync(
                            ()->prepareStructureNbt(immutableInput,fixer,cacheSnapshot,nativeTemplateDiskCache),DATA_FIX_WORKER);
                    return;
                }
                if(!pendingStructureUpgrade.isDone())return;
                JsonObject sourceStructure=pendingStructureSource;
                String structureId=sourceStructure.has("id")?sourceStructure.get("id").getAsString():"<invalid>";
                long workerElapsed=0;int workerHits=0,workerMisses=0;
                try {
                    PreparedStructure prepared=pendingStructureUpgrade.join();
                    workerElapsed=prepared.elapsedNanos();workerHits=prepared.cacheHits();workerMisses=prepared.cacheMisses();
                    JsonObject structure=prepared.structure();
                    for(var entry:prepared.cacheEntries().entrySet())if(!upgradedTemplateCache.containsKey(entry.getKey())
                            &&upgradedTemplateCacheChars+entry.getValue().length()<=32_000_000L) {
                        upgradedTemplateCache.put(entry.getKey(),entry.getValue());upgradedTemplateCacheChars+=entry.getValue().length();
                    }
                    Identifier root=profile.key("catalog-audit/"+structureCursor);
                    JsonObject adapted=structure.deepCopy();JsonObject remap=blockRemap.deepCopy();
                    if(structure.has("block_remap"))for(var repair:structure.getAsJsonObject("block_remap").entrySet())remap.add(repair.getKey(),repair.getValue().deepCopy());
                    if(materialAnalogs)adaptTemplatePalettes(structure,remap,materialProvenance);
                    adapted.add("block_remap",remap);
                    if(materialProvenance.size()>0)adapted.add("material_remap_provenance",materialProvenance.deepCopy());
                    if(materialAnalogs)adaptEmbeddedFeatures(adapted,blockTags,profile,compiler,remap,materialProvenance);
                    ensureNoUnresolvedSourceBlockTags(adapted,unresolvedBlockTags);
                    var expanded=NexusImportBlockTags.expand(adapted,blockTags).getAsJsonObject();
                    requireEffectfulStructure(expanded);
                    NexusImportedStructures.register(compiler,profile,root,expanded,profile.seed()^structureId.hashCode());
                    goodStructures.add(expanded);structureAccepted++;
                }catch(RuntimeException failure){sourceErrorCount++;recordError(errors,globalErrors,source.get("id").getAsString(),"structure",structureId,failure);}
                finally {
                    templateUpgradeTaskCount++;templateUpgradeElapsedNanos+=workerElapsed>0?workerElapsed:System.nanoTime()-pendingStructureStartedNanos;
                    templateUpgradeCacheHits+=workerHits;templateUpgradeCacheMisses+=workerMisses;
                    pendingStructureUpgrade=null;pendingStructureSource=null;pendingStructureStartedNanos=0;structureCursor++;
                }
            }
        }
        boolean complete(){return failed||(featureCursor>=inputFeatures.size()&&structureCursor>=inputStructures.size());}
    }
    private static NexusProfile auditProfile(int ordinal) {
        long id=700_000_000L+ordinal,seed=0x5eed5eedL+ordinal;
        NexusProfile p=NexusProfile.create(id,seed,id,0);
        return new NexusProfile(p.id(),p.seed(),p.root(),p.depth(),-64,384,236,p.geometry(),p.terrain(),3,
                p.strongholdSpacing(),p.strongholdSeparation(),p.strongholdSalt(),0,p.gatewaySpacing(),p.gatewaySalt(),
                p.initialTime(),p.timeRate(),p.pausedTime(),3);
    }
    private record PreparedStructure(JsonObject structure,Map<String,String> cacheEntries,long elapsedNanos,int cacheHits,int cacheMisses) {}
    private static PreparedStructure prepareStructureNbt(JsonObject source,DataFixer fixer,
            Map<String,String> knownUpgrades,NativeTemplateDiskCache diskCache) {
        long started=System.nanoTime();int cacheHits=0,cacheMisses=0;
        JsonObject structure=source.deepCopy();JsonObject templates=structure.has("templates")?structure.getAsJsonObject("templates"):new JsonObject();
        var updates=new LinkedHashMap<String,String>();
        for(var entry:templates.entrySet()) {
            String encoded=entry.getValue().getAsString();String key=sha256(encoded.getBytes(StandardCharsets.UTF_8));
            String upgraded=knownUpgrades.get(key);
            if(upgraded==null)upgraded=updates.get(key);
            if(upgraded==null)upgraded=diskCache.load(key);
            if(upgraded!=null)cacheHits++;
            if(upgraded==null) {
                cacheMisses++;
                var tag=NexusImportedSources.upgradeTemplate(fixer,NexusTemplates.decode(encoded));
                upgraded=NexusTemplates.encode(tag);updates.put(key,upgraded);diskCache.store(key,upgraded);
            }
            templates.addProperty(entry.getKey(),upgraded);
        }
        structure.add("templates",templates);
        return new PreparedStructure(structure,Collections.unmodifiableMap(updates),System.nanoTime()-started,cacheHits,cacheMisses);
    }
    private static String sha256(byte[] bytes) {
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch(Exception impossible){throw new IllegalStateException(impossible);}
    }
    private static String requiredShaProperty(String key) {
        String value=System.getProperty(key,"").trim();
        if(!value.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Missing or invalid native audit fingerprint property "+key);
        return value;
    }
    private static final class NativeTemplateDiskCache {
        private static final long MAX_BYTES=256_000_000L;
        private final Path root;
        private final int dataVersion;
        private long bytesOnDisk;
        NativeTemplateDiskCache(Path root,int dataVersion)throws Exception {
            this.root=root.toAbsolutePath().normalize();this.dataVersion=dataVersion;Files.createDirectories(this.root);
            try(var paths=Files.walk(this.root)) {
                for(Path path:paths.filter(path->Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)).toList()) {
                    try {long size=Files.size(path);bytesOnDisk=bytesOnDisk>Long.MAX_VALUE-size?Long.MAX_VALUE:bytesOnDisk+size;}
                    catch(IOException ignored){}
                }
            }
        }
        private Path path(String originalHash) {return root.resolve(originalHash+"-"+dataVersion+".json");}
        String load(String originalHash) {
            Path file=path(originalHash);
            try {
                if(!file.startsWith(root)||Files.isSymbolicLink(file)||!Files.isRegularFile(file)||Files.size(file)>16_000_000L)return null;
                JsonObject cached=JsonParser.parseString(Files.readString(file,StandardCharsets.UTF_8)).getAsJsonObject();
                if(cached.get("schema").getAsInt()!=1||!cached.get("original_sha256").getAsString().equals(originalHash)
                        ||cached.get("data_version").getAsInt()!=dataVersion)return null;
                String encoded=cached.get("template").getAsString();
                if(!sha256(encoded.getBytes(StandardCharsets.UTF_8)).equals(cached.get("payload_sha256").getAsString()))return null;
                var tag=NexusTemplates.decode(encoded);
                if(tag.getIntOr("DataVersion",-1)!=dataVersion)return null;
                return encoded;
            }catch(RuntimeException|IOException invalid){return null;}
        }
        void store(String originalHash,String encoded) {
            Path target=path(originalHash);if(!target.startsWith(root)||Files.isSymbolicLink(target))return;
            try {
                if(Files.exists(target,LinkOption.NOFOLLOW_LINKS)) {
                    if(load(originalHash)!=null)return;
                    long prior=Files.size(target);Files.delete(target);bytesOnDisk=Math.max(0,bytesOnDisk-prior);
                }
            }catch(IOException invalidExisting){return;}
            JsonObject entry=object("schema",1,"original_sha256",originalHash,"data_version",dataVersion,
                    "payload_sha256",sha256(encoded.getBytes(StandardCharsets.UTF_8)),"template",encoded);
            byte[] bytes=new Gson().toJson(entry).getBytes(StandardCharsets.UTF_8);
            if(bytes.length>16_000_000L||bytesOnDisk+bytes.length>MAX_BYTES)return;
            Path temporary=target.resolveSibling(target.getFileName()+".tmp");
            try {
                Files.write(temporary,bytes,StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING);
                try {Files.move(temporary,target,StandardCopyOption.ATOMIC_MOVE);}
                catch(AtomicMoveNotSupportedException unsupported){Files.move(temporary,target);}
                bytesOnDisk+=bytes.length;
            }catch(IOException ignored){}
        }
    }
    private static void addBiomePrototypes(NexusCompiler compiler,NexusProfile profile) {
        var prototypes=compiler.vanilla(Registries.BIOME);
        String[] preferred={"plains","forest","desert"};
        for(int i=0;i<preferred.length;i++) {
            final String path=preferred[i];
            final int ordinal=i;
            var prototype=prototypes.stream().filter(h->h.key().identifier().getNamespace().equals("minecraft")
                    &&h.key().identifier().getPath().equals(path)).findFirst()
                    .orElseGet(()->prototypes.get(ordinal%prototypes.size()));
            var json=encode(Biome.DIRECT_CODEC,prototype.value(),compiler.access());
            compiler.add(Registries.BIOME,Biome.DIRECT_CODEC,profile.key("biome/"+i),json);
        }
    }
    private record BlockTagResolution(Map<String,List<String>> resolved,Map<String,String> unresolved) {}
    private static BlockTagResolution resolveBlockTags(JsonObject payload,NexusCompiler compiler,boolean materialAnalogs,
            JsonObject blockRemap,JsonArray provenance) {
        JsonObject source=payload.has("block_tags")?payload.getAsJsonObject("block_tags"):new JsonObject();
        var registry=compiler.access().lookupOrThrow(Registries.BLOCK);
        var resolved=new TreeMap<String,List<String>>();var unresolved=new TreeMap<String,String>();
        for(String tag:source.keySet()) {
            try {resolveBlockTag(tag,source,registry,resolved,new HashSet<>(),0,materialAnalogs,blockRemap,provenance);}
            catch(RuntimeException failure) {unresolved.put(tag,failure.getClass().getSimpleName()+": "+String.valueOf(failure.getMessage()));}
        }
        return new BlockTagResolution(Collections.unmodifiableMap(resolved),Collections.unmodifiableMap(unresolved));
    }
    private static void ensureNoUnresolvedSourceBlockTags(JsonElement value,Map<String,String> unresolved) {
        if(value==null||value.isJsonNull())return;
        if(value.isJsonArray()) {for(JsonElement item:value.getAsJsonArray())ensureNoUnresolvedSourceBlockTags(item,unresolved);return;}
        if(!value.isJsonObject())return;
        JsonObject object=value.getAsJsonObject();String type=object.has("type")&&object.get("type").isJsonPrimitive()?object.get("type").getAsString():"";
        String predicate=object.has("predicate_type")&&object.get("predicate_type").isJsonPrimitive()?object.get("predicate_type").getAsString():"";
        if(type.equals("minecraft:matching_block_tag")||type.equals("matching_block_tag")
                ||predicate.equals("minecraft:tag_match")||predicate.equals("tag_match")) {
            JsonElement tag=object.get("tag");if(tag!=null&&tag.isJsonPrimitive()&&tag.getAsJsonPrimitive().isString())
                requireResolvedSourceTag(tag.getAsString(),unresolved);
        }
        for(String field:List.of("blocks","replaceable","allowed_blocks","valid_blocks","can_place_on")) {
            JsonElement holder=object.get(field);if(holder!=null)ensureBlockHolderTags(holder,unresolved);
        }
        for(JsonElement child:object.asMap().values())ensureNoUnresolvedSourceBlockTags(child,unresolved);
    }
    private static void ensureBlockHolderTags(JsonElement value,Map<String,String> unresolved) {
        if(value.isJsonArray()) {for(JsonElement item:value.getAsJsonArray())ensureBlockHolderTags(item,unresolved);return;}
        if(value.isJsonPrimitive()&&value.getAsJsonPrimitive().isString()) {
            String id=value.getAsString();if(id.startsWith("#"))requireResolvedSourceTag(id.substring(1),unresolved);
        }else if(value.isJsonObject())for(JsonElement child:value.getAsJsonObject().asMap().values())ensureBlockHolderTags(child,unresolved);
    }
    private static void requireResolvedSourceTag(String id,Map<String,String> unresolved) {
        String reason=unresolved.get(id.startsWith("#")?id.substring(1):id);
        if(reason!=null)throw new IllegalArgumentException("Referenced source block tag #"+id+" cannot be fully resolved: "+reason);
    }
    private static List<String> resolveBlockTag(String tag,JsonObject source,
            net.minecraft.core.HolderLookup.RegistryLookup<Block> registry,Map<String,List<String>> resolved,Set<String> active,int depth,
            boolean materialAnalogs,JsonObject blockRemap,JsonArray provenance) {
        if(depth>128)throw new IllegalArgumentException("Source block tag graph exceeds depth 128");
        if(resolved.containsKey(tag))return resolved.get(tag);
        if(!active.add(tag))throw new IllegalArgumentException("Cyclic source block tags at "+tag);
        var values=new LinkedHashSet<String>();var parsed=Identifier.tryParse(tag);
        if(parsed==null)throw new IllegalArgumentException("Invalid source block tag ID "+tag);
        var key=TagKey.create(Registries.BLOCK,parsed);
        JsonObject definition=source.has(tag)?source.getAsJsonObject(tag):null;
        boolean replace=definition!=null&&definition.has("replace")&&definition.get("replace").getAsBoolean();
        if(!replace)registry.get(key).ifPresent(holders->holders.stream().forEach(holder->
                holder.unwrapKey().ifPresent(blockKey->values.add(blockKey.identifier().toString()))));
        if(definition==null&&values.isEmpty()){active.remove(tag);return null;}
        if(definition!=null)for(var value:definition.getAsJsonArray("values")) {
            String id;boolean required=true;
            if(value.isJsonPrimitive()&&value.getAsJsonPrimitive().isString())id=value.getAsString();
            else if(value.isJsonObject()) {
                JsonObject item=value.getAsJsonObject();id=item.has("id")?item.get("id").getAsString():"";
                if(item.has("required"))required=item.get("required").getAsBoolean();
            }else throw new IllegalArgumentException("Malformed source block tag member in "+tag);
            if(id.startsWith("#")) {
                String nested=id.substring(1);List<String> child=resolveBlockTag(nested,source,registry,resolved,active,depth+1,materialAnalogs,blockRemap,provenance);
                if(child==null&&required)throw new IllegalArgumentException("Missing required nested block tag #"+nested);
                if(child!=null)values.addAll(child);
            }else {
                Identifier blockId=Identifier.tryParse(id);
                String target=blockRemap.has(id)?blockRemap.get(id).getAsString():id;
                Identifier targetId=Identifier.tryParse(target);
                if(!id.equals(target))recordProvenance(provenance,id,target,"Explicit per-source block remap used for source tag members.",false,"block_tag");
                if(targetId==null||registry.get(net.minecraft.resources.ResourceKey.create(Registries.BLOCK,targetId)).isEmpty()) {
                    if(materialAnalogs&&blockId!=null&&!blockRemap.has(id)) {
                        var proposal=NexusImportMaterials.proposeWithEvidence(id,Map.of());
                        if(proposal.isPresent()) {
                            target=proposal.get().blockId();targetId=Identifier.parse(target);blockRemap.addProperty(id,target);
                            recordProvenance(provenance,id,target,proposal.get().reason(),proposal.get().requiresBlockEntityDataPreservation(),"block_tag");
                        }
                    }
                }
                if(targetId==null||registry.get(net.minecraft.resources.ResourceKey.create(Registries.BLOCK,targetId)).isEmpty()) {
                    if(required)throw new IllegalArgumentException("Missing required source block tag member "+id+" in #"+tag);
                }else values.add(targetId.toString());
            }
        }
        active.remove(tag);List<String> result=List.copyOf(values);resolved.put(tag,result);return result;
    }
    private static final Set<String> ROOT_PROVIDER_FIELDS=Set.of("state","block_state","state_provider","block_state_provider",
            "default_state","default_state_provider","to_place","trunk_provider","foliage_provider","dirt_provider",
            "below_trunk_provider","sapling_provider","leaf_provider","log_provider","ground_provider","root_provider",
            "stem_provider","fruit_provider","flower_provider","mushroom_provider","provider","filling_provider",
            "inner_layer_provider","alternate_inner_layer_provider","middle_layer_provider","outer_layer_provider",
            "stem_state","hat_state","decor_state");
    private static final Set<String> PROVIDER_CHILD_FIELDS=Set.of("state","block_state","state_provider","block_state_provider",
            "default_state","default_state_provider","to_place","trunk_provider","foliage_provider","dirt_provider",
            "below_trunk_provider","sapling_provider","leaf_provider","log_provider","ground_provider","root_provider",
            "stem_provider","fruit_provider","flower_provider","mushroom_provider","provider","filling_provider",
            "inner_layer_provider","alternate_inner_layer_provider","middle_layer_provider","outer_layer_provider",
            "stem_state","hat_state","decor_state","entries","data","states","rules","fallback","then","source");
    private static final Set<String> DIRECT_BLOCK_STATE_FIELDS=Set.of("state","block_state","stem_state","hat_state","decor_state","default_state");
    private static final Set<String> PROVIDER_BLOCK_STATE_VALUES=Set.of("state","block_state","data","states");
    private static final Set<String> BLOCK_HOLDER_FIELDS=Set.of("blocks","replaceable","allowed_blocks","valid_blocks","can_place_on","block");
    private static final Set<String> BLOCK_PREDICATE_TYPES=Set.of("matching_blocks","matching_block_tag","matching_block_tag_predicate",
            "matching_block_state");
    private static final Set<String> NATIVE_PROVIDER_REFERENCE_IDS=Set.of("minecraft:soil_beneath_tree");
    private static final Set<String> PROVIDER_TYPES=Set.of("simple_state_provider","weighted_state_provider","rule_based_state_provider",
            "simple","weighted","rule_based","randomized_int_state_provider","randomized_int","rotated_block_provider","rotated",
            "noise_provider","noise","noise_threshold_provider","noise_threshold","dual_noise_provider","dual_noise");
    private static JsonElement adaptFeatureStates(JsonElement value,String parent,JsonObject remap,JsonArray provenance,int depth) {
        return adaptFeatureStates(value,parent,remap,provenance,depth,false,false,false);
    }
    private static JsonElement adaptFeatureStates(JsonElement value,String parent,JsonObject remap,JsonArray provenance,int depth,
            boolean inheritedProviderContext,boolean inheritedDirectStateContext,boolean inheritedBlockHolderContext) {
        if(depth>128)throw new IllegalArgumentException("Typed feature block-state graph exceeds depth 128");
        boolean providerContext=inheritedProviderContext||parent!=null&&ROOT_PROVIDER_FIELDS.contains(parent);
        boolean directStateContext=inheritedDirectStateContext||parent!=null&&DIRECT_BLOCK_STATE_FIELDS.contains(parent)
                ||providerContext&&parent!=null&&PROVIDER_BLOCK_STATE_VALUES.contains(parent);
        boolean blockHolderContext=inheritedBlockHolderContext;
        if(value.isJsonArray()) {JsonArray result=new JsonArray();for(var child:value.getAsJsonArray())result.add(adaptFeatureStates(child,parent,remap,provenance,
                depth+1,providerContext,directStateContext,blockHolderContext));return result;}
        if(value.isJsonPrimitive()&&value.getAsJsonPrimitive().isString()) {
            String sourceId=value.getAsString();
            if(directStateContext)return new JsonPrimitive(adaptBlockId(sourceId,Map.of(),remap,provenance,"feature_state",true));
            if(blockHolderContext)return new JsonPrimitive(adaptBlockId(sourceId,Map.of(),remap,provenance,"feature_block_holder",true));
            return value.deepCopy();
        }
        if(!value.isJsonObject())return value.deepCopy();
        JsonObject source=value.getAsJsonObject();JsonObject result=new JsonObject();
        if(source.has("type")&&source.get("type").isJsonPrimitive()) {
            String type=source.get("type").getAsString();int colon=type.indexOf(':');
            String path=colon>=0?type.substring(colon+1):type;
            if(PROVIDER_TYPES.contains(path))providerContext=true;
            if(BLOCK_PREDICATE_TYPES.contains(path))blockHolderContext=true;
        }
        String predicateType=source.has("predicate_type")&&source.get("predicate_type").isJsonPrimitive()
                ?source.get("predicate_type").getAsString():"";
        boolean ruleTestBlockMatch=predicateType.equals("minecraft:block_match")||predicateType.equals("block_match");
        if(ruleTestBlockMatch)blockHolderContext=true;
        boolean oreTarget=source.has("state")&&source.has("target")&&source.get("target").isJsonObject();
        String idField=(providerContext||directStateContext)?(source.has("Name")?"Name":source.has("name")?"name":source.has("id")?"id":null):null;
        if(idField!=null&&source.get(idField).isJsonPrimitive()&&source.get(idField).getAsJsonPrimitive().isString()) {
            String sourceId=source.get(idField).getAsString();Identifier parsed=Identifier.tryParse(sourceId);
            Map<String,String> stateProperties=properties(source.has("Properties")?source.get("Properties"):source.get("properties"));
            String target=adaptBlockId(sourceId,stateProperties,remap,provenance,"feature_state",providerContext||directStateContext);
            for(var entry:source.entrySet())result.add(entry.getKey(),entry.getKey().equals(idField)?new JsonPrimitive(target):
                    adaptFeatureStates(entry.getValue(),entry.getKey(),remap,provenance,depth+1,
                            providerContext&&isTypedProviderChild(entry.getKey()),DIRECT_BLOCK_STATE_FIELDS.contains(entry.getKey())
                                    ||providerContext&&PROVIDER_BLOCK_STATE_VALUES.contains(entry.getKey())||oreTarget&&entry.getKey().equals("state"),
                            blockHolderContext&&BLOCK_HOLDER_FIELDS.contains(entry.getKey())));
            return result;
        }
        boolean implicitRuleBased=providerContext&&!source.has("type")&&source.has("fallback")&&source.has("rules");
        if(implicitRuleBased)result.addProperty("type","minecraft:rule_based");
        for(var entry:source.entrySet()) {
            String field=entry.getKey();boolean childProvider=providerContext&&isTypedProviderChild(field);
            boolean childDirectState=DIRECT_BLOCK_STATE_FIELDS.contains(field)
                    ||providerContext&&PROVIDER_BLOCK_STATE_VALUES.contains(field)||oreTarget&&field.equals("state");
            boolean childBlockHolder=(blockHolderContext&&BLOCK_HOLDER_FIELDS.contains(field))||ruleTestBlockMatch&&field.equals("block");
            result.add(field,adaptFeatureStates(entry.getValue(),field,remap,provenance,depth+1,
                    childProvider,childDirectState,childBlockHolder));
        }
        return result;
    }
    private static String adaptBlockId(String sourceId,Map<String,String> requiredProperties,JsonObject remap,
            JsonArray provenance,String origin,boolean allowProposal) {
        if(sourceId.startsWith("#"))return sourceId;
        String target=remap.has(sourceId)?remap.get(sourceId).getAsString():sourceId;
        if(!sourceId.equals(target)) {
            recordProvenance(provenance,sourceId,target,"Explicit per-source block remap used for a typed block state or holder.",false,origin);
            return target;
        }
        Identifier parsed=Identifier.tryParse(sourceId);
        if(parsed==null||BuiltInRegistries.BLOCK.getOptional(parsed).isPresent()||!allowProposal
                ||NATIVE_PROVIDER_REFERENCE_IDS.contains(sourceId))return sourceId;
        var proposal=NexusImportMaterials.proposeWithEvidence(sourceId,requiredProperties);
        if(proposal.isEmpty())return sourceId;
        target=proposal.get().blockId();remap.addProperty(sourceId,target);
        recordProvenance(provenance,sourceId,target,proposal.get().reason(),proposal.get().requiresBlockEntityDataPreservation(),origin);
        return target;
    }
    private static boolean isTypedProviderChild(String field) {
        return PROVIDER_CHILD_FIELDS.contains(field);
    }
    private static Map<String,String> properties(JsonElement value) {
        if(value==null||!value.isJsonObject())return Map.of();
        var result=new LinkedHashMap<String,String>();
        for(var entry:value.getAsJsonObject().entrySet())if(entry.getValue().isJsonPrimitive())result.put(entry.getKey(),entry.getValue().getAsString());
        return result;
    }
    private static void adaptTemplatePalettes(JsonObject source,JsonObject remap,JsonArray provenance) {
        for(var entry:source.getAsJsonObject("templates").entrySet()) {
            var tag=NexusTemplates.decode(entry.getValue().getAsString());
            if(tag.getIntOr("DataVersion",0)<net.minecraft.SharedConstants.getCurrentVersion().dataVersion().version())
                throw new IllegalStateException("Audit template bypassed asynchronous native DataFix preflight");
            var palettes=new ArrayList<net.minecraft.nbt.ListTag>();
            if(tag.contains("palettes"))for(var palette:tag.getListOrEmpty("palettes"))palettes.add((net.minecraft.nbt.ListTag)palette);
            else palettes.add(tag.getListOrEmpty("palette"));
            for(var palette:palettes)for(var item:palette) {
                var state=(net.minecraft.nbt.CompoundTag)item;
                String sourceId=state.getStringOr("id",state.getStringOr("Name",""));
                Identifier parsed=Identifier.tryParse(sourceId);
                if(parsed==null)continue;
                if(remap.has(sourceId)) {
                    String target=remap.get(sourceId).getAsString();
                    if(!sourceId.equals(target))recordProvenance(provenance,sourceId,target,
                            "Explicit per-source block remap used for a structure palette state.",false,"structure_palette");
                    continue;
                }
                if(BuiltInRegistries.BLOCK.getOptional(parsed).isPresent())continue;
                var propertyTag=state.contains("properties")?state.getCompoundOrEmpty("properties"):state.getCompoundOrEmpty("Properties");
                var stateProperties=new LinkedHashMap<String,String>();
                for(String property:propertyTag.keySet())stateProperties.put(property,propertyTag.getStringOr(property,""));
                var proposal=NexusImportMaterials.proposeWithEvidence(sourceId,stateProperties);
                if(proposal.isPresent()) {
                    remap.addProperty(sourceId,proposal.get().blockId());
                    recordProvenance(provenance,sourceId,proposal.get().blockId(),proposal.get().reason(),
                            proposal.get().requiresBlockEntityDataPreservation(),"structure_palette");
                }
            }
        }
    }
    private static void adaptEmbeddedFeatures(JsonObject group,Map<String,List<String>> blockTags,NexusProfile profile,
            NexusCompiler compiler,JsonObject remap,JsonArray provenance) {
        if(!group.has("feature_definitions")||!group.get("feature_definitions").isJsonObject())return;
        JsonObject definitions=group.getAsJsonObject("feature_definitions").deepCopy();
        for(var entry:definitions.entrySet()) {
            JsonElement value=adaptFeatureStates(entry.getValue(),null,remap,provenance,0);
            boolean materialChanged=!value.equals(entry.getValue());
            value=NexusImportBlockTags.expand(value,blockTags);
            JsonElement normalized=NexusImportFormats.forWorld(value,profile);
            if(materialChanged)NexusImportProviderChecks.validate(normalized,compiler.access());
            definitions.add(entry.getKey(),normalized);
        }
        group.add("feature_definitions",definitions);group.add("block_remap",remap.deepCopy());
        if(provenance.size()>0)group.add("material_remap_provenance",provenance.deepCopy());
    }
    private static void recordProvenance(JsonArray provenance,String source,String target,String reason,
            boolean preserveBlockEntityData,String origin) {
        for(var item:provenance) {
            JsonObject entry=item.getAsJsonObject();
            if(entry.get("source_block").getAsString().equals(source)&&entry.get("target_block").getAsString().equals(target)
                    &&entry.get("origin").getAsString().equals(origin))return;
        }
        if(provenance.size()<4096)provenance.add(object("source_block",source,"target_block",target,"reason",reason,
                "preserve_block_entity_data",preserveBlockEntityData,"origin",origin));
    }
    private static void recordError(JsonArray local,JsonArray global,String source,String kind,String id,Throwable failure) {
        if(local.size()<4)local.add(error(source,kind,id,failure));
        if(global.size()<128)global.add(error(source,kind,id,failure));
    }
    private static void requireEffectfulFeature(JsonElement placed) {
        if(!placed.isJsonObject())return;
        JsonObject placement=placed.getAsJsonObject();
        if(placement.has("placement")&&placement.get("placement").isJsonArray())for(JsonElement modifier:placement.getAsJsonArray("placement")) {
            if(!modifier.isJsonObject())continue;
            JsonObject object=modifier.getAsJsonObject();
            if(object.has("type")&&object.get("type").getAsString().equals("minecraft:count")
                    &&object.has("count")&&constantZero(object.get("count")))
                throw new IllegalArgumentException("Zero-count placement cannot add Nexus content");
        }
        JsonElement feature=placement.get("feature");
        if(feature==null||!feature.isJsonObject())return;
        JsonObject configured=feature.getAsJsonObject();String type=configured.has("type")?configured.get("type").getAsString():"";
        int colon=type.indexOf(':');String path=colon>=0?type.substring(colon+1):type;
        if(!Set.of("ore","scattered_ore","replace_single_block").contains(path))return;
        JsonObject config=configured.has("config")&&configured.get("config").isJsonObject()
                ?configured.getAsJsonObject("config"):configured;
        if(path.equals("ore")||path.equals("scattered_ore")) {
            if(config.has("size")&&constantZero(config.get("size")))
                throw new IllegalArgumentException("Zero-size ore feature cannot add Nexus content");
        }
        JsonElement targets=config.get("targets");
        if(targets!=null&&targets.isJsonArray()&&targets.getAsJsonArray().isEmpty())
            throw new IllegalArgumentException("Feature with no targets cannot add Nexus content");
    }
    private static boolean constantZero(JsonElement input) {
        if(input==null||input.isJsonNull())return false;
        if(input.isJsonPrimitive()&&input.getAsJsonPrimitive().isNumber())return input.getAsInt()==0;
        if(!input.isJsonObject())return false;
        JsonObject object=input.getAsJsonObject();
        if(object.has("type")&&object.get("type").isJsonPrimitive()) {
            String type=object.get("type").getAsString();int colon=type.indexOf(':');
            String path=colon>=0?type.substring(colon+1):type;
            if(!path.equals("constant"))return false;
        }
        return object.has("value")&&object.get("value").isJsonPrimitive()&&object.get("value").getAsJsonPrimitive().isNumber()
                &&object.get("value").getAsInt()==0;
    }
    private static void requireEffectfulStructure(JsonObject source) {
        if(!source.has("value")||!source.get("value").isJsonObject())return;
        JsonObject structure=source.getAsJsonObject("value");
        if(!structure.has("type"))return;
        String structureType=structure.get("type").getAsString();
        boolean jigsaw=structureType.equals("minecraft:jigsaw")
                ||(!structureType.startsWith("minecraft:")&&structure.has("start_pool")
                        &&source.has("pools")&&!source.getAsJsonObject("pools").isEmpty());
        if(!jigsaw)return;
        String start=structure.has("start_pool")?structure.get("start_pool").getAsString():"";
        if(start.equals("minecraft:empty"))throw new IllegalArgumentException("Empty start pool does not add Nexus content");
        JsonObject poolRemap=source.has("pool_remap")?source.getAsJsonObject("pool_remap"):new JsonObject();
        String localPool=source.has("pools")&&source.getAsJsonObject("pools").has(start)?start:null;
        if(localPool==null&&poolRemap.has(start)) {
            String target=poolRemap.get(start).getAsString();
            if(target.equals("minecraft:empty"))throw new IllegalArgumentException("Start pool remaps to the empty native pool");
            if(source.has("pools")&&source.getAsJsonObject("pools").has(target))localPool=target;
        }
        if(localPool==null)return;
        JsonObject pool=source.getAsJsonObject("pools").getAsJsonObject(localPool);
        JsonElement elements=pool.get("elements");
        if(elements==null||!elements.isJsonArray()||elements.getAsJsonArray().isEmpty())
            throw new IllegalArgumentException("Jigsaw start pool has no elements");
        boolean allEmpty=true;
        for(JsonElement weighted:elements.getAsJsonArray()) {
            JsonElement element=weighted.isJsonObject()?weighted.getAsJsonObject().get("element"):null;
            if(!emptyPoolElement(element,0)){allEmpty=false;break;}
        }
        if(allEmpty)throw new IllegalArgumentException("Jigsaw start pool contains only empty elements");
    }
    private static boolean emptyPoolElement(JsonElement element,int depth) {
        if(depth>32||element==null||!element.isJsonObject())return false;
        JsonObject object=element.getAsJsonObject();
        String type=object.has("element_type")?object.get("element_type").getAsString():
                object.has("type")?object.get("type").getAsString():"";
        int colon=type.indexOf(':');String path=colon>=0?type.substring(colon+1):type;
        if(path.equals("empty_pool_element"))return true;
        if(!path.equals("list_pool_element"))return false;
        JsonElement children=object.get("elements");
        if(children==null||!children.isJsonArray()||children.getAsJsonArray().isEmpty())return true;
        for(JsonElement child:children.getAsJsonArray())if(!emptyPoolElement(child,depth+1))return false;
        return true;
    }
    private static JsonObject error(String source,String kind,String id,Throwable failure) {
        Throwable root=failure;var seen=Collections.newSetFromMap(new IdentityHashMap<Throwable,Boolean>());seen.add(root);
        while(root.getCause()!=null&&seen.add(root.getCause()))root=root.getCause();
        String message=root.getClass().getSimpleName()+": "+String.valueOf(root.getMessage());
        JsonObject entry=object("source",source,"kind",kind,"id",id,"reason",message.substring(0,Math.min(message.length(),500)));
        StackTraceElement[] trace=root.getStackTrace();if(trace.length>0)entry.addProperty("location",trace[0].toString());
        return entry;
    }
    private static void writeFailure(Throwable failure) {
        try {
            Path report=Path.of(System.getProperty("gv2.edgeReport"));
            writeReport(report.resolveSibling(report.getFileName()+".failure.json"),
                    object("status","INCOMPLETE","error",String.valueOf(failure)));
        }
        catch(Exception ignored){}
    }
    private static void writeReport(Path path,JsonObject report)throws Exception {
        Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(report)+"\n",StandardCharsets.UTF_8);
    }
    private static JsonObject registrySnapshot(net.minecraft.core.RegistryAccess access)throws Exception {
        var digest=MessageDigest.getInstance("SHA-256");long[] registryCount={0},entryCount={0};
        access.listRegistries().forEach(registry->{
            registryCount[0]++;String registryId=registry.key().identifier().toString();
            digest.update((registryId+"\n").getBytes(StandardCharsets.UTF_8));
            List<String> ids=registry.listElements().map(holder->holder.unwrapKey()
                    .map(key->key.identifier().toString()).orElse("<unkeyed>")).sorted().toList();
            entryCount[0]+=ids.size();for(String id:ids)digest.update((id+"\n").getBytes(StandardCharsets.UTF_8));
        });
        return object("registry_count",registryCount[0],"entry_count",entryCount[0],
                "sha256",HexFormat.of().formatHex(digest.digest()));
    }
    private static JsonObject testInlineTagExpansion(net.minecraft.core.RegistryAccess access) {
        JsonObject source=object("type","minecraft:matching_blocks","blocks",
                array("#gv2_import_probe:source_only","minecraft:dirt"));
        var expanded=NexusImportBlockTags.expand(source,Map.of("gv2_import_probe:source_only",
                List.of("minecraft:stone","minecraft:andesite"))).getAsJsonObject();
        var blocks=expanded.getAsJsonArray("blocks");
        boolean flat=blocks.size()==3&&blocks.get(0).getAsString().equals("minecraft:stone")
                &&blocks.get(1).getAsString().equals("minecraft:andesite")
                &&blocks.get(2).getAsString().equals("minecraft:dirt");
        boolean codecAccepted=false;String codecError="";
        try {decode(net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate.CODEC,expanded,access);codecAccepted=true;}
        catch(RuntimeException failure){codecError=String.valueOf(failure.getMessage());}
        return object("passed",flat&&codecAccepted,"flattened",flat,"native_codec_accepted",codecAccepted,
                "codec_error",codecError,"source_tag","gv2_import_probe:source_only","expanded_value",expanded);
    }
    private static JsonObject testTypedProviderRemapping(net.minecraft.core.RegistryAccess access) {
        JsonObject source=object("type","minecraft:tree",
                "trunk_provider",object("id","densetrees:dense_acacia_log","properties",object("axis","y")),
                "foliage_provider",object("id","densetrees:dense_acacia_leaves","properties",
                        object("distance","7","persistent","false","waterlogged","false")),
                "entity",object("id","densetrees:dense_acacia_log"),
                "data",object("id","densetrees:dense_acacia_log"),
                "entries",array(object("data",object("id","densetrees:dense_acacia_log"))),
                "fallback",object("id","densetrees:dense_acacia_log"));
        JsonObject remap=object("densetrees:dense_acacia_log","minecraft:acacia_log",
                "densetrees:dense_acacia_leaves","minecraft:acacia_leaves");
        JsonArray provenance=new JsonArray();
        JsonObject adapted=adaptFeatureStates(source,null,remap,provenance,0).getAsJsonObject();
        JsonObject trunk=adapted.getAsJsonObject("trunk_provider");
        JsonObject foliage=adapted.getAsJsonObject("foliage_provider");
        boolean treeFields=trunk.get("id").getAsString().equals("minecraft:acacia_log")
                &&trunk.getAsJsonObject("properties").get("axis").getAsString().equals("y")
                &&foliage.get("id").getAsString().equals("minecraft:acacia_leaves")
                &&foliage.getAsJsonObject("properties").get("distance").getAsString().equals("7")
                &&foliage.getAsJsonObject("properties").get("persistent").getAsString().equals("false")
                &&adapted.getAsJsonObject("entity").get("id").getAsString().equals("densetrees:dense_acacia_log")
                &&adapted.getAsJsonObject("data").get("id").getAsString().equals("densetrees:dense_acacia_log")
                &&adapted.getAsJsonArray("entries").get(0).getAsJsonObject().getAsJsonObject("data").get("id").getAsString().equals("densetrees:dense_acacia_log")
                &&adapted.getAsJsonObject("fallback").get("id").getAsString().equals("densetrees:dense_acacia_log");

        JsonObject legacyRuleProvider=object("fallback",object("type","minecraft:simple_state_provider",
                        "state",object("Name","minecraft:clay")),"rules",new JsonArray());
        JsonObject adaptedRule=adaptFeatureStates(legacyRuleProvider,"state_provider",new JsonObject(),new JsonArray(),0).getAsJsonObject();
        JsonObject normalizedRule=NexusImportFormats.normalize(adaptedRule).getAsJsonObject();
        boolean ruleProviderCodecAccepted=false;String ruleProviderCodecError="";
        try {
            decode(net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider.CODEC,normalizedRule,access);
            ruleProviderCodecAccepted=true;
        }catch(RuntimeException failure){ruleProviderCodecError=String.valueOf(failure.getMessage());}
        boolean addedRuleType=adaptedRule.has("type")&&adaptedRule.get("type").getAsString().equals("minecraft:rule_based");
        return object("passed",treeFields&&addedRuleType&&ruleProviderCodecAccepted,
                "typed_tree_states_remapped",treeFields,"implicit_rule_based_type_added",addedRuleType,
                "native_rule_provider_codec_accepted",ruleProviderCodecAccepted,"native_rule_provider_codec_error",ruleProviderCodecError,
                "tree_fixture",adapted,"rule_provider_fixture",normalizedRule,"block_remap",remap);
    }
    private static JsonObject testPrimitiveBlockStateRemapping(net.minecraft.core.RegistryAccess access) {
        JsonObject ore=object("feature",object("type","minecraft:ore","config",object("size",4,
                        "discard_chance_on_air_exposure",0.0,"targets",array(object("state","new_ores_26_3_neo:angelite_ore",
                                "target",object("predicate_type","minecraft:block_match","block","tbbc:rockslate_block"))))),
                "placement",new JsonArray());
        JsonObject remap=new JsonObject();JsonArray provenance=new JsonArray();
        JsonObject adaptedOre=adaptFeatureStates(ore,null,remap,provenance,0).getAsJsonObject();
        JsonObject target=adaptedOre.getAsJsonObject("feature").getAsJsonObject("config").getAsJsonArray("targets")
                .get(0).getAsJsonObject();
        boolean oreStateRemapped=target.get("state").getAsString().equals("minecraft:iron_ore");
        boolean blockMatchRemapped=target.getAsJsonObject("target").get("block").getAsString().equals("minecraft:stone");
        boolean oreCodecAccepted=false;String oreCodecError="";
        try {decode(PlacedFeature.DIRECT_CODEC,NexusImportFormats.normalize(adaptedOre),access);oreCodecAccepted=true;}
        catch(RuntimeException failure){oreCodecError=String.valueOf(failure.getMessage());}

        JsonObject blockPredicate=object("type","minecraft:matching_blocks","blocks",array("tbbc:rockslate_block"));
        JsonObject adaptedPredicate=adaptFeatureStates(blockPredicate,null,remap,provenance,0).getAsJsonObject();
        boolean predicateBlockRemapped=adaptedPredicate.getAsJsonArray("blocks").get(0).getAsString().equals("minecraft:stone");
        boolean predicateCodecAccepted=false;String predicateCodecError="";
        try {decode(net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate.CODEC,adaptedPredicate,access);predicateCodecAccepted=true;}
        catch(RuntimeException failure){predicateCodecError=String.valueOf(failure.getMessage());}

        JsonObject providerSource=object("type","minecraft:simple_state_provider",
                "state",object("Name","demo:axis_log","Properties",object("axis","y")));
        JsonObject providerRemap=object("demo:axis_log","minecraft:acacia_log");
        JsonObject adaptedProvider=adaptFeatureStates(providerSource,null,providerRemap,new JsonArray(),0).getAsJsonObject();
        JsonElement normalizedProvider=NexusImportFormats.normalize(adaptedProvider);
        boolean propertyProviderCodecAccepted=false;String propertyProviderCodecError="";
        try {
            decode(net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider.CODEC,normalizedProvider,access);
            propertyProviderCodecAccepted=true;
        }catch(RuntimeException failure){propertyProviderCodecError=String.valueOf(failure.getMessage());}
        boolean axisPreserved=normalizedProvider.isJsonObject()&&normalizedProvider.getAsJsonObject().get("id").getAsString()
                .equals("minecraft:acacia_log")&&normalizedProvider.getAsJsonObject().getAsJsonObject("properties").get("axis").getAsString().equals("y");

        JsonObject nativeProviderRef=object("type","minecraft:tree","below_trunk_provider","minecraft:soil_beneath_tree");
        JsonObject genericStrings=object("entity",object("id","new_ores_26_3_neo:angelite_ore"),
                "data",object("id","tbbc:rockslate_block"),"block","tbbc:rockslate_block");
        JsonObject untouchedRefs=adaptFeatureStates(nativeProviderRef,null,new JsonObject(),new JsonArray(),0).getAsJsonObject();
        JsonObject untouchedGeneric=adaptFeatureStates(genericStrings,null,remap,new JsonArray(),0).getAsJsonObject();
        boolean providerReferencePreserved=untouchedRefs.get("below_trunk_provider").getAsString().equals("minecraft:soil_beneath_tree");
        boolean genericStringsPreserved=untouchedGeneric.getAsJsonObject("entity").get("id").getAsString().equals("new_ores_26_3_neo:angelite_ore")
                &&untouchedGeneric.getAsJsonObject("data").get("id").getAsString().equals("tbbc:rockslate_block")
                &&untouchedGeneric.get("block").getAsString().equals("tbbc:rockslate_block");
        boolean passed=oreStateRemapped&&blockMatchRemapped&&oreCodecAccepted&&predicateBlockRemapped&&predicateCodecAccepted
                &&axisPreserved&&propertyProviderCodecAccepted&&providerReferencePreserved&&genericStringsPreserved;
        return object("passed",passed,"primitive_ore_state_remapped",oreStateRemapped,"block_match_rule_test_remapped",blockMatchRemapped,
                "ore_native_codec_accepted",oreCodecAccepted,"ore_codec_error",oreCodecError,
                "block_predicate_holder_remapped",predicateBlockRemapped,"block_predicate_native_codec_accepted",predicateCodecAccepted,
                "block_predicate_codec_error",predicateCodecError,"property_state_preserved",axisPreserved,
                "property_provider_native_codec_accepted",propertyProviderCodecAccepted,"property_provider_codec_error",propertyProviderCodecError,
                "native_soil_provider_reference_preserved",providerReferencePreserved,"untyped_strings_preserved",genericStringsPreserved,
                "block_remap",remap,"provenance",provenance);
    }
    private static JsonObject testNoEffectGate() {
        JsonObject zeroCount=object("feature",object("type","minecraft:flower","config",object()),
                "placement",array(object("type","minecraft:count","count",0)));
        JsonObject constantZeroCount=object("feature",object("type","minecraft:flower","config",object()),
                "placement",array(object("type","minecraft:count","count",object("type","minecraft:constant","value",0))));
        JsonObject zeroOre=object("feature",object("type","minecraft:ore","config",object("size",0,
                "targets",array(object("state",object("Name","minecraft:stone"))))),"placement",new JsonArray());
        JsonObject noTargets=object("feature",object("type","minecraft:replace_single_block","config",object("targets",new JsonArray())),
                "placement",new JsonArray());
        JsonObject noScatteredTargets=object("feature",object("type","minecraft:scattered_ore","config",object("size",6,"targets",new JsonArray())),
                "placement",new JsonArray());
        JsonObject airCarve=object("feature",object("type","minecraft:ore","config",object("size",8,
                "targets",array(object("state",object("Name","minecraft:air"))))),"placement",new JsonArray());
        boolean zeroCountRejected=rejectsNoEffectFeature(zeroCount);
        boolean constantCountRejected=rejectsNoEffectFeature(constantZeroCount);
        boolean zeroOreRejected=rejectsNoEffectFeature(zeroOre);
        boolean noTargetsRejected=rejectsNoEffectFeature(noTargets);
        boolean noScatteredTargetsRejected=rejectsNoEffectFeature(noScatteredTargets);
        boolean airCarveAccepted=acceptsEffectfulFeature(airCarve);
        JsonObject emptyPool=object("value",object("type","minecraft:jigsaw","start_pool","example:old_start"),
                "pools",object("example:actual_start",object("elements",new JsonArray())),
                "pool_remap",object("example:old_start","example:actual_start"));
        boolean emptyStartPoolRejected=false;
        try {requireEffectfulStructure(emptyPool);}catch(IllegalArgumentException expected){emptyStartPoolRejected=true;}
        JsonObject onlyEmptyPool=object("value",object("type","minecraft:jigsaw","start_pool","example:old_start"),
                "pools",object("example:actual_start",object("elements",array(
                        object("element",object("element_type","minecraft:empty_pool_element"),"weight",1)))),
                "pool_remap",object("example:old_start","example:actual_start"));
        boolean onlyEmptyElementsRejected=false;
        try {requireEffectfulStructure(onlyEmptyPool);}catch(IllegalArgumentException expected){onlyEmptyElementsRejected=true;}
        return object("passed",zeroCountRejected&&constantCountRejected&&zeroOreRejected&&noTargetsRejected&&noScatteredTargetsRejected
                        &&airCarveAccepted&&emptyStartPoolRejected&&onlyEmptyElementsRejected,
                "numeric_zero_count_rejected",zeroCountRejected,"constant_zero_int_provider_rejected",constantCountRejected,
                "zero_ore_rejected",zeroOreRejected,"empty_targets_rejected",noTargetsRejected,
                "empty_scattered_ore_targets_rejected",noScatteredTargetsRejected,
                "air_carving_ore_accepted",airCarveAccepted,"empty_start_pool_rejected_after_remap",emptyStartPoolRejected,
                "only_empty_pool_elements_rejected",onlyEmptyElementsRejected);
    }
    private static boolean rejectsNoEffectFeature(JsonElement feature) {
        try {requireEffectfulFeature(feature);return false;}catch(IllegalArgumentException expected){return true;}
    }
    private static boolean acceptsEffectfulFeature(JsonElement feature) {
        try {requireEffectfulFeature(feature);return true;}catch(IllegalArgumentException expected){return false;}
    }
}
