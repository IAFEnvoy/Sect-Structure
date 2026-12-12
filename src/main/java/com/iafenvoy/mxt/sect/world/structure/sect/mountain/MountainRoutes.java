package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;

import java.util.*;

import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainTopology.*;

/** Phase 4. No terrain readings outside TerrainView and no grading or block writes in the router. */
public final class MountainRoutes {
    public enum Layer { GROUND, BRIDGE, TUNNEL }
    public record Point(BlockPos pos, Layer layer, Grade grade) {}
    public record Route(Edge edge, List<Point> path, double cost) {}
    public record Crossing(BlockPos upper, BlockPos lower, Grade upperGrade, Grade lowerGrade, Layer upperLayer, Layer lowerLayer) {}
    public record Port(BlockPos pos, Direction outward) {}
    public record Plan(MountainFacilities.Plan facilities, List<Route> routes, List<Edge> unbuilt, List<Crossing> crossings, Map<Node, Port> ports) {
        public boolean completeSpine() { return this.unbuilt.stream().noneMatch(e -> e.grade() == Grade.MAIN); }
    }
    private record Tile(int ground, int water, int guideDistance, Node pad, Reservation[] claims) {}
    private record Reservation(Claim claim, int y, Layer layer, boolean center, boolean junction) {}
    private static final Reservation[] NO_CLAIMS = {};

    /** A primitive min-heap: failed searches can queue hundreds of thousands of states. */
    private static final class Frontier {
        private long[] keys = new long[1024];
        private double[] costs = new double[keys.length], priorities = new double[keys.length];
        private int size;

        private static boolean before(double a, long ak, double b, long bk) {
            return a < b || a == b && ak < bk;
        }

        void add(long key, double cost, double priority) {
            int i = this.size++;
            if (i == this.keys.length) {
                int cap = i * 2;
                this.keys = Arrays.copyOf(this.keys, cap);
                this.costs = Arrays.copyOf(this.costs, cap);
                this.priorities = Arrays.copyOf(this.priorities, cap);
            }
            while (i > 0) {
                int parent = (i - 1) >>> 1;
                if (!before(priority, key, this.priorities[parent], this.keys[parent])) break;
                copy(parent, i);
                i = parent;
            }
            set(i, key, cost, priority);
        }

        void remove() {
            int last = --this.size;
            long key = this.keys[last];
            double priority = this.priorities[last];
            int i = 0;
            for (int child = 1; child < last; child = i * 2 + 1) {
                int right = child + 1;
                if (right < last && before(this.priorities[right], this.keys[right], this.priorities[child], this.keys[child])) child = right;
                if (!before(this.priorities[child], this.keys[child], priority, key)) break;
                copy(child, i);
                i = child;
            }
            set(i, key, this.costs[last], priority);
        }

        private void copy(int from, int to) {
            set(to, this.keys[from], this.costs[from], this.priorities[from]);
        }

        private void set(int i, long key, double cost, double priority) {
            this.keys[i] = key;
            this.costs[i] = cost;
            this.priorities[i] = priority;
        }
    }

    /** Cost, predecessor and travel length share one lookup for each layered state. */
    private static final class Visit {
        double cost;
        long parent;
        int steps;
    }

    private record Claim(Point point, Route route) {}
    private static final class Footprint extends Long2ObjectOpenHashMap<List<Claim>> {
        final boolean plains;

        Footprint(boolean plains) {
            this.plains = plains;
        }
    }

    private record Attempt(List<Point> points, double cost) {}
    private record Dock(BlockPos target, Route host, int radius) {}
    private record Shore(Route host, BlockPos pos) {}
    private record Overpass(BlockPos pos, List<Point> deck, double score) {}
    private static final Layer[] LAYERS = Layer.values();
    private static final Layer[] OPEN_AIR = {Layer.GROUND, Layer.BRIDGE};
    private static final int[] DX = {1, 0, -1, 0}, DZ = {0, 1, 0, -1};
    private static final int RAMP = 3;
    private static final int CLEARANCE = 4;
    private static final int CROSSING_SPACING = 32;

    private MountainRoutes() {}

