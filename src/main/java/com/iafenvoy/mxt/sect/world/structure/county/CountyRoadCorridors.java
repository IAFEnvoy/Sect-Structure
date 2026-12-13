package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.world.dimension.WorldgenPriority;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadNetwork.Surface;
import com.iafenvoy.mxt.sect.world.structure.placement.SectClusters.Cluster;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * A bounded A* over a shared coarse grid. Obstacles are exact even between grid vertices.
 */
final class CountyRoadCorridors {
    private static final double WATER_ENTRY = 4096;
    // Do not prune a numerical tie after changing the order in which bounds are evaluated.
    private static final double BOUND_EPSILON = 1e-7;
    private static final int STEP = 96, PASS_STEP = 48, PASS_SEARCH_LIMIT = 1200, SAMPLE = 8;
    // Through traffic must clear a rotated county, its gate aprons and the full five-block road.
    private static final int COUNTY_CLEARANCE = CountyRoads.GATE_APPROACH_LENGTH + 64;
    private final Collection<BlockPos> counties;
    private final List<Cluster> clusters;
    private final Function<BlockPos, Surface> terrain;
    private final Map<BlockPos, BlockPos> gateCenters;
    private final Map<CountyRoads.Edge, Double> gridCosts;

    record Route(List<BlockPos> points, double cost) {
        static final Route MISSING = new Route(List.of(), Double.POSITIVE_INFINITY);
    }

    CountyRoadCorridors(Collection<BlockPos> counties, List<Cluster> clusters, Function<BlockPos, Surface> terrain) {
        this(counties, clusters, terrain, Map.of());
    }

    CountyRoadCorridors(Collection<BlockPos> counties, List<Cluster> clusters, Function<BlockPos, Surface> terrain,
                        Map<BlockPos, BlockPos> gateCenters) {
        this(counties, clusters, terrain, gateCenters, new HashMap<>());
    }

    CountyRoadCorridors(Collection<BlockPos> counties, List<Cluster> clusters, Function<BlockPos, Surface> terrain,
                        Map<BlockPos, BlockPos> gateCenters, Map<CountyRoads.Edge, Double> gridCosts) {
        this.gridCosts = gridCosts;
        this.counties = counties;
        this.clusters = clusters;
        this.terrain = terrain;
        this.gateCenters = gateCenters;
    }

    private record Step(BlockPos pos, double travelled, double estimate) {
    }

    Map<CountyRoads.Edge, CountyRoads.Link> join(Collection<List<BlockPos>> paths, Map<BlockPos, Long> ids, Map<Long, Long> origins) {
        Predicate<BlockPos> dry = p -> {
            Surface surface = this.terrain.apply(p);
            return Double.isFinite(surface.baseCost()) && !surface.wet();
        };
        return CountyRoadCrossings.split(CountyParallelRoads.merge(paths, this, dry), ids, origins, this::terrainCost, dry);
    }

    boolean canShare(List<BlockPos> guide, BlockPos start, BlockPos end, Predicate<BlockPos> dry) {
        BlockPos from = this.gateCenters.getOrDefault(start, start);
        BlockPos to = this.gateCenters.getOrDefault(end, end);
        List<BlockPos> walls = this.counties.stream().filter(p -> !p.equals(from) && !p.equals(to)).toList();
        Corridor corridor = new Corridor(walls, this.clusters, List.of());
        double cost = 0;
        for (int i = 1; i < guide.size(); i++) {
            BlockPos a = guide.get(i - 1), b = guide.get(i);
            cost += corridor.cost(a, b);
            if (!Double.isFinite(cost)) return false;
            int steps = Math.max(1, (int) Math.ceil(CountyRoadCurves.distance(a, b) / SAMPLE));
            for (int n = 0; n <= steps; n++) {
                double t = (double) n / steps;
                if (!dry.test(a.offset((int) Math.round(t * (b.getX() - a.getX())), 0,
                        (int) Math.round(t * (b.getZ() - a.getZ()))))) return false;
            }
        }
        return cost <= 1.15 * this.terrainCost(guide.getFirst(), guide.getLast()) + 16;
    }

    Route find(BlockPos a, BlockPos b) {
        return this.find(a, b, List.of());
    }

