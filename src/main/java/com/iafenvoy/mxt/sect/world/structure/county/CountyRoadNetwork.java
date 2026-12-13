package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.world.dimension.PlanningWorkers;
import com.iafenvoy.mxt.sect.world.dimension.WorldgenPriority;
import com.iafenvoy.mxt.sect.world.structure.placement.SectClusters.Cluster;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RecursiveAction;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;

import static com.iafenvoy.mxt.sect.world.structure.county.CountyRoadCurves.distance;
import static com.iafenvoy.mxt.sect.world.structure.county.CountyRoads.*;

/**
 * County and junction vertices share one physical graph. Only towns are mandatory terminals.
 */
public final class CountyRoadNetwork {
    public record ForkSettings(int minLength, int maxLength, double minAngle, double penalty) {
        public static final ForkSettings DEFAULT = new ForkSettings(144, 384, 25, 24);
        public static final Codec<ForkSettings> CODEC = RecordCodecBuilder.<ForkSettings>create(i -> i.group(
                Codec.intRange(96, 1024).optionalFieldOf("min_length", DEFAULT.minLength).forGetter(ForkSettings::minLength),
                Codec.intRange(96, 1024).optionalFieldOf("max_length", DEFAULT.maxLength).forGetter(ForkSettings::maxLength),
                Codec.doubleRange(1, 85).optionalFieldOf("min_angle", DEFAULT.minAngle).forGetter(ForkSettings::minAngle),
                Codec.doubleRange(0, 4096).optionalFieldOf("penalty", DEFAULT.penalty).forGetter(ForkSettings::penalty)
        ).apply(i, ForkSettings::new)).validate(s -> s.minLength <= s.maxLength ? DataResult.success(s)
                : DataResult.error(() -> "county_road_forks.min_length exceeds max_length"));
    }


    private record Fork(long a, long b, long c, BlockPos point, double gain) {
    }

    private final Map<Long, BlockPos> nodes = new TreeMap<>();
    private final Map<BlockPos, Long> towns = new HashMap<>();
    private final Map<Edge, CountyRoadCorridors.Route> routes = new HashMap<>();
    private final CountyRoadCorridors corridors;
    private final List<CountyRoadCorridors> lanes;

    public record Surface(double baseCost, double height, boolean ocean, boolean freshwater) {
        public Surface(double baseCost, double height) {
            this(baseCost, height, false, false);
        }

        public Surface(double baseCost, double height, boolean ocean) {
            this(baseCost, height, ocean, false);
        }

        boolean wet() {
            return this.ocean || this.freshwater();
        }

        double travelCost() {
            if (this.wet()) return this.baseCost;
            double excess = Math.max(0, this.height - 112) / 20;
            return this.baseCost + Math.min(20, excess * excess);
        }

        double gradeCost(Surface next, double run) {
            if (this.wet() || next.wet() || run == 0) return 0;
            double rise = Math.abs(next.height - this.height);
            double steep = Math.max(0, rise / run - .18);
            return rise + run * 16 * steep * steep;
        }
    }

    private final Function<BlockPos, Surface> terrain;
    private final Map<Long, Long> forkOrigins = new HashMap<>();
    private final int range, limit;
    private final ForkSettings settings;

    public static Map<Edge, Link> plan(Map<Long, BlockPos> centers, int range, int limit, ForkSettings forks,
                                       List<Cluster> clusters, ToDoubleFunction<BlockPos> terrain) {
        return planTerrain(centers, range, limit, forks, clusters, p -> new Surface(terrain.applyAsDouble(p), 0));
    }

    /**
     * Finite base costs must be at least 1 for the Euclidean A* lower bound.
     */
    public static Map<Edge, Link> planTerrain(Map<Long, BlockPos> centers, int range, int limit, ForkSettings forks,
                                              List<Cluster> clusters, Function<BlockPos, Surface> terrain) {
        if (range == 0 || centers.size() < 2) return Map.of();
        return new CountyRoadNetwork(centers, range, limit, forks, clusters, () -> terrain, 1).build();
    }

    /**
     * Like planTerrain, but supplies one independent, deterministic sampler per CPU lane.
     */
    public static Map<Edge, Link> survey(Map<Long, BlockPos> centers, int range, int limit, ForkSettings forks,
                                         List<Cluster> clusters, Supplier<Function<BlockPos, Surface>> sampler) {
        if (range == 0 || centers.size() < 2) return Map.of();
        int workers = centers.size() < 8 ? 1 : PlanningWorkers.parallelism();
        return new CountyRoadNetwork(centers, range, limit, forks, clusters, sampler, workers).build();
    }