    public static Plan route(TerrainView view, MountainFacilities.Plan plan) {
        var routes = new ArrayList<Route>();
        var built = new LinkedHashMap<Edge, Route>();
        var unbuilt = new ArrayList<Edge>();
        var footprint = new Footprint(plan.topology().plains());
        var crossing = new LinkedHashSet<Crossing>();
        int scenicBudget = 8, scenicBuilt = 0;
        int scenicLimit = footprint.plains ? 0 : Math.clamp(plan.topology().nodes().size() / 3, 2, 4);
        var pads = new ArrayList<>(plan.topology().nodes());
        plan.facilities().forEach(f -> pads.add(f.node()));
        var earlyPads = pads.stream().filter(n -> !plan.infill().contains(n)).toList();
        var ports = ports(view, plan.topology());
        var main = plan.topology().edges().stream().filter(e -> e.grade() == Grade.MAIN)
                .sorted(Comparator.comparingDouble((Edge e) -> e.guide().cost()).reversed()).toList();
        List<Edge> mainOrder = main;
        for (int pass = 0; pass < 3; pass++) {
            routes.clear();
            built.clear();
            footprint.clear();
            crossing.clear();
            var missing = new ArrayList<Edge>();
            for (Edge edge : mainOrder) {
                var path = search(view, edge, null, plan.topology().nodes(), ports, footprint, 24, Integer.MAX_VALUE);
                if (path == null) path = search(view, edge, null, plan.topology().nodes(), ports, footprint, 58, Integer.MAX_VALUE, 2);
                if (path == null) path = search(view, edge, null, plan.topology().nodes(), ports, footprint, 58, Integer.MAX_VALUE, 10);
                if (path == null) {
                    missing.add(edge);
                    continue;
                }
                var route = new Route(edge, path.points, path.cost);
                collectCrossings(route, footprint, crossing);
                claim(route, footprint);
                routes.add(route);
                built.put(edge, route);
            }
            if (missing.isEmpty()) break;
            // Keep viable corridors, and reconnect the isolated compounds along another
            // natural shoulder in Phase 2's coarse graph (MST edges are proposals, not cuts).
            var components = new int[plan.topology().nodes().size()];
            Arrays.setAll(components, i -> i);
            for (Route route : routes) join(components, route.edge);
            var alternatives = new ArrayList<Edge>();
            var nodes = plan.topology().nodes();
            for (int i = 0; i < nodes.size(); i++) for (int j = 0; j < i; j++) {
                Node a = nodes.get(j), b = nodes.get(i);
                if (component(components, a.id()) == component(components, b.id()) || a.radius() == 0 || b.radius() == 0
                        || (a.equals(plan.topology().gate()) || b.equals(plan.topology().gate())) && hasAccess(routes, plan.topology().gate())
                        || MountainPeaks.planarDistance(a.pos(), b.pos()) > 255
                        || missing.stream().anyMatch(e -> e.a().equals(a) && e.b().equals(b))) continue;
                alternatives.add(new Edge(a, b, Grade.MAIN, MountainPeaks.coarse(view, a.pos(), b.pos(), true)));
            }
            alternatives.sort(Comparator.comparingDouble(e -> e.guide().cost()));
            int remaining = missing.size(), attempts = 0;
            for (Edge edge : alternatives) {
                if (component(components, edge.a().id()) == component(components, edge.b().id())) continue;
                if (++attempts > 4) break;
                int limit = Math.clamp((int) (2 * MountainPeaks.planarDistance(edge.a().pos(), edge.b().pos())) + 42, 144, 380);
                var path = search(view, edge, null, nodes, ports, footprint, 35, limit);
                if (path == null) path = socketLink(view, edge, nodes, ports, routes, footprint, limit, 7);
                if (path == null) continue;
                var route = new Route(edge, path.points, path.cost);
                collectCrossings(route, footprint, crossing);
                claim(route, footprint);
                routes.add(route);
                built.put(edge, route);
                join(components, edge);
                if (--remaining == 0) break;
            }
            if (remaining == 0) break;
            // Try moving only the entrance of a disconnected summit. Turning a busy
            // compound's entrance would discard all of its already viable roads.
            for (Edge edge : missing) {
                if (component(components, edge.a().id()) == component(components, edge.b().id())) continue;
                Attempt path = repairLeaf(view, edge, nodes, ports, routes, footprint);
                if (path == null && pass == 0) path = viaShoulder(view, edge, nodes, ports, footprint);
                if (path == null) continue;
                var route = new Route(edge, path.points, path.cost);
                collectCrossings(route, footprint, crossing);
                claim(route, footprint);
                routes.add(route);
                built.put(edge, route);
                join(components, edge);
                if (--remaining == 0) break;
            }
            if (remaining == 0) break;
            Edge blocked = missing.stream().filter(e -> component(components, e.a().id()) != component(components, e.b().id())).findFirst().orElseThrow();
            if (pass == 2) return new Plan(plan, List.copyOf(routes), List.of(blocked), List.copyOf(crossing), Map.copyOf(ports));
            if (pass >= 1) {
                Node shoulder = List.of(blocked.a(), blocked.b()).stream().filter(ports::containsKey)
                        .max(Comparator.comparingLong(n -> main.stream().filter(e -> e.a().equals(n) || e.b().equals(n)).count()))
                        .orElse(null);
                if (shoulder != null) {
                    Port old = ports.get(shoulder);
                    Direction side = old.outward().getClockWise();
                    ports.put(shoulder, new Port(shoulder.pos().relative(side, shoulder.radius() - 4), side));
                }
            }
            mainOrder = new ArrayList<>(pass % 2 == 0 ? main : main.reversed());
            mainOrder.remove(blocked);
            mainOrder.addFirst(blocked);
        }
        MountainProfile.split(4, "main");
        for (var satellite : plan.satellites()) {
            var facility = satellite.facility();
            Node node = facility.node();
            ports.put(node, new Port(node.pos().relative(facility.entrance(), node.radius() - 4), facility.entrance()));
        }
        var feeders = new LinkedHashMap<Edge, MountainFacilities.Satellite>();
        var terminals = new HashSet<Edge>();
        for (var satellite : plan.satellites()) {
            feeders.putIfAbsent(satellite.feeder(), satellite);
            terminals.add(satellite.terminal());
        }
        var ordered = plan.edges().stream().filter(e -> e.grade() != Grade.MAIN && !terminals.contains(e)).sorted(Comparator.comparing(Edge::grade).thenComparingInt(e ->
                feeders.containsKey(e) ? -1
                        : e.grade() == Grade.TRAIL && e.a().type() == Type.POI ? 2 : 0)).toList();
        for (Edge edge : ordered) {
            Grade grade = edge.grade();
            var satellite = feeders.get(edge);
            if (satellite != null) {
                List<Route> access = satelliteAccess(view, satellite, built.get(satellite.facility().host()), routes,
                        earlyPads.stream().filter(n -> n.type() != Type.POI || n.radius() >= 16).toList(), ports, footprint);
                MountainProfile.split(4, "satellite");
                if (access.isEmpty()) {
                    unbuilt.add(edge);
                    unbuilt.add(satellite.terminal());
                } else {
                    for (Route connected : access) {
                        collectCrossings(connected, footprint, crossing);
                        claim(connected, footprint);
                        routes.add(connected);
                        built.put(connected.edge(), connected);
                    }
                    Route shared = built.get(edge);
                    for (var neighbor : plan.satellites()) {
                        if (neighbor == satellite || !neighbor.feeder().equals(edge)) continue;
                        Edge spur = neighbor.terminal();
                        Attempt join = shared == null ? null : search(view, spur, dock(shared.path.getLast().pos, shared, spur),
                                earlyPads, ports, footprint, 13, MountainFacilities.SEARCH_RADIUS * 2);
                        if (join == null) { unbuilt.add(spur); continue; }
                        Route branch = new Route(spur, join.points, join.cost);
                        collectCrossings(branch, footprint, crossing);
                        claim(branch, footprint);
                        routes.add(branch);
                        built.put(spur, branch);
                    }
                }
                continue;
            }
            var facility = plan.facilities().stream().filter(f -> f.node().equals(edge.b()) && f.junction().equals(edge.a())).findFirst().orElse(null);
            Attempt route = null;
            if (facility == null) {
                boolean betweenFacilities = edge.a().type() == Type.POI && edge.b().type() == Type.POI;
                if (betweenFacilities && (!hasAccess(routes, edge.a()) || !hasAccess(routes, edge.b()))) continue;
                if (grade == Grade.BRANCH && scenicBuilt < scenicLimit && scenicBudget > 0) {
                    scenicBudget--;
                    route = crossingRoute(view, edge, earlyPads, ports, footprint, crossing, scenicBuilt == 0 ? 10 : 5);
                    if (route != null) scenicBuilt++;
                }
                if (route == null && !betweenFacilities) route = search(view, edge, null, earlyPads, ports, footprint, 24, Integer.MAX_VALUE);
                if (route == null && betweenFacilities) route = search(view, edge, null, pads, ports, footprint,
                        grade == Grade.TRAIL ? 16 : 24, grade == Grade.TRAIL ? 88 : 168);
            } else {
                Route host = built.get(facility.host());
                int max = MountainFacilities.SEARCH_RADIUS * 2;
                for (Shore target : accessDocks(routes, host, edge.b().pos(), max)) {
                    route = search(view, edge, dock(target.pos, target.host, edge),
                            plan.infill().contains(facility.node()) ? pads : earlyPads, ports, footprint, 13, max);
                    if (route != null) break;
                }
            }
            MountainProfile.split(4, grade == Grade.TRAIL ? "trail" : "branch");
            if (route == null) { unbuilt.add(edge); continue; }
            var actual = new Route(edge, route.points, route.cost);
            collectCrossings(actual, footprint, crossing);
            claim(actual, footprint);
            routes.add(actual);
            built.put(edge, actual);
        }
        return new Plan(plan, List.copyOf(routes), List.copyOf(unbuilt), List.copyOf(crossing), Collections.unmodifiableMap(ports));
    }

    private static Attempt repairLeaf(TerrainView view, Edge edge, List<Node> pads, Map<Node, Port> ports, List<Route> routes,
                                      Footprint footprint) {
        for (Node leaf : List.of(edge.a(), edge.b())) {
            if (leaf.type() != Type.PEAK || routes.stream().anyMatch(r -> r.edge.a().equals(leaf) || r.edge.b().equals(leaf))) continue;
            Node other = leaf.equals(edge.a()) ? edge.b() : edge.a();
            Port original = ports.get(leaf);
            var sides = new ArrayList<Direction>();
            Direction.Plane.HORIZONTAL.forEach(sides::add);
            sides.sort(Comparator.comparingDouble(side -> portCost(view, leaf, side)
                    + .26 * leaf.pos().relative(side, leaf.radius()).distManhattan(endpoint(other, ports))));
            int length = Math.clamp((int) (2 * MountainPeaks.planarDistance(leaf.pos(), other.pos())) + 52, 144, 420);
            for (Direction side : sides) {
                if (side == original.outward()) continue;
                ports.put(leaf, new Port(leaf.pos().relative(side, leaf.radius() - 4), side));
                var path = search(view, edge, null, pads, ports, footprint, 37, length, 7, true);
                if (path != null) return path;
            }
            ports.put(leaf, original);
        }
        return null;
    }

    /** Give a deep valley a grounded waypoint so a distant destination can't bias both approaches uphill. */
    private static Attempt viaShoulder(TerrainView view, Edge edge, List<Node> pads, Map<Node, Port> ports,
                                       Footprint footprint) {
        var guide = edge.guide().points();
        int middle = guide.size() / 2;
        if (middle < 8 || MountainPeaks.planarDistance(edge.a().pos(), edge.b().pos()) < 92) return null;
        var benches = guide.subList(middle / 2, guide.size() - middle / 2).stream()
                .filter(p -> view.fluid(p.getX(), p.getZ()) <= p.getY() && !footprint.containsKey(ChunkPos.pack(p.getX(), p.getZ())))
                .filter(p -> pads.stream().noneMatch(n -> square(n.pos(), p.getX(), p.getZ()) < (n.radius() + 7) * (n.radius() + 7)))
                .sorted(Comparator.comparingDouble(p -> 8 * view.slope(view.cellX(p.getX()), view.cellZ(p.getZ()))
                        + .09 * p.atY(0).distManhattan(guide.get(middle).atY(0)))).toList();
        var tried = new ArrayList<BlockPos>();
        for (BlockPos bench : benches) {
            if (tried.size() >= 2) break;
            if (tried.stream().anyMatch(p -> p.distManhattan(bench) < 20)) continue;
            tried.add(bench);
            var junction = new Node(-1, Type.JUNCTION, bench, 0);
            var inbound = new Edge(edge.a(), junction, Grade.MAIN, MountainPeaks.coarse(view, edge.a().pos(), bench, true));
            var outbound = new Edge(junction, edge.b(), Grade.MAIN, MountainPeaks.coarse(view, bench, edge.b().pos(), true));
            var first = search(view, inbound, null, pads, ports, footprint, 32, 300, 7, true);
            if (first == null) continue;
            var host = new Route(inbound, first.points, first.cost);
            claim(host, footprint);
            Attempt second;
            try {
                second = search(view, outbound, dock(bench, host, outbound), pads, ports, footprint, 32, 300, 7, true);
            } finally {
                unclaim(host, footprint);
            }
            if (second == null) continue;
            var combined = new ArrayList<>(first.points);
            combined.addAll(second.points.subList(1, second.points.size()));
            if (!selfClear(combined, footprint.plains)) continue;
            return new Attempt(List.copyOf(combined), first.cost + second.cost);
        }
        return null;
    }

