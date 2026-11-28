package dev.govnoshevanie2.mixin.async;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.async.Locating;
import dev.govnoshevanie2.async.core.LocateExecutor;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Keeps the structure-start reference count and its saved-data cache updates on the owning server thread. */
@Mixin(StructureManager.class)
public abstract class StructureManagerMixin {
	@Shadow @Final private LevelAccessor level;

	@WrapMethod(method = "addReference")
	private void gv2async$addReferenceOnServer(StructureStart start, Operation<Void> original) {
		if (!LocateExecutor.onLocatorThread() || !(level instanceof ServerLevel serverLevel)) {
			original.call(start);
			return;
		}

		long deadline = System.nanoTime() + LocateExecutor.remainingSearchNanos();
		CompletableFuture<Void> completion = new CompletableFuture<>();
		Locating.mainThread(serverLevel).execute(() -> {
			if (completion.isDone() || !serverLevel.getServer().isRunning() || !LocateExecutor.accepting() || System.nanoTime() >= deadline) {
				completion.completeExceptionally(new IllegalStateException("structure reference cancelled before server-thread application"));
				return;
			}
			try {
				if (!serverLevel.getServer().isSameThread()) throw new IllegalStateException("structure reference is not on the server thread");
				original.call(start);
				completion.complete(null);
			} catch (Throwable error) {
				completion.completeExceptionally(error);
			}
		});

		try {
			completion.get(LocateExecutor.remainingSearchNanos(), TimeUnit.NANOSECONDS);
		} catch (InterruptedException error) {
			completion.cancel(false);
			Thread.currentThread().interrupt();
			throw new IllegalStateException("structure search interrupted while awaiting reference update", error);
		} catch (TimeoutException error) {
			completion.cancel(false);
			throw new IllegalStateException("structure reference update exceeded the search deadline", error);
		} catch (ExecutionException error) {
			throw new IllegalStateException("server-thread structure reference update failed", error.getCause());
		}
	}
}