    private CountyRoadNetwork(Map<Long, BlockPos> centers, int range, int limit, ForkSettings settings,
                              List<Cluster> clusters, Supplier<Function<BlockPos, Surface>> sampler, int workers) {
        centers.forEach((id, p) -> this.nodes.put(id, p.atY(0)));
        this.nodes.forEach((id, p) -> this.towns.put(p, id));
        this.range = range;
        this.limit = limit;
        this.settings = settings;
        // Each lane owns its sample cache; only completed, endpoint-independent grid costs are shared.
        this.lanes = new ArrayList<>(workers);
        Map<Edge, Double> costs = workers == 1 ? new HashMap<>() : new ConcurrentHashMap<>();
        this.terrain = sampler.get();
        this.corridors = new CountyRoadCorridors(this.towns.keySet(), clusters, this.terrain, Map.of(), costs);
        this.lanes.add(this.corridors);
        for (int i = 1; i < workers; i++)
            this.lanes.add(new CountyRoadCorridors(this.towns.keySet(), clusters, sampler.get(), Map.of(), costs));
    }

    private Map<Edge, Link> build() {
        List<Long> counties = List.copyOf(this.nodes.keySet());
        Map<Long, List<Long>> near = new LinkedHashMap<>();
        List<Fork> proposals = new ArrayList<>();
        for (long a : counties) {
            List<Long> nearby = counties.stream().filter(b -> b != a && this.span(a, b) <= this.range)
                    .sorted(Comparator.comparingDouble((Long b) -> this.span(a, b)).thenComparingLong(b -> b))
                    .limit(this.limit + 5L).toList();
            near.put(a, nearby);
            Fork best = null;
            int neighbors = Math.min(this.limit + 1, nearby.size());
            for (int i = 0; i < neighbors; i++)
                for (int j = i + 1; j < neighbors; j++) {
                    Fork fork = this.fork(a, nearby.get(i), nearby.get(j));
                    if (fork != null && (best == null || fork.gain > best.gain)) best = fork;
                }
            if (best != null) proposals.add(best);
        }
        proposals.sort(Comparator.comparingDouble(Fork::gain).reversed().thenComparingLong(Fork::a));
        // Triangulate all shortlisted sites, including optional forks, before committing any arms.
        proposals.removeIf(f -> this.towns.containsKey(f.point));
        for (Fork f : proposals) this.nodes.put(forkId(f.point), f.point);
        Set<Edge> mesh = CountyTriangulation.edges(this.nodes);
        Set<Edge> chosen = new LinkedHashSet<>();
        Set<Long> used = new HashSet<>();
        // Keep the optional point pool sparse. A county participates in at most one proposed three-arm bundle.
        int windowEnd = 0;
        for (int i = 0; i < proposals.size(); i++) {
            Fork f = proposals.get(i);
            if (used.size() / 3 >= Math.max(1, counties.size() / 5)) break;
            if (used.contains(f.a) || used.contains(f.b) || used.contains(f.c)) continue;
            long s = forkId(f.point);
            if (this.forkOrigins.containsKey(s)) continue;
            if (this.lanes.size() > 1 && i >= windowEnd) {
                // Short lookahead only. Acceptance still depends on the preceding forks.
                LinkedHashSet<Edge> pending = new LinkedHashSet<>();
                for (windowEnd = i; windowEnd < proposals.size() && pending.size() < 4 * this.lanes.size(); windowEnd++) {
                    Fork next = proposals.get(windowEnd);
                    if (used.contains(next.a) || used.contains(next.b) || used.contains(next.c)) continue;
                    long id = forkId(next.point);
                    pending.add(Edge.between(next.a, id));
                    pending.add(Edge.between(id, next.b));
                    pending.add(Edge.between(id, next.c));
                    pending.add(Edge.between(next.a, next.b));
                    pending.add(Edge.between(next.a, next.c));
                }
                this.surveyRoutes(pending);
            }
            List<Edge> arms = List.of(Edge.between(f.a, s), Edge.between(s, f.b), Edge.between(s, f.c));
            CountyRoadCorridors.Route stem = this.route(arms.get(0));
            double total = stem.cost() + this.route(arms.get(1)).cost() + this.route(arms.get(2)).cost();
            double separate = this.route(Edge.between(f.a, f.b)).cost() + this.route(Edge.between(f.a, f.c)).cost();
            if (Double.isFinite(total) && total + this.settings.penalty < separate && CountyRoadCurves.length(stem.points()) <= this.settings.maxLength + 1
                    && this.distinctArms(f.point, arms)) {
                this.forkOrigins.put(s, f.a);
                chosen.addAll(arms);
                used.addAll(List.of(f.a, f.b, f.c));
            }
        }
        if (this.nodes.keySet().removeIf(id -> isFork(id) && !this.forkOrigins.containsKey(id))) {
            mesh.removeIf(e -> !this.nodes.containsKey(e.first()) || !this.nodes.containsKey(e.second()));
            // Fill the cavities left by optional sites whose three-arm bundle lost the cost comparison.
            mesh.addAll(CountyTriangulation.edges(this.nodes));
        }
        Set<Edge> longer = new TreeSet<>(Comparator.<Edge>comparingDouble(this::span).thenComparing(Comparator.naturalOrder()));
        near.forEach((a, neighbors) -> neighbors.stream().map(b -> Edge.between(a, b))
                .filter(e -> !mesh.contains(e)).findFirst().ifPresent(longer::add));
        // Spread the extra chords over the continent.
        Set<Long> chordEnds = new HashSet<>();
        for (Edge e : longer) {
            if (chordEnds.size() / 2 >= Math.max(1, counties.size() / 6)) break;
            if (chordEnds.contains(e.first()) || chordEnds.contains(e.second())) continue;
            mesh.add(e);
            chordEnds.add(e.first());
            chordEnds.add(e.second());
        }
        Map<Long, Integer> issued = new HashMap<>();
        used.forEach(county -> issued.put(county, 1));
        List<Edge> candidates = new ArrayList<>();
        List<Edge> ordered = mesh.stream().filter(e -> !chosen.contains(e) && this.span(e) <= this.range)
                .sorted(Comparator.<Edge>comparingDouble(this::span).thenComparing(Comparator.naturalOrder())).toList();
        if (this.lanes.size() > 1) {
            // Assume viable candidates for the shortlist only. Real issuance below still handles unreachable edges.
            HashMap<Long, Integer> expected = new HashMap<>(issued);
            ArrayList<Edge> pending = new ArrayList<>();
            for (Edge e : ordered) {
                int a = expected.getOrDefault(e.first(), 0), b = expected.getOrDefault(e.second(), 0);
                if (Math.min(a, b) >= this.limit) continue;
                expected.merge(a <= b ? e.first() : e.second(), 1, Integer::sum);
                pending.add(e);
            }
            this.surveyRoutes(pending);
        }
        for (Edge e : ordered) {
            int a = issued.getOrDefault(e.first(), 0), b = issued.getOrDefault(e.second(), 0);
            if (Math.min(a, b) >= this.limit || !Double.isFinite(this.route(e).cost())) continue;
            issued.merge(a <= b ? e.first() : e.second(), 1, Integer::sum);
            candidates.add(e);
        }
        candidates.sort(Comparator.comparingDouble((Edge e) -> this.route(e).cost()).thenComparing(Comparator.naturalOrder()));
        Graph graph = new Graph();
        for (Edge e : chosen) graph.add(e, this.route(e).cost());
        // A geometric spanner keeps short alternatives between nearby towns even inside an existing cycle.
        for (Edge e : candidates) {
            // Keep a selected fork at three arms unless a fourth approach is needed for connectivity.
            if (isFork(e.first()) || isFork(e.second())) continue;
            double cost = this.route(e).cost();
            if (graph.reachable(e, 1.65 * cost)) continue;
            chosen.add(e);
            graph.add(e, cost);
        }

        // Coincident portions count only once. Repair bridges on that physical graph, including new crossings.
        Set<Edge> remaining = new LinkedHashSet<>(candidates);
        remaining.removeAll(chosen);
        Map<Edge, Link> physical = this.split(chosen);
        while (!remaining.isEmpty()) {
            Map<Long, Integer> blocks = Graph.bridgeComponents(physical.keySet());
            List<Edge> repairs = new ArrayList<>();
            // One repair per touched bridge component per round, then re-evaluate the actual new corridors.
            Set<Integer> touched = new HashSet<>();
            for (Edge e : remaining) {
                Integer a = blocks.get(e.first()), b = blocks.get(e.second());
                if (Objects.equals(a, b) || touched.contains(a) || touched.contains(b)) continue;
                repairs.add(e);
                touched.add(a);
                touched.add(b);
            }
            if (repairs.isEmpty()) break;
            chosen.addAll(repairs);
            repairs.forEach(remaining::remove);
            physical = this.split(chosen);
        }
        return this.repairDepartures(physical, near, chosen);
    }

