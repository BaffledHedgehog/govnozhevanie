package dev.govnoshevanie2;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
public interface NexusSpawnerAccess {
    void gv2$configure(ServerLevel level,BlockPos pos,Identifier type,long seed);
    void gv2$preserveSilverfish(net.minecraft.world.level.Level level,BlockPos pos);
    boolean gv2$isVanillaSilverfish();
    void gv2$setMinecart();
    boolean gv2$isMinecart();
}
