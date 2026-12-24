package dev.govnoshevanie2;

import com.google.gson.JsonObject;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import java.util.*;
import java.io.*;
import static dev.govnoshevanie2.NexusJson.*;

/** Procedural native jigsaw rooms, fully initialized before their unique IDs are published. */
final class NexusTemplates {
    private NexusTemplates(){}
    static void generate(NexusCompiler c,NexusProfile p){
        var r=new SplittableRandom(p.seed()^0x4a49475341574cL);var palette=NexusPalette.solids();
        var elements=new com.google.gson.JsonArray();
        var rules=new com.google.gson.JsonArray();
        var scale=NexusStructureVariation.rooms(p.seed());
        boolean modern=p.generatorVersion()>=2;
        int roomCount=modern?scale.roomCount():r.nextInt(4,13);
        for(int room=0;room<roomCount;room++){
            int width=modern?scale.roomSide(r):7+r.nextInt(6)*2,depth=modern?scale.roomSide(r):7+r.nextInt(6)*2,height=modern?scale.roomHeight(r):r.nextInt(5,12);
            Block wall=palette.get(r.nextInt(palette.size())).getBlock(),floor=palette.get(r.nextInt(palette.size())).getBlock();
            rules.add(object("input_predicate",object("predicate_type","minecraft:random_block_match","block",BuiltInRegistries.BLOCK.getKey(wall).toString(),"probability",r.nextDouble(.05,.35)),
                    "location_predicate",object("predicate_type","minecraft:always_true"),"output_state",BuiltInRegistries.BLOCK.getKey(floor).toString()));
            var tag=new CompoundTag();tag.putInt("DataVersion",net.minecraft.SharedConstants.getCurrentVersion().dataVersion().version());
            tag.put("size",ints(width,height,depth));var blocks=new ListTag();var states=new ListTag();var stateIds=new LinkedHashMap<String,Integer>();
            for(int y=0;y<height;y++)for(int z=0;z<depth;z++)for(int x=0;x<width;x++){
                boolean boundary=x==0||z==0||x==width-1||z==depth-1;
                boolean doorway=y>=1&&y<=3&&((x==width/2&&(z==0||z==depth-1))||(z==depth/2&&(x==0||x==width-1)));
                Block type=y==0?floor:y==height-1||boundary&&!doorway?wall:Blocks.AIR;
                if(!boundary&&y>0&&y<height-1&&room%3==0&&(x==2||x==width-3)&&(z==2||z==depth-3))type=wall;
                put(blocks,states,stateIds,x,y,z,BuiltInRegistries.BLOCK.getKey(type).toString(),null,null);
            }
            // Native tile data is local to the template, never a worldgen-time global mutation.
            var chest=new CompoundTag();chest.putString("id","minecraft:chest");chest.putString("LootTable",p.key("loot/"+(room&7)).toString());
            replace(blocks,states,stateIds,2,1,2,"minecraft:chest",Map.of("facing","north","type","single","waterlogged","false"),chest);
            if(room%2==0){var spawner=new CompoundTag();spawner.putString("id","minecraft:mob_spawner");
                var spawnData=new CompoundTag();var entity=new CompoundTag();
                var mobs=BuiltInRegistries.ENTITY_TYPE.stream().filter(t->t.getCategory()==net.minecraft.world.entity.MobCategory.MONSTER&&t.canSummon()).toList();
                entity.putString("id",BuiltInRegistries.ENTITY_TYPE.getKey(mobs.get(r.nextInt(mobs.size()))).toString());spawnData.put("entity",entity);spawner.put("SpawnData",spawnData);spawner.putShort("Delay",(short)20);
                replace(blocks,states,stateIds,width-3,1,depth-3,"minecraft:spawner",null,spawner);
            }
            int[][] joints={{width/2,1,0},{width/2,1,depth-1},{0,1,depth/2},{width-1,1,depth/2}};
            String[] orientations={"north_up","south_up","west_up","east_up"};
            for(int joint=0;joint<joints.length;joint++){
                var data=new CompoundTag();data.putString("id","minecraft:jigsaw");data.putString("name",p.key("joint").toString());data.putString("target",p.key("joint").toString());
                data.putString("pool",p.key("pool").toString());data.putString("joint","aligned");data.putString("final_state","minecraft:air");
                replace(blocks,states,stateIds,joints[joint][0],joints[joint][1],joints[joint][2],"minecraft:jigsaw",Map.of("orientation",orientations[joint]),data);
            }
            tag.put("palette",states);tag.put("blocks",blocks);tag.put("entities",new ListTag());
            var id=p.key("room/"+room);c.template(id,tag);
            elements.add(object("weight",r.nextInt(1,6),"element",object("element_type","minecraft:single_pool_element","location",id.toString(),"processors",p.key("processors").toString(),"projection","rigid")));
        }
        c.add(Registries.PROCESSOR_LIST,StructureProcessorType.DIRECT_CODEC,p.key("processors"),object("processors",array(object("processor_type","minecraft:rule","rules",rules))));
        c.add(Registries.TEMPLATE_POOL,StructureTemplatePool.DIRECT_CODEC,p.key("pool"),object("fallback","minecraft:empty","elements",elements));
        var biomes=new com.google.gson.JsonArray();for(int i=0;i<p.biomeCount();i++)biomes.add(p.key("biome/"+i).toString());
        var j=object("type","minecraft:jigsaw","biomes",biomes,"start_pool",p.key("pool").toString(),"size",modern?scale.jigsawDepth(r):r.nextInt(3,10),
                "start_height",object("absolute",0),"project_start_to_heightmap","WORLD_SURFACE_WG","max_distance_from_center",modern?scale.maxDistance():96,
                "use_expansion_hack",false,"spawn_overrides",object(),"step","surface_structures","terrain_adaptation","beard_thin");
        c.add(Registries.STRUCTURE,net.minecraft.world.level.levelgen.structure.Structure.DIRECT_CODEC,p.key("jigsaw"),j);
        c.add(Registries.STRUCTURE_SET,net.minecraft.world.level.levelgen.structure.StructureSet.DIRECT_CODEC,p.key("set/jigsaw"),
                object("structures",array(object("structure",p.key("jigsaw").toString(),"weight",1)),"placement",object("type","minecraft:random_spread","spacing",modern?scale.spacing():r.nextInt(28,65),"separation",modern?scale.separation():10,"salt",r.nextInt(Integer.MAX_VALUE))));
    }
    private static ListTag ints(int... values){var list=new ListTag();for(int v:values)list.add(IntTag.valueOf(v));return list;}
    private static void replace(ListTag blocks,ListTag states,Map<String,Integer> ids,int x,int y,int z,String name,Map<String,String> properties,CompoundTag nbt){
        for(int i=blocks.size()-1;i>=0;i--){var b=blocks.getCompoundOrEmpty(i);var pos=b.getListOrEmpty("pos");if(pos.getIntOr(0,-1)==x&&pos.getIntOr(1,-1)==y&&pos.getIntOr(2,-1)==z)blocks.remove(i);}
        put(blocks,states,ids,x,y,z,name,properties,nbt);
    }
    private static void put(ListTag blocks,ListTag states,Map<String,Integer> ids,int x,int y,int z,String name,Map<String,String> properties,CompoundTag nbt){
        String key=name+String.valueOf(properties);int id=ids.computeIfAbsent(key,k->{var s=new CompoundTag();s.putString("id",name);
            if(properties!=null){var ps=new CompoundTag();properties.forEach(ps::putString);s.put("properties",ps);}states.add(s);return states.size()-1;});
        var block=new CompoundTag();block.put("pos",ints(x,y,z));block.putInt("state",id);if(nbt!=null)block.put("nbt",nbt);blocks.add(block);
    }
    static String encode(CompoundTag tag){try{var bytes=new ByteArrayOutputStream();NbtIo.writeCompressed(tag,bytes);return Base64.getEncoder().encodeToString(bytes.toByteArray());}catch(IOException e){throw new IllegalStateException(e);}}
    record Decoded(CompoundTag tag,long accountedBytes) {}
    static CompoundTag decode(String text){return decodeMeasured(text,8_000_000L).tag();}
    static Decoded decodeMeasured(String text,long budget){try{
        var accounter=NbtAccounter.create(budget);
        var tag=NbtIo.readCompressed(new ByteArrayInputStream(Base64.getDecoder().decode(text)),accounter);
        return new Decoded(tag,accounter.getUsage());
    }catch(IOException e){throw new IllegalStateException(e);}}
    static void publish(MinecraftServer server,Identifier id,CompoundTag tag){
        // Earlier Java-generated rooms used the retired block-state field names.
        // Adapt the loaded copy; keep persisted compressed bytes unchanged.
        tag=tag.copy();
        if(tag.contains("palettes"))for(var palette:tag.getListOrEmpty("palettes"))currentPalette((ListTag)palette);
        else currentPalette(tag.getListOrEmpty("palette"));
        var template=new StructureTemplate();template.load(server.registryAccess().lookupOrThrow(Registries.BLOCK),tag);
        ((dev.govnoshevanie2.mixin.NexusTemplateAccess)server.getStructureTemplateManager()).nexus$repository().put(id,Optional.of(template));
    }
    private static void currentPalette(ListTag palette){for(var value:palette){var state=(CompoundTag)value;
        if(state.contains("Name")&&!state.contains("id"))state.put("id",state.remove("Name"));
        if(state.contains("Properties")&&!state.contains("properties"))state.put("properties",state.remove("Properties"));
    }}
}
