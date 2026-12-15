package dev.govnoshevanie2.mixin;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
@Mixin(StructurePiece.class)
public interface NexusPieceAccess {@Invoker("getWorldPos") BlockPos.MutableBlockPos nexus$pos(int x,int y,int z);}
