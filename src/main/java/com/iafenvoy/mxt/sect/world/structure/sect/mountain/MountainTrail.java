package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Predicate;

final class MountainTrail {
    private static final int CELL = 4, SEARCH_BUDGET = 1400;
    private static final int[][] STEPS = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}, {1, 1}, {-1, 1}, {-1, -1}, {1, -1}};

    private MountainTrail() {
    }

    private record Node(BlockPos point, double cost, double length, double estimate, @Nullable Node previous) {
    }

    static List<BlockPos> find(BlockPos start, BlockPos end, SectTerrain.Ground ground, Predicate<BlockPos> dry) {
        ArrayList<BlockPos> path = new ArrayList<>();
        int dx = end.getX() - start.getX(), dz = end.getZ() - start.getZ();
        double distance = Math.hypot(dx, dz);
        if (distance < 4) return List.of(start, end);
        if (distance <= 24 && usable(start, end, ground, dry)) return List.of(start, end);
        // The search is local to one link of the campus graph. Long links use a surveyed saddle first.
        int margin = Math.clamp((int) (distance * .38), 20, 60);
        PriorityQueue<Node> queue = new PriorityQueue<>(Comparator.comparingDouble(Node::estimate).thenComparingDouble(Node::cost)
                .thenComparingLong(node -> node.point().asLong()));
        HashMap<Long, Node> visited = new HashMap<>();
        Node first = new Node(start, 0, 0, distance, null);
        queue.add(first);
        visited.put(start.asLong(), first);
        for (int budget = SEARCH_BUDGET; budget > 0 && !queue.isEmpty(); ) {
            Node node = queue.remove();
            BlockPos point = node.point();
            if (node != visited.get(point.asLong())) continue;
            budget--;
            if (distance(point, end) <= CELL * 1.5 && usable(point, end, ground, dry)) {
                path.add(end);
                for (Node next = node; next != null; next = next.previous()) path.add(next.point());
                Collections.reverse(path);
                return simplify(path, ground, dry);
            }
            for (int[] step : STEPS) {
                int x = point.getX() + CELL * step[0], z = point.getZ() + CELL * step[1];
                if (x < Math.min(start.getX(), end.getX()) - margin || x > Math.max(start.getX(), end.getX()) + margin
                        || z < Math.min(start.getZ(), end.getZ()) - margin || z > Math.max(start.getZ(), end.getZ()) + margin)
                    continue;
                double run = CELL * (step[0] == 0 || step[1] == 0 ? 1 : Math.sqrt(2));
                double length = node.length() + run;
                if (length > distance * 1.9 + 16) continue;
                int natural = ground.at(x, z);
                int difference = Math.abs(natural - point.getY());
                if (difference > 6) continue;
                int allowedRise = (int) (run * .5);
                int y = Math.clamp(natural, point.getY() - allowedRise, point.getY() + allowedRise);
                int rise = Math.abs(y - point.getY());
                double cost = node.cost() + run + rise * rise + 2.5 * Math.abs(y - natural)
                        + (difference > 3 ? (1 << (difference - 2)) : 0);
                BlockPos next = new BlockPos(x, y, z);
                long key = next.asLong();
                Node earlier = visited.get(key);
                if (earlier != null && earlier.cost() <= cost) continue;
                if (!dry.test(next) || !usable(point, next, ground, dry)) continue;
                Node candidate = new Node(next, cost, length, cost + 1.45 * distance(next, end) + .9 * Math.abs(y - end.getY()), node);
                queue.add(candidate);
                visited.put(key, candidate);
            }
        }
        return List.of();
    }

    private static List<BlockPos> simplify(List<BlockPos> path, SectTerrain.Ground ground, Predicate<BlockPos> dry) {
        ArrayList<BlockPos> result = new ArrayList<>();
        result.add(path.getFirst());
        for (int i = 0; i < path.size() - 1; ) {
            int next = Math.min(i + 4, path.size() - 1);
            while (next > i + 1 && !usable(path.get(i), path.get(next), ground, dry)) next--;
            result.add(path.get(next));
            i = next;
        }
        return result;
    }

    private static boolean usable(BlockPos from, BlockPos to, SectTerrain.Ground ground, Predicate<BlockPos> dry) {
        double run = distance(from, to);
        if (Math.abs(to.getY() - from.getY()) > .5 * run + .5) return false;
        for (int i = 1, n = (int) Math.ceil(run); i < n; i++) {
            double at = (double) i / n;
            int x = (int) Math.round(from.getX() + at * (to.getX() - from.getX()));
            int z = (int) Math.round(from.getZ() + at * (to.getZ() - from.getZ()));
            double deck = from.getY() + at * (to.getY() - from.getY());
            int y = ground.at(x, z);
            if (deck - y > 3 || y - deck > 4 || !dry.test(new BlockPos(x, y, z))) return false;
        }
        return true;
    }

    private static double distance(BlockPos a, BlockPos b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }
}
