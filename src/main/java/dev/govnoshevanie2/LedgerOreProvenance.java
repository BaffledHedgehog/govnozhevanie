package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import dev.govnoshevanie2.mixin.LedgerActionData;

/** Optional, persisted provenance metadata carried by Ledger's existing block action extraData. */
public final class LedgerOreProvenance {
    private static final String KEY = "gv2_ore_natural";

    private LedgerOreProvenance() {}

    public static void capture(Level level, BlockPos pos, BlockState oldState, Object action) {
        if (!(level instanceof ServerLevel serverLevel) || !OreOrigins.isOre(oldState)
                || !(action instanceof LedgerActionData data)) return;
        String current = data.govnoshevanie2$getExtraData();
        CompoundTag extra = new CompoundTag();
        if (current != null && !current.isBlank()) {
            try {
                extra = TagParser.parseCompoundFully(current);
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ignored) {
                // Leave Ledger's action untouched if its existing block-entity payload is not parseable.
                return;
            }
        }
        extra.putBoolean(KEY, OreOrigins.isNatural(serverLevel, pos, oldState));
        data.govnoshevanie2$setExtraData(extra.toString());
    }

    public static void restoreAfterRollback(MinecraftServer server, Object action, boolean succeeded) {
        if (!succeeded || !(action instanceof LedgerActionData data)) return;
        String encoded = data.govnoshevanie2$getExtraData();
        if (encoded == null || encoded.isBlank()) return;
        CompoundTag extra;
        try {
            extra = TagParser.parseCompoundFully(encoded);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ignored) {
            return;
        }
        if (!extra.contains(KEY)) return;
        Identifier dimension = data.govnoshevanie2$getWorld();
        BlockPos pos = data.govnoshevanie2$getPos();
        if (dimension == null || pos == null) return;
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, dimension);
        ServerLevel level = server.getLevel(key);
        if (level == null) return;
        boolean natural = extra.getBooleanOr(KEY, false);
        if (server.isSameThread()) {
            OreOrigins.restoreLedgerProvenance(level, pos, natural);
        } else {
            server.execute(() -> OreOrigins.restoreLedgerProvenance(level, pos, natural));
        }
    }

}
