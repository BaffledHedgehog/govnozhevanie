package dev.govnoshevanie2;

import com.google.gson.*;
import net.minecraft.core.registries.*;
import net.minecraft.world.level.levelgen.carver.WorldCarver;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.entity.*;
import java.util.*;
import static dev.govnoshevanie2.NexusJson.*;

/** Independent named random streams keep ecology/loot additions from moving terrain. */
final class NexusDomains {
    final NexusCompiler c;final NexusProfile p;final List<String> carvers=new ArrayList<>();
    final List<String> enchantments=new ArrayList<>();
    NexusDomains(NexusCompiler c,NexusProfile p){this.c=c;this.p=p;}
    SplittableRandom random(long salt){return new SplittableRandom(p.seed()^salt);}
    void compile(){
        var r=random(0x434152564552L);var source=c.vanilla(Registries.CARVER);
        for(int i=0;i<r.nextInt(2,7);i++){
            var j=encode(WorldCarver.DIRECT_CODEC,source.get(r.nextInt(source.size())).value(),c.access()).getAsJsonObject();
            j.addProperty("probability",r.nextDouble(.03,.4));
            j.add("y",object("type","minecraft:uniform","min_inclusive",object("above_bottom",8),"max_inclusive",object("below_top",8)));
            for(String key:List.of("horizontal_radius_multiplier","vertical_radius_multiplier","room_vertical_radius_multiplier"))
                if(j.has(key))j.add(key,object("type","minecraft:uniform","min_inclusive",.3,"max_exclusive",r.nextDouble(1.5,4)));
            var id=p.key("carver/"+i);c.add(Registries.CARVER,WorldCarver.DIRECT_CODEC,id,j);carvers.add(id.toString());
        }
        enchants();c.sealEnchantments();NexusEnchantmentGenerator.providers(c,p,enchantments);NexusRewardDefinitions.generate(c,p);loot();
    }
    void enchants(){NexusEnchantmentGenerator.generate(c,p,enchantments);}
    void loot(){
        var r=random(0x4c4f4f545441424cL);
        var items=BuiltInRegistries.ITEM.stream().filter(item->!item.getDefaultInstance().isEmpty()&&BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("minecraft")).toList();
        var vanilla=c.vanilla(Registries.LOOT_TABLE);
        var chests=vanilla.stream().filter(h->h.key().identifier().getPath().startsWith("chests/")).toList();
        for(int i=0;i<8;i++){
            var entries=new JsonArray();int n=r.nextInt(8,25);
            for(int e=0;e<n;e++){
                var item=items.get(r.nextInt(items.size()));var entry=object("type","minecraft:item","name",BuiltInRegistries.ITEM.getKey(item).toString(),"weight",r.nextInt(1,21));
                var modifiers=new JsonArray();modifiers.add(object("type","minecraft:set_count","count",object("type","minecraft:uniform","min",1,"max",Math.min(item.getDefaultInstance().getMaxStackSize(),r.nextInt(1,17)))));
                if(r.nextDouble()<.35){
                    var values=object();String enchantment=enchantments.get(r.nextInt(enchantments.size()));
                    var nativeEnchantment=c.access().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(net.minecraft.resources.ResourceKey.create(Registries.ENCHANTMENT,net.minecraft.resources.Identifier.parse(enchantment))).value();
                    var supported=nativeEnchantment.getSupportedItems().stream().filter(h->!h.value().getDefaultInstance().isEmpty()).toList();
                    if(r.nextDouble()<.25||supported.isEmpty())entry.addProperty("name","minecraft:enchanted_book");
                    else entry.addProperty("name",BuiltInRegistries.ITEM.getKey(supported.get(r.nextInt(supported.size())).value()).toString());
                    values.addProperty(enchantment,1);modifiers.add(object("type","minecraft:set_enchantments","enchantments",values));
                }
                entry.add("modifier",object("type","minecraft:sequence","functions",modifiers));entries.add(entry);
            }
            // Preserve full native loot functions/components as well as procedural items.
            // Separate context-compatible prototypes retain entity predicates and chest rules.
            var pool=object("rolls",object("type","minecraft:uniform","min",2,"max",r.nextInt(4,13)),"entries",entries);
            var j=encode(LootTable.DIRECT_CODEC,chests.get(r.nextInt(chests.size())).value(),c.access()).getAsJsonObject();
            if(!j.has("pools"))j.add("pools",new JsonArray());j.getAsJsonArray("pools").add(pool);
            j.remove("random_sequence");
            NexusRewardDefinitions.decorateChest(p,j,c.definitionView());
            c.add(Registries.LOOT_TABLE,LootTable.DIRECT_CODEC,p.key("loot/"+i),j);
            // Replace broad legacy entity pools with a shared safe table; saved old worlds can
            // use the same generator to repair these definitions without touching other data.
            c.add(Registries.LOOT_TABLE,LootTable.DIRECT_CODEC,p.key("loot/entity/"+i),
                    NexusSpecialMobs.lootTable(p,i,enchantments,c.definitionView()));
        }
    }
    JsonArray carvers(int biome){
        var r=random(0x42494f43415256L+biome);var a=new JsonArray();for(var id:carvers)if(r.nextBoolean())a.add(id);return a;
    }
    void ecology(JsonObject attrs,int biome){
        var r=random(0x42494f4d4f4253L+biome);var groups=object();
        for(var category:MobCategory.values()){
            if(category==MobCategory.MISC)continue;
            var types=BuiltInRegistries.ENTITY_TYPE.stream().filter(t->t.getCategory()==category&&t.canSummon()&&BuiltInRegistries.ENTITY_TYPE.getKey(t).getNamespace().equals("minecraft")).toList();
            if(types.isEmpty()||r.nextDouble()<.15)continue;
            var species=new JsonArray();for(int n=0;n<r.nextInt(1,Math.min(7,types.size()+1));n++){
                var type=types.get(r.nextInt(types.size()));species.add(object("type",BuiltInRegistries.ENTITY_TYPE.getKey(type).toString(),"weight",r.nextInt(1,101),"count",r.nextInt(1,5)));
            }
            groups.add(category.getName(),species);
        }
        attrs.add("minecraft:gameplay/natural_mob_spawns",object("modifier","override","argument",object("spawn_costs",object(),"spawns_by_category",groups)));
    }
}
