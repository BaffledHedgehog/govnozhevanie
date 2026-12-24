package dev.govnoshevanie2;

import com.google.gson.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/** Actual usable bonuses determine quality; fresh loot samples an unbounded strength budget. */
public final class NexusArtifacts {
    private static final String MARKER="gv2_nexus_artifact", ACTION="gv2_nexus_item_action";
    private static final net.minecraft.nbt.CompoundTag RELIC_PATTERN=relicPattern();
    private static net.minecraft.nbt.CompoundTag relicPattern(){var tag=new net.minecraft.nbt.CompoundTag();tag.put(MARKER,new net.minecraft.nbt.CompoundTag());return tag;}
    private static final Map<MinecraftServer,Map<Identifier,Definition>> DEFINITIONS=Collections.synchronizedMap(new IdentityHashMap<>());
    private static volatile MinecraftServer recipeServer;
    private record QualityKey(net.minecraft.world.item.Item item,net.minecraft.core.component.DataComponentPatch patch) {}
    private static final Map<MinecraftServer,Map<QualityKey,Double>> QUALITY_CACHE=new IdentityHashMap<>();
    static void invalidateQuality(MinecraftServer server){synchronized(QUALITY_CACHE){QUALITY_CACHE.remove(server);}}
    private record Replacement(String prefix,net.minecraft.world.item.Item item) {}
    private record ReplacementCandidates(int generation,List<net.minecraft.core.Holder<Enchantment>> holders) {}
    private static final Map<MinecraftServer,Map<Replacement,ReplacementCandidates>> REPLACEMENTS=new IdentityHashMap<>();
    private record Definition(JsonObject value,NexusEnchantmentEffect program,int generation) {
        double utility(int level) {
            double result=NexusEnchantmentUtility.score(value,level);
            if(program!=null)result+=NexusEnchantmentUtility.programScore(value,level,id->forProgram(program,level).usefulness());
            return finite(result);
        }
    }
    private NexusArtifacts() {}
    public record Stats(int beneficialEffects,int visualEffects,int curses,int bonusLevels,double usefulness) {
        public Stats(int benefits,int visuals,int curses,int levels){this(benefits,visuals,curses,levels,0);}
    }
    public static double quality(Stats stats){return NexusArtifactQuality.qualityFromUtility(Math.max(0,finite(stats.usefulness())-.25*Math.max(0,stats.curses())));}
    private static double finite(double n){return Double.isNaN(n)?0:Math.max(0,Math.min(Double.MAX_VALUE,n));}

