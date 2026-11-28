package dev.govnoshevanie2.async;

import dev.govnoshevanie2.async.core.Config;
import dev.govnoshevanie2.async.core.LocateExecutor;
import dev.govnoshevanie2.async.core.PendingMaps;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;

/** Lifecycle and configuration entrypoint for vanilla structure searches. */
public final class AsyncStructureSearch {
	private static volatile Config config = Config.defaults();
	private static boolean initialized;

	private AsyncStructureSearch() {}

	public static synchronized void initialize() {
		if (initialized) return;
		initialized = true;
		config = Config.load(FabricLoader.getInstance().getConfigDir().resolve("govnoshevanie2-async-structures.json"));
		for (String warning : config.warnings) LocateExecutor.LOG.warn("Async structure search config: {}", warning);
		SearchTicket.init();
		ServerLifecycleEvents.SERVER_STARTED.register(server -> LocateExecutor.start(config.threads, config.logSearches));
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			LocateExecutor.stop();
			PendingMaps.clear();
			Locating.EYE_SEARCHES.clear();
			MapLogic.clearTransient();
		});
	}

	public static Config config() {
		return config;
	}
}
