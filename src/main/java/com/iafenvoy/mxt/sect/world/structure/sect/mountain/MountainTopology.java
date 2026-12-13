package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.*;
import java.util.function.Predicate;

/**
 * Phase 2 supplies immutable grades and a coarse spine to both the facilities and detailed router.
 */
public final class MountainTopology {
    public enum Type {MAIN_HALL, PEAK, POI, JUNCTION}

    public enum Grade {
        MAIN(5, 8, 32, 0, 50, 12), BRANCH(3, 4, 16, 0, 20, 6), TRAIL(2, 1.5, 8, 0, 5, 3);

        public final int width, bridge, tunnel, switchCost, terrainCost;
        public final double slopeCost;

        Grade(int width, double slopeCost, int bridge, int tunnel, int switchCost, int terrainCost) {
            this.width = width;
            this.slopeCost = slopeCost;
            this.bridge = bridge;
            this.tunnel = tunnel;
            this.switchCost = switchCost;
            this.terrainCost = terrainCost;
        }
    }

    public record Node(int id, Type type, BlockPos pos, int radius) {
    }

    public record Edge(Node a, Node b, Grade grade, MountainPeaks.Coarse guide) {
    }

    public record Network(List<Node> nodes, List<Edge> edges, Node hall, Node gate, boolean plains) {
        // Use the same separating axis for plots and the road entering the back of the gate.
        GateLine entrance() {
            return Direction.Plane.HORIZONTAL.stream().map(side -> new GateLine(this.gate.pos(), side))
                    .filter(line -> this.nodes.stream().filter(n -> n.type == Type.PEAK || n.equals(this.hall))
                            .allMatch(n -> line.depth(n.pos) >= n.radius + 40))
                    .max(Comparator.comparingInt(line -> line.depth(this.hall.pos))).orElseThrow();
        }
    }

    record GateLine(BlockPos door, Direction inward) {
        int depth(BlockPos p) {
            return this.depth(p.getX(), p.getZ());
        }

        private int depth(int x, int z) {
            return (x - this.door.getX()) * this.inward.getStepX() + (z - this.door.getZ()) * this.inward.getStepZ();
        }

        boolean fits(BlockPos center, int radius) {
            return this.depth(center) >= radius + 12;
        }

        boolean fits(BoundingBox box, int dx, int dz) {
            return Math.min(this.depth(box.minX() + dx, box.minZ() + dz), this.depth(box.maxX() + dx, box.maxZ() + dz)) >= 4;
        }
    }

    private record Bypass(Edge edge, double score) {
    }

    private MountainTopology() {
    }

