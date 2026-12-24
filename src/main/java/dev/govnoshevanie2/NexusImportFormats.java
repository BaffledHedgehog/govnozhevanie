package dev.govnoshevanie2;

import com.google.gson.*;
import static dev.govnoshevanie2.NexusJson.*;

/** Explicit pre-26.3 schema adapters; unsupported types still fail the native codec. */
final class NexusImportFormats {
    private NexusImportFormats() {}
    static void requireAdditivePlaced(JsonElement placed) {
        JsonElement feature=placed.isJsonObject()?placed.getAsJsonObject().get("feature"):placed;
        if(feature==null||!feature.isJsonObject())return;
        var object=feature.getAsJsonObject();
        String type=object.has("type")&&object.get("type").isJsonPrimitive()?object.get("type").getAsString():"";
        if(type.equals("minecraft:no_op")||type.equals("no_op")||type.equals("minecraft:noop")||type.equals("noop")
                ||(type.equals("minecraft:overlay")&&object.has("features")&&object.get("features").isJsonArray()&&object.getAsJsonArray("features").isEmpty()))
            throw new IllegalArgumentException("No-op feature does not add Nexus content");
    }
    static JsonElement forWorld(JsonElement source,NexusProfile profile) {
        JsonElement result=normalize(source);
        rebaseHeightRanges(result,profile.minY(),profile.height());
        return result;
    }
    static JsonElement absoluteHeightForWorld(JsonElement source,NexusProfile profile) {
        JsonElement result=source.deepCopy();rebaseAbsolute(result,profile.minY(),profile.height());return result;
    }
    private static void rebaseHeightRanges(JsonElement element,int minimum,int height) {
        if(element.isJsonArray()){for(var child:element.getAsJsonArray())rebaseHeightRanges(child,minimum,height);return;}
        if(!element.isJsonObject())return;
        var object=element.getAsJsonObject();
        if(object.has("type")&&object.get("type").isJsonPrimitive()&&object.get("type").getAsString().equals("minecraft:height_range")&&object.has("height"))
            rebaseAbsolute(object.get("height"),minimum,height);
        for(var entry:object.entrySet())rebaseHeightRanges(entry.getValue(),minimum,height);
    }
    private static void rebaseAbsolute(JsonElement element,int minimum,int height) {
        if(element.isJsonArray()){for(var child:element.getAsJsonArray())rebaseAbsolute(child,minimum,height);return;}
        if(!element.isJsonObject())return;
        var object=element.getAsJsonObject();
        if(object.has("absolute")) {
            double relative=(object.get("absolute").getAsDouble()+64)/384;
            long y=Math.round(minimum+relative*height);
            object.addProperty("absolute",Math.max(minimum,Math.min((long)minimum+height-1,y)));
        }
        for(var entry:object.entrySet())if(!entry.getKey().equals("absolute"))rebaseAbsolute(entry.getValue(),minimum,height);
    }
    static JsonElement normalize(JsonElement source) {
        if(source.isJsonArray()) {
            var result=new JsonArray();for(var child:source.getAsJsonArray())result.add(normalize(child));return result;
        }
        if(!source.isJsonObject())return source.deepCopy();
        var old=source.getAsJsonObject();var result=new JsonObject();
        for(var entry:old.entrySet())result.add(entry.getKey(),normalize(entry.getValue()));
        if(result.has("Name")&&result.get("Name").isJsonPrimitive()) {
            result.add("id",result.remove("Name"));if(result.has("Properties"))result.add("properties",result.remove("Properties"));
        }
        String type=result.has("type")&&result.get("type").isJsonPrimitive()?result.get("type").getAsString():"";
        if(result.has("config")&&result.get("config").isJsonObject()) {
            var config=result.remove("config").getAsJsonObject();for(var entry:config.entrySet())result.add(entry.getKey(),entry.getValue());
        }
        switch(type) {
            case "minecraft:simple_state_provider" -> {return result.get("state");}
            case "minecraft:weighted_state_provider" -> result.addProperty("type","minecraft:weighted");
            case "minecraft:rule_based_state_provider" -> result.addProperty("type","minecraft:rule_based");
            case "minecraft:randomized_int_state_provider" -> result.addProperty("type","minecraft:randomized_int");
            case "minecraft:rotated_block_provider" -> result.addProperty("type","minecraft:rotated");
            case "minecraft:noise_provider" -> result.addProperty("type","minecraft:noise");
            case "minecraft:noise_threshold_provider" -> result.addProperty("type","minecraft:noise_threshold");
            case "minecraft:dual_noise_provider" -> result.addProperty("type","minecraft:dual_noise");
            case "minecraft:tree" -> {
                if(result.has("dirt_provider")&&!result.has("below_trunk_provider"))result.add("below_trunk_provider",result.remove("dirt_provider"));
            }
            case "minecraft:random_offset" -> {
                result.addProperty("type","minecraft:offset");
                if(result.has("xz_spread")){var spread=result.remove("xz_spread");result.add("x",spread);result.add("z",spread.deepCopy());}
                if(result.has("y_spread"))result.add("y",result.remove("y_spread"));
            }
            case "minecraft:forest_rock" -> {
                result.addProperty("type","minecraft:block_blob");
                result.add("can_place_on",object("type","minecraft:matching_block_tag","tag","minecraft:forest_rock_can_place_on"));
            }
            case "minecraft:random_patch","minecraft:flower","minecraft:no_bonemeal_flower" -> {
                if(!result.has("feature"))throw new IllegalArgumentException("Legacy patch has no placed feature");
                JsonElement child=result.get("feature");
                var placed=child.isJsonObject()&&child.getAsJsonObject().has("feature")?child.getAsJsonObject().deepCopy():object("feature",child,"placement",array());
                var placement=placed.has("placement")?placed.getAsJsonArray("placement"):new JsonArray();
                int tries=result.has("tries")?result.get("tries").getAsInt():128;
                int xz=result.has("xz_spread")?result.get("xz_spread").getAsInt():7;
                int y=result.has("y_spread")?result.get("y_spread").getAsInt():3;
                if(tries<1||tries>256||xz<0||xz>16||y<0||y>16)throw new IllegalArgumentException("Legacy patch exceeds local placement budget");
                // Native 26.3 composition replaces the retired patch feature type.
                // Uniform offsets retain the source footprint and attempts; no proxy geometry.
                var prefix=array(object("type","minecraft:count","count",tries),object("type","minecraft:offset",
                        "x",uniform(xz),"z",uniform(xz),"y",uniform(y)));
                for(var modifier:placement)prefix.add(modifier);placed.add("placement",prefix);
                return object("type","minecraft:overlay","features",array(placed));
            }
        }
        // Old IntProvider wrappers used {type,value:{min_inclusive,max_inclusive}}.
        if(result.has("value")&&result.get("value").isJsonObject()&&type.startsWith("minecraft:")) {
            var value=result.getAsJsonObject("value");
            if(value.has("min_inclusive")&&value.has("max_inclusive")) {
                result.remove("value");for(var entry:value.entrySet())result.add(entry.getKey(),entry.getValue());
            }
        }
        return result;
    }
    private static JsonElement uniform(int spread) {return spread==0?value(0):object("type","minecraft:uniform","min_inclusive",-spread,"max_inclusive",spread);}
}