    Route find(BlockPos a, BlockPos b, List<BoundingBox> avoid) {
        double distance = CountyRoadCurves.distance(a, b);
        int margin = (int) Math.clamp(distance * .4, 240, 768);
        BoundingBox bounds = BoundingBox.fromCorners(a, b).inflatedBy(margin, 0, margin);
        List<BlockPos> walls = this.counties.stream().filter(p -> !p.equals(a) && !p.equals(b)
                && bounds.intersects(p.getX() - COUNTY_CLEARANCE, p.getZ() - COUNTY_CLEARANCE,
                p.getX() + COUNTY_CLEARANCE, p.getZ() + COUNTY_CLEARANCE)).toList();
        List<Cluster> nearby = this.clusters.stream().filter(c -> bounds.intersects(c.center().getX() - c.interiorRadius(),
                c.center().getZ() - c.interiorRadius(), c.center().getX() + c.interiorRadius(), c.center().getZ() + c.interiorRadius())).toList();
        Corridor corridor = new Corridor(walls, nearby, avoid);
        double direct = corridor.cost(a, b);
        if (direct <= distance * 1.005) return new Route(List.of(a, b), direct);
        Route coarse = search(a, b, bounds, corridor, STEP, direct, Integer.MAX_VALUE);
        if (!Double.isFinite(coarse.cost()) && Double.isFinite(direct)) coarse = new Route(List.of(a, b), direct);
        // A narrow valley can lie entirely between the coarse grid lines.
        if (coarse.cost() > distance * 1.25 && this.climbs(coarse.points().isEmpty() ? List.of(a, b) : coarse.points())) {
            Route pass = search(a, b, bounds, corridor, PASS_STEP, coarse.cost(), PASS_SEARCH_LIMIT);
            if (pass.cost() < coarse.cost()) return pass;
        }
        return coarse;
    }

    private boolean climbs(List<BlockPos> line) {
        double reference = Math.max(this.terrain.apply(line.getFirst()).height(), this.terrain.apply(line.getLast()).height());
        for (int i = 1; i < line.size(); i++) {
            BlockPos from = line.get(i - 1), to = line.get(i);
            int samples = Math.max(1, (int) Math.ceil(CountyRoadCurves.distance(from, to) / PASS_STEP));
            for (int sample = 0; sample <= samples; sample++) {
                double fraction = (double) sample / samples;
                BlockPos point = from.offset((int) Math.round((to.getX() - from.getX()) * fraction), 0,
                        (int) Math.round((to.getZ() - from.getZ()) * fraction));
                Surface surface = this.terrain.apply(point);
                if (!surface.wet() && surface.height() > reference + 12) return true;
            }
        }
        return false;
    }