    private Map<Edge, Link> repairDepartures(Map<Edge, Link> physical, Map<Long, List<Long>> near, Set<Edge> chosen) {
        Map<Long, Integer> blocks = Graph.bridgeComponents(physical.keySet());
        if (physical.keySet().stream().allMatch(e -> blocks.get(e.first()).equals(blocks.get(e.second()))))
            return physical;
        Map<Edge, List<BlockPos>> guides = this.selectedGuides(chosen);

        // Removing the duplicate approach can expose a cut. Try a nearby county across it using
        // the surviving roads: discarded approaches must neither obstruct the detour nor reappear.
        Set<Edge> alternatives = new TreeSet<>(Comparator.<Edge>comparingDouble(this::span).thenComparing(Comparator.naturalOrder()));
        near.forEach((a, adjacent) -> {
            for (long b : adjacent)
                if (!Objects.equals(blocks.get(a), blocks.get(b))) alternatives.add(Edge.between(a, b));
        });
        for (Edge e : alternatives) {
            if (physical.containsKey(e) || Objects.equals(blocks.get(e.first()), blocks.get(e.second()))) continue;
            Map<BlockPos, Long> ids = new HashMap<>();
            List<List<BlockPos>> paths = new ArrayList<>();
            List<BoundingBox> avoid = new ArrayList<>();
            for (Link link : physical.values()) {
                List<BlockPos> points = link.points();
                paths.add(points);
                ids.put(points.getFirst(), link.county());
                ids.put(points.getLast(), link.destination());
                if (link.county() == e.first() || link.county() == e.second() || link.destination() == e.first() || link.destination() == e.second())
                    bufferApproach(points, this.nodes.get(e.first()), this.nodes.get(e.second()), avoid);
            }
            if (!ids.containsKey(this.nodes.get(e.first())) || !ids.containsKey(this.nodes.get(e.second()))) continue;
            CountyRoadCorridors.Route alternate = this.corridors.find(this.nodes.get(e.first()), this.nodes.get(e.second()), avoid);
            if (!Double.isFinite(alternate.cost())) continue;
            // A detour across an existing physical triangle could meet a fourth road on the way.
            // Check its endpoints before that crossing subdivides the new edge.
            Set<Edge> existing = physical.keySet();
            if (ids.entrySet().stream().anyMatch(p -> existing.contains(Edge.between(e.first(), p.getValue()))
                    && existing.contains(Edge.between(e.second(), p.getValue()))
                    && CountyRoadTriangles.nearInterior(alternate.points(), p.getKey()))) continue;
            Map<Edge, List<BlockPos>> proposed = new HashMap<>(guides);
            proposed.put(e, alternate.points());
            if (!CountyRoadTriangles.redundant(proposed, this.nodes).isEmpty()) continue;
            paths.add(alternate.points());
            Map<Edge, Link> trial = this.splitCrossings(paths, ids);
            Map<Long, Integer> repaired = Graph.bridgeComponents(trial.keySet());
            if (Objects.equals(repaired.get(e.first()), repaired.get(e.second())) && this.preservesCountyBlocks(blocks, repaired)) {
                physical = trial;
                guides = proposed;
                blocks.clear();
                blocks.putAll(repaired);
            }
        }
        return physical;
    }

