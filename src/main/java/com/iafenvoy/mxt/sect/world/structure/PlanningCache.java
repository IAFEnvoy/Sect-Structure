package com.iafenvoy.mxt.sect.world.structure;

import com.google.common.base.Suppliers;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.world.dimension.WorldgenPriority;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Share immutable results, not atlas work in progress. No planner runs under a cache segment lock.
 */
public final class PlanningCache<K, V> {
    private final Cache<K, V> ready;
    private final ConcurrentHashMap<K, Supplier<V>> generating = new ConcurrentHashMap<>();

    public PlanningCache(int capacity) {
        this.ready = CacheBuilder.newBuilder().maximumSize(capacity).build();
    }

    public @Nullable V getIfPresent(K key) {
        return this.ready.getIfPresent(key);
    }

    public V computeIfAbsent(K key, Function<K, V> plan) {
        V hit = this.ready.getIfPresent(key);
        if (hit != null) return hit;
        if (WorldgenPriority.surveying()) return this.publish(key, plan.apply(key));
        Supplier<V> job = this.generating.computeIfAbsent(key, k -> Suppliers.memoize(() -> {
            V raced = this.ready.getIfPresent(k);
            return raced != null ? raced : this.publish(k, plan.apply(k));
        }));
        try {
            return job.get();
        } finally {
            this.generating.remove(key, job);
        }
    }

    private V publish(K key, V result) {
        V previous = this.ready.asMap().putIfAbsent(key, result);
        return previous != null ? previous : result;
    }
}