    public static Optional<Network> build(TerrainView view, BlockPos root, MountainPeaks.Selection selected, Predicate<BlockPos> validGate) {
        ArrayList<Node> nodes = new ArrayList<>();
        Node hall = null;
        for (MountainPeaks.Cluster p : selected.peaks()) {
            boolean main = p.equals(selected.main());
            int r = main ? selected.mainRadius() : p.radius();
            BlockPos pos = p.pos();
            Node node = new Node(nodes.size(), main ? Type.MAIN_HALL : Type.PEAK, pos, r);
            nodes.add(node);
            if (main) hall = node;
        }
        if (hall == null) throw new IllegalStateException("Selection is missing its main hall");
        BlockPos gatePos = gate(view, nodes, hall, validGate, selected.plains());
        if (gatePos == null) return Optional.empty();
        Node gate = new Node(nodes.size(), Type.JUNCTION, gatePos, 13);
        nodes.add(gate);

        // Kruskal with stable tie breaks; no road is routed at one-block scale yet.
        int[] components = new int[nodes.size()];
        ArrayList<Edge> candidates = new ArrayList<>();
        for (int i = 0; i < nodes.size(); i++) {
            components[i] = i;
            for (int j = 0; j < i; j++) {
                Node a = nodes.get(j), b = nodes.get(i);
                candidates.add(edge(view, a, b, Grade.MAIN));
            }
        }
        candidates.sort(Comparator.comparingDouble((Edge e) -> e.guide.cost()).thenComparingInt(e -> e.a.id).thenComparingInt(e -> e.b.id));
        ArrayList<Edge> edges = new ArrayList<>();
        ArrayList<Edge> rejected = new ArrayList<>();
        boolean gateConnected = false;
        for (Edge e : candidates) {
            if (e.b == gate && gateConnected) continue;
            int from = component(components, e.a.id), to = component(components, e.b.id);
            if (from == to) {
                rejected.add(e);
                continue;
            }
            if (e.b == gate) gateConnected = true;
            components[from] = to;
            Node saddle = saddle(view, e, nodes.size());
            if (saddle == null) edges.add(e);
            else {
                nodes.add(saddle);
                edges.add(edge(view, e.a, saddle, Grade.MAIN));
                edges.add(edge(view, saddle, e.b, Grade.MAIN));
                edges.add(new Edge(e.a, e.b, Grade.BRANCH, e.guide));
            }
        }
        // Close neighboring valleys from the sides, favoring distinct corridors that
        // bypass a long trip on the spine instead of adding another outward spoke.
        List<Edge> main = edges.stream().filter(e -> e.grade == Grade.MAIN).toList();
        ArrayList<Bypass> bypasses = new ArrayList<>();
        Edge local = rejected.stream().filter(e -> e.a != gate && e.b != gate && e.guide.cost() < 440).findFirst().orElse(null);
        if (local != null) edges.add(new Edge(local.a, local.b, Grade.BRANCH, local.guide));
        for (Edge candidate : rejected) {
            if (candidate == local || candidate.a == gate || candidate.b == gate || candidate.guide.cost() > 540)
                continue;
            double detour = treeDistance(main, candidate.a, candidate.b, null);
            List<BlockPos> points = candidate.guide.points();
            int near = 0;
            for (BlockPos p : points.subList(points.size() / 4, 3 * points.size() / 4)) {
                if (main.stream().anyMatch(e -> e.guide.points().stream().anyMatch(q ->
                        Math.abs(q.getX() - p.getX()) + Math.abs(q.getZ() - p.getZ()) < 13))) near++;
            }
            double saved = detour - candidate.guide.cost();
            if (saved < 24) continue;
            bypasses.add(new Bypass(candidate, saved / Math.sqrt(candidate.guide.cost() + 1) - near * .14));
        }
        bypasses.sort(Comparator.comparingDouble(Bypass::score).reversed());
        HashMap<Node, Integer> degree = new HashMap<>();
        if (local != null) {
            degree.put(local.a, 1);
            degree.put(local.b, 1);
        }
        int limit = Math.clamp((nodes.size() - 1) / 2, 1, 5);
        for (Bypass bypass : bypasses) {
            Edge e = bypass.edge;
            if (degree.getOrDefault(e.a, 0) >= 2 || degree.getOrDefault(e.b, 0) >= 2) continue;
            edges.add(new Edge(e.a, e.b, Grade.BRANCH, e.guide));
            degree.merge(e.a, 1, Integer::sum);
            degree.merge(e.b, 1, Integer::sum);
            if (--limit == 0) break;
        }
        return Optional.of(new Network(List.copyOf(nodes), List.copyOf(edges), hall, gate, selected.plains()));
    }

    private static double treeDistance(List<Edge> tree, Node from, Node target, Node previous) {
        if (from.equals(target)) return 0;
        for (Edge edge : tree) {
            Node next = edge.a.equals(from) ? edge.b : edge.b.equals(from) ? edge.a : null;
            if (next == null || next.equals(previous)) continue;
            double rest = treeDistance(tree, next, target, from);
            if (Double.isFinite(rest)) return edge.guide.cost() + rest;
        }
        return Double.POSITIVE_INFINITY;
    }

