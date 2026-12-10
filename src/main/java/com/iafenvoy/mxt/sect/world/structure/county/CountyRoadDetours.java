package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain.Ground;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.Predicate;

final class CountyRoadDetours {
    private static final int STEP = 12, SEARCH_LIMIT = 4200, SAMPLE_SPACING = 8, SURVEY_REACH = 64;
    private static final int SHORE_STEP = 4, SHORE_REACH = 36, SHORE_SEARCH_LIMIT = 1800;
    static final int BRIDGE_START_COST = 512, BRIDGE_ROW_COST = 24;

    private CountyRoadDetours() {
    }

    private record Node(BlockPos pos, double cost, double rank, Node previous) {
    }

    private record Surface(double height, double depth, int relief) {
    }

    static double score(List<BlockPos> path, CultivationRealmPlan geography, Predicate<BlockPos> allowed) {
        double wetSpan = 0, score = 0, previous = Double.NaN;
        BlockPos first = path.getFirst();
        BlockPos last = path.getLast();
        double reference = Math.max(elevation(geography.sample(first.getX(), first.getZ())),
                elevation(geography.sample(last.getX(), last.getZ())));
        for (int i = 1; i < path.size(); i++) {
            BlockPos start = path.get(i - 1), end = path.get(i);
            double length = CountyRoadCurves.distance(start, end);
            int samples = Math.max(1, (int) Math.ceil(length / SAMPLE_SPACING));
            double step = length / samples;
            for (int sample = 0; sample < samples; sample++) {
                BlockPos p = between(start, end, (sample + .5) / samples);
                if (!allowed.test(p)) return Double.POSITIVE_INFINITY;
                CultivationRealmPlan.Column column = geography.sample(p.getX(), p.getZ());
                double level = elevation(column);
                double depth = depth(column);
                boolean enteringWater = wetSpan == 0;
                wetSpan = depth > .5 ? wetSpan + step : 0;
                if (depth > SectStairway.MAX_COUNTY_BRIDGE_DEPTH + 2 || wetSpan > SectStairway.MAX_COUNTY_BRIDGE_LENGTH + SAMPLE_SPACING)
                    return Double.POSITIVE_INFINITY;
                if (wetSpan > 0) score += waterCost(step, enteringWater ? 0 : depth, depth);
                else score += step * CountyRoadContours.heightCost(level, reference);
                if (!Double.isNaN(previous)) {
                    double change = Math.abs(previous - level);
                    score += Math.max(0, change - step * .3) * 5;
                    if (wetSpan == 0 && enteringWater) score += change;
                }
                previous = level;
            }
            score += length;
        }
        return score;
    }

    static List<BlockPos> find(BlockPos from, Direction fromOutward, BlockPos to, Direction toOutward, CultivationRealmPlan geography, @Nullable Ground survey, Predicate<BlockPos> allowed) {
        return find(from, fromOutward, to, toOutward, geography, survey, allowed, STEP);
    }

    static List<BlockPos> find(BlockPos from, Direction fromOutward, BlockPos to, Direction toOutward, CultivationRealmPlan geography, @Nullable Ground survey, Predicate<BlockPos> allowed, int grid) {
        return find(from, fromOutward, to, toOutward, geography, survey, allowed, grid, false);
    }

    static List<BlockPos> findDry(BlockPos from, Direction fromOutward, BlockPos to, Direction toOutward, CultivationRealmPlan geography, Predicate<BlockPos> allowed) {
        return find(from, fromOutward, to, toOutward, geography, null, allowed, STEP, true);
    }

