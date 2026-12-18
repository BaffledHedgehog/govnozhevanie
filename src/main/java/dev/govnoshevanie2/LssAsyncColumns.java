package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.LssProcessorAccess;
import dev.vox.lss.common.PositionUtil;
import dev.vox.lss.common.processing.*;
import dev.vox.lss.networking.server.FabricOffThreadProcessor;
import dev.vox.lss.networking.server.PlayerRequestState;
import it.unimi.dsi.fastutil.longs.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/** Bounded loaded-column copies on MAIN; masking and wire encoding on one worker. */
public final class LssAsyncColumns implements AutoCloseable {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private static final long MEMORY_LIMIT = 32L * 1024 * 1024;
    private static final int MAX_METADATA = 8192, MAX_QUEUED = 32, MAX_DISCOVERED = 512;
    private static final int CAPTURES_PER_TICK = 4;
    private static final ConcurrentHashMap<OffThreadProcessor<?>, LssAsyncColumns> ACTIVE = new ConcurrentHashMap<>();
    private final MinecraftServer server;
    private final FabricOffThreadProcessor processor;
    private final ConcurrentHashMap<RequestRegistration, Bucket> buckets = new ConcurrentHashMap<>();
    private final ThreadPoolExecutor executor;
    private final AtomicLong retainedBytes = new AtomicLong();
    private final AtomicInteger metadata = new AtomicInteger();
    private final AtomicLong completed = new AtomicLong(), consumed = new AtomicLong(), stale = new AtomicLong();
    private volatile boolean closed, failed;
    private int captureTick = -1, captures;
    private long captureDeadline;