    private static Edge edge(TerrainView view, Node a, Node b, Grade grade) {
        double length = MountainPeaks.planarDistance(a.pos, b.pos);
        int steps = Math.max(1, (int) Math.ceil(length / TerrainView.CELL));
        ArrayList<BlockPos> points = new ArrayList<>(steps + 1);
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            points.add(new BlockPos((int) Math.round(a.pos.getX() + (b.pos.getX() - a.pos.getX()) * t),
                    (int) Math.round(a.pos.getY() + (b.pos.getY() - a.pos.getY()) * t * t * (3 - 2 * t)),
                    (int) Math.round(a.pos.getZ() + (b.pos.getZ() - a.pos.getZ()) * t)));
        }
        return new Edge(a, b, grade, new MountainPeaks.Coarse(List.copyOf(points), length));
    }

    private static int component(int[] roots, int index) {
        while (roots[index] != index) index = roots[index];
        return index;
    }

    private static Node saddle(TerrainView view, Edge e, int id) {
        if (MountainPeaks.planarDistance(e.a.pos, e.b.pos) <= 200) return null;
        List<BlockPos> points = e.guide.points();
        double horizontal = 0;
        int vertical = 0;
        for (int i = 1; i < points.size(); i++) {
            horizontal += MountainPeaks.planarDistance(points.get(i - 1), points.get(i));
            vertical += Math.abs(points.get(i).getY() - points.get(i - 1).getY());
        }
        if (vertical <= 2 * horizontal) return null;
        // Prefer a dry, gentle saddle in the middle half of the corridor.
        return points.subList(points.size() / 4, 3 * points.size() / 4).stream()
                .filter(p -> view.fluid(p.getX(), p.getZ()) <= p.getY())
                .min(Comparator.comparingDouble(p -> view.slope(view.cellX(p.getX()), view.cellZ(p.getZ()))))
                .map(p -> new Node(id, Type.JUNCTION, p, 0)).orElse(null);
    }

    private static BlockPos gate(TerrainView view, List<Node> peaks, Node hall, Predicate<BlockPos> valid, boolean plains) {
        double best = Double.POSITIVE_INFINITY;
        BlockPos chosen = null;
        int west = Integer.MAX_VALUE, north = Integer.MAX_VALUE, east = Integer.MIN_VALUE, south = Integer.MIN_VALUE;
        for (Node peak : peaks) {
            west = Math.min(west, peak.pos.getX() - peak.radius);
            north = Math.min(north, peak.pos.getZ() - peak.radius);
            east = Math.max(east, peak.pos.getX() + peak.radius);
            south = Math.max(south, peak.pos.getZ() + peak.radius);
        }
        // Survey only the outside of the peak group. The structure root is not an entrance.
        int stride = 2 * TerrainView.CELL;
        for (int z = north - 100; z <= south + 100; z += stride)
            for (int x = west - 100; x <= east + 100; x += stride) {
                if (x > west - 40 && x < east + 40 && z > north - 40 && z < south + 40) continue;
                if (!view.contains(x - 64, z - 64) || !view.contains(x + 64, z + 64)) continue;
                int natural = view.sample(x, z);
                if (natural > view.maxY() - 17 || view.fluid(x, z) > natural) continue;
                BlockPos p = new BlockPos(x, natural, z);
                Node closest = null;
                long closestDistance = Long.MAX_VALUE;
                boolean overlaps = false;
                for (Node peak : peaks) {
                    int px = x - peak.pos.getX(), pz = z - peak.pos.getZ(), separation = 23 + peak.radius;
                    long distance = (long) px * px + (long) pz * pz;
                    if (distance < (long) separation * separation) {
                        overlaps = true;
                        break;
                    }
                    if (distance < closestDistance) {
                        closest = peak;
                        closestDistance = distance;
                    }
                }
                if (overlaps || closestDistance > 155L * 155) continue;
                float slope = view.slope(view.cellX(x), view.cellZ(z));
                if (slope > 2.0) continue;
                int median = MountainPeaks.median(view, x, z, 10);
                double cost = (view.highland(x, z) ? 40 : 0) + Math.abs(Math.sqrt(closestDistance) - 90) * .65 + slope * 32 + Math.abs(natural - median) * 8;
                // Prefer a foot of the nearby peak, not necessarily the globally lowest point:
                // make room for a visible ascent without trading a good shelf for a steep ravine.
                int descent = Objects.requireNonNull(closest).pos.getY() - median;
                cost += plains ? Math.abs(descent) * 3 : Math.max(0, 14 - descent) * 6 + Math.max(0, descent - 38) * 2
                        + Math.max(0, median - hall.pos.getY() + 8) * 5;
                if (cost >= best) continue;
                cost += MountainPeaks.shapeCost(view, x, z, median, 11) * .075;
                if (cost >= best || !valid.test(p.atY(median))) continue;
                best = cost;
                chosen = p.atY(median);
            }
        return chosen;
    }
}
