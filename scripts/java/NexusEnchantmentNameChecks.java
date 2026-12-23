package dev.govnoshevanie2;

import java.util.*;
import java.util.function.BiFunction;
import net.minecraft.network.chat.Component;

/** Native component/locale checks for the large, deterministic readable name grammar. */
final class NexusEnchantmentNameChecks {
    static void run(List<String> checks,Map<String,String> english,Map<String,String> russian,BiFunction<Component,Map<String,String>,String> render){
        require(NexusEnchantmentNames.CARDINALITY==68_719_476_736L,"name space too small");
        for(var language:List.of(english,russian)){
            var consonants=new HashSet<String>();var vowels=new HashSet<String>();
            var prefixes=new HashSet<String>();var suffixes=new HashSet<String>();
            for(int i=0;i<16;i++)consonants.add(language.get("enchantment.govnoshevanie2.nexus_generated.consonant."+i));
            for(int i=0;i<16;i++){prefixes.add(language.get("enchantment.govnoshevanie2.nexus_generated.prefix."+i));suffixes.add(language.get("enchantment.govnoshevanie2.nexus_generated.suffix."+i));}
            for(int i=0;i<4;i++)vowels.add(language.get("enchantment.govnoshevanie2.nexus_generated.vowel."+i));
            require(consonants.size()==16&&vowels.size()==4&&!consonants.contains(null)&&!vowels.contains(null),"localized alphabet loses name cardinality");
            require(prefixes.size()==16&&suffixes.size()==16&&!prefixes.contains(null)&&!suffixes.contains(null),"localized titles lose name cardinality");
        }
        var a=new SplittableRandom(0x4e414d4553504143L);var b=new SplittableRandom(0x4e414d4553504143L);
        var first=new HashSet<Long>();var second=new HashSet<Long>();var renderedRu=new HashSet<String>();var renderedEn=new HashSet<String>();
        for(int i=0;i<50000;i++){
            long token=NexusEnchantmentNames.draw(a,first);require(token==NexusEnchantmentNames.draw(b,second),"names are not seed-stable");
            if(i<4096){
                var name=NexusEnchantmentNames.name(token);
                String ru=render.apply(name,russian),en=render.apply(name,english);
                require(renderedRu.add(ru)&&renderedEn.add(en),"different name tokens collide after localization");
                require(ru.length()<60&&en.length()<60&&!ru.matches(".*[0-9].*")&&!en.matches(".*[0-9].*"),"name is long or uses a numeric suffix");
                require(!ru.contains("%")&&!en.contains("%"),"name format placeholders leaked");
            }
        }
        require(first.size()==50000,"catalogue names repeat");
        var tiny=new HashSet<Long>();var constant=new SplittableRandom(1);
        long one=NexusEnchantmentNames.draw(constant,tiny);constant=new SplittableRandom(1);
        require(NexusEnchantmentNames.draw(constant,tiny)!=one,"same random token must resolve without a duplicate");
        checks.add("readable enchantment names: 2^36 grammatical variants, 50000 deterministic unique draws, 4096 unique native localized RU/EN components below60 characters");
    }
    private static void require(boolean good,String message){if(!good)throw new AssertionError(message);}
}
