package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.world.structure.county.CountyRoads.Edge;
import net.minecraft.core.BlockPos;

import java.util.*;

/**
 * Remove a direct road only while its two legs through an intermediate node both exist.
 */
final class CountyRoadTriangles {
    private static final int MAX_OFFSET = 256;

    static Set<Edge> redundant(Map<Edge, List<BlockPos>> roads, Map<Long, BlockPos> points) {
        Map<Long, Set<Long>> neighbors = new HashMap<>();
        Map<Edge, Double> lengths = new HashMap<>();
        roads.forEach((e, line) -> {
            neighbors.computeIfAbsent(e.first(), _ -> new HashSet<>()).add(e.second());
            neighbors.computeIfAbsent(e.second(), _ -> new HashSet<>()).add(e.first());
            double length = 0;
            for (int i = 1; i < line.size(); i++) length += CountyRoadCurves.distance(line.get(i - 1), line.get(i));
            lengths.put(e, length);
        });
        // Adjacent triangles can share a side. Prefer deleting the longest bypass first,
        // then check the surviving neighbors before deleting the next one.
        Comparator<Edge> longestFirst = Comparator.<Edge>comparingDouble(lengths::get)
                .reversed().thenComparingLong(Edge::first).thenComparingLong(Edge::second);
        Set<Edge> removed = new HashSet<>();
        for (Edge edge : roads.keySet().stream().sorted(longestFirst).toList()) {
            Set<Long> from = neighbors.get(edge.first()), to = neighbors.get(edge.second());
            if (from.stream().anyMatch(b -> to.contains(b) && nearInterior(roads.get(edge), points.get(b)))) {
                from.remove(edge.second());
                to.remove(edge.first());
                removed.add(edge);
            }
        }
        // A bend introduced to distinguish parallel corridors can now be an empty dead end.
        // Stop at a county or at the first junction that still serves another road.
        trimTips(neighbors, removed);
        return removed;
    }

    static void trimTips(Map<Edge, CountyRoads.Link> links) {
        Map<Long, Set<Long>> neighbors = new HashMap<>();
        for (Edge edge : links.keySet()) {
            neighbors.computeIfAbsent(edge.first(), _ -> new HashSet<>()).add(edge.second());
            neighbors.computeIfAbsent(edge.second(), _ -> new HashSet<>()).add(edge.first());
        }
        Set<Edge> removed = new HashSet<>();
        trimTips(neighbors, removed);
        links.keySet().removeAll(removed);
    }

    private static void trimTips(Map<Long, Set<Long>> neighbors, Set<Edge> removed) {
        ArrayDeque<Long> ends = new ArrayDeque<>();
        neighbors.forEach((id, adjacent) -> {
            if (CountyRoads.isJunction(id) && adjacent.size() == 1) ends.add(id);
        });
        while (!ends.isEmpty()) {
            long tip = ends.removeFirst();
            Set<Long> adjacent = neighbors.get(tip);
            if (!CountyRoads.isJunction(tip) || adjacent.size() != 1) continue;
            long next = adjacent.iterator().next();
            adjacent.clear();
            neighbors.get(next).remove(tip);
            removed.add(Edge.between(tip, next));
            ends.add(next);
        }
    }

    static boolean nearInterior(List<BlockPos> line, BlockPos b) {
        double endDistance = Math.min(b.distSqr(line.getFirst()), b.distSqr(line.getLast()));
        for (int i = 1; i < line.size(); i++) {
            BlockPos p = line.get(i - 1), q = line.get(i);
            long dx = q.getX() - p.getX(), dz = q.getZ() - p.getZ();
            long bx = b.getX() - p.getX(), bz = b.getZ() - p.getZ();
            long lengthSq = dx * dx + dz * dz, projection = bx * dx + bz * dz;
            double distanceSq;
            if (projection <= 0) {
                if (i == 1) continue;
                distanceSq = b.distSqr(p);
            } else if (projection >= lengthSq) {
                if (i == line.size() - 1) continue;
                distanceSq = b.distSqr(q);
            } else {
                double cross = bx * dz - bz * dx;
                distanceSq = cross * cross / lengthSq;
            }
            if (distanceSq <= MAX_OFFSET * MAX_OFFSET && distanceSq <= endDistance) return true;
        }
        return false;
    }
}
