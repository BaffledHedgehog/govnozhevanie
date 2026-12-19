package dev.govnoshevanie2;

import com.google.gson.*;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import dev.govnoshevanie2.probe.NexusRelicValidationEquipmentAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.parameters.*;
import java.nio.file.*;
import java.util.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Large native loot sample plus bounded real equipment/dispatch counterexamples. */
public final class NexusRelicValidationProbe implements ModInitializer {
    private static final long SEED=0x4d41535352454c49L;
    private static final int PER_PROFILE=1000,PROFILES_PER_DEPTH=2;
    private final Map<String,Long> counters=new TreeMap<>();
    private final Map<String,Map<String,Long>> histograms=new TreeMap<>();
    private final List<JsonObject> failures=new ArrayList<>();
    private final List<String> checks=new ArrayList<>();
    private final Set<String> equipped=new HashSet<>();
    private final Set<NexusAbility> dispatchedPrograms=new HashSet<>();
    private final JsonArray equipmentCases=new JsonArray();
    private int failureCount,dispatchChecks;
    private ServerPlayer actor;
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server->{
            try {
                var fixtureLevel=server.overworld();var spawn=fixtureLevel.getRespawnData().pos();
                int chunkX=spawn.getX()>>4,chunkZ=spawn.getZ()>>4;
                if(!fixtureLevel.hasChunkAt(spawn)) {
                    // A single synchronous fixture chunk; no force-load is installed.
                    fixtureLevel.getChunk(chunkX,chunkZ);count("fixture_chunks_loaded");
                }
                require(fixtureLevel.hasChunkAt(spawn),"native execution fixture chunk is not loaded");
                actor=ProbeActors.create(server.overworld(),new GameProfile(UUID.randomUUID(),"GV2RelicMass"));
                actor.setPos((chunkX<<4)+8.5,spawn.getY()+12,(chunkZ<<4)+8.5);
                NexusRelicAppraisalChecks.run(actor,checks);
                NexusRelicPolicyChecks.run(checks);
                var random=new SplittableRandom(SEED);
                for(int depth=1;depth<=10;depth++)for(int variant=0;variant<PROFILES_PER_DEPTH;variant++) {
                    long id=980000L+depth*10L+variant;
                    var profile=NexusProfile.create(id,random.nextLong(),id,depth-1);
                    var catalogue=NexusRelicExamplesProbe.prepare(server,profile);var level=server.overworld();
                    var params=new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN,actor.position()).create(LootContextParamSets.CHEST);
                    int accepted=0;long roll=0;long seed=random.nextLong();
                    while(accepted<PER_PROFILE&&roll<100000) {
                        final long rollSeed=seed+roll;final int tableIndex=(int)(roll++%8);
                        var table=catalogue.access().lookupOrThrow(Registries.LOOT_TABLE).getOrThrow(ResourceKey.create(Registries.LOOT_TABLE,profile.key("loot/"+tableIndex))).value();
                        var drops=ScopedValue.where(NexusRelicExamplesProbe.CONTEXT,new NexusRelicExamplesProbe.Context(level,profile))
                                .call(()->table.getRandomItems(params,rollSeed));
                        count("native_loot_rolls");
                        for(var stack:drops)if(NexusArtifacts.isArtifact(stack)&&accepted<PER_PROFILE) {
                            accepted++;count("relics");hist("depth",Integer.toString(depth));
                            try {inspect(stack,profile,rollSeed,tableIndex);}
                            catch(Throwable error) {failure(stack,profile,rollSeed,tableIndex,error);}
                        }
                    }
                    require(accepted==PER_PROFILE,"profile yielded too few relics: "+profile.id());
                }
                require(counters.getOrDefault("relics",0L)==20000,"expected twenty thousand native relics");
                long with=counters.getOrDefault("with_generated_attribute",0L);
                require(with>6000&&with<14000,"attribute chance departed strongly from intended half: "+with);
                require(equipped.size()>=10,"too little actual attribute/operation equipment coverage");
                require(dispatchChecks>0,"no safe generated heal program dispatched");
                checks.add("20000 production chest relics, 20 profiles, depths1..10, 8 tables per profile; no carrier/effect/quality filtering");
                checks.add("all generated attributes checked for nonzero native formatting, useful direction, native bounds and a player-usable slot");
                checks.add("native equipment update applies/removes sampled generated modifiers, once per attribute/operation");
                checks.add("sampled complete self-heal programs dispatched with their original chance, conditions and cooldown; arbitrary destructive programs are not executed");
            } catch(Throwable error) {failureCount++;error.printStackTrace();var entry=new JsonObject();entry.addProperty("error",error.toString());failures.add(entry);}
            finally {if(actor!=null){for(var slot:List.of(EquipmentSlot.MAINHAND,EquipmentSlot.OFFHAND,EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET))actor.setItemSlot(slot,ItemStack.EMPTY);((NexusRelicValidationEquipmentAccess)actor).gv2$updateEquipment();actor.discard();}}
            var report=new JsonObject();var gson=new GsonBuilder().setPrettyPrinting().create();
            report.addProperty("status",failureCount==0?"PASS":"FAIL");report.addProperty("error",failureCount==0?"":"native validation failures: "+failureCount);
            report.addProperty("seed",SEED);report.addProperty("failure_count",failureCount);
            report.add("counters",gson.toJsonTree(counters));report.add("histograms",gson.toJsonTree(histograms));
            report.add("failures",gson.toJsonTree(failures));report.add("checks",gson.toJsonTree(checks));
            report.addProperty("native_equipment_attribute_operation_pairs",equipped.size());report.addProperty("safe_generated_heal_programs_executed",dispatchChecks);
            report.add("native_equipment_cases",equipmentCases);
            report.addProperty("coverage_limit","Bulk checks validate data/compatibility and real native attribute application. Conditional effects may legitimately await targets/events; arbitrary sampled destructive actions are not executed. Separate nexus-rewards suite covers all200 active definitions and bounded native payload/delivery paths.");
            try {Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),gson.toJson(report));}
            catch(Exception error) {throw new RuntimeException(error);}
        });
    }
    private void inspect(ItemStack stack,NexusProfile profile,long seed,int table) {
        var saveOps=actor.level().registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
        var saved=ItemStack.CODEC.encodeStart(saveOps,stack).getOrThrow();
        var restored=ItemStack.CODEC.parse(saveOps,saved).getOrThrow();
        if(!ItemStack.isSameItemSameComponents(stack,restored)||stack.getCount()!=restored.getCount())
            throw new NexusRelicExamplesProbe.CodecMismatch(NexusRelicExamplesProbe.codecDiagnostics(stack,actor.level().registryAccess()));
        count("native_nbt_codec_roundtrips");
        hist("carrier",BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        var ability=stack.get(Content.NEXUS_ABILITY);
        require(ability!=null&&NexusAbilityTriggers.compatible(ability.trigger(),stack),"incompatible/missing trigger");
        require(NexusRelicPolicy.allowsTrigger(stack,ability.trigger())&&!ability.trigger().equals("death"),"forbidden item trigger");
        if(ability.trigger().equals("smelt"))require(ability.conditions().equals(Conditions.ALWAYS),"smelting program has random/irrelevant conditions");
        hist("trigger",ability.trigger());
        require(Double.isFinite(NexusArtifacts.storedQuality(stack)),"nonfinite quality");
        var provenance=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty("gv2_nexus_artifact");
        double budget=provenance.getDoubleOr("sampled_budget",-1),practical=NexusArtifacts.storedQuality(stack);
        hist("practical_quality",practical<1?"0to1":practical<2?"1to2":practical<5?"2to5":practical<10?"5to10":practical<40?"10to40":"40plus");
        if(budget>=0) {
            hist("sampled_budget",budget<1?"0to1":budget<2?"1to2":budget<5?"2to5":budget<10?"5to10":budget<40?"10to40":"40plus");
            if(practical>budget+1e-5)count("practical_above_budget_due_to_native_floors");
            if(provenance.getDoubleOr("ability_power_scale",1)<1)count("calibrated_ability_magnitudes");
        }
        for(var effect:ability.effects()) {
            require(NexusRelicPolicy.allowsKind(stack,ability.trigger(),effect.action().kind()),"forbidden item/action combination");
            require(effect.action().parameters().power()+1e-9>=NexusRelicPolicy.minimumPower(effect.action()),"calibration violated meaningful power floor");
            if(NexusRelicPolicy.timedBenefit(effect.action()))require(effect.action().parameters().duration()>=200,"calibration erased minimum ten-second effect duration");
            require(effect.position().range()>=12||ability.trigger().equals("smelt")||effect.target().mode()==Target.SELF,"calibration erased minimum twelve-block range");
            if(effect.action().kind()==Kind.ACTIVE_ACTION)require(effect.action().parameters().radius()>=6,"calibration erased minimum active radius6");
            require(effect.target().mode()!=Target.SELF||!Set.of(Kind.MOUNT,Kind.SWAP,Kind.LEASH,Kind.ANGER,Kind.LOOK).contains(effect.action().kind()),
                    "native item program contains an unconditional self-action no-op");
            require(effect.compatible()&&NexusAbilityMetrics.possible(effect,ability.trigger(),stack),"incompatible effect target/position");
            hist("action_kind",effect.action().kind().name());hist("target",effect.target().mode()+"/"+effect.target().filter());hist("position",effect.position().mode().name());
            if(effect.action().kind()==Kind.ACTIVE_ACTION) {
                var definition=NexusActiveActionCatalog.find(effect.action().registryId());require(definition!=null,"unknown active action");
                hist("active_action",definition.id().toString());
            }
            if(Set.of(Kind.ATTRIBUTE,Kind.ATTR_ADD,Kind.ATTR_MULTIPLY_TOTAL).contains(effect.action().kind())) {
                var attribute=BuiltInRegistries.ATTRIBUTE.get(effect.action().registryId()).orElseThrow();
                var operation=effect.action().kind()==Kind.ATTR_ADD?AttributeModifier.Operation.ADD_VALUE:
                        effect.action().kind()==Kind.ATTRIBUTE?AttributeModifier.Operation.ADD_MULTIPLIED_BASE:AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
                require(NexusAbilityMetrics.attribute(effect.action().registryId(),effect.action().parameters().power(),operation)>0,"zero/harmful temporary attribute");
                require(operation==AttributeModifier.Operation.ADD_VALUE||NexusItemAttributeGenerator.base(attribute)>0,"multiplicative temporary attribute has zero native base");
            }
        }
        for(var type:List.of(DataComponents.ENCHANTMENTS,DataComponents.STORED_ENCHANTMENTS))for(var entry:stack.getOrDefault(type,ItemEnchantments.EMPTY).entrySet()) {
            var id=entry.getKey().unwrapKey().orElseThrow().identifier();
            if(id.getNamespace().equals(Govnoshevanie2.ID)&&id.getPath().contains("/enchantment/"))
                require(type==DataComponents.STORED_ENCHANTMENTS&&stack.is(Items.ENCHANTED_BOOK)||entry.getKey().value().isSupportedItem(stack),"generated enchantment unsupported by carrier");
        }
        boolean has=false;
        for(var entry:stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS,ItemAttributeModifiers.EMPTY).modifiers()) {
            if(!entry.modifier().id().getNamespace().equals(Govnoshevanie2.ID)||!entry.modifier().id().getPath().startsWith("artifact/"))continue;
            has=true;count("generated_modifiers");var modifier=entry.modifier();
            var id=BuiltInRegistries.ATTRIBUTE.getKey(entry.attribute().value());double base=NexusItemAttributeGenerator.base(entry.attribute());
            double amount=modifier.amount();require(Double.isFinite(amount)&&amount!=0,"zero/nonfinite modifier");
            double delta=modifier.operation()==AttributeModifier.Operation.ADD_VALUE?amount:base*amount;
            require(entry.attribute().value().sanitizeValue(base+delta)!=base,"modifier has no native effect");
            require(Math.abs(entry.attribute().value().sanitizeValue(base+delta)-(base+delta))<1e-8,"modifier exceeds native bounds");
            require(NexusAbilityMetrics.attribute(id,amount,modifier.operation())>0,"modifier direction is not beneficial");
            double display=Math.abs(modifier.operation()==AttributeModifier.Operation.ADD_VALUE?amount:amount*100);
            require(!ItemAttributeModifiers.ATTRIBUTE_MODIFIER_FORMAT.format(display).equals("0"),"native tooltip rounds modifier to0");
            var slot=usableSlot(stack,entry.slot());require(slot!=null,"modifier has no usable native player slot");
            hist("attribute",id.toString());hist("operation",modifier.operation().name());
            hist("attribute_display",display<1?"below1":display<10?"1to10":display<100?"10to100":"100plus");
            hist("attribute_delta",Math.abs(delta)<.01?"below.01":Math.abs(delta)<.1?".01to.1":Math.abs(delta)<1?".1to1":"1plus");
            String pair=id+"/"+modifier.operation();
            if(!equipped.contains(pair)) {equip(stack,entry,slot,base,delta);equipped.add(pair);}
        }
        count(has?"with_generated_attribute":"without_generated_attribute");
        if(dispatchChecks<32&&ability.effects().size()==1&&ability.effects().getFirst().action().kind()==Kind.HEAL
                &&ability.effects().getFirst().target().mode()==Target.SELF&&ability.conditions().flag()==Flag.ANY
                &&ability.conditions().minHealth()<.8&&ability.conditions().maxHealth()>.2
                &&!dispatchedPrograms.contains(ability)) {
            var position=ability.effects().getFirst().position();
            if((position.mode()==Position.SELF_FEET||position.mode()==Position.SELF_EYE)
                    &&actor.level().hasChunkAt(net.minecraft.core.BlockPos.containing(
                            NexusAbilityRuntime.position(position,actor,null,actor.position()))))dispatch(stack,ability);
        }
    }
    private void equip(ItemStack original,ItemAttributeModifiers.Entry entry,EquipmentSlot slot,double base,double delta) {
        var stack=new ItemStack(original.getItem());
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS,new ItemAttributeModifiers(List.of(entry)));
        double expected=entry.attribute().value().sanitizeValue(base+delta);
        double observed;
        try {
            actor.setItemSlot(slot,stack);((NexusRelicValidationEquipmentAccess)actor).gv2$updateEquipment();
            observed=actor.getAttributeValue(entry.attribute());
            require(Math.abs(observed-expected)<1e-7*Math.max(1,Math.abs(expected)),"equipped native attribute differs from modifier computation");
        } finally {
            actor.setItemSlot(slot,ItemStack.EMPTY);((NexusRelicValidationEquipmentAccess)actor).gv2$updateEquipment();
        }
        require(Math.abs(actor.getAttributeValue(entry.attribute())-base)<1e-7*Math.max(1,Math.abs(base)),"removed equipment left attribute modifier");
        var row=new JsonObject();row.addProperty("attribute",BuiltInRegistries.ATTRIBUTE.getKey(entry.attribute().value()).toString());
        row.addProperty("carrier",BuiltInRegistries.ITEM.getKey(original.getItem()).toString());row.addProperty("slot",slot.name());
        row.addProperty("operation",entry.modifier().operation().name());row.addProperty("raw_amount",entry.modifier().amount());
        row.addProperty("native_base",base);row.addProperty("native_equipped_value",observed);row.addProperty("native_removed_value",actor.getAttributeValue(entry.attribute()));
        double display=Math.abs(entry.modifier().operation()==AttributeModifier.Operation.ADD_VALUE?entry.modifier().amount():entry.modifier().amount()*100);
        row.addProperty("native_tooltip_number",ItemAttributeModifiers.ATTRIBUTE_MODIFIER_FORMAT.format(display));
        row.addProperty("tooltip_is_percent",entry.modifier().operation()!=AttributeModifier.Operation.ADD_VALUE);equipmentCases.add(row);
    }
    private void dispatch(ItemStack stack,NexusAbility ability) {
        double lower=Math.max(.1,ability.conditions().minHealth()),upper=Math.min(.9,ability.conditions().maxHealth());
        if(lower>=upper)return;
        actor.setHealth((float)(actor.getMaxHealth()*(lower+upper)/2));float before=actor.getHealth();
        for(int i=0;i<512&&actor.getHealth()==before;i++)NexusAbilityRuntime.fire(ability.trigger(),actor,null,actor.position(),stack,ability.conditions().minAmount());
        require(actor.getHealth()>before,"complete safe generated heal program never changed native health");
        dispatchedPrograms.add(ability);dispatchChecks++;
    }
    private static EquipmentSlot usableSlot(ItemStack stack,EquipmentSlotGroup group) {
        if(group.test(EquipmentSlot.MAINHAND))return EquipmentSlot.MAINHAND;
        if(group.test(EquipmentSlot.OFFHAND))return EquipmentSlot.OFFHAND;
        var equippable=stack.get(DataComponents.EQUIPPABLE);
        if(equippable!=null&&Set.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET).contains(equippable.slot())&&group.test(equippable.slot()))return equippable.slot();
        return null;
    }
    private void failure(ItemStack stack,NexusProfile profile,long seed,int table,Throwable error) {
        failureCount++;if(failures.size()>=20)return;
        var row=new JsonObject();row.addProperty("error",error.toString());row.add("profile",profile.json());row.addProperty("loot_seed",seed);row.addProperty("table",table);
        if(error instanceof NexusRelicExamplesProbe.CodecMismatch mismatch)row.add("codec_failure",mismatch.diagnostics);
        row.add("item_stack",ItemStack.CODEC.encodeStart(actor.level().registryAccess().createSerializationContext(JsonOps.INSTANCE),stack).getOrThrow());failures.add(row);
    }
    private void count(String key) {counters.merge(key,1L,Long::sum);}
    private void hist(String key,String value) {histograms.computeIfAbsent(key,unused->new TreeMap<>()).merge(value,1L,Long::sum);}
    private static void require(boolean valid,String message) {if(!valid)throw new AssertionError(message);}
}
