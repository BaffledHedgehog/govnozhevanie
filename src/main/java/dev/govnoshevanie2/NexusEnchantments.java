package dev.govnoshevanie2;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.core.Holder;
import net.minecraft.world.item.enchantment.Enchantment;

/** Preserve existing item entries when a registry publication replaces references, but retains keys. */
public final class NexusEnchantments {
    private NexusEnchantments(){}
    public static Holder<Enchantment> canonical(Object2IntMap<Holder<Enchantment>> entries,Holder<Enchantment> requested){
        if(entries.isEmpty()||entries.containsKey(requested))return requested;
        var key=requested.unwrapKey();if(key.isEmpty())return requested;
        for(var holder:entries.keySet())if(holder.is(key.get()))return holder;
        return requested;
    }
}
