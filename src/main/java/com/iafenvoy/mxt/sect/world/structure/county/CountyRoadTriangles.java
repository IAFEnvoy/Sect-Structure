package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoads.Edge;
import net.minecraft.core.BlockPos;

import java.util.*;

/**
 * Remove a direct road only while its two legs through an intermediate node both exist.
 */
final class CountyRoadTriangles {
    private static final int MAX_OFFSET = 256;
    private static final int MAX_JUNCTION_LOOP = 256;

    private record MeasuredRoad(Edge edge, double length) implements Comparable<MeasuredRoad> {
        @Override
        public int compareTo(MeasuredRoad other) {
            int order = Double.compare(other.length, this.length);
            return order != 0 ? order : this.edge.compareTo(other.edge);
        }
    }

    static Set<Edge> redundant(Map<Edge, List<BlockPos>> roads, Map<Long, BlockPos> points) {
        Map<Long, Set<Long>> neighbors = new HashMap<>();
        List<MeasuredRoad> measured = new ArrayList<>(roads.size());
        roads.forEach((e, line) -> {
            neighbors.computeIfAbsent(e.first(), _ -> new HashSet<>()).add(e.second());
            neighbors.computeIfAbsent(e.second(), _ -> new HashSet<>()).add(e.first());
            double length = 0;
            for (int i = 1; i < line.size(); i++) length += CountyRoadCurves.distance(line.get(i - 1), line.get(i));
            measured.add(new MeasuredRoad(e, length));
        });
        // Adjacent triangles can share a side. Prefer deleting the longest bypass first,
        // then check the surviving neighbors before deleting the next one.
        Collections.sort(measured);
        Set<Edge> removed = new HashSet<>();
        for (MeasuredRoad road : measured) {
            Edge edge = road.edge();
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

    static void trimJunctionTriangles(Map<Edge, CountyRoads.Link> links) {
        Map<Long, Set<Long>> adjacent = new TreeMap<>();
        List<MeasuredRoad> measured = new ArrayList<>();
        links.forEach((edge, link) -> {
            if (!CountyRoads.isJunction(edge.first()) || !CountyRoads.isJunction(edge.second())) return;
            double length = link.segments().stream().mapToDouble(s -> Math.hypot(s.toX() - s.fromX(), s.toZ() - s.fromZ())).sum();
            if (length >= MAX_JUNCTION_LOOP / 2.0 || link.segments().stream().anyMatch(AtlasRoadSegment::ferry))
                return;
            adjacent.computeIfAbsent(edge.first(), _ -> new TreeSet<>()).add(edge.second());
            adjacent.computeIfAbsent(edge.second(), _ -> new TreeSet<>()).add(edge.first());
            measured.add(new MeasuredRoad(edge, length));
        });
        Map<Edge, Double> lengths = new HashMap<>();
        for (MeasuredRoad road : measured) lengths.put(road.edge, road.length);
        if (measured.isEmpty()) return;
        Collections.sort(measured);
        Map<Long, Integer> blocks = CountyRoadNetwork.Graph.bridgeComponents(links.keySet());
        Set<Edge> remaining = new HashSet<>(links.keySet());
        for (MeasuredRoad road : measured) {
            Edge edge = road.edge;
            Set<Long> from = adjacent.get(edge.first()), to = adjacent.get(edge.second());
            boolean shortcut = from.stream().anyMatch(via -> to.contains(via) && road.length
                    + lengths.get(Edge.between(edge.first(), via)) + lengths.get(Edge.between(edge.second(), via)) <= MAX_JUNCTION_LOOP);
            if (!shortcut) continue;
            remaining.remove(edge);
            if (!preservesCountyAlternatives(blocks, CountyRoadNetwork.Graph.bridgeComponents(remaining))) {
                remaining.add(edge);
                continue;
            }
            links.remove(edge);
            from.remove(edge.second());
            to.remove(edge.first());
        }
    }

    private static boolean preservesCountyAlternatives(Map<Long, Integer> before, Map<Long, Integer> after) {
        Map<Integer, Integer> countyBlocks = new HashMap<>();
        for (Map.Entry<Long, Integer> entry : before.entrySet()) {
            if (CountyRoads.isJunction(entry.getKey())) continue;
            Integer block = after.get(entry.getKey());
            Integer previous = countyBlocks.putIfAbsent(entry.getValue(), block);
            if (previous != null && !previous.equals(block)) return false;
        }
        return true;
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