    private static void bufferApproach(List<BlockPos> points, BlockPos a, BlockPos b, List<BoundingBox> buffer) {
        for (int i = 1; i < points.size(); i++) {
            BlockPos p = points.get(i - 1), q = points.get(i);
            int steps = Math.max(1, (int) Math.ceil(distance(p, q) / 32));
            for (int j = 0; j < steps; j++) {
                double t = (j + .5) / steps;
                int x = p.getX() + (int) Math.round((q.getX() - p.getX()) * t);
                int z = p.getZ() + (int) Math.round((q.getZ() - p.getZ()) * t);
                BlockPos mid = new BlockPos(x, 0, z);
                int radius = (int) Math.min(32, .2 * Math.min(distance(a, mid), distance(b, mid)));
                if (radius > 0) buffer.add(new BoundingBox(x - radius, 0, z - radius, x + radius, 0, z + radius));
            }
        }
    }

    private boolean preservesCountyBlocks(Map<Long, Integer> before, Map<Long, Integer> after) {
        Map<Integer, Integer> components = new HashMap<>();
        for (long town : this.towns.values()) {
            Integer old = before.get(town), current = after.get(town);
            if (old == null) continue;
            if (current == null) return false;
            Integer other = components.putIfAbsent(old, current);
            if (other != null && !other.equals(current)) return false;
        }
        return true;
    }