    private static Route search(BlockPos a, BlockPos b, BoundingBox bounds, Corridor corridor, int grid, double ceiling, int budget) {
        PriorityQueue<Step> open = new PriorityQueue<>(Comparator.comparingDouble(Step::estimate).thenComparing(Step::pos));
        Map<BlockPos, Double> scores = new HashMap<>();
        Map<BlockPos, BlockPos> previous = new HashMap<>();
        scores.put(a, 0.0);
        open.add(new Step(a, 0, CountyRoadCurves.distance(a, b)));
        for (int visited = 0; visited < budget && !open.isEmpty(); ) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            if ((visited & 127) == 0) WorldgenPriority.checkpoint();
            Step step = open.remove();
            BlockPos p = step.pos;
            if (step.estimate >= ceiling) break;
            if (step.travelled > scores.get(p)) continue;
            visited++;
            if (p.equals(b)) {
                List<BlockPos> path = new ArrayList<>();
                for (BlockPos at = b; at != null; at = previous.get(at)) path.add(at);
                return corridor.simplify(path.reversed(), scores);
            }
            int gx = Math.floorDiv(p.getX() + grid / 2, grid) * grid;
            int gz = Math.floorDiv(p.getZ() + grid / 2, grid) * grid;
            for (int i = 0; i < 10; i++) {
                BlockPos next;
                if (i == 9) {
                    if (Math.max(Math.abs(b.getX() - gx), Math.abs(b.getZ() - gz)) > grid * 1.5) continue;
                    next = b;
                } else next = new BlockPos(gx + (i % 3 - 1) * grid, 0, gz + (i / 3 - 1) * grid);
                if (p.equals(next) || !bounds.isInside(next)) continue;
                double remaining = CountyRoadCurves.distance(next, b);
                double best = scores.getOrDefault(next, Double.POSITIVE_INFINITY);
                double length = CountyRoadCurves.distance(p, next);
                if (step.travelled + length + remaining >= ceiling || step.travelled + length > best + BOUND_EPSILON)
                    continue;
                double edgeCap = Math.min(best, ceiling - remaining) - step.travelled;
                double cost = step.travelled + corridor.cost(p, next, edgeCap);
                if (cost >= best || cost + remaining >= ceiling) continue;
                scores.put(next, cost);
                previous.put(next, p);
                open.add(new Step(next, cost, cost + remaining));
            }
        }
        return Route.MISSING;
    }

    private final class Corridor {
        final List<BlockPos> walls;
        final List<Cluster> interiors;
        final List<BoundingBox> avoid;

        Corridor(List<BlockPos> walls, List<Cluster> interiors, List<BoundingBox> avoid) {
            this.walls = walls;
            this.interiors = interiors;
            this.avoid = avoid;
        }

        double cost(BlockPos a, BlockPos b) {
            return this.cost(a, b, Double.POSITIVE_INFINITY);
        }

        double cost(BlockPos a, BlockPos b, double ceiling) {
            for (BoundingBox box : this.avoid)
                if (CountyRoads.intersects(a, b, box.minX(), box.minZ(), box.maxX(), box.maxZ()))
                    return Double.POSITIVE_INFINITY;
            for (BlockPos wall : this.walls)
                if (CountyRoads.intersects(a, b, wall.getX() - COUNTY_CLEARANCE, wall.getZ() - COUNTY_CLEARANCE,
                        wall.getX() + COUNTY_CLEARANCE, wall.getZ() + COUNTY_CLEARANCE))
                    return Double.POSITIVE_INFINITY;
            for (Cluster cluster : this.interiors) if (cluster.crosses(a, b)) return Double.POSITIVE_INFINITY;
            if (onGrid(a) && onGrid(b)) {
                CountyRoads.Edge edge = CountyRoads.Edge.between(a.asLong(), b.asLong());
                Map<CountyRoads.Edge, Double> cache = CountyRoadCorridors.this.gridCosts;
                Double cached = cache.get(edge);
                if (cached != null) return cached;
                double cost = CountyRoadCorridors.this.terrainCost(a, b, ceiling);
                if (Double.isNaN(cost)) return Double.POSITIVE_INFINITY; // A later search may have a higher cap.
                cache.put(edge, cost);
                return cost;
            }
            double cost = CountyRoadCorridors.this.terrainCost(a, b, ceiling);
            return Double.isNaN(cost) ? Double.POSITIVE_INFINITY : cost;
        }

        Route simplify(List<BlockPos> path, Map<BlockPos, Double> scores) {
            List<BlockPos> line = new ArrayList<>(List.of(path.getFirst()));
            double total = 0;
            for (int i = 0; i < path.size() - 1; ) {
                BlockPos p = path.get(i);
                int j = path.size() - 1;
                double cost;
                for (; ; j--) {
                    double ceiling = j == i + 1 ? Double.POSITIVE_INFINITY : (scores.get(path.get(j)) - scores.get(p)) * 1.002;
                    cost = this.cost(p, path.get(j), ceiling);
                    if (j == i + 1 || cost <= ceiling) break;
                }
                total += cost;
                line.add(path.get(j));
                i = j;
            }
            return new Route(List.copyOf(line), total);
        }
    }

    private static boolean onGrid(BlockPos p) {
        return p.getX() % PASS_STEP == 0 && p.getZ() % PASS_STEP == 0;
    }

    double terrainCost(BlockPos a, BlockPos b) {
        return this.terrainCost(a, b, Double.POSITIVE_INFINITY);
    }

    private double terrainCost(BlockPos a, BlockPos b, double ceiling) {
        // Canonical orientation also fixes rounding at half-block boundaries.
        if (a.compareTo(b) > 0) return this.terrainCost(b, a, ceiling);
        int dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ();
        double length = Math.hypot(dx, dz);
        int samples = Math.max(1, (int) Math.ceil(length / SAMPLE));
        double stride = length / samples, cost = 0;
        Surface last = this.terrain.apply(a);
        if (!Double.isFinite(last.baseCost())) return Double.POSITIVE_INFINITY;
        for (int i = 0; i < samples; i++) {
            double t = (i + .5) / samples;
            Surface current = this.terrain.apply(a.offset((int) Math.round(t * dx), 0, (int) Math.round(t * dz)));
            if (!Double.isFinite(current.baseCost())) return Double.POSITIVE_INFINITY;
            cost += current.travelCost() * stride + last.gradeCost(current, i == 0 ? stride / 2 : stride);
            if (last.freshwater() != current.freshwater()) cost += WATER_ENTRY / 2;
            // Costs only grow. Stop rejected shortcuts without surveying the rest.
            if (cost > ceiling + BOUND_EPSILON) return Double.NaN;
            last = current;
        }
        Surface end = this.terrain.apply(b);
        if (!Double.isFinite(end.baseCost())) return Double.POSITIVE_INFINITY;
        return cost + last.gradeCost(end, stride / 2) + (end.freshwater() != last.freshwater() ? WATER_ENTRY / 2 : 0);
    }
}