    static List<BlockPos> alongShore(BlockPos from, BlockPos to, List<BlockPos> crossing, Ground ground, Predicate<BlockPos> allowed) {
        if (from.atY(0).equals(to.atY(0))) return List.of();
        BoundingBox bounds = BoundingBox.encapsulatingPositions(crossing).orElseThrow()
                .inflatedBy(SHORE_REACH, 0, SHORE_REACH);
        Map<BlockPos, Boolean> dry = new HashMap<>();
        Predicate<BlockPos> walkable = p -> dry.computeIfAbsent(p, point -> bounds.isInside(point.atY(0))
                && wideDry(point, ground, allowed));
        BlockPos start = from.atY(0), finish = to.atY(0);
        if (!walkable.test(start) || !walkable.test(finish)) return List.of();
        double limit = CountyRoadCurves.distance(start, finish) * 1.35 + 28;
        Map<BlockPos, Double> best = new HashMap<>();
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(Node::rank).thenComparing(Node::pos));
        best.put(start, 0.0);
        open.add(new Node(start, 0, CountyRoadCurves.distance(start, finish), null));
        for (int visits = 0; visits < SHORE_SEARCH_LIMIT && !open.isEmpty(); visits++) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            Node node = open.remove();
            BlockPos pos = node.pos();
            if (node.cost() != best.get(pos)) continue;
            double remaining = CountyRoadCurves.distance(pos, finish);
            if (remaining <= SHORE_STEP * 1.6 && Double.isFinite(shoreEdge(pos, finish, ground, walkable))) {
                List<BlockPos> line = simplifyShore(new Node(finish, node.cost(), node.rank(), node), from, to, ground, walkable);
                if (CountyRoadCurves.length(line) <= limit) return line;
            }
            for (int dz = -SHORE_STEP; dz <= SHORE_STEP; dz += SHORE_STEP) {
                for (int dx = -SHORE_STEP; dx <= SHORE_STEP; dx += SHORE_STEP) {
                    if (dx == 0 && dz == 0) continue;
                    BlockPos next = pos.offset(dx, 0, dz);
                    double distance = CountyRoadCurves.distance(start, next) + CountyRoadCurves.distance(next, finish);
                    if (distance > limit) continue;
                    double edge = shoreEdge(pos, next, ground, walkable);
                    double turn = node.previous() != null && bends(node.previous().pos(), pos, next) ? 2 : 0;
                    double cost = node.cost() + edge + turn;
                    if (cost >= best.getOrDefault(next, Double.POSITIVE_INFINITY)) continue;
                    best.put(next, cost);
                    open.add(new Node(next, cost, cost + CountyRoadCurves.distance(next, finish), node));
                }
            }
        }
        return List.of();
    }

    private static boolean wideDry(BlockPos point, Ground ground, Predicate<BlockPos> allowed) {
        int reach = SectStairway.COUNTY_ROAD_HALF_WIDTH;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                BlockPos lane = point.offset(dx, 0, dz);
                if (!allowed.test(lane) || ground.waterDepth(lane.getX(), lane.getZ()) > 0) return false;
            }
        }
        return true;
    }

    private static double shoreEdge(BlockPos from, BlockPos to, Ground ground, Predicate<BlockPos> walkable) {
        double distance = CountyRoadCurves.distance(from, to);
        int steps = Math.max(1, (int) Math.ceil(distance / 2));
        int height = ground.at(from.getX(), from.getZ());
        double climb = 0;
        for (int step = 1; step <= steps; step++) {
            BlockPos point = between(from, to, (double) step / steps);
            if (!walkable.test(point)) return Double.POSITIVE_INFINITY;
            int y = ground.at(point.getX(), point.getZ());
            int change = Math.abs(y - height);
            if (change > 3) return Double.POSITIVE_INFINITY;
            climb += change * change;
            height = y;
        }
        return distance + climb;
    }

    private static List<BlockPos> simplifyShore(Node end, BlockPos from, BlockPos to, Ground ground, Predicate<BlockPos> walkable) {
        List<BlockPos> reversed = new ArrayList<>();
        for (Node node = end; node != null; node = node.previous()) reversed.add(node.pos());
        List<BlockPos> line = reversed.reversed();
        List<BlockPos> points = new ArrayList<>(List.of(from));
        for (int i = 0; i + 1 < line.size(); ) {
            int next = i + 1;
            double original = 0;
            for (int j = i + 1; j < Math.min(line.size(), i + 13); j++) {
                original += shoreEdge(line.get(j - 1), line.get(j), ground, walkable);
                if (shoreEdge(line.get(i), line.get(j), ground, walkable) <= original + 2) next = j;
            }
            points.add(next + 1 == line.size() ? to : line.get(next));
            i = next;
        }
        return points;
    }

    private static List<BlockPos> find(BlockPos from, Direction fromOutward, BlockPos to, Direction toOutward, CultivationRealmPlan geography, @Nullable Ground survey, Predicate<BlockPos> allowed, int grid, boolean dry) {
        BlockPos start = from.atY(0), finish = to.atY(0);
        if (!allowed.test(start) || !allowed.test(finish)) return List.of();
        double reference = Math.max(from.getY(), to.getY());
        Map<Long, Double> costs = new HashMap<>();
        Map<Long, Surface> heights = new HashMap<>();
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(Node::rank).thenComparing(Node::pos));
        open.add(new Node(start, 0, CountyRoadCurves.distance(start, finish), null));
        costs.put(key(start), 0.0);
        int budget = dry ? SEARCH_LIMIT / 2 : SEARCH_LIMIT;
        for (int visits = 0; visits < budget && !open.isEmpty(); visits++) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            Node node = open.remove();
            BlockPos pos = node.pos();
            if (node.cost() != costs.get(key(pos))) continue;
            if (pos.equals(finish)) return compress(node, finish);
            Surface before = heights.computeIfAbsent(key(pos), _ -> surface(pos, start, finish, geography, survey));
            if (CountyRoadCurves.distance(pos, finish) <= grid * 1.6 && onOutwardSide(finish, toOutward, pos)) {
                double tail = score(List.of(pos, finish), geography, dry
                        ? point -> allowed.test(point) && depth(geography.sample(point.getX(), point.getZ())) == 0 : allowed);
                double cost = node.cost() + tail;
                if (cost < costs.getOrDefault(key(finish), Double.POSITIVE_INFINITY)) {
                    costs.put(key(finish), cost);
                    open.add(new Node(finish, cost, cost, node));
                }
            }
            for (int dz = -grid; dz <= grid; dz += grid)
                for (int dx = -grid; dx <= grid; dx += grid) {
                    if (dx == 0 && dz == 0) continue;
                    BlockPos next = pos.offset(dx, 0, dz), mid = between(pos, next, .5);
                    if (node.previous() == null && !onOutwardSide(start, fromOutward, next)) continue;
                    if (next.equals(finish)) continue;
                    if (!allowed.test(next) || !allowed.test(mid)) continue;
                    if (grid < STEP && (!allowed.test(between(pos, next, .25)) || !allowed.test(between(pos, next, .75))))
                        continue;
                    Surface after = heights.computeIfAbsent(key(next), _ -> surface(next, start, finish, geography, survey));
                    Surface middle = heights.computeIfAbsent(key(mid), _ -> surface(mid, start, finish, geography, survey));
                    if (Math.max(middle.depth(), after.depth()) > (dry ? 0 : SectStairway.MAX_COUNTY_BRIDGE_DEPTH + 2))
                        continue;
                    double step = Math.hypot(dx, dz);
                    double grade = Math.max(0, Math.abs(before.height() - after.height()) - step * .23);
                    double roughness = Math.max(0, after.relief() - 4);
                    double turn = node.previous() != null && (pos.getX() - node.previous().pos().getX() != dx
                            || pos.getZ() - node.previous().pos().getZ() != dz) ? 7 : 0;
                    double bridge = waterCost(step / 2, before.depth(), middle.depth())
                            + waterCost(step / 2, middle.depth(), after.depth());
                    double altitude = landCost(step / 2, before, middle, reference) + landCost(step / 2, middle, after, reference);
                    double cost = node.cost() + step + grade * grade + roughness * roughness + bridge + altitude + turn;
                    long key = key(next);
                    if (cost >= costs.getOrDefault(key, Double.POSITIVE_INFINITY)) continue;
                    costs.put(key, cost);
                    open.add(new Node(next, cost, cost + CountyRoadCurves.distance(next, finish), node));
                }
        }
        return List.of();
    }

    private static double waterCost(double distance, double previousDepth, double depth) {
        if (depth == 0) return 0;
        return distance * (BRIDGE_ROW_COST + depth * .15) + (previousDepth == 0 ? BRIDGE_START_COST : 0);
    }

    private static double landCost(double distance, Surface from, Surface to, double reference) {
        if (to.depth() > 0) return 0;
        return distance * CountyRoadContours.heightCost(to.height(), reference)
                + (from.depth() == 0 ? Math.abs(from.height() - to.height()) : 0);
    }

    static boolean onOutwardSide(BlockPos gate, Direction outward, BlockPos approach) {
        return (approach.getX() - gate.getX()) * outward.getStepX()
                + (approach.getZ() - gate.getZ()) * outward.getStepZ() >= 0;
    }

    private static Surface surface(BlockPos pos, BlockPos start, BlockPos finish, CultivationRealmPlan geography,
                                   @Nullable Ground terrain) {
        int x = pos.getX(), z = pos.getZ();
        if (terrain != null && (pos.distSqr(start) <= SURVEY_REACH * SURVEY_REACH || pos.distSqr(finish) <= SURVEY_REACH * SURVEY_REACH)) {
            int height = terrain.at(x, z), low = height, high = height;
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                int neighbor = terrain.at(x + direction.getStepX(), z + direction.getStepZ());
                low = Math.min(low, neighbor);
                high = Math.max(high, neighbor);
            }
            return new Surface(height, terrain.waterDepth(x, z), high - low);
        }
        CultivationRealmPlan.Column column = geography.sample(x, z);
        double height = elevation(column);
        return new Surface(height, depth(column), 0);
    }

    private static List<BlockPos> compress(Node last, BlockPos finish) {
        List<BlockPos> reverse = new ArrayList<>();
        reverse.add(finish);
        for (Node node = last; node != null; node = node.previous()) {
            BlockPos pos = node.pos();
            if (pos.equals(reverse.getLast())) continue;
            Node previous = node.previous();
            if (previous == null || bends(previous.pos(), pos, reverse.getLast())) reverse.add(pos);
        }
        return List.copyOf(reverse.reversed());
    }

    private static boolean bends(BlockPos a, BlockPos b, BlockPos c) {
        int ax = b.getX() - a.getX(), az = b.getZ() - a.getZ();
        int bx = c.getX() - b.getX(), bz = c.getZ() - b.getZ();
        return ax * bz != az * bx || ax * bx + az * bz <= 0;
    }

    private static double elevation(CultivationRealmPlan.Column column) {
        return Math.max(column.floor(), column.waterLevel() - 1);
    }

    private static double depth(CultivationRealmPlan.Column column) {
        return column.waterLevel() == 0 ? 0 : Math.max(1, column.waterLevel() - 1 - column.floor());
    }

    private static BlockPos between(BlockPos from, BlockPos to, double t) {
        return from.offset((int) Math.round((to.getX() - from.getX()) * t), 0, (int) Math.round((to.getZ() - from.getZ()) * t));
    }

    private static long key(BlockPos pos) {
        return ChunkPos.pack(pos.getX(), pos.getZ());
    }
}