    private Map<Edge, Link> split(Set<Edge> edges) {
        Map<Edge, List<BlockPos>> guides = this.selectedGuides(edges);
        Set<Edge> removed = CountyRoadTriangles.redundant(guides, this.nodes);
        edges.removeAll(removed);
        guides.keySet().removeAll(removed);
        Map<BlockPos, Long> ids = new HashMap<>();
        this.nodes.forEach((id, point) -> ids.put(point, id));
        return this.splitCrossings(guides.values(), ids);
    }

    private Map<Edge, Link> splitCrossings(Collection<List<BlockPos>> paths, Map<BlockPos, Long> ids) {
        return this.corridors.join(paths, ids, this.forkOrigins);
    }

    private Map<Edge, List<BlockPos>> selectedGuides(Set<Edge> edges) {
        Map<Edge, List<BlockPos>> guides = new LinkedHashMap<>();
        for (Edge e : edges) guides.put(e, this.route(e).points());
        return guides;
    }

    private Fork fork(long a, long b, long c) {
        BlockPos p = this.nodes.get(a), q = this.nodes.get(b), r = this.nodes.get(c);
        double ab = this.span(a, b), ac = this.span(a, c);
        double bx = (q.getX() - p.getX()) / ab, bz = (q.getZ() - p.getZ()) / ab;
        double cx = (r.getX() - p.getX()) / ac, cz = (r.getZ() - p.getZ()) / ac;
        double dot = bx * cx + bz * cz;
        if (dot > Math.cos(Math.toRadians(this.settings.minAngle)) || dot < Math.cos(Math.toRadians(85))) return null;
        double shortest = Math.min(ab, ac);
        if (this.settings.minLength > .45 * shortest) return null;
        double length = Math.clamp(shortest / 3, this.settings.minLength, this.settings.maxLength);
        double scale = length / Math.hypot(bx + cx, bz + cz);
        BlockPos s = p.offset((int) Math.round((bx + cx) * scale), 0, (int) Math.round((bz + cz) * scale));
        Surface surface = this.terrain.apply(s);
        if (surface.wet() || !Double.isFinite(surface.baseCost())) return null;
        double gain = ab + ac - length - distance(s, q) - distance(s, r) - this.settings.penalty;
        return gain > 0 ? new Fork(a, b, c, s, gain) : null;
    }

    private boolean distinctArms(BlockPos s, List<Edge> arms) {
        List<Double> bearings = new ArrayList<>();
        for (Edge e : arms) {
            List<BlockPos> path = this.route(e).points();
            if (!path.getFirst().equals(s)) path = path.reversed();
            BlockPos p = path.get(1);
            double angle = Math.atan2(p.getZ() - s.getZ(), p.getX() - s.getX());
            for (double other : bearings)
                if (Math.abs(Math.IEEEremainder(angle - other, Math.TAU)) < Math.toRadians(this.settings.minAngle))
                    return false;
            bearings.add(angle);
        }
        return true;
    }

    // Only the pure corridor searches can run concurrently. No lane touches templates, chunks,
    // the accepted graph, or the caller's mutable route cache. Commit in deterministic edge order.
    private void surveyRoutes(Collection<Edge> candidates) {
        List<Edge> edges = candidates.stream().filter(e -> !this.routes.containsKey(e)).toList();
        if (edges.isEmpty()) return;
        CountyRoadCorridors.Route[] results = new CountyRoadCorridors.Route[edges.size()];
        AtomicInteger cursor = new AtomicInteger();
        class Lane extends RecursiveAction {
            final CountyRoadCorridors search;

            Lane(CountyRoadCorridors search) {
                this.search = search;
            }

            @Override
            protected void compute() {
                for (int i; (i = cursor.getAndIncrement()) < edges.size(); ) {
                    Edge edge = edges.get(i);
                    results[i] = this.search.find(CountyRoadNetwork.this.nodes.get(edge.first()), CountyRoadNetwork.this.nodes.get(edge.second()));
                }
            }
        }
        PlanningWorkers.invoke(new RecursiveAction() {
            @Override
            protected void compute() {
                invokeAll(CountyRoadNetwork.this.lanes.stream().map(Lane::new).toList());
            }
        });
        for (int i = 0; i < edges.size(); i++) this.routes.put(edges.get(i), results[i]);
    }

