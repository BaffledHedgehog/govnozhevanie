package dev.govnoshevanie2;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import dev.govnoshevanie2.probe.NexusRelicExamplesContext;
import java.nio.file.*;
import java.util.*;
import java.util.function.Supplier;

/** Ten illustrative native loot samples; no entities, dimensions, chunks or player inventories. */
public final class NexusRelicExamplesProbe implements ModInitializer {
    private static final long SEED=Long.getLong("gv2.relicExamplesSeed",0x52454c49435f3130L);
    public record Context(ServerLevel level,NexusProfile profile) {}
    public static final ScopedValue<Context> CONTEXT=ScopedValue.newInstance();
    public static <T> T inSampleDimension(Level level,Supplier<T> action) {
        return NexusEnchantmentDiscovery.inDimension(CONTEXT.get().profile().dimension().identifier(),level.registryAccess(),action);
    }

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server->{
            var report=new JsonObject();var samples=new JsonArray();var checks=new JsonArray();
            String error="";
            try {
                var random=new SplittableRandom(SEED);
                for(int depth=1;depth<=10;depth++)samples.add(sample(server,depth,random.nextLong(),random.nextLong(),random.nextInt(8)));
                require(samples.size()==10,"expected exactly one relic per depth");
                require(!CONTEXT.isBound(),"sample context escaped its native loot call");
                checks.add("production reward/enchantment/loot generators, published native registries and native LootTable rolls");
                checks.add("first marked relic in native drop order; only non-relic rolls skipped; fixed seeds and attempts recorded");
                checks.add("ten ItemStack codec round trips and compatible native ability triggers");
                checks.add("native NBT save round trips preserve exact components; JSON exports preserve re-encoded semantic values");
                checks.add("no entities, dimensions, player inventories, force-loads or chunk requests created by probe");
            } catch(Throwable failure) {
                error=failure.toString();failure.printStackTrace();
                if(failure instanceof CodecMismatch mismatch)report.add("codec_failure",mismatch.diagnostics);
            }
            report.addProperty("status",error.isEmpty()?"PASS":"FAIL");report.addProperty("error",error);
            report.addProperty("random_seed",SEED);report.addProperty("random_seed_hex",Long.toHexString(SEED));
            report.addProperty("sampling_note","One illustrative relic per depth, not a statistical distribution. First marked stack from a uniformly selected production chest table; no quality, carrier or effect filtering.");
            report.addProperty("context_note","Scoped fixture supplies the requested profile/depth and native enchantment acquisition origin while rolling production loot in the existing server level. No Nexus world is created.");
            report.addProperty("json_numeric_normalization_note","JSON has no NBT integer-width tags. Re-reading CUSTOM_DATA may normalize version:2 (IntTag) to version:2b (ByteTag). JSON re-encoded equality verifies semantic export stability; native NbtOps save round trips independently verify exact component and NBT-width preservation.");
            report.add("checks",checks);report.add("samples",samples);
            try {Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(report));}
            catch(Exception failure) {throw new RuntimeException(failure);}
        });
    }

    record Catalogue(NexusProfile profile,net.minecraft.core.RegistryAccess.Frozen access,JsonArray definitions) {}
    static Catalogue prepare(MinecraftServer server,NexusProfile profile) {
        // These production streams are independent from terrain and can be generated alone.
        var compiler=new NexusCompiler(server,profile);var domains=new NexusDomains(compiler,profile);
        domains.enchants();compiler.sealEnchantments();
        NexusEnchantmentGenerator.providers(compiler,profile,domains.enchantments);
        NexusRewardDefinitions.generate(compiler,profile);domains.loot();
        var access=((NexusRelicExamplesContext.CompilerBatch)(Object)compiler).gv2$batch().finish();
        var definitions=compiler.definitionView();
        for(var element:definitions) {
            var definition=element.getAsJsonObject();
            if(definition.get("registry").getAsString().equals("govnoshevanie2:enchantment_program"))
                NexusPrograms.install(server,net.minecraft.resources.Identifier.parse(definition.get("id").getAsString()),NexusPrograms.decode(definition.get("value")));
        }
        NexusItemActions.restore(server,definitions);NexusArtifacts.registerDefinitions(server,definitions);
        return new Catalogue(profile,access,definitions);
    }
    private static JsonObject sample(MinecraftServer server,int depth,long worldSeed,long lootSeed,int tableIndex) {
        long id=970000L+depth;
        var profile=NexusProfile.create(id,worldSeed,id,depth-1);
        var catalogue=prepare(server,profile);var access=catalogue.access();var definitions=catalogue.definitions();
        var level=server.overworld();
        var key=ResourceKey.create(Registries.LOOT_TABLE,profile.key("loot/"+tableIndex));
        var table=access.lookupOrThrow(Registries.LOOT_TABLE).getOrThrow(key).value();
        var params=new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN,
                net.minecraft.world.phys.Vec3.atCenterOf(level.getRespawnData().pos())).create(LootContextParamSets.CHEST);
        ItemStack relic=ItemStack.EMPTY;int attempt=0,dropIndex=-1;long selectedSeed=lootSeed;
        for(;attempt<1024&&relic.isEmpty();attempt++) {
            long rollSeed=lootSeed+attempt;
            var drops=ScopedValue.where(CONTEXT,new Context(level,profile)).call(()->table.getRandomItems(params,rollSeed));
            for(int index=0;index<drops.size();index++)if(NexusArtifacts.isArtifact(drops.get(index))) {
                relic=drops.get(index);dropIndex=index;selectedSeed=rollSeed;break;
            }
        }
        require(!relic.isEmpty(),"no relic in 1024 native chest rolls for depth "+depth);
        var ability=relic.get(Content.NEXUS_ABILITY);
        require(ability!=null&&NexusAbilityTriggers.compatible(ability.trigger(),relic),"incompatible/missing relic ability at depth "+depth);
        var ops=access.createSerializationContext(JsonOps.INSTANCE);
        var encoded=ItemStack.CODEC.encodeStart(ops,relic).getOrThrow();
        var fromJson=ItemStack.CODEC.parse(ops,encoded).getOrThrow();
        var nativeOps=access.createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
        var saved=ItemStack.CODEC.encodeStart(nativeOps,relic).getOrThrow();
        var restored=ItemStack.CODEC.parse(nativeOps,saved).getOrThrow();
        boolean jsonStable=encoded.equals(ItemStack.CODEC.encodeStart(ops,fromJson).getOrThrow());
        boolean nativeStable=ItemStack.isSameItemSameComponents(relic,restored)&&restored.getCount()==relic.getCount()
                &&saved.equals(ItemStack.CODEC.encodeStart(nativeOps,restored).getOrThrow());
        if(!nativeStable||!jsonStable) {
            var diagnostics=codecDiagnostics(relic,access);
            diagnostics.add("profile",profile.json());diagnostics.addProperty("loot_seed",selectedSeed);
            diagnostics.addProperty("loot_table",key.identifier().toString());
            throw new CodecMismatch(diagnostics);
        }
        var row=new JsonObject();row.addProperty("depth",depth);row.add("profile",profile.json());
        row.addProperty("native_nbt_save_roundtrip_exact",nativeStable);
        row.addProperty("json_semantic_roundtrip_stable",jsonStable);
        row.addProperty("loot_table",key.identifier().toString());row.addProperty("loot_seed",selectedSeed);
        row.addProperty("rolls_until_first_relic",attempt);row.addProperty("drop_index",dropIndex);
        row.addProperty("carrier",BuiltInRegistries.ITEM.getKey(relic.getItem()).toString());
        row.addProperty("quality",NexusArtifacts.storedQuality(relic));row.addProperty("utility",NexusArtifacts.utility(relic,server,0));
        row.addProperty("count",relic.getCount());row.addProperty("max_stack_size",relic.getMaxStackSize());
        row.add("item_stack",encoded);
        row.add("display_name",ComponentSerialization.CODEC.encodeStart(ops,relic.getHoverName()).getOrThrow());
        row.add("custom_name",relic.has(DataComponents.CUSTOM_NAME)?ComponentSerialization.CODEC.encodeStart(ops,relic.get(DataComponents.CUSTOM_NAME)).getOrThrow():JsonNull.INSTANCE);
        var lore=new JsonArray();
        for(var line:relic.getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines())lore.add(ComponentSerialization.CODEC.encodeStart(ops,line).getOrThrow());
        row.add("lore_components",lore);row.add("typed_ability",NexusAbility.CODEC.encodeStart(ops,ability).getOrThrow());
        var active=new JsonArray();
        for(var effect:ability.effects())if(effect.action().kind()==NexusAbility.Kind.ACTIVE_ACTION) {
            var definition=NexusActiveActionCatalog.find(effect.action().registryId());
            require(definition!=null,"unknown active action in native relic");
            var value=new JsonObject();value.addProperty("id",definition.id().toString());
            value.addProperty("payload",definition.payload().name());value.addProperty("delivery",definition.delivery().name());
            value.addProperty("beneficial",definition.beneficial());value.addProperty("name_key",definition.nameKey());value.addProperty("description_key",definition.descriptionKey());active.add(value);
        }
        row.add("active_action_catalog",active);
        var selectedDefinitions=new JsonArray();var enchantments=new JsonArray();var ids=new HashSet<String>();
        for(var type:List.of(DataComponents.ENCHANTMENTS,DataComponents.STORED_ENCHANTMENTS)) {
            for(var entry:relic.getOrDefault(type,ItemEnchantments.EMPTY).entrySet()) {
                String enchantmentId=entry.getKey().unwrapKey().orElseThrow().identifier().toString();ids.add(enchantmentId);
                var value=new JsonObject();value.addProperty("id",enchantmentId);value.addProperty("level",entry.getIntValue());
                value.addProperty("stored",type==DataComponents.STORED_ENCHANTMENTS);enchantments.add(value);
            }
        }
        var actionMarker=relic.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty("gv2_nexus_item_action");
        if(!actionMarker.isEmpty())ids.add(actionMarker.getStringOr("id",""));
        // Include transitive program references embedded in selected native enchantment/action definitions.
        boolean added;
        do {added=false;for(var element:definitions) {
            var definition=element.getAsJsonObject();String definitionId=definition.get("id").getAsString();
            if(!ids.contains(definitionId)||containsDefinition(selectedDefinitions,definitionId))continue;
            selectedDefinitions.add(definition.deepCopy());collectReferences(definition.get("value"),ids);added=true;
        }} while(added);
        row.add("enchantments",enchantments);row.add("generated_definitions",selectedDefinitions);
        return row;
    }
    private static boolean containsDefinition(JsonArray definitions,String id) {
        for(var entry:definitions)if(entry.getAsJsonObject().get("id").getAsString().equals(id))return true;
        return false;
    }
    private static void collectReferences(JsonElement value,Set<String> ids) {
        if(value==null)return;
        if(value.isJsonObject())for(var entry:value.getAsJsonObject().entrySet()) {ids.add(entry.getKey());collectReferences(entry.getValue(),ids);}
        else if(value.isJsonArray())for(var entry:value.getAsJsonArray())collectReferences(entry,ids);
        else if(value.isJsonPrimitive()&&value.getAsJsonPrimitive().isString())ids.add(value.getAsString());
    }
    private static void require(boolean valid,String message) {if(!valid)throw new AssertionError(message);}

    static final class CodecMismatch extends AssertionError {
        final JsonObject diagnostics;
        CodecMismatch(JsonObject diagnostics) {super("native ItemStack codec changed relic; see codec_failure");this.diagnostics=diagnostics;}
    }
    static JsonObject codecDiagnostics(ItemStack original,net.minecraft.core.RegistryAccess access) {
        var jsonOps=access.createSerializationContext(JsonOps.INSTANCE);
        var nbtOps=access.createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
        var json=ItemStack.CODEC.encodeStart(jsonOps,original).getOrThrow();
        var fromJson=ItemStack.CODEC.parse(jsonOps,json).getOrThrow();
        var nbt=ItemStack.CODEC.encodeStart(nbtOps,original).getOrThrow();
        var fromNbt=ItemStack.CODEC.parse(nbtOps,nbt).getOrThrow();
        var report=new JsonObject();
        report.addProperty("json_component_equality",ItemStack.isSameItemSameComponents(original,fromJson));
        report.addProperty("json_reencoded_equality",json.equals(ItemStack.CODEC.encodeStart(jsonOps,fromJson).getOrThrow()));
        report.addProperty("native_nbt_component_equality",ItemStack.isSameItemSameComponents(original,fromNbt));
        report.addProperty("native_nbt_reencoded_equality",nbt.equals(ItemStack.CODEC.encodeStart(nbtOps,fromNbt).getOrThrow()));
        report.add("json_component_differences",componentDifferences(original,fromJson,access));
        report.add("native_nbt_component_differences",componentDifferences(original,fromNbt,access));
        report.add("original_json",json);report.addProperty("original_native_snbt",nbt.toString());
        report.addProperty("json_restored_native_snbt",ItemStack.CODEC.encodeStart(nbtOps,fromJson).getOrThrow().toString());
        return report;
    }
    static JsonArray componentDifferences(ItemStack before,ItemStack after,net.minecraft.core.RegistryAccess access) {
        var result=new JsonArray();
        var types=new java.util.HashSet<>(before.getComponents().keySet());types.addAll(after.getComponents().keySet());
        var ops=access.createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
        for(var type:types) {
            Object left=before.get(type),right=after.get(type);if(Objects.equals(left,right))continue;
            var entry=new JsonObject();entry.addProperty("component",BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type).toString());
            entry.addProperty("before_class",left==null?"absent":left.getClass().getName());
            entry.addProperty("after_class",right==null?"absent":right.getClass().getName());
            entry.addProperty("before_native_snbt",left==null?"<absent>":net.minecraft.core.component.TypedDataComponent.createUnchecked(type,left).encodeValue(ops).result().map(Object::toString).orElse("<not serializable>"));
            entry.addProperty("after_native_snbt",right==null?"<absent>":net.minecraft.core.component.TypedDataComponent.createUnchecked(type,right).encodeValue(ops).result().map(Object::toString).orElse("<not serializable>"));
            result.add(entry);
        }
        return result;
    }

}
