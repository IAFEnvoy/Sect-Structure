package com.iafenvoy.mxt.sect.world.dimension;

import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;

/**
 * Bounded CPU lanes shared by pure-noise surveys. Atlas jobs stay on their low-priority worker.
 */
public final class PlanningWorkers {
    private static final ForkJoinPool POOL = new ForkJoinPool(Math.clamp(Runtime.getRuntime().availableProcessors() / 3, 1, 4));

    private PlanningWorkers() {
    }

    public static int parallelism() {
        return WorldgenPriority.surveying() ? 1 : POOL.getParallelism();
    }

    public static void invoke(ForkJoinTask<Void> task) {
        if (parallelism() == 1) task.invoke();
        else POOL.invoke(task);
    }
}
