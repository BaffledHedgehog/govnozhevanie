package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.LootItemFunction;

/** Samples on every native loot roll, rather than imposing a finite per-world quality pool. */
public record NexusArtifactLootFunction(double baseUtility) implements LootItemFunction {
    public static final MapCodec<NexusArtifactLootFunction> CODEC=RecordCodecBuilder.mapCodec(i->i.group(
            Codec.doubleRange(0,Double.MAX_VALUE).optionalFieldOf("base_utility",0.0)
                    .forGetter(NexusArtifactLootFunction::baseUtility)).apply(i,NexusArtifactLootFunction::new));
    @Override public MapCodec<NexusArtifactLootFunction> codec(){return CODEC;}
    @Override public ItemStack apply(ItemStack stack,LootContext context){
        var profile=NexusWorlds.profile(context.getLevel());
        int depth=profile==null?1:profile.qualityDepth();
        double quality=NexusArtifactQuality.sample(context.getRandom()::nextDouble,depth);
        return NexusStructureAbilities.in(context.getLevel(),()->NexusArtifacts.rollLoot(stack,context.getLevel().getServer(),depth,context.getRandom().nextDouble(),baseUtility,quality));
    }
}
