package dev.govnoshevanie2.mixin.async;

import dev.govnoshevanie2.async.core.LocateExecutor;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.locks.ReentrantLock;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureCheck;
import net.minecraft.world.level.levelgen.structure.StructureCheckResult;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * Vanilla's structure presence cache uses plain hash maps and is only ever used from the server thread. Searches
 * on a locating thread read and update it too, so all access takes one lock. The server thread never waits for it:
 * cache updates (onStructureLoad, incrementReference) that find the lock busy are queued and applied by whoever
 * takes the lock next. Delaying them is safe because they only fill a cache.
 */
@Mixin(StructureCheck.class)
public abstract class StructureCheckMixin {
	@Unique private final ReentrantLock gv2async$lock = new ReentrantLock();
	@Unique private final Queue<Runnable> gv2async$deferred = new ConcurrentLinkedQueue<>();

	@Unique
	private void gv2async$drain() {
		if (gv2async$lock.getHoldCount() > 1) return; // already draining further up the stack
		Runnable r;
		while ((r = gv2async$deferred.poll()) != null) r.run();
	}

	@WrapMethod(method = "checkStart")
	private StructureCheckResult gv2async$lockCheck(ChunkPos pos, Structure structure, StructurePlacement placement, boolean skipKnown, Operation<StructureCheckResult> original) {
		LocateExecutor.remainingSearchNanos();
		if (LocateExecutor.onLocatorThread()) {
			try {
				if (!gv2async$lock.tryLock(LocateExecutor.remainingSearchNanos(), java.util.concurrent.TimeUnit.NANOSECONDS)) {
					throw new IllegalStateException("structure cache remained busy until the search deadline");
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException("structure search cancelled while waiting for cache", e);
			}
		} else {
			gv2async$lock.lock();
		}
		try {
			gv2async$drain();
			return original.call(pos, structure, placement, skipKnown);
		} finally {
			gv2async$lock.unlock();
		}
	}

	@WrapMethod(method = "onStructureLoad")
	private void gv2async$lockLoad(ChunkPos pos, Map<Structure, StructureStart> starts, Operation<Void> original) {
		if (gv2async$lock.tryLock()) {
			try {
				gv2async$drain();
				original.call(pos, starts);
			} finally {
				gv2async$lock.unlock();
			}
		} else {
			gv2async$deferred.add(() -> original.call(pos, starts));
		}
	}

	@WrapMethod(method = "incrementReference")
	private void gv2async$lockReference(ChunkPos pos, Structure structure, Operation<Void> original) {
		if (gv2async$lock.tryLock()) {
			try {
				gv2async$drain();
				original.call(pos, structure);
			} finally {
				gv2async$lock.unlock();
			}
		} else {
			gv2async$deferred.add(() -> original.call(pos, structure));
		}
	}
}
