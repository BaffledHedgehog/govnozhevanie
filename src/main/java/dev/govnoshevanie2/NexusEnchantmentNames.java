package dev.govnoshevanie2;

import com.google.gson.JsonObject;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import com.google.gson.JsonArray;
import com.mojang.serialization.JsonOps;
import java.util.Set;
import java.util.SplittableRandom;

/** Localized fantasy proper names: 256 titles times 64^4*16 proper names, without numeric suffixes. */
final class NexusEnchantmentNames {
    static final long CARDINALITY=1L<<36;
    static final String NAMED="enchantment.govnoshevanie2.nexus_generated.named";
    private static final String ROOT="enchantment.govnoshevanie2.nexus_generated.";
    private NexusEnchantmentNames() {}
    static long draw(SplittableRandom random,Set<Long> used){
        if(used.size()>=CARDINALITY)throw new IllegalStateException("Enchantment name space exhausted");
        long token=random.nextLong(CARDINALITY);
        while(!used.add(token))token=(token+1)&(CARDINALITY-1);
        return token;
    }
    static JsonObject json(long token){
        if(token<0||token>=CARDINALITY)throw new IllegalArgumentException("Name token out of range");
        var syllables=new JsonArray();long name=token>>>8;
        for(int i=0;i<4;i++){
            syllables.add(NexusJson.object("translate",ROOT+"consonant."+(i==0?"capital.":"")+(name&15)));
            syllables.add(NexusJson.object("translate",ROOT+"vowel."+((name>>>4)&3)));
            name>>>=6;
        }
        syllables.add(NexusJson.object("translate",ROOT+"consonant."+(name&15)));
        return NexusJson.object("translate",NAMED,"with",NexusJson.array(
                NexusJson.object("translate",ROOT+"prefix."+(token&15)),
                NexusJson.object("translate",ROOT+"suffix."+((token>>>4)&15)),
                NexusJson.object("translate",ROOT+"proper","with",syllables)));
    }
    static Component name(long token){return ComponentSerialization.CODEC.parse(JsonOps.INSTANCE,json(token)).getOrThrow();}
}
