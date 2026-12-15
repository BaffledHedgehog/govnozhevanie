package dev.govnoshevanie2;

import com.google.gson.*;
import net.minecraft.core.registries.*;
import net.minecraft.world.level.levelgen.carver.WorldCarver;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.item.enchantment.Enchantment;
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
        enchants();c.sealEnchantments();loot();
    }
    void enchants(){
        var r=random(0x454e4348414e54L);var source=c.vanilla(Registries.ENCHANTMENT);
        int count=heavy(r,5,5,35);
        for(int i=0;i<count;i++){
            var original=source.get(r.nextInt(source.size()));
            var j=encode(Enchantment.DIRECT_CODEC,original.value(),c.access()).getAsJsonObject();
            var title=j.get("description").deepCopy();
            j.add("description",object("translate","enchantment.govnoshevanie2.nexus","with",array(i+1,title)));
            j.addProperty("max_level",r.nextInt(1,11));j.addProperty("weight",r.nextInt(1,11));
            // Generated variants can coexist with the original while retaining native equipment slots/effects.
            j.remove("exclusive_set");
            if(r.nextBoolean()){
                var operations=new JsonArray();String[] programs={"blink","vortex","shove","heal","poison","slow","weakness","flash","glow","self_buff","totem","fire","extinguish","lightning","fangs","xp","harvest","webbreak","thaw","frostpath","echo","rain","dome","aura","rings","crosses","stars","downspiral","shards","firework","cloud"};
                for(int op=0;op<r.nextInt(1,4);op++)operations.add(object("kind",programs[r.nextInt(programs.length)],"power",r.nextDouble(1,12),"duration",r.nextInt(20,201)));
                var effects=j.has("effects")?j.getAsJsonObject("effects"):object();var attacks=effects.has("minecraft:post_attack")?effects.getAsJsonArray("minecraft:post_attack"):new JsonArray();
                var program=p.key("program/"+i);c.program(program,object("chance",.25,"operations",operations));
                attacks.add(object("enchanted","attacker","affected","victim","effect",object("type","minecraft:run_function","function",program.toString())));
                effects.add("minecraft:post_attack",attacks);
                j.add("effects",effects);
            }
            var id=p.key("enchantment/"+i);c.enchantment(id,j,original.key().identifier());enchantments.add(id.toString());
        }
    }
    void loot(){
        var r=random(0x4c4f4f545441424cL);
        var items=BuiltInRegistries.ITEM.stream().filter(item->!item.getDefaultInstance().isEmpty()&&BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("minecraft")).toList();
        var vanilla=c.vanilla(Registries.LOOT_TABLE);
        var chests=vanilla.stream().filter(h->h.key().identifier().getPath().startsWith("chests/")).toList();
        var entities=vanilla.stream().filter(h->h.key().identifier().getPath().startsWith("entities/")).toList();
        for(int i=0;i<8;i++){
            var entries=new JsonArray();int n=r.nextInt(8,25);
            for(int e=0;e<n;e++){
                var item=items.get(r.nextInt(items.size()));var entry=object("type","minecraft:item","name",BuiltInRegistries.ITEM.getKey(item).toString(),"weight",r.nextInt(1,21));
                var modifiers=new JsonArray();modifiers.add(object("type","minecraft:set_count","count",object("type","minecraft:uniform","min",1,"max",Math.min(item.getDefaultInstance().getMaxStackSize(),r.nextInt(1,17)))));
                if(r.nextDouble()<.35){var values=object();values.addProperty(enchantments.get(r.nextInt(enchantments.size())),r.nextInt(1,11));modifiers.add(object("type","minecraft:set_enchantments","enchantments",values));}
                entry.add("modifier",object("type","minecraft:sequence","functions",modifiers));entries.add(entry);
            }
            // Preserve full native loot functions/components as well as procedural items.
            // Separate context-compatible prototypes retain entity predicates and chest rules.
            var pool=object("rolls",object("type","minecraft:uniform","min",2,"max",r.nextInt(4,13)),"entries",entries);
            var j=encode(LootTable.DIRECT_CODEC,chests.get(r.nextInt(chests.size())).value(),c.access()).getAsJsonObject();
            if(!j.has("pools"))j.add("pools",new JsonArray());j.getAsJsonArray("pools").add(pool);
            j.remove("random_sequence");
            c.add(Registries.LOOT_TABLE,LootTable.DIRECT_CODEC,p.key("loot/"+i),j);
            var mob=encode(LootTable.DIRECT_CODEC,entities.get(r.nextInt(entities.size())).value(),c.access()).getAsJsonObject();
            if(!mob.has("pools"))mob.add("pools",new JsonArray());mob.getAsJsonArray("pools").add(pool.deepCopy());mob.remove("random_sequence");
            c.add(Registries.LOOT_TABLE,LootTable.DIRECT_CODEC,p.key("loot/entity/"+i),mob);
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
