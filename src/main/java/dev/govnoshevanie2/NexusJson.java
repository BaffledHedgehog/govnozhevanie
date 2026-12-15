package dev.govnoshevanie2;

import com.google.gson.*;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.RegistryOps;
import java.util.SplittableRandom;

/** Native codec values, never emitted as a datapack or interpreted as command functions. */
final class NexusJson {
    private NexusJson() {}
    static JsonObject object(Object... fields) {
        var result=new JsonObject();for(int i=0;i<fields.length;i+=2)result.add((String)fields[i],value(fields[i+1]));return result;
    }
    static JsonArray array(Object... values) {var a=new JsonArray();for(var v:values)a.add(value(v));return a;}
    static JsonElement value(Object v) {
        return v instanceof JsonElement j?j:v instanceof Number n?new JsonPrimitive(n):v instanceof Boolean b?new JsonPrimitive(b):new JsonPrimitive(String.valueOf(v));
    }
    static <T> JsonElement encode(Codec<T> codec, T value, RegistryAccess access) {
        return codec.encodeStart(RegistryOps.create(JsonOps.INSTANCE,access),value).getOrThrow();
    }
    static <T> T decode(Codec<T> codec,JsonElement json,RegistryAccess access) {
        return codec.parse(RegistryOps.create(JsonOps.INSTANCE,access),json).getOrThrow();
    }
    static double log(SplittableRandom r,double low,double high) {return Math.exp(r.nextDouble(Math.log(low),Math.log(high)));}
    static String color(SplittableRandom r) {return String.format("#%06x",r.nextInt(0x1000000));}
    static int heavy(SplittableRandom r,int min,int scale,int cap) {
        return Math.min(cap,min+(int)(-Math.log(Math.max(1e-12,r.nextDouble()))*scale));
    }
}