    public LssAsyncColumns(MinecraftServer server, FabricOffThreadProcessor processor) {
        this.server = server;
        this.processor = processor;
        executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(MAX_QUEUED), task -> {
                    Thread thread = new Thread(task, "gv2-lod-encode");
                    thread.setDaemon(true);
                    thread.setPriority(Thread.NORM_PRIORITY - 1);
                    return thread;
                }, new ThreadPoolExecutor.AbortPolicy());
        ACTIVE.put(processor, this);
    }

    /** Null requests the original contained serializer after a compatibility failure. */
    public Long2ObjectMap<LoadedColumnData> probe(PlayerRequestState state, ServerLevel level,
            LongOpenHashSet skipped, int outputBudget, IncomingBatch heldBatch) {
        if (!server.isSameThread()) throw new IllegalStateException("LOD capture requires the server thread");
        if (closed || failed) return null;
        sweep();
        if (captureTick != server.getTickCount()) {
            captureTick = server.getTickCount(); captures = 0; captureDeadline = 0;
        }
        var probes = new Long2ObjectOpenHashMap<LoadedColumnData>();
        var batch = heldBatch != null ? heldBatch : state.peekIncomingBatch();
        if (batch == null) batch = state.peekWantSet();
        var registration = state.registration();
        if (batch == null || registration.isRetired()) {
            removeBucket(registration);
            return probes;
        }
        String dimension = level.dimension().identifier().toString();
        Bucket bucket = buckets.computeIfAbsent(registration, ignored -> new Bucket(dimension));
        if (!bucket.dimension.equals(dimension)) {
            removeBucket(registration);
            bucket = new Bucket(dimension);
            buckets.put(registration, bucket);
        }
        boolean reconcile = bucket.batch != batch;
        LongOpenHashSet wanted = reconcile ? new LongOpenHashSet() : null;
        int examined = 0;
        for (var request : batch.requests()) {
            long position = PositionUtil.packPosition(request.cx(), request.cz());
            if (state.skipProbe(position) || skipped != null && skipped.contains(position)) {
                bucket.unadmitted.remove(position);
                Job old = bucket.jobs.get(position);
                if (old != null) remove(bucket, old);
                continue;
            }
            if (++examined > MAX_DISCOVERED) break;
            if (wanted != null) wanted.add(position);
            Job job = bucket.jobs.get(position);
            if (job != null && job.failure != null) {
                disable(job.failure);
                return null;
            }
            if (job != null && job.authority != null && !current(job.authority, dimension, position, state)) {
                stale.incrementAndGet(); remove(bucket, job); job = null;
            }
            LoadedColumnData ready = job == null ? null : job.result;
            if (ready != null) {
                if (probes.size() < outputBudget) probes.put(position, ready);
                continue; // Persist and re-publish until the routing thread consumes it.
            }
            if (job != null && job.started) continue;
            var chunk = level.getChunkSource().getChunkNow(request.cx(), request.cz());
            if (chunk == null) {
                bucket.unadmitted.remove(position);
                if (job != null) remove(bucket, job);
                continue; // No live column: retain LSS's ordinary disk/generation route.
            }
            if (job == null) {
                if (metadata.get() >= MAX_METADATA) { bucket.unadmitted.add(position); continue; }
                job = new Job(bucket, position, request.cx(), request.cz(), registration);
                bucket.jobs.put(position, job); metadata.incrementAndGet();
                bucket.unadmitted.remove(position);
            }
            if (captures >= CAPTURES_PER_TICK || executor.getQueue().remainingCapacity() == 0) continue;
            if (captureDeadline != 0 && System.nanoTime() >= captureDeadline) continue;
            long charge = 4096L + 48L * 1024 * chunk.getSections().length;
            if (retainedBytes.get() + charge > MEMORY_LIMIT) continue;
            if (captureDeadline == 0) captureDeadline = System.nanoTime() + 1_000_000L;
            try {
                // Capture authority BEFORE copying; never refresh its epoch at completion.
                job.capture = processor.captureLoadedProbe(dimension, position, registration);
                job.authority = job.capture.bind(new LoadedColumnData(job.cx, job.cz, null, 0));
                job.snapshot = LssColumnSnapshot.capture(level, chunk, job.cx, job.cz);
                job.charge = charge;
                retainedBytes.addAndGet(charge);
                job.started = true;
                captures++;
                executor.execute(job);
            } catch (Exception | LinkageError | AssertionError error) {
                disable(error);
                return null;
            }
        }
        if (wanted != null) {
            for (Job job : bucket.jobs.values()) if (!wanted.contains(job.position)) remove(bucket, job);
            bucket.unadmitted.removeIf(position -> !wanted.contains(position));
            bucket.batch = batch;
        }
        return probes;
    }

    private boolean current(LoadedColumnData data, String dimension, long position, AbstractPlayerRequestState<?> state) {
        return ((LssProcessorAccess) processor).gv2$currentLoadedProbe(data, dimension, position, state);
    }

    /** Gate only this request: already-ready columns must be able to free bounded capacity. */
    public static boolean mustWait(OffThreadProcessor<?> processor, AbstractPlayerRequestState<?> state,
            TickSnapshot snapshot, IncomingRequest request) {
        LssAsyncColumns service = ACTIVE.get(processor);
        if (service == null || service.closed) return false;
        Bucket bucket = service.buckets.get(state.registration());
        if (bucket == null || !bucket.dimension.equals(state.registeredDimension())) return false;
        long position = PositionUtil.packPosition(request.cx(), request.cz());
        Job job = bucket.jobs.get(position);
        var rows = snapshot.loadedChunkProbes().get(state.getPlayerUUID());
        var row = rows == null ? null : rows.get(position);
        if (job == null) {
            if (!bucket.unadmitted.contains(position)) return false;
            var fallback = bucket.fallbackUnadmitted;
            return !service.failed || row == null || fallback == null || row != fallback.get(position)
                    || !service.current(row, bucket.dimension, position, state);
        }
        LoadedColumnData expected = service.failed ? job.fallback : job.result;
        return row == null || row != expected || !service.current(row, bucket.dimension, position, state);
    }

    public static void consumed(OffThreadProcessor<?> processor, AbstractPlayerRequestState<?> state, long position) {
        LssAsyncColumns service = ACTIVE.get(processor);
        if (service == null) return;
        Bucket bucket = service.buckets.get(state.registration());
        if (bucket == null) return;
        Job job = bucket.jobs.get(position);
        if (job != null) { service.consumed.incrementAndGet(); service.remove(bucket, job); }
    }

    public static void playerRemoved(OffThreadProcessor<?> processor, RequestRegistration registration) {
        LssAsyncColumns service = ACTIVE.get(processor);
        if (service != null) service.removeBucket(registration);
    }

    /** Link fallback rows before the native method returns and publishes its snapshot. */
    public void fallbackRows(PlayerRequestState state, Long2ObjectMap<LoadedColumnData> rows) {
        if (!failed || closed) return;
        Bucket bucket = buckets.get(state.registration());
        if (bucket == null) return;
        for (Job job : bucket.jobs.values()) {
            if (state.skipProbe(job.position)) remove(bucket, job);
            else if (job.fallback != null && current(job.fallback, bucket.dimension, job.position, state)
                    && rows.containsKey(job.position)) rows.put(job.position, job.fallback);
            else job.fallback = rows.get(job.position);
        }
        if (!bucket.unadmitted.isEmpty()) {
            var previous = bucket.fallbackUnadmitted;
            if (previous != null) for (long position : bucket.unadmitted) {
                var row = previous.get(position);
                if (row != null && rows.containsKey(position) && current(row, bucket.dimension, position, state))
                    rows.put(position, row);
            }
            bucket.fallbackUnadmitted = rows;
        }
    }

    private void sweep() {
        for (var registration : buckets.keySet()) if (registration.isRetired()) removeBucket(registration);
    }

    private void removeBucket(RequestRegistration registration) {
        Bucket bucket = buckets.remove(registration);
        if (bucket != null) for (Job job : bucket.jobs.values()) remove(bucket, job);
    }

    private void remove(Bucket bucket, Job job) {
        if (bucket.jobs.remove(job.position, job)) {
            metadata.decrementAndGet(); job.cancelled = true;
            if (!job.started || executor.remove(job) || job.finished) job.release();
        }
    }

    private void disable(Throwable error) {
        failed = true;
        LOGGER.warn("LOD snapshot compatibility failure; restoring LSS's contained serializer", error);
        // Keep pending metadata/gates until matching synchronous fallback rows are
        // actually present in a routing snapshot; dropping the gate here can serve
        // stale disk data from the processing thread's preceding snapshot.
        for (Bucket bucket : buckets.values()) for (Job job : bucket.jobs.values()) {
            job.cancelled = true;
            if (!job.started || executor.remove(job) || job.finished) job.release();
        }
        for (Runnable queued : executor.shutdownNow()) ((Job) queued).release();
    }

    @Override public void close() {
        closed = true; ACTIVE.remove(processor, this);
        for (var registration : buckets.keySet()) removeBucket(registration);
        for (Runnable queued : executor.shutdownNow()) ((Job) queued).release();
        LssColumnSnapshot.clearMetadata();
    }

    public record Statistics(long completed, long consumed, long stale, long retainedBytes, int pending, boolean failed) {}
    public Statistics statistics() {
        return new Statistics(completed.get(), consumed.get(), stale.get(), retainedBytes.get(), metadata.get(), failed);
    }

    public static Statistics statistics(OffThreadProcessor<?> processor) {
        var service = ACTIVE.get(processor);
        return service == null ? null : service.statistics();
    }

    private static final class Bucket {
        final String dimension;
        final ConcurrentHashMap<Long, Job> jobs = new ConcurrentHashMap<>();
        final java.util.Set<Long> unadmitted = ConcurrentHashMap.newKeySet();
        volatile Long2ObjectMap<LoadedColumnData> fallbackUnadmitted;
        Object batch; // MAIN only.
        Bucket(String dimension) { this.dimension = dimension; }
    }

    private final class Job implements Runnable {
        final Bucket bucket;
        final long position;
        final int cx, cz;
        final RequestRegistration registration;
        final AtomicBoolean released = new AtomicBoolean();
        volatile boolean started, finished, cancelled;
        volatile LoadedColumnData authority, result, fallback;
        volatile Throwable failure;
        LoadedProbeGuard.Capture capture;
        LssColumnSnapshot snapshot;
        long charge;

        Job(Bucket bucket, long position, int cx, int cz, RequestRegistration registration) {
            this.bucket=bucket;this.position=position;this.cx=cx;this.cz=cz;this.registration=registration;
        }
        @Override public void run() {
            try {
                if (!cancelled && !closed && !registration.isRetired()) {
                    var encoded = snapshot.encode();
                    if (!cancelled && !closed && !registration.isRetired()) {
                        result = capture.bind(encoded); completed.incrementAndGet();
                    }
                }
            } catch (Exception | LinkageError | AssertionError error) {
                failure = error;
            } finally {
                snapshot = null; finished = true;
                if (cancelled || closed || registration.isRetired()) release();
            }
        }
        void release() {
            if (released.compareAndSet(false, true)) {
                retainedBytes.addAndGet(-charge); snapshot=null; result=null;
            }
        }
    }
}
