package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.placement.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import java.util.*;

/** Rare native End gateways. The complete footprint is inside its generating chunk. */
public final class NexusGateways {
    private static final Map<ServerLevel, LinkedHashSet<BlockPos>> REPAIRS = new IdentityHashMap<>();
    private NexusGateways(){}

    public static void initialize() {
        ServerBlockEntityEvents.BLOCK_ENTITY_LOAD.register((entity, level) -> {
            if (!(entity instanceof TheEndGatewayBlockEntity) || !NexusProfile.isNexus(level.dimension())) return;
            var pending = REPAIRS.computeIfAbsent(level, ignored -> new LinkedHashSet<>());
            pending.add(entity.getBlockPos().immutable());
        });
        ServerBlockEntityEvents.BLOCK_ENTITY_UNLOAD.register((entity, level) -> {
            if (!(entity instanceof TheEndGatewayBlockEntity)) return;
            var pending = REPAIRS.get(level);
            if (pending != null) {
                pending.remove(entity.getBlockPos());
                if (pending.isEmpty()) REPAIRS.remove(level);
            }
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> REPAIRS.remove(level));
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            var pending = REPAIRS.get(level);
            if (pending == null || pending.isEmpty()) return;
            var retry = new ArrayList<BlockPos>(8);
            var iterator = pending.iterator();
            for (int count = 0; count < 8 && iterator.hasNext(); count++) {
                var center = iterator.next(); iterator.remove();
                var chunk = level.getChunkSource().getChunkNow(center.getX() >> 4, center.getZ() >> 4);
                if (chunk != null && chunk.getBlockState(center).is(Blocks.END_GATEWAY) && !repairLoadedFrame(level, center)) retry.add(center);
            }
            pending.addAll(retry);
            if (pending.isEmpty()) REPAIRS.remove(level);
        });
    }

    /** Shared with the native feature hook; no writes or mutable generation context. */
    public static Block nativeFrameBlock(Block original, WorldGenLevel level) {
        return original == Blocks.BEDROCK && NexusProfile.isNexus(level.getLevel().dimension()) ? Content.DAY_SKY_BLOCK : original;
    }

    static boolean frameOffset(int dx, int dy, int dz) {
        return dy != 0 && (Math.abs(dy) == 2 ? dx == 0 && dz == 0 : dx == 0 || dz == 0);
    }

    /** Only the twelve canonical frame cells are considered; existing non-bedrock edits survive. */
    static boolean repairLoadedFrame(ServerLevel level, BlockPos center) {
        if (!NexusProfile.isNexus(level.dimension())) return true;
        for (int dz = -1; dz <= 1; dz += 2) for (int dx = -1; dx <= 1; dx += 2)
            if (level.getChunkSource().getChunkNow((center.getX() + dx) >> 4, (center.getZ() + dz) >> 4) == null) return false;
        if (!level.getBlockState(center).is(Blocks.END_GATEWAY)) return true;
        for (int dy = -2; dy <= 2; dy++) for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            if (!frameOffset(dx, dy, dz)) continue;
            var pos = center.offset(dx, dy, dz);
            if (level.getBlockState(pos).is(Blocks.BEDROCK)) level.setBlock(pos, Content.DAY_SKY_BLOCK.defaultBlockState(), 3);
        }
        return true;
    }
    public static void decorate(WorldGenLevel level,ChunkAccess chunk,NexusBiomeSource source) {
        var c=chunk.getPos();var placement=new RandomSpreadStructurePlacement(source.gatewaySpacing,source.gatewaySpacing/3,RandomSpreadType.LINEAR,source.gatewaySalt);
        var candidate=placement.getPotentialStructureChunk(level.getSeed(),c.x(),c.z());
        if(!candidate.equals(c))return;
        int x=c.getMinBlockX()+8,z=c.getMinBlockZ()+8;
        int y=Math.max(level.getMinY()+8,Math.min(level.getMaxY()-6,chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG,8,8)+3));
        var center=new BlockPos(x,y,z);
        for(int dy=-2;dy<=2;dy++)for(int dz=-1;dz<=1;dz++)for(int dx=-1;dx<=1;dx++){
            var pos=center.offset(dx,dy,dz);
            boolean frame=frameOffset(dx,dy,dz);
            level.setBlock(pos,frame?Content.DAY_SKY_BLOCK.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
        }
        level.setBlock(center,Blocks.END_GATEWAY.defaultBlockState(),2);
    }
}