    private static int component(int[] roots, int id) {
        while (id != roots[id]) id = roots[id];
        return id;
    }

    private static void join(int[] roots, Edge edge) {
        roots[component(roots, edge.a().id())] = component(roots, edge.b().id());
    }

    private static List<Route> satelliteAccess(TerrainView view, MountainFacilities.Satellite satellite, Route host,
                                               List<Route> routes, List<Node> pads, Map<Node, Port> ports,
                                               Footprint footprint) {
        Edge feeder = satellite.feeder(), terminal = satellite.terminal();
        BlockPos approach = feeder.b().pos();
        var targets = routes.stream().filter(r -> r.edge.grade() == Grade.MAIN)
                .flatMap(r -> r.path.stream().filter(p -> p.layer == Layer.GROUND).map(p -> new Shore(r, p.pos)))
                .filter(d -> d.pos.distManhattan(approach) <= MountainFacilities.DISTRICT_SPUR_LIMIT
                        && pads.stream().filter(n -> n.type() != Type.POI && n.radius() > 0)
                        .noneMatch(n -> square(n.pos(), d.pos.getX(), d.pos.getZ()) < (n.radius() + 3) * (n.radius() + 3)))
                .sorted(Comparator.comparingInt(d -> d.pos.distManhattan(approach) + (d.host == host ? 0 : 12))).toList();
        // Use the planned shelf access first. If the grade-specific MAIN route took
        // a different shoulder from its coarse guide, dock directly to the actual
        // reachable spine instead of forcing a switchback via the speculative node.
        var tested = new ArrayList<Shore>();
        for (Shore target : targets) {
            if (tested.size() == 12) break;
            if (tested.stream().anyMatch(t -> t.pos.distManhattan(target.pos) < 8)) continue;
            tested.add(target);
            if (tested.size() <= 4) {
                var first = search(view, feeder, dock(target.pos, target.host, feeder), pads, ports, footprint, 24, 192);
                if (first != null) {
                    Route feederRoute = new Route(feeder, first.points, first.cost);
                    BlockPos transfer = first.points.getLast().pos;
                    claim(feederRoute, footprint);
                    Attempt last;
                    try {
                        last = search(view, terminal, dock(transfer, feederRoute, terminal), pads, ports, footprint,
                                13, MountainFacilities.SEARCH_RADIUS * 2);
                    } finally {
                        unclaim(feederRoute, footprint);
                    }
                    if (last != null) return List.of(feederRoute, new Route(terminal, last.points, last.cost));
                }
            }
            var original = ports.get(terminal.b());
            var choices = new ArrayList<Direction>(List.of(original.outward(), original.outward().getClockWise(),
                    original.outward().getCounterClockWise(), original.outward().getOpposite()));
            choices.sort(Comparator.comparingDouble(side -> portCost(view, terminal.b(), side)
                    + .24 * terminal.b().pos().relative(side, terminal.b().radius() - 4).distManhattan(target.pos)
                    + (side == original.outward() ? 0 : 3)));
            for (Direction side : choices.subList(0, tested.size() <= 4 ? 3 : 1)) {
                Node node = terminal.b();
                ports.put(node, new Port(node.pos().relative(side, node.radius() - 4), side));
                Edge direct = new Edge(feeder.a(), node, Grade.BRANCH,
                        MountainPeaks.coarse(view, target.pos, endpoint(node, ports), true));
                var path = search(view, direct, dock(target.pos, target.host, direct), pads, ports, footprint, 26,
                        MountainFacilities.DISTRICT_SPUR_LIMIT);
                if (path != null) return List.of(new Route(direct, path.points, path.cost));
            }
            ports.put(terminal.b(), original);
        }
        return List.of();
    }

    private static Dock dock(BlockPos target, Route host, Edge joining) {
        return new Dock(target, host, host.edge.grade().width / 2 + joining.grade().width / 2 + 3);
    }

    private static boolean hasAccess(List<Route> routes, Node node) {
        return routes.stream().anyMatch(r -> r.edge.b().equals(node));
    }

