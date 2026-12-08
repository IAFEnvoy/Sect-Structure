package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import net.minecraft.core.BlockPos;

import java.util.*;
import java.util.function.Predicate;
import java.util.function.ToDoubleBiFunction;

import static com.iafenvoy.mxt.sect.world.structure.county.CountyRoads.*;

/**
 * Planarize the routed polylines, including T contacts and coincident runs, before fitting any sections.
 */
public final class CountyRoadCrossings {
    private CountyRoadCrossings() {
    }

    private record Segment(BlockPos a, BlockPos b, Set<BlockPos> cuts) {
        Segment(BlockPos a, BlockPos b) {
            this(a, b, new HashSet<>(List.of(a, b)));
        }

        int minX() {
            return Math.min(this.a.getX(), this.b.getX());
        }

        int maxX() {
            return Math.max(this.a.getX(), this.b.getX());
        }

        int minZ() {
            return Math.min(this.a.getZ(), this.b.getZ());
        }

        int maxZ() {
            return Math.max(this.a.getZ(), this.b.getZ());
        }

        void cutIfInside(BlockPos p) {
            if (p.getX() >= this.minX() && p.getX() <= this.maxX() && p.getZ() >= this.minZ() && p.getZ() <= this.maxZ())
                this.cuts.add(p);
        }
    }

    public static Map<Edge, Link> split(Collection<List<BlockPos>> routes, Map<BlockPos, Long> nodes,
                                        Map<Long, Long> forkOrigins, ToDoubleBiFunction<BlockPos, BlockPos> cost) {
        return split(routes, nodes, forkOrigins, cost, _ -> true);
    }

    public static Map<Edge, Link> split(Collection<List<BlockPos>> routes, Map<BlockPos, Long> nodes,
                                        Map<Long, Long> forkOrigins, ToDoubleBiFunction<BlockPos, BlockPos> cost,
                                        Predicate<BlockPos> dry) {
        List<Segment> segments = new ArrayList<>();
        List<List<Segment>> byRoute = new ArrayList<>();
        Set<BlockPos> fixed = new HashSet<>();
        for (List<BlockPos> points : routes) {
            fixed.add(points.getFirst());
            fixed.add(points.getLast());
            List<Segment> legs = new ArrayList<>();
            for (int i = 1; i < points.size(); i++) legs.add(new Segment(points.get(i - 1), points.get(i)));
            byRoute.add(legs);
            segments.addAll(legs);
        }
        segments.sort(Comparator.comparingInt(Segment::minX));
        List<Segment> active = new ArrayList<>();
        for (Segment segment : segments) {
            active.removeIf(s -> s.maxX() < segment.minX());
            for (Segment s : active)
                if (s.maxZ() >= segment.minZ() && segment.maxZ() >= s.minZ()) intersect(s, segment, dry);
            active.add(segment);
        }
        Map<BlockPos, Set<BlockPos>> neighbors = new TreeMap<>();
        Map<BlockPos, Integer> waterVisits = new HashMap<>();
        List<List<BlockPos>> lines = new ArrayList<>();
        for (List<Segment> legs : byRoute) {
            List<BlockPos> line = new ArrayList<>(List.of(legs.getFirst().a));
            for (Segment s : legs) {
                List<BlockPos> cuts = s.cuts.stream().sorted(Comparator.<BlockPos>comparingDouble(s.a::distSqr).thenComparing(BlockPos::compareTo)).toList();
                for (int i = 1; i < cuts.size(); i++) {
                    BlockPos a = line.getLast(), b = cuts.get(i);
                    // Coincident ferry turns still belong to separate sailings between their own banks.
                    // The temporary Y distinguishes graph vertices at the same chart coordinate.
                    if (!fixed.contains(b) && !dry.test(b)) b = b.atY(waterVisits.merge(b, 1, Integer::sum));
                    neighbors.computeIfAbsent(a, _ -> new TreeSet<>()).add(b);
                    neighbors.computeIfAbsent(b, _ -> new TreeSet<>()).add(a);
                    line.add(b);
                }
            }
            lines.add(line);
        }
        Set<BlockPos> merged = CountyDepartureForks.merge(lines, neighbors, nodes, forkOrigins,
                (a, b) -> cost.applyAsDouble(a.atY(0), b.atY(0)));
        Map<BlockPos, Long> ids = new HashMap<>(nodes);
        for (BlockPos p : merged) if (neighbors.get(p).size() == 3) ids.putIfAbsent(p, forkId(p));
        CountyRoadSnapping.snap(neighbors, fixed, ids, dry);
        neighbors.forEach((p, adjacent) -> {
            if (adjacent.size() != 2) fixed.add(p);
        });
        Set<Edge> visited = new HashSet<>();
        Map<Edge, List<List<BlockPos>>> corridors = new LinkedHashMap<>();
        for (Map.Entry<BlockPos, Set<BlockPos>> entry : neighbors.entrySet()) {
            BlockPos start = entry.getKey();
            if (!fixed.contains(start)) continue;
            for (BlockPos next : entry.getValue()) {
                if (!visited.add(Edge.between(start.asLong(), next.asLong()))) continue;
                List<BlockPos> line = new ArrayList<>(List.of(start, next));
                while (!fixed.contains(next)) {
                    BlockPos prev = line.get(line.size() - 2);
                    Iterator<BlockPos> adjacent = neighbors.get(next).iterator();
                    BlockPos other = adjacent.next();
                    if (prev.equals(other)) other = adjacent.next();
                    visited.add(Edge.between(next.asLong(), other.asLong()));
                    line.add(other);
                    next = other;
                }
                Edge pair = Edge.between(start.asLong(), next.asLong());
                corridors.computeIfAbsent(pair, _ -> new ArrayList<>()).add(line);
            }
        }
        Map<Edge, Link> links = new LinkedHashMap<>();
        corridors.forEach((pair, paths) -> {
            for (List<BlockPos> path : paths) {
                if (paths.size() == 1 && pair.first() != pair.second()) add(links, path, ids);
                else {
                    // Distinct corridors can meet twice. Retain their bends to distinguish parallel paths in the atlas.
                    int last = 0;
                    for (int i = 1; i < path.size(); i++) {
                        if (path.get(i).getY() != 0) continue;
                        if (!path.get(last).equals(path.get(i))) add(links, path.subList(last, i + 1), ids);
                        last = i;
                    }
                }
            }
        });
        Map<Long, BlockPos> positions = new HashMap<>();
        ids.forEach((pos, id) -> positions.put(id, pos));
        Map<Edge, List<BlockPos>> paths = new HashMap<>();
        links.forEach((edge, link) -> paths.put(edge, link.points()));
        links.keySet().removeAll(CountyRoadTriangles.redundant(paths, positions));
        return Collections.unmodifiableMap(links);
    }

