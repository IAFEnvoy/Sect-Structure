package com.iafenvoy.mxt.sect.world.structure.county;

import net.minecraft.core.BlockPos;

import java.util.*;
import java.util.function.Predicate;

/**
 * Give sustained parallel approaches a common physical centerline before planarizing the road graph.
 */
final class CountyParallelRoads {
    private static final int GAP = CountyRoadMerge.MAX_SEPARATION, LEAD = 48, MIN_SHARED = 64;
    private static final double MIN_COS = Math.cos(Math.toRadians(20));

    private record Leg(int route, int index, BlockPos a, BlockPos b, double length, TreeSet<BlockPos> cuts) {
        Leg(int route, int index, BlockPos a, BlockPos b) {
            this(route, index, a, b, CountyRoadCurves.distance(a, b),
                    new TreeSet<>(Comparator.<BlockPos>comparingDouble(a::distSqr).thenComparing(BlockPos::compareTo)));
        }

        BlockPos at(double t) {
            return this.a.offset((int) Math.round(t * (this.b.getX() - this.a.getX())), 0, (int) Math.round(t * (this.b.getZ() - this.a.getZ())));
        }

        double project(BlockPos p) {
            return ((double) (p.getX() - this.a.getX()) * (this.b.getX() - this.a.getX())
                    + (double) (p.getZ() - this.a.getZ()) * (this.b.getZ() - this.a.getZ())) / (this.length * this.length);
        }

        double offset(BlockPos p) {
            return ((double) (p.getZ() - this.a.getZ()) * (this.b.getX() - this.a.getX())
                    - (double) (p.getX() - this.a.getX()) * (this.b.getZ() - this.a.getZ())) / this.length;
        }
    }

    private record Shared(Leg trunk, BlockPos enter, BlockPos exit, BlockPos before, BlockPos after, double length) {
    }

    static List<List<BlockPos>> merge(Collection<List<BlockPos>> routes, CountyRoadCorridors corridors, Predicate<BlockPos> dry) {
        List<List<BlockPos>> paths = List.copyOf(routes);
        List<Leg> legs = new ArrayList<>();
        for (int r = 0; r < paths.size(); r++) {
            List<BlockPos> line = paths.get(r);
            for (int i = 1; i < line.size(); i++) legs.add(new Leg(r, i, line.get(i - 1), line.get(i)));
        }
        // An outer lane can be in range of only one neighbor. Prefer the lane that can carry
        // the most shared distance, so three parallel approaches can all use the middle road.
        Map<Leg, Double> sharedLength = new IdentityHashMap<>();
        for (Leg trunk : legs) {
            if (trunk.length < MIN_SHARED) continue;
            double sum = 0;
            for (Leg other : legs) {
                if (other.route == trunk.route || other.length < MIN_SHARED) continue;
                Shared shared = overlap(other, trunk);
                if (shared != null) sum += shared.length;
            }
            sharedLength.put(trunk, sum);
        }
        legs.sort(Comparator.<Leg>comparingDouble(l -> sharedLength.getOrDefault(l, 0.0)).reversed()
                .thenComparing(Comparator.comparingDouble(Leg::length).reversed()).thenComparing(Leg::a).thenComparing(Leg::b));
        List<Leg> trunks = new ArrayList<>();
        Map<Leg, Shared> joins = new IdentityHashMap<>();
        for (Leg leg : legs) {
            if (leg.length < MIN_SHARED) break;
            Shared best = null;
            for (Leg trunk : trunks) {
                if (trunk.route == leg.route) continue;
                Shared next = overlap(leg, trunk);
                if (next == null || best != null && next.length <= best.length) continue;
                List<BlockPos> line = paths.get(leg.route);
                if (corridors.canShare(List.of(next.before, next.enter, next.exit, next.after),
                        line.getFirst(), line.getLast(), dry)) best = next;
            }
            if (best == null) trunks.add(leg);
            else {
                best.trunk.cuts.add(best.enter);
                best.trunk.cuts.add(best.exit);
                joins.put(leg, best);
            }
        }
        if (joins.isEmpty()) return paths;
        legs.sort(Comparator.comparingInt(Leg::route).thenComparingInt(Leg::index));
        List<List<BlockPos>> result = new ArrayList<>();
        for (List<BlockPos> path : paths) result.add(new ArrayList<>(List.of(path.getFirst())));
        for (Leg leg : legs) {
            List<BlockPos> path = result.get(leg.route);
            Shared join = joins.get(leg);
            if (join == null) leg.cuts.forEach(p -> append(path, p));
            else {
                append(path, join.before);
                NavigableSet<BlockPos> cuts = join.trunk.cuts;
                if (cuts.comparator().compare(join.enter, join.exit) > 0) cuts = cuts.descendingSet();
                for (BlockPos point : cuts.subSet(join.enter, true, join.exit, true)) append(path, point);
                append(path, join.after);
            }
            append(path, leg.b);
        }
        return result;
    }

    private static Shared overlap(Leg leg, Leg trunk) {
        if (!CountyRoads.intersects(leg.a, leg.b, Math.min(trunk.a.getX(), trunk.b.getX()) - GAP,
                Math.min(trunk.a.getZ(), trunk.b.getZ()) - GAP, Math.max(trunk.a.getX(), trunk.b.getX()) + GAP,
                Math.max(trunk.a.getZ(), trunk.b.getZ()) + GAP)) return null;
        double p = trunk.project(leg.a), q = trunk.project(leg.b);
        if (Math.abs(q - p) * trunk.length < MIN_COS * leg.length) return null;
        double lo = Math.max(0, Math.min(-p / (q - p), (1 - p) / (q - p)));
        double hi = Math.min(1, Math.max(-p / (q - p), (1 - p) / (q - p)));
        double x = trunk.offset(leg.a), y = trunk.offset(leg.b);
        if (Math.abs(x - y) < 1e-8) {
            if (Math.abs(x) > GAP) return null;
        } else {
            double a = (-GAP - x) / (y - x), b = (GAP - x) / (y - x);
            lo = Math.max(lo, Math.min(a, b));
            hi = Math.min(hi, Math.max(a, b));
        }
        boolean sameStart = leg.a.equals(trunk.a) || leg.a.equals(trunk.b);
        boolean sameEnd = leg.b.equals(trunk.a) || leg.b.equals(trunk.b);
        if (!sameStart) lo = Math.max(lo, LEAD / leg.length);
        if (!sameEnd) hi = Math.min(hi, 1 - LEAD / leg.length);
        double length = (hi - lo) * leg.length;
        if (length < MIN_SHARED) return null;
        BlockPos enter = trunk.at(p + (q - p) * lo), exit = trunk.at(p + (q - p) * hi);
        return new Shared(trunk, enter, exit, leg.at(Math.max(0, lo - LEAD / leg.length)),
                leg.at(Math.min(1, hi + LEAD / leg.length)), length);
    }

    private static void append(List<BlockPos> path, BlockPos p) {
        if (!path.getLast().equals(p)) path.add(p);
    }
}
