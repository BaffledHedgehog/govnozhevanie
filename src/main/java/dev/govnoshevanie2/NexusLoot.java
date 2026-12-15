package dev.govnoshevanie2;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.loot.LootTable;
/** Generated tables are selected by dimension and object position, without world scans. */
public final class NexusLoot {
    private NexusLoot(){}
    public static ResourceKey<LootTable> table(ServerLevel level,BlockPos pos,boolean entity){
        var profile=NexusWorlds.profile(level);if(profile==null)return null;
        long n=pos.asLong()^profile.seed();n=(n^(n>>>30))*0xbf58476d1ce4e5b9L;n=(n^(n>>>27))*0x94d049bb133111ebL;n^=n>>>31;
        return ResourceKey.create(Registries.LOOT_TABLE,profile.key("loot/"+(entity?"entity/":"")+(n&7)));
    }
}