    private static void add(Map<Edge, Link> links, List<BlockPos> line, Map<BlockPos, Long> nodes) {
        BlockPos start = line.getFirst(), finish = line.getLast();
        long a = nodes.computeIfAbsent(start, CountyRoads::junctionId), b = nodes.computeIfAbsent(finish, CountyRoads::junctionId);
        Edge key = Edge.between(a, b);
        List<AtlasRoadSegment> segments = new ArrayList<>();
        for (int i = 1; i < line.size(); i++) segments.add(AtlasRoadSegment.between(line.get(i - 1), line.get(i)));
        links.put(key, new Link(a, b, List.copyOf(segments)));
    }

    /**
     * A former junction with only two arms is now a bend in a single construction curve.
     */
    static void joinBends(Map<Edge, Link> links) {
        Map<Long, Set<Long>> adjacent = new TreeMap<>();
        for (Edge e : links.keySet()) {
            adjacent.computeIfAbsent(e.first(), _ -> new TreeSet<>()).add(e.second());
            adjacent.computeIfAbsent(e.second(), _ -> new TreeSet<>()).add(e.first());
        }
        for (Map.Entry<Long, Set<Long>> entry : adjacent.entrySet()) {
            long bend = entry.getKey();
            if (!isJunction(bend) || entry.getValue().size() != 2) continue;
            Iterator<Long> arms = entry.getValue().iterator();
            long a = arms.next(), b = arms.next();
            if (links.containsKey(Edge.between(a, b))) continue;
            Link first = links.remove(Edge.between(a, bend)), last = links.remove(Edge.between(bend, b));
            ArrayList<AtlasRoadSegment> segments = new ArrayList<>();
            appendFrom(segments, first, a);
            appendFrom(segments, last, bend);
            links.put(Edge.between(a, b), new Link(a, b, List.copyOf(segments)));
            adjacent.get(a).remove(bend);
            adjacent.get(a).add(b);
            adjacent.get(b).remove(bend);
            adjacent.get(b).add(a);
            entry.getValue().clear();
        }
    }

    private static void appendFrom(List<AtlasRoadSegment> segments, Link link, long start) {
        if (start == link.county()) segments.addAll(link.segments());
        else for (AtlasRoadSegment s : link.segments().reversed())
            segments.add(new AtlasRoadSegment(s.toX(), s.toZ(), s.fromX(), s.fromZ(), s.ferry()));
    }

    private static void intersect(Segment s, Segment t, Predicate<BlockPos> dry) {
        long dx = s.b.getX() - s.a.getX(), dz = s.b.getZ() - s.a.getZ();
        long ex = t.b.getX() - t.a.getX(), ez = t.b.getZ() - t.a.getZ();
        long ox = t.a.getX() - s.a.getX(), oz = t.a.getZ() - s.a.getZ();
        long denominator = dx * ez - dz * ex, u = ox * dz - oz * dx, v = ox * ez - oz * ex;
        if (denominator == 0) {
            if (u != 0) return;
            if (dry.test(t.a)) s.cutIfInside(t.a);
            if (dry.test(t.b)) s.cutIfInside(t.b);
            if (dry.test(s.a)) t.cutIfInside(s.a);
            if (dry.test(s.b)) t.cutIfInside(s.b);
            return;
        }
        double along = (double) v / denominator, across = (double) u / denominator;
        if (along < 0 || along > 1 || across < 0 || across > 1) return;
        BlockPos p = s.a.offset((int) Math.round(along * dx), 0, (int) Math.round(along * dz));
        if (!dry.test(p)) return;
        s.cuts.add(p);
        t.cuts.add(p);
    }
}
