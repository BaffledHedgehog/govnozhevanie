package dev.govnoshevanie2;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
public interface NexusSpawnerAccess {
    void gv2$configure(ServerLevel level,BlockPos pos,Identifier type,long seed);
}