    /** Gameplay value only: cosmetic operations never improve an artifact's rating. */
    public static Stats forProgram(NexusEnchantmentEffect program,int level){
        return forProgram(program,level,1);
    }
    private static Stats forProgram(NexusEnchantmentEffect program,int level,double strength){
        double utility=0;int benefits=0,visuals=0;
        for(var op:program.operations()){
            double power=Math.min(Float.MAX_VALUE,op.power()*(1+.1*Math.max(0,level-1))*strength);
            double seconds=Math.min(Integer.MAX_VALUE,op.duration()*strength)/20.0;
            double value=switch(op.kind()){
                case "heal","second_wind","lightning","thunder" -> power/4;
                case "poison","slow","weakness" -> seconds*(1+power/8)/8;
                case "fire" -> seconds/5;
                case "flash" -> seconds/2;
                case "self_buff","march","totem" -> seconds*(1+power/8)/10;
                case "shove","vortex","blink" -> power/8;
                case "xp","xp_rain" -> power/10;
                case "fangs","fang_arc","fang_wall" -> Math.min(Integer.MAX_VALUE,1d+power/3d)*.25;
                case "harvest","webbreak","thaw","frostpath","extinguish" -> .5;
                case "glow","awakening" -> seconds/40;
                default -> 0;
            };
            if(value>0){benefits++;utility+=value;}else visuals++;
        }
        return new Stats(benefits,visuals,0,Math.max(0,level),finite(utility*program.chance()));
    }
    public static void registerDefinitions(MinecraftServer server,JsonArray definitions){
        DEFINITIONS.computeIfAbsent(server,s->new java.util.concurrent.ConcurrentHashMap<>()).putAll(definitions(definitions));
        REPLACEMENTS.remove(server);
        synchronized(QUALITY_CACHE){QUALITY_CACHE.remove(server);}
    }
    private static Map<Identifier,Definition> definitions(JsonArray saved){
        var programs=new HashMap<String,NexusEnchantmentEffect>();
        for(var e:saved){var d=e.getAsJsonObject();if("govnoshevanie2:enchantment_program".equals(d.get("registry").getAsString()))programs.put(d.get("id").getAsString(),NexusPrograms.decode(d.get("value")));}
        var result=new HashMap<Identifier,Definition>();
        for(var e:saved){var d=e.getAsJsonObject();if(!"minecraft:enchantment".equals(d.get("registry").getAsString()))continue;
            var value=d.getAsJsonObject("value");var program=findProgramId(value);
            result.put(Identifier.parse(d.get("id").getAsString()),new Definition(value.deepCopy(),program==null?null:programs.get(program),d.has("artifact_generator")?d.get("artifact_generator").getAsInt():0));
        }
        return result;
    }
    public static Stats forEnchantment(JsonArray definitions,String id,int level){
        var definition=definitions(definitions).get(Identifier.parse(id));
        double utility=definition==null?0:definition.utility(level);
        return new Stats(utility>0?1:0,0,0,level,utility);
    }
    private static String findProgramId(JsonElement e){
        if(e.isJsonObject())for(var entry:e.getAsJsonObject().entrySet()){
            if(entry.getKey().equals("function")&&entry.getValue().isJsonPrimitive()){
                var id=entry.getValue().getAsString();if(id.startsWith(Govnoshevanie2.ID+":nexus/")&&id.contains("/program/"))return id;
            }
            var found=findProgramId(entry.getValue());if(found!=null)return found;
        }else if(e.isJsonArray())for(var value:e.getAsJsonArray()){var found=findProgramId(value);if(found!=null)return found;}
        return null;
    }
    public static void clear(MinecraftServer server){DEFINITIONS.remove(server);REPLACEMENTS.remove(server);}
    /** Also accepts immutable native templates; stack-limit/weight queries allocate nothing. */
    public static boolean isRelic(net.minecraft.world.item.ItemInstance stack){return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).matchedBy(RELIC_PATTERN);}
    /** Old releases permitted these piles; new equipment never merges into one. */
    public static boolean legacyOverstack(net.minecraft.world.item.ItemInstance stack){
        return stack.count()>1&&stack.count()<=64&&stack.get(DataComponents.MAX_DAMAGE)!=null&&isRelic(stack);
    }
    /** Unpack only into free main-inventory slots; leave any excess safely in its source. */
    public static void unpackLegacyPlayerStacks(ServerPlayer player,ItemStack cursor){
        if(player.isSpectator())return;
        var inventory=player.getInventory();
        for(int i=0;i<inventory.getContainerSize();i++)unpackLegacy(inventory.getItem(i),inventory);
        unpackLegacy(cursor,inventory);
    }
    private static void unpackLegacy(ItemStack source,net.minecraft.world.entity.player.Inventory inventory){
        if(!legacyOverstack(source))return;
        for(int i=0;i<net.minecraft.world.entity.player.Inventory.INVENTORY_SIZE&&source.getCount()>1;i++){
            if(!inventory.getItem(i).isEmpty())continue;
            inventory.setItem(i,source.copyWithCount(1));source.shrink(1);
        }
    }
    public static boolean isArtifact(ItemStack stack){return !stack.isEmpty()&&isRelic(stack);}
    public static void initialize(){
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTING.register(server->recipeServer=server);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(server->{
            if(recipeServer==server)recipeServer=null;
            synchronized(QUALITY_CACHE){QUALITY_CACHE.remove(server);}
        });
        eu.pb4.polymer.core.api.item.PolymerItemUtils.CONTEXT_ITEM_CHECK.register((stack,context)->isRelic(stack));
        // Native container transformation checks isServerItem recursively; it does not
        // consult CONTEXT_ITEM_CHECK for children. Mark relic templates there as well.
        eu.pb4.polymer.core.api.item.PolymerItemUtils.IS_SERVER_ITEM_EVENT.register((stack,context)->isRelic(stack));
        eu.pb4.polymer.core.api.item.PolymerItemUtils.ITEM_MODIFICATION_EVENT.register((original,client,context)->{
            if(original.is(Content.NEXUS_ARTIFACT))NexusArtifactItem.refreshClientLore(original,client);
            if(isArtifact(original)){
                refreshClientLore(original,client,context==null?null:context.get(net.fabricmc.fabric.api.networking.v1.context.PacketContext.SERVER_INSTANCE));
                if(legacyOverstack(original)){
                    // A stored old pile must remain legal to unmodified clients until
                    // free inventory slots permit unpacking. Never invent durability lore.
                    client.remove(DataComponents.MAX_DAMAGE);client.remove(DataComponents.DAMAGE);
                    client.set(DataComponents.MAX_STACK_SIZE,64);
                }else if(original.has(DataComponents.MAX_DAMAGE)){
                    client.set(DataComponents.MAX_STACK_SIZE,1);
                    client.set(DataComponents.MAX_DAMAGE,original.getMaxDamage());
                    client.set(DataComponents.DAMAGE,original.getDamageValue());
                }else{
                    client.remove(DataComponents.MAX_DAMAGE);client.remove(DataComponents.DAMAGE);
                    client.set(DataComponents.MAX_STACK_SIZE,64);
                }
            }
            return client;
        });
    }
    /** Rebuild the transmitted copy too: saved relics need no reroll or inventory mutation. */
    static void refreshClientLore(ItemStack original,ItemStack client,MinecraftServer server){
        var enchantmentComponents=original.is(Items.ENCHANTED_BOOK)
                ?List.of(DataComponents.STORED_ENCHANTMENTS,DataComponents.ENCHANTMENTS)
                :List.of(DataComponents.ENCHANTMENTS,DataComponents.STORED_ENCHANTMENTS);
        var nativeNames=new HashSet<String>();
        for(var component:enchantmentComponents){
            var enchantments=original.get(component);if(enchantments==null)continue;
            for(var entry:enchantments.entrySet())if(generated(entry.getKey().unwrapKey().map(key->key.identifier()).orElse(null))){
                nativeNames.add(entry.getKey().value().description().getString());
            }
        }
        var lines=new ArrayList<>(client.getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines());
        lines.removeIf(line->generatedClientLore(line)||cachedNativeEnchantmentName(line,nativeNames));
        var generated=new ArrayList<Component>();
        var bookSections=new ArrayList<Component>();
        var ability=NexusRelicPolicy.ownerProtection(original,original.get(Content.NEXUS_ABILITY));
        if(ability!=null)generated.addAll(NexusRelicLore.describe(original,ability));
        if(server!=null){
            var oldAction=original.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty(ACTION);
            if(!oldAction.isEmpty()){
                var id=Identifier.tryParse(oldAction.getStringOr("program",""));
                var program=id==null?null:NexusPrograms.get(server,id);
                if(program!=null){
                    generated.add(NexusRelicLore.heading(NexusRelicLore.row("legacy_trigger",Component.translatable(oldAction.getStringOr("trigger","use").equals("attack")
                            ?"item.govnoshevanie2.nexus_action.attack":"item.govnoshevanie2.nexus_action.use"))));
                    generated.addAll(NexusRelicLore.enchantmentRows(NexusEnchantmentLore.itemProgram(program,1,actionScale(original),oldAction.getStringOr("trigger","use").equals("attack")),false));
                    generated.add(NexusRelicLore.detail(NexusRelicLore.row("cooldown",NexusRelicLore.n(NexusItemActions.cooldownTicks(original,server)/20.0))));
                }
            }
            var cache=DEFINITIONS.get(server);
            var displayedEnchantments=new HashSet<EnchantmentLine>();
            for(var component:enchantmentComponents){
                var enchants=original.get(component);if(enchants==null)continue;
                for(var entry:enchants.entrySet()){
                    var holder=entry.getKey();var id=holder.unwrapKey().map(k->k.identifier()).orElse(null);
                    if(!generated(id))continue;
                    if(!displayedEnchantments.add(new EnchantmentLine(id,entry.getIntValue()))){
                        // A legacy stack can carry the same entry in both native
                        // lists. Hide only that redundant entry in the wire copy.
                        var nativeList=client.get(component);
                        if(nativeList!=null){
                            var filtered=new ItemEnchantments.Mutable(nativeList);
                            for(var nativeEntry:nativeList.entrySet())if(nativeEntry.getIntValue()==entry.getIntValue()
                                    &&nativeEntry.getKey().unwrapKey().map(key->key.identifier().equals(id)).orElse(false))
                                filtered.set(nativeEntry.getKey(),0);
                            client.set(component,filtered.toImmutable());
                        }
                        continue;
                    }
                    // Legacy/client projections may have hidden the native list in
                    // favor of our old lore header. Restore only this list's flag.
                    var display=client.get(DataComponents.TOOLTIP_DISPLAY);
                    var nativeEnchants=client.get(component);
                    if(display!=null&&display.hiddenComponents().contains(component)
                            &&nativeEnchants!=null&&!nativeEnchants.isEmpty())
                        client.set(DataComponents.TOOLTIP_DISPLAY,display.withHidden(component,false));
                    var definition=cache==null?null:cache.get(id);
                    var value=definition==null?NexusJson.encode(Enchantment.DIRECT_CODEC,holder.value(),server.registryAccess()).getAsJsonObject():definition.value();
                    if(!original.is(Items.ENCHANTED_BOOK)&&component!=DataComponents.STORED_ENCHANTMENTS&&!holder.value().isSupportedItem(original))
                        generated.add(NexusRelicLore.detail(Content.description(NexusEnchantmentLore.PREFIX+"unsupported_carrier")));
                    // The native enchantment component already renders its name and
                    // level. Lore adds only the generated effect's actual behavior.
                    var explanation=NexusRelicLore.enchantmentRows(NexusEnchantmentLore.describe(value,entry.getIntValue(),key->{var parsed=Identifier.tryParse(key);return parsed==null?null:NexusPrograms.get(server,parsed);}));
                    if(original.is(Items.ENCHANTED_BOOK)) {
                        bookSections.add(Content.description(NexusEnchantmentLore.PREFIX+"book.header",
                                NexusRelicLore.tint(holder.value().description(),0x55FFFF)));
                        for(var line:explanation)bookSections.add(Content.description(NexusEnchantmentLore.PREFIX+"book.line",line)
                                .copy().setStyle(line.getStyle().withItalic(false)));
                    } else generated.addAll(explanation);
                }
            }
        }
        generated.addAll(bookSections);
        int room=Math.max(0,253-lines.size());
        lines.addAll(generated.subList(0,Math.min(room,generated.size())));
        if(generated.size()>room)lines.add(NexusRelicLore.detail(NexusRelicLore.row("overflow",generated.size()-room)));
        if(isArtifact(original)){header(lines,effectiveQuality(original,server));goldName(client);}
        var replacement=new ItemLore(lines);
        if(!replacement.equals(client.get(DataComponents.LORE)))client.set(DataComponents.LORE,replacement);
    }
    private record EnchantmentLine(Identifier id,int level) {}
    private static boolean cachedNativeEnchantmentName(Component line,Set<String> names){
        return ownedEnchantmentLabel(line)&&containsOwnedEnchantmentName(line,names);
    }
    private static boolean containsOwnedEnchantmentName(Component line,Set<String> names){
        if(line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr
                &&java.util.Set.of("enchantment.govnoshevanie2.nexus_generated.name","enchantment.govnoshevanie2.nexus_generated.named").contains(tr.getKey())){
            // Cached native labels can retain their old level after an anvil
            // upgrade. Match the owned description, independently of that suffix.
            var name=line.copy();name.getSiblings().clear();
            return names.contains(name.getString());
        }
        return line.getSiblings().stream().anyMatch(child->containsOwnedEnchantmentName(child,names));
    }
    private static boolean ownedEnchantmentLabel(Component line){
        if(line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr){
            String key=tr.getKey();
            if(!key.startsWith("enchantment.govnoshevanie2.nexus_generated.")&&!key.startsWith("enchantment.level."))return false;
            for(var arg:tr.getArgs())if(arg instanceof Component child&&!ownedEnchantmentLabel(child))return false;
        }else{
            var content=line.copy();content.getSiblings().clear();
            if(!content.getString().isBlank())return false;
        }
        return line.getSiblings().stream().allMatch(NexusArtifacts::ownedEnchantmentLabel);
    }
    /** Polymer wraps source tooltip rows; the translation key can be in a sibling. */
    private static boolean generatedClientLore(Component line) {
        if(NexusItemAbilityGenerator.generatedLore(line))return true;
        if(line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr){
            if(tr.getKey().startsWith(NexusEnchantmentLore.PREFIX)||tr.getKey().startsWith("item.govnoshevanie2.nexus_action.")
                    ||tr.getKey().equals("item.govnoshevanie2.relic.durability"))return true;
            for(var argument:tr.getArgs())if(argument instanceof Component child&&generatedClientLore(child))return true;
        }
        return line.getSiblings().stream().anyMatch(NexusArtifacts::generatedClientLore);
    }
    public static double storedQuality(ItemStack stack){return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty(MARKER).getDoubleOr("quality",0);}
    /** Recipes have no level argument in assemble; use only the live server's own thread. */
    public static double effectiveQuality(ItemStack stack){
        var server=recipeServer;
        return effectiveQuality(stack,server!=null&&server.isSameThread()?server:null);
    }
    /** Immutable projection; bounded component snapshots invalidate automatically when bonuses change. */
    public static double effectiveQuality(ItemStack stack,MinecraftServer server){
        if(server==null)return storedQuality(stack);
        RelicBalanceMigration.repair(stack,server);
        var key=new QualityKey(stack.getItem(),stack.getComponentsPatch());
        synchronized(QUALITY_CACHE){
            var cache=QUALITY_CACHE.computeIfAbsent(server,ignored->new LinkedHashMap<QualityKey,Double>(128,.75f,true){
                @Override protected boolean removeEldestEntry(Map.Entry<QualityKey,Double> eldest){return size()>512;}
            });
            var found=cache.get(key);if(found!=null)return found;
            double quality=appraisedQuality(stack,server);cache.put(key,quality);return quality;
        }
    }
    public static double actionScale(ItemStack stack){return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty(MARKER).getDoubleOr("action_scale",1);}
    public static void refreshMarked(ItemStack stack){if(isArtifact(stack))writeQuality(stack,storedQuality(stack));}
    static MinecraftServer itemServer(){var server=recipeServer;return server!=null&&server.isSameThread()?server:null;}
    static void refreshMarked(ItemStack stack,MinecraftServer server){if(isArtifact(stack))writeQuality(stack,appraisedQuality(stack,server));}
    public static void refreshPlayerInventory(ServerPlayer player){
        if(player.isSpectator())return;
        for(int i=0;i<player.getInventory().getContainerSize();i++)refreshLegacy(player.getInventory().getItem(i),player.level().getServer());
        unpackLegacyPlayerStacks(player,ItemStack.EMPTY);
    }
    public static void refreshLegacy(ItemStack stack){refreshLegacy(stack,null);}
    public static void refreshLegacy(ItemStack stack,MinecraftServer server){
        if(stack.isEmpty())return;
        LegacyLootEnchantments.repair(stack);
        boolean generated=false;
        for(var type:List.of(DataComponents.ENCHANTMENTS,DataComponents.STORED_ENCHANTMENTS)){
            var enchants=stack.get(type);if(enchants!=null)for(var holder:enchants.keySet())if(generated(holder.unwrapKey().map(k->k.identifier()).orElse(null)))generated=true;
        }
        if(generated||isArtifact(stack)){
            var ability=stack.get(Content.NEXUS_ABILITY);var repaired=NexusRelicPolicy.ownerProtection(stack,ability);
            if(repaired!=ability)stack.set(Content.NEXUS_ABILITY,repaired);
            if(server!=null)writeQuality(stack,appraisedQuality(stack,server));
            else if(isArtifact(stack))refreshMarked(stack);
        }
    }
    static boolean generated(Identifier id){return id!=null&&id.getNamespace().equals(Govnoshevanie2.ID)&&id.getPath().startsWith("nexus/")&&id.getPath().contains("/enchantment/");}
    static double utility(ItemStack stack,MinecraftServer server,int overrideLevel){
        return utility(stack,server,overrideLevel,true);
    }
    static double nonAbilityUtility(ItemStack stack,MinecraftServer server){return utility(stack,server,0,false);}
    private record AppraisalInput(double utility,double nativeOffense) {}
    private record TransferableEffect(net.minecraft.core.Holder<Enchantment> holder,NexusEnchantmentUtility.Leveled effect) {}
    private static double transferableOffense(List<TransferableEffect> effects){
        double result=0;
        // A book offers a choice of compatible carriers, not simultaneous sword,
        // bow and crossbow bonuses. These bounded native scenarios share item tags
        // with ordinary melee weapons while retaining distinct projectile mechanics.
        for(var item:List.of(Items.BOW,Items.CROSSBOW,Items.DIAMOND_SWORD,Items.DIAMOND_AXE,Items.TRIDENT,Items.MACE)){
            var carrier=item.getDefaultInstance();var applicable=new ArrayList<NexusEnchantmentUtility.Leveled>();
            for(var effect:effects)if(effect.holder().value().isSupportedItem(carrier))applicable.add(effect.effect());
            if(applicable.isEmpty())continue;
            boolean projectile=item instanceof net.minecraft.world.item.ProjectileWeaponItem;
            result=Math.max(result,NexusEnchantmentUtility.offense(applicable,projectile?2:8,projectile,item instanceof net.minecraft.world.item.CrossbowItem));
        }
        return result;
    }
    static double appraisedQuality(ItemStack stack,MinecraftServer server){
        var input=appraisalInput(stack,server,0,false,true);
        return NexusRelicAppraisal.quality(stack,input.utility(),input.nativeOffense());
    }
    private static double utility(ItemStack stack,MinecraftServer server,int overrideLevel,boolean includeAbility){
        return appraisalInput(stack,server,overrideLevel,includeAbility,false).utility();
    }
    private static AppraisalInput appraisalInput(ItemStack stack,MinecraftServer server,int overrideLevel,boolean includeAbility,boolean practical){
        double total=0,nativeOffense=0;var cache=DEFINITIONS.computeIfAbsent(server,s->new java.util.concurrent.ConcurrentHashMap<>());
        for(var type:List.of(DataComponents.ENCHANTMENTS,DataComponents.STORED_ENCHANTMENTS)){
            if(practical&&type==DataComponents.STORED_ENCHANTMENTS&&!stack.is(Items.ENCHANTED_BOOK))continue;
            var enchants=stack.get(type);if(enchants==null)continue;
            var nativeEffects=new ArrayList<NexusEnchantmentUtility.Leveled>();
            boolean stored=type==DataComponents.STORED_ENCHANTMENTS&&stack.is(Items.ENCHANTED_BOOK);
            var transferable=practical&&stored?new ArrayList<TransferableEffect>():null;
            for(var entry:enchants.entrySet()){
                var holder=entry.getKey();var id=holder.unwrapKey().map(k->k.identifier()).orElse(null);
                if(!generated(id))continue;
                // Stored books describe transferable potential; a log with Piercing has none.
                if(!stored&&!holder.value().isSupportedItem(stack))continue;
                var definition=cache.get(id);
                if(definition==null){
                    var value=NexusJson.encode(Enchantment.DIRECT_CODEC,holder.value(),server.registryAccess()).getAsJsonObject();
                    definition=new Definition(value,null,0);cache.put(id,definition);
                }
                int level=overrideLevel>0?overrideLevel:entry.getIntValue();
                var effect=new NexusEnchantmentUtility.Leveled(definition.value(),level);nativeEffects.add(effect);
                if(transferable!=null)transferable.add(new TransferableEffect(holder,effect));
                if(definition.program()!=null){var program=definition.program();total+=NexusEnchantmentUtility.programScore(definition.value(),level,ignored->forProgram(program,level).usefulness());}
            }
            total+=NexusEnchantmentUtility.score(nativeEffects);
            // Stored books retain transferable offensive potential. Unsupported applied
            // enchantments were excluded above and cannot manufacture a quality floor.
            if(practical&&!nativeEffects.isEmpty()){
                nativeOffense=Math.max(nativeOffense,NexusEnchantmentUtility.practical(nativeEffects,key->{var id=Identifier.tryParse(key);return id==null?null:NexusPrograms.get(server,id);}));
                if(stored)nativeOffense=Math.max(nativeOffense,transferableOffense(transferable));
                else {
                    boolean projectile=stack.getItem() instanceof net.minecraft.world.item.ProjectileWeaponItem;
                    boolean crossbow=stack.getItem() instanceof net.minecraft.world.item.CrossbowItem;
                    nativeOffense=Math.max(nativeOffense,NexusEnchantmentUtility.offense(nativeEffects,projectile?2:8,projectile,crossbow));
                }
            }
        }
        var action=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty(ACTION);
        if(!action.isEmpty()){
            var program=Identifier.tryParse(action.getStringOr("program",""));
            var found=program==null?null:NexusPrograms.get(server,program);
            double base=found==null?stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty(MARKER).getDoubleOr("base_utility",0):forProgram(found,1).usefulness();
            total+=found==null?base*actionScale(stack):forProgram(found,1,actionScale(stack)).usefulness();
            if(practical&&found!=null){
                nativeOffense=Math.max(nativeOffense,NexusRelicAppraisal.programDefense(found,1,actionScale(stack),NexusItemActions.cooldownTicks(stack,server)));
            }
        }
        if(includeAbility)total+=NexusAbilityMetrics.signedUtility(stack.get(Content.NEXUS_ABILITY),stack);
        total+=NexusItemComponentGenerator.signedUtility(stack);
        return new AppraisalInput(finite(total),finite(nativeOffense));
    }
    private static ReplacementCandidates compatibleReplacements(ItemStack stack,MinecraftServer server,Identifier source){
        String path=source.getPath();int separator=path.indexOf('/',"nexus/".length());
        if(separator<0)return new ReplacementCandidates(0,List.of());
        // v4/enchantment and historical enchantment IDs share the same world namespace.
        var key=new Replacement(source.getNamespace()+":"+path.substring(0,separator+1),stack.getItem());
        return REPLACEMENTS.computeIfAbsent(server,ignored->new HashMap<>()).computeIfAbsent(key,ignored->{
            var definitions=DEFINITIONS.getOrDefault(server,Map.of());int newest=0;
            for(var entry:definitions.entrySet())if(entry.getKey().toString().startsWith(key.prefix())&&generated(entry.getKey()))newest=Math.max(newest,entry.getValue().generation());
            var result=new ArrayList<net.minecraft.core.Holder<Enchantment>>();
            var registry=server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            for(var entry:definitions.entrySet())if(entry.getKey().toString().startsWith(key.prefix())&&generated(entry.getKey())&&entry.getValue().generation()==newest)
                registry.get(entry.getKey()).ifPresent(holder->{if(stack.is(Items.ENCHANTED_BOOK)||holder.value().isSupportedItem(stack))result.add(holder);});
            result.sort(Comparator.comparing(holder->holder.unwrapKey().orElseThrow().identifier().toString()));
            return new ReplacementCandidates(newest,List.copyOf(result));
        });
    }
    private static boolean rollEnchantmentLevels(ItemStack stack,MinecraftServer server,net.minecraft.util.RandomSource random){
        boolean any=false;
        for(var type:List.of(DataComponents.ENCHANTMENTS,DataComponents.STORED_ENCHANTMENTS)){
            var enchants=stack.get(type);if(enchants==null)continue;
            var changed=new ItemEnchantments.Mutable(enchants);
            for(var holder:enchants.keySet())if(generated(holder.unwrapKey().map(k->k.identifier()).orElse(null))){
                boolean stored=type==DataComponents.STORED_ENCHANTMENTS&&stack.is(Items.ENCHANTED_BOOK);
                var id=holder.unwrapKey().orElseThrow().identifier();var catalogue=compatibleReplacements(stack,server,id);
                var definition=DEFINITIONS.getOrDefault(server,Map.of()).get(id);
                boolean obsolete=definition!=null&&definition.generation()<catalogue.generation();
                if(obsolete||!stored&&!holder.value().isSupportedItem(stack)){
                    changed.set(holder,0);
                    var candidates=catalogue.holders().stream().filter(candidate->changed.keySet().stream().allMatch(old->old.equals(candidate)||Enchantment.areCompatible(old,candidate))).toList();
                    if(!candidates.isEmpty()){var replacement=candidates.get(random.nextInt(candidates.size()));changed.set(replacement,NexusLootEnchantmentLevels.sample(random::nextDouble,replacement.value().getMaxLevel()));any=true;}
                    continue;
                }
                changed.set(holder,NexusLootEnchantmentLevels.sample(random::nextDouble,holder.value().getMaxLevel()));any=true;
            }
            stack.set(type,changed.toImmutable());
        }
        return any;
    }
    /** Fresh exhausted drops retain ordinary native contents; an empty enchanted book becomes a book. */
    private static ItemStack ordinaryCarrier(ItemStack template){
        if(!template.is(Items.ENCHANTED_BOOK))return template.getItem().getDefaultInstance();
        var authored=new ItemEnchantments.Mutable(template.getOrDefault(DataComponents.STORED_ENCHANTMENTS,ItemEnchantments.EMPTY));
        for(var holder:authored.keySet().stream().toList())if(generated(holder.unwrapKey().map(key->key.identifier()).orElse(null)))authored.set(holder,0);
        var kept=authored.toImmutable();
        if(kept.isEmpty())return Items.BOOK.getDefaultInstance();
        var result=Items.ENCHANTED_BOOK.getDefaultInstance();result.set(DataComponents.STORED_ENCHANTMENTS,kept);return result;
    }
    /** Runs after native loot enchantment/action functions, once per actual item creation. */
    static ItemStack rollLoot(ItemStack stack,MinecraftServer server,int depth,double unit,double fallbackUtility){
        if(stack.isEmpty())return stack;
        return rollLoot(stack,server,depth,unit,fallbackUtility,NexusArtifactQuality.sampleFromUnit(unit,depth));
    }
    record BudgetResult(NexusRelicAppraisal.Calibration calibration,double intrinsicFloor,double actual,boolean within) {}
    private static BudgetResult calibrateBudget(ItemStack stack,ItemStack intrinsic,MinecraftServer server,double desired){
        double intrinsicFloor=appraisedQuality(intrinsic,server),ceiling=Math.max(desired,intrinsicFloor);
        var snapshot=new NexusRelicBudget(stack,intrinsic);
        var calibration=NexusRelicAppraisal.calibrate(stack,ceiling,item->appraisedQuality(item,server),snapshot::apply);
        double actual=appraisedQuality(stack,server);
        return new BudgetResult(calibration,intrinsicFloor,actual,actual<=ceiling+1e-6*Math.max(1,ceiling));
    }
    /** Shared creation-only normalizer for ordinary generated gear; it adds no artifact marker. */
    static boolean calibrateGenerated(ItemStack stack,ItemStack originalTemplate,MinecraftServer server,double desired){
        return calibrateBudget(stack,NexusRelicBudget.intrinsic(originalTemplate),server,desired).within();
    }
    static ItemStack rollLoot(ItemStack stack,MinecraftServer server,int depth,double unit,double fallbackUtility,double desired){
        if(stack.isEmpty())return stack;
        var admission=new SplittableRandom(Double.doubleToLongBits(unit)^0x4f55544c49455231L);
        return rollLoot(stack,server,depth,unit,fallbackUtility,desired,admission::nextDouble);
    }
    /** One admission draw per original creation; the injectable draw supports native policy checks. */
    static ItemStack rollLoot(ItemStack stack,MinecraftServer server,int depth,double unit,double fallbackUtility,double desired,
            java.util.function.DoubleSupplier admission){
        if(stack.isEmpty())return stack;
        var template=stack.copyWithCount(1);
        var retries=new SplittableRandom(Double.doubleToLongBits(unit)^0x4f55544c49455232L);
        var selection=NexusRelicOutlierRules.select(new java.util.function.Supplier<ItemStack>(){
            private int attempt;
            public ItemStack get(){
                double nextUnit=attempt==0?unit:retries.nextDouble();
                double budget=attempt++==0?desired:NexusArtifactQuality.sample(retries,depth);
                return rollCandidate(template.copy(),server,depth,nextUnit,fallbackUtility,budget);
            }
        },candidate->candidate.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty(MARKER).getBooleanOr("budget_within",false),NexusArtifacts::storedQuality,admission);
        var selected=selection.ordinaryFallback()?ordinaryCarrier(template):selection.value();
        if(!selected.is(stack.getItem()))return selected.copyWithCount(1);
        // Preserve the established in-place contract as well as returning the selected stack.
        // Exhaustion gives an ordinary native carrier, never an empty loot entry or a capped relic.
        // Overlaying a patch retains obsolete explicit values and removed prototype fields.
        // Replace it exactly, including intentional removals and redundant native wire values.
        ((dev.govnoshevanie2.mixin.ItemStackComponentsAccess)(Object)stack).gv2$components()
                .restorePatch(selected.getComponentsPatch());
        stack.setCount(1);
        return stack;
    }
    private static ItemStack rollCandidate(ItemStack stack,MinecraftServer server,int depth,double unit,double fallbackUtility,double desired){
        stack.setCount(1);
        var intrinsic=NexusRelicBudget.intrinsic(stack);
        double target=NexusArtifactQuality.utilityFromQuality(desired);
        // Independent generators share the sampled strength budget. Draw topology
        // from the same per-item seed across depths, so depth improves parameters.
        var random=net.minecraft.util.RandomSource.create(Double.doubleToLongBits(unit)
                ^net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).hashCode());
        double part=NexusArtifactQuality.qualityFromUtility(target/3);
        NexusItemComponentGenerator.apply(stack,random,depth,part);
        if(!stack.has(Content.NEXUS_ABILITY))NexusItemAbilityGenerator.apply(stack,random,depth,part);
        boolean enchants=rollEnchantmentLevels(stack,server,random);
        if(!enchants){
            var action=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty(ACTION);
            if(!action.isEmpty()){
                double base=utility(stack,server,0);if(base<=0)base=fallbackUtility;
                final double scale=base>0?finite(target/base):1;
                CustomData.update(DataComponents.CUSTOM_DATA,stack,t->{var m=t.getCompoundOrEmpty(MARKER).copy();m.putDouble("action_scale",scale);m.putDouble("base_utility",Math.max(0,fallbackUtility));t.put(MARKER,m);});
            }
        }
        CustomData.update(DataComponents.CUSTOM_DATA,stack,t->{var m=t.getCompoundOrEmpty(MARKER).copy();m.putBoolean("action_cooldown_from_item",true);t.put(MARKER,m);});
        var calibrated=calibrateBudget(stack,intrinsic,server,desired);var calibration=calibrated.calibration();
        CustomData.update(DataComponents.CUSTOM_DATA,stack,t->{var m=t.getCompoundOrEmpty(MARKER).copy();
            m.putDouble("sampled_budget",desired);m.putInt("quality_depth",depth);m.putDouble("ability_power_scale",calibration.scale());
            m.putDouble("budget_scale",calibration.scale());m.putDouble("budget_intrinsic_floor",calibrated.intrinsicFloor());m.putBoolean("budget_within",calibrated.within());
            m.putDouble("appraisal_floor",calibration.floorQuality());t.put(MARKER,m);});
        writeQuality(stack,appraisedQuality(stack,server));
        RelicBalanceMigration.mark(stack);
        return stack;
    }
    public static ItemStack applyArtifact(ItemStack stack,Stats stats){if(!stack.isEmpty())writeQuality(stack,quality(stats));return stack;}
    private static void writeQuality(ItemStack stack,double quality){
        NexusItemAbilityGenerator.refreshLore(stack);
        quality=finite(quality);final double value=quality;
        CustomData.update(DataComponents.CUSTOM_DATA,stack,t->{var m=t.getCompoundOrEmpty(MARKER).copy();m.putInt("version",2);m.putDouble("quality",value);t.put(MARKER,m);});
        // Native durability requires equipment to have a singleton stack limit.
        stack.set(DataComponents.MAX_STACK_SIZE,stack.has(DataComponents.MAX_DAMAGE)?1:64);
        var lore=new ArrayList<>(stack.getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines());
        header(lore,quality);goldName(stack);
        stack.set(DataComponents.LORE,new ItemLore(lore));
    }
    static net.minecraft.ChatFormatting qualityColor(double quality){
        return quality<1?net.minecraft.ChatFormatting.GRAY:quality<2?net.minecraft.ChatFormatting.WHITE:
                quality<4?net.minecraft.ChatFormatting.GREEN:quality<8?net.minecraft.ChatFormatting.BLUE:
                quality<16?net.minecraft.ChatFormatting.DARK_PURPLE:quality<=64?net.minecraft.ChatFormatting.GOLD:net.minecraft.ChatFormatting.RED;
    }
    private static boolean qualityRow(Component line){
        if(line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr
                &&(tr.getKey().equals("item.govnoshevanie2.nexus_artifact.mark")||tr.getKey().equals("item.govnoshevanie2.nexus_artifact.quality")))return true;
        return line.getSiblings().stream().anyMatch(NexusArtifacts::qualityRow);
    }
    private static void header(List<Component> lore,double quality){
        lore.removeIf(NexusArtifacts::qualityRow);
        var displayed=BigDecimal.valueOf(quality).setScale(3,RoundingMode.HALF_UP).stripTrailingZeros();
        var number=Component.literal(displayed.toPlainString()).withStyle(qualityColor(displayed.doubleValue()));
        lore.add(0,Content.description("item.govnoshevanie2.nexus_artifact.mark").copy().withStyle(net.minecraft.ChatFormatting.GRAY));
        lore.add(1,Content.description("item.govnoshevanie2.nexus_artifact.quality",number).copy().withStyle(net.minecraft.ChatFormatting.GRAY));
    }
    private static void goldName(ItemStack stack){
        var component=stack.has(DataComponents.CUSTOM_NAME)?DataComponents.CUSTOM_NAME:DataComponents.ITEM_NAME;
        stack.set(component,NexusRelicLore.gold(stack.getHoverName()));
    }
    public static void appendLootFunctions(JsonArray functions,Stats stats){
        functions.add(NexusJson.object("type",Govnoshevanie2.id("nexus_artifact").toString(),"base_utility",Math.max(0,finite(stats.usefulness()))));
    }
    public static void migrateEnchantLoot(JsonArray saved){for(var e:saved){var d=e.getAsJsonObject();if("minecraft:loot_table".equals(d.get("registry").getAsString()))migrateEnchantLootTable(d.getAsJsonObject("value"));}}
    public static void migrateEnchantLootTable(JsonObject table,JsonArray definitions){migrateEnchantLootTable(table);}
    public static void migrateEnchantLootTable(JsonObject table){migrateEntry(table);}
    private static void migrateEntry(JsonElement element){
        if(element.isJsonArray()){for(var e:element.getAsJsonArray())migrateEntry(e);return;}
        if(!element.isJsonObject())return;
        var object=element.getAsJsonObject();
        if(object.has("functions")&&object.get("functions").isJsonArray()){
            var functions=object.getAsJsonArray("functions");boolean needs=false,has=false;
            for(var e:functions)if(e.isJsonObject()){
                var f=e.getAsJsonObject();String type=f.has("type")?f.get("type").getAsString():"";
                if(type.equals(Govnoshevanie2.id("nexus_artifact").toString()))has=true;
                if(type.equals("minecraft:set_enchantments")&&f.has("enchantments"))for(var id:f.getAsJsonObject("enchantments").keySet())if(generated(Identifier.tryParse(id)))needs=true;
                if(type.equals("minecraft:set_custom_data")&&f.has("tag")&&f.get("tag").isJsonObject()&&(f.getAsJsonObject("tag").has(MARKER)||f.getAsJsonObject("tag").has(ACTION)))needs=true;
            }
            if(needs&&!has)appendLootFunctions(functions,new Stats(0,0,0,0));
        }
        for(var entry:new ArrayList<>(object.entrySet()))migrateEntry(entry.getValue());
    }
}