    private static Map<Node, Port> ports(TerrainView view, Network topology) {
        var result = new LinkedHashMap<Node, Port>();
        for (Node node : topology.nodes()) {
            if (node.radius() == 0) continue;
            var connected = topology.edges().stream().filter(e -> e.grade() == Grade.MAIN && (e.a().equals(node) || e.b().equals(node)))
                    .max(Comparator.comparingDouble(e -> e.guide().cost())).orElseThrow();
            var other = node.equals(topology.gate()) ? topology.hall() : connected.a().equals(node) ? connected.b() : connected.a();
            int dx = other.pos().getX() - node.pos().getX(), dz = other.pos().getZ() - node.pos().getZ();
            Direction best = null;
            double bestCost = Double.POSITIVE_INFINITY;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                double alignment = (dx * side.getStepX() + dz * side.getStepZ()) / Math.max(1, Math.hypot(dx, dz));
                if (node.equals(topology.gate()) && alignment <= 0) continue;
                double cost = (1 - alignment) * (node.equals(topology.gate()) ? 10 : 5) + portCost(view, node, side);
                if (cost < bestCost) {
                    best = side;
                    bestCost = cost;
                }
            }
            result.put(node, new Port(node.pos().relative(Objects.requireNonNull(best), node.radius() - 4), best));
        }
        return result;
    }

    private static double portCost(TerrainView view, Node node, Direction outward) {
        // Probe the whole main-road width beyond the nominal pad. Favor shoulders
        // that can reach natural ground gently instead of a face that requires an
        // immediate tunnel/bridge transition through the building's front apron.
        Direction across = outward.getClockWise();
        double cost = 0;
        for (int advance = 1; advance <= 15; advance++) {
            BlockPos axis = node.pos().relative(outward, node.radius() + advance);
            for (int width = -2; width <= 2; width += 2) {
                BlockPos p = axis.relative(across, width);
                if (!view.contains(p.getX(), p.getZ())) { cost += 60; continue; }
                int ground = view.sample(p.getX(), p.getZ());
                int excess = Math.max(0, Math.abs(ground - node.pos().getY()) - 2 - (advance + 1) / 2);
                cost += (excess * .33 + (view.fluid(p.getX(), p.getZ()) > ground ? 5 : 0)) / 3;
            }
        }
        return cost;
    }

    private static BlockPos endpoint(Node node, Map<Node, Port> ports) {
        Port port = ports.get(node);
        return port == null ? node.pos() : port.pos;
    }

    private static List<Shore> accessDocks(List<Route> routes, Route preferred, BlockPos destination, int limit) {
        var candidates = routes.stream().filter(r -> r == preferred || r.edge.grade() != Grade.TRAIL)
                .flatMap(r -> r.path.stream().filter(p -> p.layer == Layer.GROUND && p.pos.distManhattan(destination) <= limit)
                        .map(p -> new Shore(r, p.pos)))
                .sorted(Comparator.comparingInt((Shore shore) -> shore.host == preferred ? 0 : 1)
                        .thenComparingInt(shore -> shore.pos.distManhattan(destination))).toList();
        var result = new ArrayList<Shore>();
        int preferredCount = 0;
        for (Shore shore : candidates) {
            if (shore.host == preferred && preferredCount >= 8
                    || result.stream().anyMatch(p -> p.pos.distManhattan(shore.pos) < 2)) continue;
            result.add(shore);
            if (shore.host == preferred) preferredCount++;
            if (result.size() >= 14) break;
        }
        return result;
    }

    /** Join the shoulder road already leading to a compound, rather than duplicate its apron. */
    private static Attempt socketLink(TerrainView view, Edge edge, List<Node> pads, Map<Node, Port> ports, List<Route> routes,
                                      Footprint footprint, int length, int landCut) {
        for (boolean reverse : new boolean[]{false, true}) {
            Node shared = reverse ? edge.b() : edge.a(), far = reverse ? edge.a() : edge.b();
            var options = routes.stream().filter(r -> r.edge.a().equals(shared) || r.edge.b().equals(shared))
                    .flatMap(r -> r.path.stream().filter(p -> p.layer == Layer.GROUND).map(p -> new Shore(r, p.pos)))
                    .filter(p -> p.pos.distManhattan(shared.pos()) <= shared.radius() + 37
                            && p.pos.distManhattan(shared.pos()) >= shared.radius() + 4)
                    .sorted(Comparator.comparingInt(p -> p.pos.distManhattan(far.pos()))).toList();
            var tried = new ArrayList<BlockPos>();
            for (Shore shore : options) {
                if (tried.stream().anyMatch(p -> p.distManhattan(shore.pos) <= 7)) continue;
                tried.add(shore.pos);
                Edge directed = reverse ? new Edge(shared, far, edge.grade(), edge.guide()) : edge;
                var path = search(view, directed, dock(shore.pos, shore.host, directed), pads, ports, footprint, 31, length, landCut);
                if (path != null) return reverse ? new Attempt(path.points.reversed(), path.cost) : path;
                if (tried.size() >= 2) break;
            }
        }
        return null;
    }

    private static Attempt search(TerrainView view, Edge edge, Dock dock, List<Node> pads, Map<Node, Port> ports,
                                  Footprint footprint, int margin, int maxLength) {
        return search(view, edge, dock, pads, ports, footprint, margin, maxLength, 2);
    }

    private static Attempt search(TerrainView view, Edge edge, Dock dock, List<Node> pads, Map<Node, Port> ports,
                                  Footprint footprint, int margin, int maxLength, int landCut) {
        return search(view, edge, dock, pads, ports, footprint, margin, maxLength, landCut, false);
    }

    private static Attempt search(TerrainView view, Edge edge, Dock dock, List<Node> pads, Map<Node, Port> ports,
                                  Footprint footprint, int margin, int maxLength, int landCut,
                                  boolean extendSpan) {
        BlockPos start = dock == null ? endpoint(edge.a(), ports) : dock.target, goal = endpoint(edge.b(), ports);
        if (Math.abs(goal.getX() - start.getX()) + Math.abs(goal.getZ() - start.getZ()) > maxLength
                || Math.abs(goal.getY() - start.getY()) > maxLength) return null;
        Grid grid = new Grid(view, edge, dock, pads, ports, margin, footprint, landCut, extendSpan);
        Attempt surface = planar(grid, start, goal, maxLength);
        if (surface != null) return surface;
        Attempt raw = hunt(grid, start, goal, Layer.GROUND, maxLength, null, 0, 0);
        if (raw == null) return null;
        var smooth = smooth(grid, raw.points, false, maxLength);
        return smooth == null ? null : new Attempt(smooth, raw.cost);
    }

    private static Attempt crossingRoute(TerrainView view, Edge edge, List<Node> pads, Map<Node, Port> ports,
                                         Footprint footprint, Set<Crossing> built, int retries) {
        BlockPos start = endpoint(edge.a(), ports), goal = endpoint(edge.b(), ports);
        Grid grid = new Grid(view, edge, null, pads, ports, 49, footprint, 2, false);
        var options = grid.overpasses(start, goal, built, retries);
        for (Overpass spot : options) for (boolean reverse : new boolean[]{false, true}) {
            List<Point> center = reverse ? spot.deck.reversed() : spot.deck;
            Point a = center.getFirst(), b = center.getLast();
            int dx = Integer.signum(a.pos.getX() - b.pos.getX()), dz = Integer.signum(a.pos.getZ() - b.pos.getZ());
            Attempt first = hunt(grid, start, a.pos, a.layer, Integer.MAX_VALUE, spot.pos, dx, dz);
            if (first == null) continue;
            Attempt second = hunt(grid, goal, b.pos, b.layer, Integer.MAX_VALUE, spot.pos, -dx, -dz);
            if (second == null) continue;
            var combined = new ArrayList<>(first.points);
            combined.addAll(center.subList(1, center.size() - 1));
            combined.addAll(second.points.reversed());
            var smoothed = smooth(grid, combined, true, Integer.MAX_VALUE);
            if (smoothed != null) return new Attempt(smoothed, first.cost + second.cost + center.size());
        }
        return null;
    }

    // For the two abutments of an orthogonal crossing, keep each approach on its side
    // of the crossing near the engineered span. Both approaches are still layered A*.
    // XZ is the search state. A cubic height profile is evaluated only along the final path.
    private static Attempt planar(Grid grid, BlockPos start, BlockPos goal, int limit) {
        int first = grid.index(start.getX(), start.getZ()), end = grid.index(goal.getX(), goal.getZ());
        if (first < 0 || end < 0 || first == end || grid.tile(first) == null || grid.tile(end) == null) return null;
        Grade grade = grid.edge.grade();
        int[] parents = new int[grid.tiles.length];
        double[] costs = new double[parents.length];
        Arrays.fill(costs, Double.POSITIVE_INFINITY);
        costs[first] = 0;
        var queue = new Frontier();
        queue.add(first, 0, 0);
        for (int visits = 0; queue.size > 0 && visits < 12000; visits++) {
            int i = (int) queue.keys[0];
            double cost = queue.costs[0];
            queue.remove();
            if (cost != costs[i]) continue;
            if (i == end) {
                var path = new ArrayList<Point>();
                for (int k = end; ; k = parents[k]) {
                    path.add(new Point(new BlockPos(grid.x(k), 0, grid.z(k)), Layer.GROUND, grade));
                    if (k == first) break;
                }
                Collections.reverse(path);
                straighten(grid, path);
                int n = path.size() - 1, dy = goal.getY() - start.getY();
                if (n > limit || Math.abs(dy) > n) return null;
                int previous = start.getY();
                int[] low = new int[n + 1], high = new int[n + 1];
                low[n] = high[n] = goal.getY();
                for (int k = n - 1; k >= 0; k--) {
                    low[k] = low[k + 1] - 1;
                    high[k] = high[k + 1] + 1;
                    var p = path.get(k).pos;
                    var tile = grid.tile(grid.index(p.getX(), p.getZ()));
                    for (var claim : tile.claims) {
                        int tolerance = grid.footprint.plains && claim.center ? 0 : 1;
                        low[k] = Math.max(low[k], claim.y - tolerance);
                        high[k] = Math.min(high[k], claim.y + tolerance);
                    }
                    if (low[k] > high[k]) return null;
                }
                if (previous < low[0] || previous > high[0]) return null;
                for (int k = 0; k <= n; k++) {
                    double t = (double) k / n;
                    int target = start.getY() + (int) Math.round(dy * t * t * (3 - 2 * t));
                    int y = Math.clamp(target, Math.max(previous - 1, low[k]),
                            Math.min(previous + 1, high[k]));
                    path.set(k, new Point(path.get(k).pos.atY(y), Layer.GROUND, grade));
                    previous = y;
                }
                grid.profile = true;
                boolean ok = valid(grid, path, false, limit);
                grid.profile = false;
                return ok ? new Attempt(List.copyOf(path), cost) : null;
            }
            int x = grid.x(i), z = grid.z(i);
            for (int d = 0; d < 4; d++) {
                int nx = x + DX[d], nz = z + DZ[d], next = grid.index(nx, nz);
                if (next < 0 || costs[next] <= cost + 1) continue;
                Tile tile = grid.tile(next);
                if (tile == null || tile.water >= tile.ground) continue;
                boolean blocked = false;
                for (var claim : tile.claims) if (!grid.footprint.plains && !claim.junction) { blocked = true; break; }
                if (blocked) continue;
                double turn = i != first && next - i != i - parents[i] ? grade.slopeCost * .35 : 0;
                double step = cost + 1 + turn + tile.guideDistance * grade.terrainCost * .004;
                if (step >= costs[next]) continue;
                costs[next] = step;
                parents[next] = i;
                queue.add(next, step, step + 1.15 * (Math.abs(goal.getX() - nx) + Math.abs(goal.getZ() - nz)));
            }
        }
        return null;
    }

    // Rasterize visible chords as face-adjacent steps. Keep the same number of treads
    // for the height profile, and leave existing junctions and entrances in place.
    private static void straighten(Grid grid, ArrayList<Point> path) {
        int first = 0;
        while (first + 2 < path.size()) {
            BlockPos a = path.get(first).pos;
            int last = first + 1;
            while (last + 1 < path.size() && last - first < 96) {
                BlockPos p = path.get(last).pos;
                Tile tile = grid.tile(grid.index(p.getX(), p.getZ()));
                if (tile.pad != null || tile.claims.length != 0) break;
                BlockPos next = path.get(last + 1).pos;
                if (a.distManhattan(next) != last + 1 - first) break;
                last++;
            }
            while (last > first + 1 && !chord(grid, path, first, last)) last = first + (last - first) / 2;
            first = last;
        }
    }

    private static boolean chord(Grid grid, ArrayList<Point> path, int first, int last) {
        BlockPos a = path.get(first).pos, b = path.get(last).pos;
        int dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ(), n = last - first;
        if (dx == 0 || dz == 0) return true;
        for (int step = 1; step < n; step++) {
            int alongX = (step * Math.abs(dx) + n / 2) / n;
            int x = a.getX() + Integer.signum(dx) * alongX;
            int z = a.getZ() + Integer.signum(dz) * (step - alongX);
            int index = grid.index(x, z);
            Tile tile = index < 0 ? null : grid.tile(index);
            if (tile == null || tile.pad != null || tile.claims.length != 0 || tile.water >= tile.ground) return false;
        }
        for (int step = 1; step < n; step++) {
            int alongX = (step * Math.abs(dx) + n / 2) / n;
            BlockPos p = a.offset(Integer.signum(dx) * alongX, 0, Integer.signum(dz) * (step - alongX));
            path.set(first + step, new Point(p, Layer.GROUND, grid.edge.grade()));
        }
        return true;
    }

    private static Attempt hunt(Grid grid, BlockPos start, BlockPos goal, Layer goalLayer, int maxLength,
                                BlockPos crossing, int cx, int cz) {
        Edge edge = grid.edge;
        int first = grid.index(start.getX(), start.getZ()), end = grid.index(goal.getX(), goal.getZ());
        if (first < 0 || end < 0 || first == end || grid.tile(first) == null || grid.tile(end) == null) return null;
        // Reject a blocked landing before trying thousands of height/heading states around it.
        Tile landing = grid.tile(end);
        if (grid.layer(landing, goal.getY(), goalLayer == Layer.GROUND ? goal.getY() : Integer.MIN_VALUE) != goalLayer
                || grid.reservation(landing, goal.getX(), goal.getY(), goal.getZ(), goalLayer) < 0) return null;
        long initial = key(first, start.getY(), Layer.GROUND, RAMP, 0);
        var visits = new Long2ObjectOpenHashMap<Visit>(1024, .5f);
        var queue = new Frontier();
        visits.put(initial, new Visit());
        queue.add(initial, 0, 0);
        // Worldgen needs a plausible link, not a proof of the cheapest route. Retry hard MAIN
        // connections via a different pass or shoulder; do not let optional roads exhaust the search.
        int visited = 0, limit = crossing != null ? 18_000 : edge.grade() == Grade.MAIN
                ? (grid.landCut > 2 ? 145_000 : grid.margin >= 35 ? 90_000 : 38_000)
                : maxLength == Integer.MAX_VALUE ? 62_000 : maxLength >= MountainFacilities.DISTRICT_SPUR_LIMIT ? 35_000 : 18_000;
        // Favor forward progress in XZ without forcing an early climb to the destination Y.
        double focus = crossing != null ? 4.5 : grid.landCut > 2 ? 5.0 : 3.5;
        while (queue.size > 0 && visited < limit) {
            long at = queue.keys[0];
            double distance = queue.costs[0];
            queue.remove();
            var here = visits.get(at);
            if (distance != here.cost) continue;
            // Negative costs mark closed states; legal transitions always have positive cost.
            here.cost = -distance - 1;
            visited++;
            int i = index(at), y = y(at), ramp = ramp(at), traveled = here.steps;
            Layer layer = layer(at);
            int heading = heading(at);
            if (i == end && y == goal.getY() && layer == goalLayer
                    && (crossing == null || layer != Layer.BRIDGE || heading == cardinal(-cx, -cz)))
                return new Attempt(reconstruct(grid, at, initial, visits), distance);
            if (traveled >= maxLength) continue;
            int x = grid.x(i), z = grid.z(i);
            for (int d = 0; d < 4; d++) {
                int nx = x + DX[d], nz = z + DZ[d], next = grid.index(nx, nz);
                if (next < 0 || traveled != 0 && next == index(here.parent)) continue;
                if (crossing != null && square(crossing, nx, nz) < 13 * 13
                        && (nx - goal.getX()) * cx + (nz - goal.getZ()) * cz < -2) continue;
                if (maxLength != Integer.MAX_VALUE && traveled + 1 + Math.abs(goal.getX() - nx) + Math.abs(goal.getZ() - nz) > maxLength) continue;
                if (layer == Layer.BRIDGE && ramp != RAMP && bridgeMove(heading, x, z) != d) continue;
                Tile column = grid.tile(next);
                if (column == null) continue;
                double ahead = 1.07 * (Math.abs(goal.getX() - nx) + Math.abs(goal.getZ() - nz));
                for (int dy = -1; dy <= 1; dy++) {
                    int ny = y + dy;
                    int target = next == end && goalLayer == Layer.GROUND ? goal.getY() : Integer.MIN_VALUE;
                    Layer natural = grid.layer(column, ny, target);
                    if (natural == null) continue;
                    for (Layer to : edge.grade().tunnel == 0 ? OPEN_AIR : LAYERS) {
                        if (to != natural && (next == end || natural != Layer.GROUND
                                || !(grid.extendSpan && layer == Layer.BRIDGE && to == Layer.BRIDGE && grid.deck(column, ny))
                                && (grid.landCut <= 2 || column.claims.length == 0
                                || to == Layer.BRIDGE && (!(layer == Layer.BRIDGE || ny - column.ground >= 3) || !grid.deck(column, ny))
                                || to == Layer.TUNNEL && !grid.tunnel(column, ny)))) continue;
                        if (!transition(layer, to, ramp) || to == Layer.BRIDGE && layer == Layer.BRIDGE && bridgeMove(heading, x, z) != d
                                || column.claims.length != 0 && grid.reservation(column, nx, ny, nz, to) < 0) continue;
                        int newRamp = layer == to ? Math.min(RAMP, ramp + 1) : 0;
                        double cost = distance + step(edge.grade(), column, ny, dy, layer, to);
                        // Leave a level tread between rises for a pair of half steps when the hillside allows it.
                        if (dy != 0 && traveled != 0 && y(here.parent) != y) cost += 4.5;
                        int firstHeading = to != Layer.BRIDGE ? 0 : layer == Layer.BRIDGE ? heading : 1;
                        int lastHeading = to == Layer.BRIDGE && layer != Layer.BRIDGE ? grid.landCut > 2 ? 16 : 8 : firstHeading;
                        for (int line = firstHeading; line <= lastHeading; line++) {
                            if (line != 0 && bridgeMove(line, x, z) != d) continue;
                            long n = key(next, ny, to, newRamp, line);
                            var visit = visits.get(n);
                            if (visit == null) visits.put(n, visit = new Visit());
                            else if (cost >= visit.cost) continue;
                            visit.cost = cost;
                            visit.steps = traveled + 1;
                            visit.parent = at;
                            queue.add(n, cost, cost + focus * ahead + 2.0 * Math.abs(ny - goal.getY()) * edge.grade().slopeCost);
                        }
                    }
                }
            }
        }
        return null;
    }

    private static double heuristic(int x, int y, int z, BlockPos goal, Grade grade) {
        return 1.07 * (Math.abs(x - goal.getX()) + Math.abs(z - goal.getZ())) + Math.abs(y - goal.getY()) * grade.slopeCost;
    }

    private static double step(Grade grade, Tile col, int y, int dy, Layer from, Layer to) {
        int rise = Math.abs(dy);
        if (rise >= 3) return Double.POSITIVE_INFINITY;
        double action = switch (to) {
            case GROUND -> Math.abs(y - col.ground) * grade.terrainCost / 7.0;
            case BRIDGE -> 1.45 + (y - col.ground) * .10 + grade.terrainCost / 10.0;
            case TUNNEL -> 1.60 + (col.ground - y) * .12 + grade.terrainCost / 8.0;
        };
        return 1 + rise * grade.slopeCost * (rise == 2 ? 10 : 1) + action
                + (from != to ? grade.switchCost : 0) + col.guideDistance * .030;
    }

    private static boolean transition(Layer from, Layer to, int ramp) {
        return from == to || ramp == RAMP && (from == Layer.GROUND || to == Layer.GROUND);
    }

    private static class Grid {
        private final TerrainView view;
        private final Edge edge;
        private final Dock dock;
        private final Tile[] tiles;
        private final int[] distance;
        private final List<Node> pads;
        private final Map<Node, Port> ports;
        private final Footprint footprint;
        private final int x0, z0, w, h, landCut, margin;
        private final boolean extendSpan;
        private boolean profile;

        Grid(TerrainView view, Edge edge, Dock dock, List<Node> pads, Map<Node, Port> ports, int margin,
             Footprint footprint, int landCut, boolean extendSpan) {
            this.view = view;
            this.edge = edge;
            this.dock = dock;
            this.landCut = landCut;
            this.margin = margin;
            this.extendSpan = extendSpan;
            List<BlockPos> guide = edge.guide().points();
            var mask = new ArrayList<>(guide);
            mask.add(endpoint(edge.a(), ports));
            mask.add(endpoint(edge.b(), ports));
            if (dock != null) mask.add(dock.target);
            int minX = mask.stream().mapToInt(BlockPos::getX).min().orElseThrow(), maxX = mask.stream().mapToInt(BlockPos::getX).max().orElseThrow();
            int minZ = mask.stream().mapToInt(BlockPos::getZ).min().orElseThrow(), maxZ = mask.stream().mapToInt(BlockPos::getZ).max().orElseThrow();
            this.x0 = Math.max(view.originX() + 4, minX - margin);
            this.z0 = Math.max(view.originZ() + 4, minZ - margin);
            this.w = Math.min(view.maxX() - 4, maxX + margin) - x0 + 1;
            this.h = Math.min(view.maxZ() - 4, maxZ + margin) - z0 + 1;
            this.tiles = new Tile[w * h];
            this.pads = pads;
            this.ports = ports;
            this.footprint = footprint;
            this.distance = new int[tiles.length];
            Arrays.fill(distance, Integer.MAX_VALUE);
            // Clip each guide disk once per row rather than checking the entire bounding square.
            for (BlockPos p : mask) for (int dz = -margin; dz <= margin; dz++) {
                int row = p.getZ() + dz - z0;
                if (row < 0 || row >= h) continue;
                int half = (int) Math.sqrt(margin * margin - dz * dz);
                int center = p.getX() - x0, offset = row * w + center;
                int end = Math.min(half, w - 1 - center);
                for (int dx = Math.max(-half, -center); dx <= end; dx++) {
                    int i = offset + dx;
                    distance[i] = Math.min(distance[i], dx * dx + dz * dz);
                }
            }
        }

        // One search owns the grid; the route footprint is unchanged until the search returns.
        // Most of the broad corridor is never expanded, especially on alternate crossing attempts.
        private Tile tile(int i) {
            if (distance[i] == Integer.MAX_VALUE) return null;
            if (tiles[i] != null) return tiles[i];
            int width = edge.grade().width / 2;
            int x = x(i), z = z(i), ground = view.sample(x, z), water = view.fluid(x, z);
            Node pad = null;
            boolean blocked = false;
            for (Node n : pads) {
                int r = n.radius(), padDistance = square(n.pos(), x, z);
                if (r == 0 || padDistance > (r + width) * (r + width)) continue;
                boolean own = owns(n);
                if (n.type() == Type.POI && !own && padDistance > Math.max(1, r - 1) * Math.max(1, r - 1)) continue;
                if (own && padDistance <= r * r) {
                    ground = n.pos().getY();
                    Port port = ports.get(n);
                    if (port != null) {
                        int dx = x - n.pos().getX(), dz = z - n.pos().getZ();
                        int fore = dx * port.outward.getStepX() + dz * port.outward.getStepZ();
                        if (fore < r - 5 && Math.abs(dx * port.outward.getStepZ() - dz * port.outward.getStepX()) <= r - 1) blocked = true;
                    }
                }
                pad = n;
                break;
            }
            if (blocked || pad != null && !owns(pad)) {
                distance[i] = Integer.MAX_VALUE;
                return null;
            }
            ArrayList<Reservation> claims = null;
            for (int dz = -width; dz <= width; dz++) for (int dx = -width; dx <= width; dx++) {
                if (dx * dx + dz * dz > width * width) continue;
                List<Claim> column = footprint.get(ChunkPos.pack(x + dx, z + dz));
                if (column != null) {
                    if (claims == null) claims = new ArrayList<>();
                    for (Claim claim : column) {
                        Point point = claim.point;
                        claims.add(new Reservation(claim, point.pos.getY(), point.layer, point.pos.getX() == x && point.pos.getZ() == z,
                                point.layer == Layer.GROUND && junction(claim, x, z)));
                    }
                }
            }
            return tiles[i] = new Tile(ground, water, (int) Math.sqrt(distance[i]), pad, claims == null ? NO_CLAIMS : claims.toArray(Reservation[]::new));
        }

        List<Overpass> overpasses(BlockPos start, BlockPos goal, Set<Crossing> built, int retries) {
            var spots = new ArrayList<Overpass>();
            for (int i = 0; i < this.tiles.length; i++) {
                // Only a claimed centerline can host an overpass. Skip the empty corridor first.
                if (distance[i] == Integer.MAX_VALUE || !footprint.containsKey(ChunkPos.pack(x(i), z(i)))) continue;
                Tile t = tile(i);
                if (t == null || t.pad != null || t.claims.length == 0) continue;
                int x = x(i), z = z(i);
                if (square(start, x, z) < 23 * 23 || square(goal, x, z) < 23 * 23) continue;
                if (built.stream().anyMatch(c -> square(c.upper, x, z) < CROSSING_SPACING * CROSSING_SPACING)) continue;
                for (Reservation claim : t.claims) {
                    Claim c = claim.claim;
                    if (!claim.center || c.point.grade != Grade.MAIN) continue;
                    for (int offset : new int[]{5, 6, 7, -5, -6, -7}) {
                        int y = c.point.pos.getY() + offset;
                        Layer needed = layer(t, y, Integer.MIN_VALUE);
                        if (needed == null || needed == Layer.GROUND || reservation(t, x, y, z, needed) != 1) continue;
                        for (int axis = 0; axis < 2; axis++) {
                            var deck = new ArrayList<Point>();
                            int separated = 0;
                            for (int d = -7; d <= 7; d++) {
                                int cx = x + (axis == 0 ? d : 0), cz = z + (axis == 1 ? d : 0), j = index(cx, cz);
                                Tile span = j < 0 ? null : tile(j);
                                if (span == null || span.pad != null) break;
                                Layer layer = layer(span, y, Integer.MIN_VALUE);
                                if (layer != needed) break;
                                int q = reservation(span, cx, y, cz, layer);
                                if (q < 0) break;
                                separated += q;
                                deck.add(new Point(new BlockPos(cx, y, cz), layer, edge.grade()));
                            }
                            if (deck.size() != 15 || separated == 0 || separated > 5) continue;
                            BlockPos a = deck.getFirst().pos, b = deck.getLast().pos;
                            double cost = Math.min(heuristic(a.getX(), y, a.getZ(), start, edge.grade()) + heuristic(b.getX(), y, b.getZ(), goal, edge.grade()),
                                    heuristic(b.getX(), y, b.getZ(), start, edge.grade()) + heuristic(a.getX(), y, a.getZ(), goal, edge.grade()));
                            cost += t.guideDistance * 1.1 + Math.abs(offset);
                            spots.add(new Overpass(new BlockPos(x, y, z), List.copyOf(deck), cost));
                        }
                    }
                }
            }
            var keep = new ArrayList<Overpass>();
            spots.sort(Comparator.comparingDouble(Overpass::score));
            for (Overpass spot : spots) {
                if (keep.stream().anyMatch(other -> square(other.pos, spot.pos.getX(), spot.pos.getZ()) < 15 * 15)) continue;
                keep.add(spot);
                if (keep.size() == retries) break;
            }
            return keep;
        }

        boolean owns(Node node) { return node.equals(this.edge.a()) || node.equals(this.edge.b()); }
        int x(int i) { return this.x0 + i % this.w; }
        int z(int i) { return this.z0 + i / this.w; }
        int index(int x, int z) {
            int dx = x - this.x0, dz = z - this.z0;
            return dx < 0 || dz < 0 || dx >= this.w || dz >= this.h ? -1 : dx + dz * this.w;
        }

        Layer layer(Tile tile, int y, int target) {
            if (y < this.view.minY() + 1 || y + CLEARANCE >= this.view.maxY()) return null;
            int delta = y - tile.ground;
            if (profile && tile.water < tile.ground && Math.abs(delta) <= (footprint.plains ? 6 : 80)) return Layer.GROUND;
            if (target == y && Math.abs(delta) <= 2 || tile.pad != null && this.owns(tile.pad) && delta == 0) return Layer.GROUND;
            if (delta >= -this.landCut && delta <= Math.min(6, this.landCut) && y >= tile.water) return Layer.GROUND;
            if (deck(tile, y)) return Layer.BRIDGE;
            if (tunnel(tile, y)) return Layer.TUNNEL;
            return null;
        }

        boolean deck(Tile tile, int y) {
            return y > Math.max(tile.ground, tile.water) && y - tile.ground <= this.edge.grade().bridge;
        }

        boolean tunnel(Tile tile, int y) {
            int depth = tile.ground - y;
            return depth >= 3 && depth <= this.edge.grade().tunnel && tile.water <= tile.ground;
        }

        int reservation(Tile tile, int x, int y, int z, Layer to) {
            int crossing = 0;
            for (Reservation claim : tile.claims) {
                int gap = Math.abs(y - claim.y);
                if (footprint.plains) {
                    // Center lines share a tread; the shoulder may be one step higher or lower.
                    if (to != Layer.GROUND || claim.layer != Layer.GROUND || gap > (claim.center ? 0 : 1)) return -1;
                    continue;
                }
                if (gap >= CLEARANCE && to != claim.layer) {
                    if (claim.center) crossing = 1;
                    continue;
                }
                if (to == Layer.GROUND && claim.junction && gap <= 1) continue;
                return -1;
            }
            return crossing;
        }

        private boolean junction(Claim claim, int x, int z) {
            if (dock != null && claim.route == dock.host && square(dock.target, x, z) <= dock.radius * dock.radius) return true;
            Edge previous = claim.route.edge;
            return sharedEndpoint(this.edge.a(), previous, x, z) || sharedEndpoint(this.edge.b(), previous, x, z);
        }

        private static boolean sharedEndpoint(Node node, Edge previous, int x, int z) {
            int radius = Math.max(8, node.radius() + (node.type() == Type.POI ? 3 : 20));
            return (node.equals(previous.a()) || node.equals(previous.b())) && square(node.pos(), x, z) <= radius * radius;
        }
    }

    private static int square(BlockPos origin, int x, int z) {
        int dx = origin.getX() - x, dz = origin.getZ() - z;
        return dx * dx + dz * dz;
    }

    // A bridge run locks its heading in A*: cardinal or a straight rasterized
    // 1:1/2:1 diagonal. Only the landings can change the heading.
    private static int bridgeMove(int heading, int x, int z) {
        if (heading <= 4) return heading - 1;
        int diagonal = (heading - 5) & 3;
        int dx = (diagonal & 1) * 2, dz = 1 + (diagonal >>> 1) * 2;
        if (heading <= 8) return ((x ^ z) & 1) == 0 ? dx : dz;
        int phase = Math.floorMod(x * DX[dx] + z * DZ[dz], 3);
        return heading <= 12 ? (phase == 0 ? dz : dx) : (phase == 0 ? dx : dz);
    }

    private static int cardinal(int dx, int dz) {
        return dx == 1 ? 1 : dz == 1 ? 2 : dx == -1 ? 3 : 4;
    }

    private static long key(int index, int y, Layer layer, int ramp, int heading) {
        return (long) index << 21 | (long) (y & 4095) << 9 | (long) layer.ordinal() << 7 | ramp << 5 | heading;
    }
    private static int index(long key) { return (int) (key >>> 21); }
    private static int y(long key) { return (int) (key << 43 >> 52); }
    private static Layer layer(long key) { return LAYERS[(int) (key >>> 7) & 3]; }
    private static int ramp(long key) { return (int) (key >>> 5) & 3; }
    private static int heading(long key) { return (int) key & 31; }

    private static List<Point> reconstruct(Grid grid, long key, long start, Long2ObjectOpenHashMap<Visit> visits) {
        var points = new ArrayList<Point>();
        for (long k = key; ; k = visits.get(k).parent) {
            int i = index(k);
            points.add(new Point(new BlockPos(grid.x(i), y(k), grid.z(i)), layer(k), grid.edge.grade()));
            if (k == start) return points.reversed();
        }
    }

    private static List<Point> smooth(Grid grid, List<Point> raw, boolean needsCrossing, int maxLength) {
        // Round local elbows by rasterizing a quadratic curve. Preserve anchor points and all
        // transition ramps; revalidate the cardinal mesh, layer, grade and conflict rules afterward.
        var shaped = new ArrayList<Point>(raw);
        for (int i = 2; i + 2 < shaped.size(); i += 3) {
            Point a = shaped.get(i - 1), b = shaped.get(i), c = shaped.get(i + 1);
            if (b.layer == Layer.BRIDGE || a.layer != b.layer || b.layer != c.layer
                    || a.pos.getX() == c.pos.getX() || a.pos.getZ() == c.pos.getZ()) continue;
            int x = a.pos.getX() + c.pos.getX() - b.pos.getX(), z = a.pos.getZ() + c.pos.getZ() - b.pos.getZ();
            int j = grid.index(x, z);
            if (j < 0 || grid.tile(j) == null) continue;
            // Two cardinal rasterizations of the elbow. Snap toward the smoother ground profile.
            Tile alt = grid.tile(j);
            int k = grid.index(b.pos.getX(), b.pos.getZ());
            double target = (a.pos.getY() + c.pos.getY()) * .5;
            if (Math.abs(alt.ground - target) + .01 < Math.abs(grid.tile(k).ground - target)) {
                int y = Math.clamp(alt.ground, (int) Math.floor(target), (int) Math.ceil(target));
                shaped.set(i, new Point(new BlockPos(x, y, z), b.layer, b.grade));
            }
        }
        var path = valid(grid, shaped, needsCrossing, maxLength) ? shaped
                : valid(grid, raw, needsCrossing, maxLength) ? new ArrayList<>(raw) : null;
        if (path == null) return null;
        groundLongSpans(grid, path, needsCrossing, maxLength);
        return List.copyOf(path);
    }

    // Fit long dry spans between fixed abutments. The two sweeps give the lowest
    // walkable profile above the survey, without another A* or any chunk lookups.
    private static void groundLongSpans(Grid grid, ArrayList<Point> path, boolean crossing, int maxLength) {
        for (int start = 1; start + 20 < path.size(); start++) {
            if (path.get(start).layer != Layer.BRIDGE) continue;
            int end = start;
            while (end < path.size() && path.get(end).layer == Layer.BRIDGE) end++;
            int first = start;
            start = end - 1;
            if (end - first < 20 || end == path.size() || path.get(first - 1).layer != Layer.GROUND
                    || path.get(end).layer != Layer.GROUND) continue;
            int[] heights = new int[end - first];
            int previous = path.get(first - 1).pos.getY(), before = previous;
            for (int i = first; i < end; i++) {
                var p = path.get(i).pos;
                var tile = grid.tile(grid.index(p.getX(), p.getZ()));
                int floor = tile.claims.length > 0 || tile.water >= tile.ground || tile.pad != null
                        ? p.getY() : tile.ground;
                // Prefer one change every two treads, never raising the original deck.
                int next = Math.min(p.getY(), Math.max(Math.max(previous, before) - 1, floor));
                before = previous;
                heights[i - first] = previous = next;
            }
            var trial = new ArrayList<>(path);
            int grounded = 0;
            before = previous = path.get(end).pos.getY();
            for (int i = end - 1; i >= first; i--) {
                var p = path.get(i);
                var tile = grid.tile(grid.index(p.pos.getX(), p.pos.getZ()));
                int y = Math.min(p.pos.getY(), Math.max(Math.max(previous, before) - 1, heights[i - first]));
                before = previous;
                previous = y;
                if (tile.claims.length != 0 || tile.water >= tile.ground || tile.pad != null) continue;
                var layer = grid.layer(tile, y, Integer.MIN_VALUE);
                if (layer == Layer.GROUND) grounded++;
                trial.set(i, new Point(p.pos.atY(y), layer == Layer.GROUND ? Layer.GROUND : Layer.BRIDGE, p.grade));
            }
            if (grounded >= 8 && valid(grid, trial, crossing, maxLength)) {
                for (int i = first; i < end; i++) path.set(i, trial.get(i));
            }
        }
    }

    private static boolean valid(Grid grid, List<Point> points, boolean needsCrossing, int maxLength) {
        if (points.size() - 1 > maxLength) return false;
        int ramp = RAMP;
        boolean crossing = false;
        for (int i = 0; i < points.size(); i++) {
            Point p = points.get(i);
            int j = grid.index(p.pos.getX(), p.pos.getZ());
            if (j < 0) return false;
            Tile tile = grid.tile(j);
            if (tile == null || tile.pad != null && !grid.owns(tile.pad)) return false;
            int inFootprint = grid.reservation(tile, p.pos.getX(), p.pos.getY(), p.pos.getZ(), p.layer);
            if (inFootprint < 0) return false;
            crossing |= inFootprint > 0;
            if (i == 0) continue;
            Point previous = points.get(i - 1);
            if (Math.abs(p.pos.getX() - previous.pos.getX()) + Math.abs(p.pos.getZ() - previous.pos.getZ()) != 1
                    || Math.abs(p.pos.getY() - previous.pos.getY()) > 1 || !transition(previous.layer, p.layer, ramp)
                    || grid.layer(tile, p.pos.getY(), i + 1 == points.size() ? p.pos.getY() : Integer.MIN_VALUE) != p.layer
                    && !(p.layer == Layer.BRIDGE && grid.deck(tile, p.pos.getY()))
                    && !(p.layer == Layer.TUNNEL && grid.tunnel(tile, p.pos.getY()))) return false;
            ramp = p.layer == previous.layer ? Math.min(RAMP, ramp + 1) : 0;
        }
        return (!needsCrossing || crossing) && straightBridges(points) && selfClear(points, grid.footprint.plains);
    }

    private static boolean selfClear(List<Point> points, boolean plains) {
        var columns = new Long2ObjectOpenHashMap<Point>(points.size());
        for (Point p : points) {
            // The compiler supports two treads per column, and only on separate layers.
            long column = ChunkPos.pack(p.pos.getX(), p.pos.getZ());
            if (columns.containsKey(column)) {
                Point old = columns.get(column);
                if (plains || old == null || old.layer == p.layer || Math.abs(old.pos.getY() - p.pos.getY()) < CLEARANCE) return false;
                columns.put(column, null);
            } else columns.put(column, p);
        }
        return true;
    }

    public static boolean straightBridges(List<Point> points) {
        int headings = 0, length = 0;
        BlockPos origin = null;
        for (int i = 1; i < points.size(); i++) {
            Point a = points.get(i - 1), b = points.get(i);
            if (a.layer != Layer.BRIDGE || b.layer != Layer.BRIDGE) {
                length = 0;
                continue;
            }
            int dx = b.pos.getX() - a.pos.getX(), dz = b.pos.getZ() - a.pos.getZ();
            if (Math.abs(dx) + Math.abs(dz) != 1) return false;
            int direction = cardinal(dx, dz) - 1;
            if (length == 0) {
                // x-only, z-only, both phases of 1:1 and all three phases of 2:1 / 1:2.
                headings = (1 << 10) - 1;
                origin = a.pos;
            }
            for (int h = 0; h < 10; h++) {
                if ((direction & 1) != rasterAxis(h, length)) headings &= ~(1 << h);
            }
            if (headings == 0 || Math.abs(origin.getX() - b.pos.getX()) + Math.abs(origin.getZ() - b.pos.getZ()) != ++length) return false;
        }
        return true;
    }

    private static int rasterAxis(int heading, int step) {
        if (heading < 2) return heading;
        if (heading < 4) return (step + heading) & 1;
        if (heading < 7) return (step + heading - 4) % 3 == 0 ? 1 : 0;
        return (step + heading - 7) % 3 == 0 ? 0 : 1;
    }

    @FunctionalInterface
    interface TreadColumn { void accept(int x, int z, int distance); }

    // For an even-width trail, use one side of the centerline. At a corner include the
    // incoming and outgoing side so the two-block strip does not pinch to one block.
    static void treadColumns(List<Point> path, int i, TreadColumn out) {
        Point point = path.get(i);
        BlockPos p = point.pos();
        int x = p.getX(), z = p.getZ(), r = point.grade.width / 2;
        if (point.grade == Grade.TRAIL) {
            out.accept(x, z, 0);
            int incoming = i == 0 ? 0 : sideOffset(path.get(i - 1).pos, p);
            int outgoing = i + 1 == path.size() ? 0 : sideOffset(p, path.get(i + 1).pos);
            if (incoming != 0) treadSide(out, x, z, incoming);
            if (outgoing != 0 && outgoing != incoming) treadSide(out, x, z, outgoing);
            return;
        }
        for (int dz = -r; dz <= r; dz++) for (int dx = -r; dx <= r; dx++) {
            int distance = dx * dx + dz * dz;
            if (distance <= r * r) out.accept(x + dx, z + dz, distance);
        }
    }

    private static int sideOffset(BlockPos a, BlockPos b) {
        return -Integer.signum(b.getZ() - a.getZ()) + 2 * Integer.signum(b.getX() - a.getX());
    }

    private static void treadSide(TreadColumn out, int x, int z, int offset) {
        out.accept(x + offset % 2, z + offset / 2, 1);
    }

    private static void claim(Route route, Long2ObjectOpenHashMap<List<Claim>> used) {
        for (int i = 0; i < route.path.size(); i++) {
            Claim claim = new Claim(route.path.get(i), route);
            treadColumns(route.path, i, (x, z, distance) ->
                    used.computeIfAbsent(ChunkPos.pack(x, z), key -> new ArrayList<>()).add(claim));
        }
    }

    private static void unclaim(Route route, Long2ObjectOpenHashMap<List<Claim>> used) {
        for (int i = 0; i < route.path.size(); i++) treadColumns(route.path, i, (x, z, distance) -> {
            long key = ChunkPos.pack(x, z);
            var claims = used.get(key);
            if (claims == null) return;
            claims.removeIf(claim -> claim.route == route);
            if (claims.isEmpty()) used.remove(key);
        });
    }

    public static List<Crossing> crossings(List<Route> routes) {
        var used = new Long2ObjectOpenHashMap<List<Claim>>();
        var crossings = new LinkedHashSet<Crossing>();
        for (Route route : routes) {
            collectCrossings(route, used, crossings);
            claim(route, used);
        }
        return List.copyOf(crossings);
    }

    private static void collectCrossings(Route route, Long2ObjectOpenHashMap<List<Claim>> used, Set<Crossing> crossings) {
        for (Point p : route.path) {
            var claims = used.get(ChunkPos.pack(p.pos.getX(), p.pos.getZ()));
            if (claims == null) continue;
            for (Claim c : claims) {
                Point q = c.point;
                if (p.layer == q.layer || p.pos.getX() != q.pos.getX() || p.pos.getZ() != q.pos.getZ()
                        || Math.abs(p.pos.getY() - q.pos.getY()) < CLEARANCE) continue;
                Point upper = p.pos.getY() > q.pos.getY() ? p : q, lower = upper == p ? q : p;
                crossings.add(new Crossing(upper.pos, lower.pos, upper.grade, lower.grade, upper.layer, lower.layer));
            }
        }
    }
}
