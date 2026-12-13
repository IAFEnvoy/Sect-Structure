package com.iafenvoy.mxt.sect.world.dimension;

import net.minecraft.world.level.ChunkPos;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.concurrent.locks.LockSupport;

/**
 * Per generator. Only the low-priority atlas workers yield; generation never waits for them.
 */
public final class WorldgenPriority {
    private static final ScopedValue<Survey> SURVEY = ScopedValue.newInstance();

    private static final int SHIFT = 4; // 16 x 16 chunks; include the adjacent cells at a boundary.
    private final ConcurrentMap<Long, Integer> active = new ConcurrentHashMap<>();

    public Work generating(ChunkPos chunk) {
        long key = ChunkPos.pack(chunk.x() >> SHIFT, chunk.z() >> SHIFT);
        this.active.merge(key, 1, Integer::sum);
        return () -> this.active.computeIfPresent(key, (_, count) -> count == 1 ? null : count - 1);
    }

    public boolean busy(ChunkPos root) {
        if (this.active.isEmpty()) return false;
        int x = root.x() >> SHIFT, z = root.z() >> SHIFT;
        for (int dz = -1; dz <= 1; dz++)
            for (int dx = -1; dx <= 1; dx++)
                if (this.active.containsKey(ChunkPos.pack(x + dx, z + dz))) return true;
        return false;
    }

    /**
     * Recheck on the worker, not just when the view was queued on the server.
     */
    public Optional<ChunkPos> nextAvailable(List<ChunkPos> nearestFirst) {
        return nearestFirst.stream().filter(root -> !this.busy(root)).findFirst();
    }

    public ExecutorService atlasWorker(String name) {
        ThreadFactory threads = Thread.ofPlatform().name(name).priority(Thread.MIN_PRIORITY).daemon().factory();
        return Executors.newSingleThreadExecutor(task -> threads.newThread(() -> ScopedValue.where(SURVEY, new Survey(this)).run(task)));
    }

    public static boolean surveying() {
        return SURVEY.isBound();
    }

    /**
     * Called between units of private work, never while owning a shared cache computation.
     */
    public static void checkpoint() {
        if (!surveying()) return;
        Survey survey = SURVEY.get();
        if (!survey.owner.active.isEmpty() && System.nanoTime() - survey.resume >= 0) {
            Thread.yield();
            LockSupport.parkNanos(500_000L);
            survey.resume = System.nanoTime() + 2_000_000L;
        }
        if (Thread.currentThread().isInterrupted()) throw new CancellationException("Atlas survey stopped");
    }

    private static final class Survey {
        final WorldgenPriority owner;
        long resume;

        Survey(WorldgenPriority owner) {
            this.owner = owner;
        }
    }

    public interface Work extends AutoCloseable {
        @Override
        void close();
    }

    /**
     * A nearby campus needs real worldgen. This is not evidence that the forecast is wrong.
     */
    public static final class Deferred extends RuntimeException {
        public Deferred() {
            super(null, null, false, false);
        }
    }
}
