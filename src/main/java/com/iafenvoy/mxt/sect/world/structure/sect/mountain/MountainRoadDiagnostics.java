package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

import java.util.*;

/**
 * Bounded, in-memory diagnostics for recently generated mountain road pieces.
 */
public final class MountainRoadDiagnostics {
    private static final int CAPACITY = 256;
    private static final int MAX_ROUTE_POINTS = 256;
    private static final Deque<Entry> RECENT = new ArrayDeque<>(CAPACITY);
    private static long nextSequence;

    private MountainRoadDiagnostics() {
    }

    public static synchronized void record(String dimension, ChunkPos chunk, List<BlockPos> routePoints, String summary, String path, String terrain) {
        if (RECENT.size() == CAPACITY) RECENT.removeFirst();
        RECENT.addLast(new Entry(++nextSequence, dimension, chunk, sample(routePoints, MAX_ROUTE_POINTS), summary, path, terrain));
    }

    public static synchronized List<Nearby> nearby(String dimension, BlockPos origin, int radius, int limit) {
        int radiusSquared = radius * radius;
        List<Nearby> result = new ArrayList<>();
        for (Entry entry : RECENT) {
            if (!entry.dimension().equals(dimension)) continue;
            int distanceSquared = entry.routePoints().stream()
                    .mapToInt(pos -> horizontalDistanceSquared(pos, origin))
                    .min().orElseGet(() -> horizontalDistanceSquared(entry.chunk().getMiddleBlockPosition(0), origin));
            if (distanceSquared <= radiusSquared) result.add(new Nearby(entry, (int) Math.sqrt(distanceSquared)));
        }
        return result.stream().sorted(Comparator.comparingInt(Nearby::distance).thenComparingLong(nearby -> nearby.entry().sequence()))
                .limit(limit).toList();
    }

    static List<BlockPos> sample(List<BlockPos> points, int limit) {
        if (limit <= 0) return List.of();
        if (points.size() <= limit) return List.copyOf(points);
        if (limit == 1) return List.of(points.getFirst());
        List<BlockPos> sampled = new ArrayList<>(limit);
        for (int i = 0; i < limit; i++) {
            int index = (int) ((long) i * (points.size() - 1) / (limit - 1));
            sampled.add(points.get(index));
        }
        return List.copyOf(sampled);
    }

    private static int horizontalDistanceSquared(BlockPos first, BlockPos second) {
        int dx = first.getX() - second.getX();
        int dz = first.getZ() - second.getZ();
        return dx * dx + dz * dz;
    }

    public record Entry(long sequence, String dimension, ChunkPos chunk, List<BlockPos> routePoints,
                        String summary, String path, String terrain) {
    }

    public record Nearby(Entry entry, int distance) {
    }
}
