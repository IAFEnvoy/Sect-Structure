package com.iafenvoy.mxt.sect.world.structure.county;

import net.minecraft.core.BlockPos;

import java.util.*;
import java.util.function.ToDoubleBiFunction;

/**
 * Replace redundant approaches from the same town at their actual point of reunion.
 */
final class CountyDepartureForks {
    private record Arrival(List<BlockPos> line, int index) {
        BlockPos incoming() {
            return this.line.get(this.index - 1);
        }

        double prefixCost(ToDoubleBiFunction<BlockPos, BlockPos> cost) {
            double sum = 0;
            for (int i = 1; i <= this.index; i++) sum += cost.applyAsDouble(this.line.get(i - 1), this.line.get(i));
            return sum;
        }
    }

    static Set<BlockPos> merge(List<List<BlockPos>> routes, Map<BlockPos, Set<BlockPos>> neighbors, Map<BlockPos, Long> nodes, Map<Long, Long> forkOrigins, ToDoubleBiFunction<BlockPos, BlockPos> cost) {
        Map<BlockPos, Map<Long, Map<BlockPos, Arrival>>> arrivals = new TreeMap<>();
        for (List<BlockPos> line : routes) {
            collect(line, arrivals, neighbors, nodes, forkOrigins);
            collect(line.reversed(), arrivals, neighbors, nodes, forkOrigins);
        }
        Set<BlockPos> merged = new HashSet<>();
        arrivals.forEach((junction, origins) -> origins.forEach((town, incoming) -> {
            if (incoming.size() < 2) return;
            // A branch beyond an existing Y inherits its stem's county. Keep that junction attached when
            // a separate road from the county cuts across the branch.
            record Approach(List<BlockPos> chain, boolean fromTown, double cost) implements Comparable<Approach> {
                @Override
                public int compareTo(Approach other) {
                    int order = Boolean.compare(other.fromTown, this.fromTown);
                    if (order != 0) return order;
                    order = Double.compare(other.cost, this.cost);
                    return order != 0 ? order : other.chain.get(1).compareTo(this.chain.get(1));
                }
            }
            List<Approach> approaches = new ArrayList<>();
            for (Arrival arrival : incoming.values()) {
                if (!neighbors.get(junction).contains(arrival.incoming())) continue;
                List<BlockPos> chain = new ArrayList<>(List.of(junction, arrival.incoming()));
                BlockPos tip = chain.getLast();
                while (!nodes.containsKey(tip) && neighbors.get(tip).size() == 2 && !tip.equals(junction)) {
                    Iterator<BlockPos> it = neighbors.get(tip).iterator();
                    BlockPos next = it.next();
                    if (next.equals(chain.get(chain.size() - 2))) next = it.next();
                    chain.add(next);
                    tip = next;
                }
                approaches.add(new Approach(chain, Objects.equals(nodes.get(tip), town), arrival.prefixCost(cost)));
            }
            Collections.sort(approaches);
            for (int i = 0; i + 1 < approaches.size(); i++) {
                if (neighbors.get(junction).size() < 3) break;
                List<BlockPos> chain = approaches.get(i).chain();
                if (!hasAlternate(chain, neighbors)) continue;
                for (int k = 1; k < chain.size(); k++) {
                    BlockPos a = chain.get(k - 1), b = chain.get(k);
                    neighbors.get(a).remove(b);
                    neighbors.get(b).remove(a);
                }
                merged.add(junction);
            }
        }));
        return merged;
    }

    private static void collect(List<BlockPos> line, Map<BlockPos, Map<Long, Map<BlockPos, Arrival>>> arrivals, Map<BlockPos, Set<BlockPos>> neighbors, Map<BlockPos, Long> nodes, Map<Long, Long> forkOrigins) {
        long start = nodes.get(line.getFirst());
        long town = forkOrigins.getOrDefault(start, start);
        if (CountyRoads.isJunction(town) || Objects.equals(nodes.get(line.getLast()), town)) return;
        for (int i = 1; i < line.size(); i++) {
            BlockPos p = line.get(i);
            Long id = nodes.get(p);
            if (neighbors.get(p).size() < 3 || id != null && !CountyRoads.isJunction(id)) continue;
            arrivals.computeIfAbsent(p, _ -> new TreeMap<>()).computeIfAbsent(town, _ -> new TreeMap<>()).putIfAbsent(line.get(i - 1), new Arrival(line, i));
        }
    }

    // Check against the current graph because earlier merges may already have removed a way around.
    private static boolean hasAlternate(List<BlockPos> chain, Map<BlockPos, Set<BlockPos>> neighbors) {
        BlockPos start = chain.getFirst(), end = chain.getLast();
        if (start.equals(end)) return true;
        Set<BlockPos> seen = new HashSet<>(Set.of(start));
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        for (BlockPos p : neighbors.get(start)) if (!p.equals(chain.get(1)) && seen.add(p)) queue.add(p);
        while (!queue.isEmpty()) {
            BlockPos p = queue.removeFirst();
            if (p.equals(end)) return true;
            for (BlockPos q : neighbors.get(p)) if (seen.add(q)) queue.addLast(q);
        }
        return false;
    }
}