    private CountyRoadCorridors.Route route(Edge e) {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
        WorldgenPriority.checkpoint();
        return this.routes.computeIfAbsent(e, k -> this.corridors.find(this.nodes.get(k.first()), this.nodes.get(k.second())));
    }

    private double span(Edge e) {
        return this.span(e.first(), e.second());
    }

    private double span(long a, long b) {
        return distance(this.nodes.get(a), this.nodes.get(b));
    }

    static final class Graph {
        private final Map<Long, Map<Long, Double>> neighbors = new HashMap<>();

        private record Visit(long node, double cost) {
        }

        void add(Edge e, double cost) {
            this.neighbors.computeIfAbsent(e.first(), _ -> new HashMap<>()).put(e.second(), cost);
            this.neighbors.computeIfAbsent(e.second(), _ -> new HashMap<>()).put(e.first(), cost);
        }

        boolean reachable(Edge e, double budget) {
            PriorityQueue<Visit> queue = new PriorityQueue<>(Comparator.comparingDouble(Visit::cost));
            Map<Long, Double> scores = new HashMap<>();
            scores.put(e.first(), 0.0);
            queue.add(new Visit(e.first(), 0));
            while (!queue.isEmpty()) {
                Visit v = queue.remove();
                if (v.node == e.second()) return true;
                if (v.cost > scores.get(v.node)) continue;
                for (Map.Entry<Long, Double> next : this.neighbors.getOrDefault(v.node, Map.of()).entrySet()) {
                    double cost = v.cost + next.getValue();
                    if (cost > budget || cost >= scores.getOrDefault(next.getKey(), Double.POSITIVE_INFINITY)) continue;
                    scores.put(next.getKey(), cost);
                    queue.add(new Visit(next.getKey(), cost));
                }
            }
            return false;
        }

        // Tarjan low links. Pop a component exactly when its incoming tree edge is a bridge.
        private record Frame(long node, long parent, Iterator<Long> adjacent) {
        }

        static Map<Long, Integer> bridgeComponents(Set<Edge> edges) {
            Map<Long, List<Long>> neighbors = new HashMap<>();
            for (Edge e : edges) {
                neighbors.computeIfAbsent(e.first(), _ -> new ArrayList<>()).add(e.second());
                neighbors.computeIfAbsent(e.second(), _ -> new ArrayList<>()).add(e.first());
            }
            Map<Long, Integer> entered = new HashMap<>(), low = new HashMap<>(), blocks = new HashMap<>();
            ArrayDeque<Long> active = new ArrayDeque<>();
            ArrayDeque<Frame> search = new ArrayDeque<>();
            for (long root : neighbors.keySet()) {
                if (entered.containsKey(root)) continue;
                entered.put(root, entered.size());
                low.put(root, entered.get(root));
                active.push(root);
                search.push(new Frame(root, root, neighbors.get(root).iterator()));
                while (!search.isEmpty()) {
                    Frame f = search.peek();
                    if (f.adjacent.hasNext()) {
                        long n = f.adjacent.next();
                        if (n == f.parent) continue;
                        if (entered.containsKey(n)) low.merge(f.node, entered.get(n), Math::min);
                        else {
                            entered.put(n, entered.size());
                            low.put(n, entered.get(n));
                            active.push(n);
                            search.push(new Frame(n, f.node, neighbors.get(n).iterator()));
                        }
                    } else {
                        search.pop();
                        if (low.get(f.node).equals(entered.get(f.node))) {
                            long n;
                            do {
                                n = active.pop();
                                blocks.put(n, entered.get(f.node));
                            } while (n != f.node);
                        }
                        low.merge(f.parent, low.get(f.node), Math::min);
                    }
                }
            }
            return blocks;
        }
    }
}
