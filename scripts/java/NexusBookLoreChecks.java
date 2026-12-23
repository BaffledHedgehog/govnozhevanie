package dev.govnoshevanie2;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import java.util.*;

/** Book-only effect sections through actual published enchantments and Polymer's wire copy. */
final class NexusBookLoreChecks {
    private static final String HEADER=NexusEnchantmentLore.PREFIX+"book.header",LINE=NexusEnchantmentLore.PREFIX+"book.line";
    private NexusBookLoreChecks() {}
    static void run(MinecraftServer server,List<String> checks) {
        var batch=NexusRegistries.begin(server);
        var registry=batch.edit(Registries.ENCHANTMENT);
        var originals=List.of(Enchantments.SHARPNESS,Enchantments.UNBREAKING);
        var holders=new ArrayList<Holder<Enchantment>>();
        var definitions=new JsonArray();
        for(int i=0;i<2;i++) {
            var source=batch.original(Registries.ENCHANTMENT).getOrThrow(originals.get(i));
            var value=Enchantment.DIRECT_CODEC.encodeStart(batch.ops(),source.value()).getOrThrow().getAsJsonObject();
            // This isolated publication needs no exclusivity group; the edited
            // enchantment registry binds its copied tags only at batch.finish().
            value.add("exclusive_set",new JsonArray());
            value.add("description",NexusJson.object("translate","enchantment.govnoshevanie2.nexus_generated.name","with",
                    NexusJson.array(NexusJson.object("translate","enchantment.govnoshevanie2.nexus_generated.prefix."+i),
                            NexusJson.object("translate","enchantment.govnoshevanie2.nexus_generated.suffix."+(i+1)))));
            var id=Govnoshevanie2.id("nexus/book_lore_probe/enchantment/"+i);
            holders.add(registry.register(ResourceKey.create(Registries.ENCHANTMENT,id),
                    Enchantment.DIRECT_CODEC.parse(batch.ops(),value).getOrThrow(),RegistrationInfo.BUILT_IN));
            definitions.add(NexusJson.object("registry","minecraft:enchantment","id",id.toString(),"value",value));
        }
        batch.finish();NexusArtifacts.registerDefinitions(server,definitions);
        var enchants=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        enchants.set(holders.get(0),2);enchants.set(holders.get(1),3);
        var book=new ItemStack(Items.ENCHANTED_BOOK);
        book.set(DataComponents.STORED_ENCHANTMENTS,enchants.toImmutable());
        book.set(DataComponents.LORE,new ItemLore(List.of(Component.literal("kept user note"))));
        book.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",NexusAbility.Conditions.ALWAYS,List.of(
                new NexusAbility.Effect(new NexusAbility.PositionSpec(NexusAbility.Position.SELF_FEET,0,0,0,12),
                        new NexusAbility.TargetSpec(NexusAbility.Target.SELF,NexusAbility.Filter.LIVING),
                        new NexusAbility.ActionSpec(NexusAbility.Kind.HEAL,net.minecraft.resources.Identifier.withDefaultNamespace("stone"),
                                new NexusAbility.Parameters(2,100,3,1)))),20));
        NexusArtifacts.applyArtifact(book,new NexusArtifacts.Stats(1,0,0,0,3));
        var authoritative=book.copy();
        Map<PacketContext.ReadKey<?>,Object> contextValues=new IdentityHashMap<>();
        contextValues.put(PacketContext.SERVER_INSTANCE,server);
        contextValues.put(PacketContext.REGISTRY_ACCESS,server.registryAccess());
        contextValues.put(PacketContext.CONNECTION,new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND));
        PacketContext context=new PacketContext(){@SuppressWarnings("unchecked")public <T>T get(ReadKey<T> key){return (T)contextValues.get(key);}public <T>void set(Key<T> key,T value){contextValues.put(key,value);}};
        var client=PolymerItemUtils.getPolymerItemStack(book,context,server.registryAccess());
        var rows=client.get(DataComponents.LORE).lines();
        var headers=new ArrayList<Integer>();
        for(int i=0;i<rows.size();i++)if(key(rows.get(i)).equals(HEADER))headers.add(i);
        require(headers.size()==2,"book has one separate bottom section for each of two actual generated enchantments",checks);
        int first=headers.getFirst();
        require(first>2&&rows.subList(0,first).stream().anyMatch(row->NexusRelicLore.key(row).equals(NexusRelicLore.PREFIX+"trigger")),
                "book enchantment sections follow its own relic ability and quality lore",checks);
        require(rows.stream().noneMatch(row->containsKey(row,NexusEnchantmentLore.PREFIX+"stored")),"removed transfer-advice sentence is absent from books",checks);
        var expectedNames=new HashSet<Component>();
        for(var entry:book.get(DataComponents.STORED_ENCHANTMENTS).entrySet())
            expectedNames.add(NexusRelicLore.tint(entry.getKey().value().description(),0x55FFFF));
        for(int i=first;i<rows.size();i++) {
            var row=rows.get(i);String kind=key(row);
            require(kind.equals(HEADER)||kind.equals(LINE),"all rows at the book's bottom belong to its sequential explanatory sections",checks);
            if(kind.equals(HEADER)) {
                require(row.getStyle().getColor()!=null&&row.getStyle().getColor().getValue()==0x55FFFF,"book enchantment header is aqua",checks);
                var name=(Component)((TranslatableContents)row.getContents()).getArgs()[0];
                require(expectedNames.remove(name),"book header uses the real native enchantment name; its native level remains in the normal list",checks);
            } else {
                var inner=(Component)((TranslatableContents)row.getContents()).getArgs()[0];
                require(inner.getStyle().getColor()!=null&&Objects.equals(row.getStyle().getColor(),inner.getStyle().getColor()),
                        "indented book body preserves its trigger/effect/detail color",checks);
            }
        }
        require(expectedNames.isEmpty(),"both actual enchantment levels appear exactly once",checks);
        for(var language:List.of("ru_ru","en_us"))try(var input=NexusArtifacts.class.getResourceAsStream("/assets/govnoshevanie2/lang/"+language+".json")) {
            if(input==null)throw new AssertionError("missing language file "+language);
            var texts=com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            require(texts.get(LINE).getAsString().equals("  %s"),"book explanation has an explicit two-space indent in "+language,checks);
        }catch(java.io.IOException failure){throw new IllegalStateException(failure);}
        require(Objects.equals(client.get(DataComponents.STORED_ENCHANTMENTS),book.get(DataComponents.STORED_ENCHANTMENTS)),
                "native stored-enchantment tooltip list remains intact above the extra book lore",checks);
        require(ItemStack.isSameItemSameComponents(book,authoritative),"book tooltip conversion never mutates its authoritative stack",checks);
        var before=client.get(DataComponents.LORE);NexusArtifacts.refreshClientLore(book,client,server);
        require(before.equals(client.get(DataComponents.LORE)),"book bottom sections remain idempotent on repeated lore refresh",checks);
        var sword=new ItemStack(Items.DIAMOND_SWORD);sword.set(DataComponents.ENCHANTMENTS,enchants.toImmutable());
        var swordCopy=sword.copy();NexusArtifacts.refreshClientLore(sword,swordCopy,server);
        require(swordCopy.get(DataComponents.LORE).lines().stream().noneMatch(row->key(row).equals(HEADER)||key(row).equals(LINE)),
                "non-book relics do not regain duplicate enchantment-name headers",checks);
    }
    private static String key(Component row){return row.getContents() instanceof TranslatableContents text?text.getKey():"";}
    private static boolean containsKey(Component row,String key){
        if(row.getContents() instanceof TranslatableContents text){
            if(text.getKey().equals(key))return true;
            for(var arg:text.getArgs())if(arg instanceof Component child&&containsKey(child,key))return true;
        }
        return row.getSiblings().stream().anyMatch(child->containsKey(child,key));
    }
    private static void require(boolean valid,String message,List<String> checks){if(!valid)throw new AssertionError(message);checks.add(message);}
}
