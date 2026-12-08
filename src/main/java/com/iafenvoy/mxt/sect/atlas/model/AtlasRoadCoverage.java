package com.iafenvoy.mxt.sect.atlas.model;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

import java.util.*;
import java.util.function.LongPredicate;
import java.util.function.Predicate;

public record AtlasRoadCoverage(List<AtlasRoadSegment> paved, List<AtlasRoadSegment> unpaved,
                                List<AtlasRoadSegment> ferries) {
    private static final int FORECAST_TOLERANCE = 18;
    private static final int MAX_FIT_SHIFT = 128;
    private static final int SHORE_SAMPLE_STEP = 8;

    public AtlasRoadCoverage(List<AtlasRoadSegment> paved, List<AtlasRoadSegment> unpaved) {
        this(paved, unpaved, List.of());
    }

    public static AtlasRoadCoverage forDisplay(List<AtlasRoadSegment> trace, List<Long> chunks, boolean showUnpaved) {
        AtlasRoadCoverage coverage = split(trace, chunks);
        return new AtlasRoadCoverage(coverage.paved(), showUnpaved ? coverage.unpaved() : List.of());
    }

    public static AtlasRoadCoverage forDisplay(List<AtlasRoadSegment> trace, List<AtlasRoadSegment> forecast,
                                               List<Long> chunks, boolean surveyed) {
        return forDisplay(trace, forecast, chunks, surveyed, List.of());
    }

    public static AtlasRoadCoverage forDisplay(List<AtlasRoadSegment> trace, List<AtlasRoadSegment> forecast,
                                               List<Long> chunks, boolean surveyed, Collection<AtlasFootprint> villages) {
        return forDisplay(trace, forecast, chunks, surveyed, villages, _ -> false);
    }

    public static AtlasRoadCoverage forDisplay(List<AtlasRoadSegment> trace, List<AtlasRoadSegment> forecast,
                                               List<Long> chunks, boolean surveyed, Collection<AtlasFootprint> villages,
                                               LongPredicate checked) {
        if (!surveyed && forecast.isEmpty()) return forDisplay(trace, chunks, false);
        List<AtlasRoadSegment> connected = AtlasVillageRoads.connect(trace, villages);
        List<AtlasRoadSegment> pending = remainingForecast(uncheckedCrossings(forecast, checked), connected);
        ArrayList<AtlasRoadSegment> pale = new ArrayList<>();
        for (AtlasRoadSegment segment : pending)
            splitSegment(segment, checked, false, List.of(), pale);
        return new AtlasRoadCoverage(connected.stream().filter(segment -> !segment.ferry()).toList(),
                List.copyOf(pale), trace.stream().filter(AtlasRoadSegment::ferry).toList());
    }

    private static List<AtlasRoadSegment> uncheckedCrossings(List<AtlasRoadSegment> forecast, LongPredicate checked) {
        ArrayList<AtlasRoadSegment> remaining = new ArrayList<>();
        for (int i = 0; i < forecast.size(); ) {
            AtlasRoadSegment first = forecast.get(i);
            if (!first.ferry()) {
                remaining.add(first);
                i++;
                continue;
            }
            int end = i + 1;
            while (end < forecast.size()) {
                AtlasRoadSegment previous = forecast.get(end - 1), next = forecast.get(end);
                if (!next.ferry() || previous.toX() != next.fromX() || previous.toZ() != next.fromZ()) break;
                end++;
            }
            AtlasRoadSegment last = forecast.get(end - 1);
            if (!checked.test(ChunkPos.pack(first.fromX() >> 4, first.fromZ() >> 4))
                    || !checked.test(ChunkPos.pack(last.toX() >> 4, last.toZ() >> 4)))
                remaining.addAll(forecast.subList(i, end));
            i = end;
        }
        return remaining;
    }

    public static List<AtlasRoadSegment> markFerryCrossings(List<AtlasRoadSegment> route, Predicate<BlockPos> ferryWater) {
        ArrayList<AtlasRoadSegment> marked = new ArrayList<>();
        for (AtlasRoadSegment leg : route) {
            if (leg.ferry()) {
                marked.add(leg);
                continue;
            }
            int dx = leg.toX() - leg.fromX(), dz = leg.toZ() - leg.fromZ();
            int samples = Math.max(1, (int) Math.ceil(Math.hypot(dx, dz) / SHORE_SAMPLE_STEP));
            BlockPos start = new BlockPos(leg.fromX(), 0, leg.fromZ());
            boolean wet = ferryWater.test(start);
            for (int i = 1; i <= samples; i++) {
                double fraction = (double) i / samples;
                boolean nextWet = ferryWater.test(roadPoint(leg, dx, dz, fraction));
                if (wet == nextWet) continue;
                double from = (double) (i - 1) / samples, to = fraction;
                for (int refine = SHORE_SAMPLE_STEP; refine > 1; refine /= 2) {
                    double middle = (from + to) * .5;
                    if (ferryWater.test(roadPoint(leg, dx, dz, middle)) == wet) from = middle;
                    else to = middle;
                }
                // Use the land-side column as the forecast landing.
                BlockPos shore = roadPoint(leg, dx, dz, wet ? to : from);
                addMarkedLeg(marked, start, shore, wet);
                start = shore;
                wet = nextWet;
            }
            addMarkedLeg(marked, start, new BlockPos(leg.toX(), 0, leg.toZ()), wet);
        }
        return List.copyOf(marked);
    }

    private static BlockPos roadPoint(AtlasRoadSegment leg, int dx, int dz, double fraction) {
        return new BlockPos(leg.fromX() + (int) Math.round(dx * fraction), 0, leg.fromZ() + (int) Math.round(dz * fraction));
    }

    private static void addMarkedLeg(List<AtlasRoadSegment> legs, BlockPos start, BlockPos end, boolean ferry) {
        if (!start.equals(end))
            legs.add(new AtlasRoadSegment(start.getX(), start.getZ(), end.getX(), end.getZ(), ferry));
    }

    private record Projection(int leg, double progress, int x, int z) {
    }

    private record BuiltInterval(Projection start, Projection end) {
    }

    private static List<AtlasRoadSegment> remainingForecast(List<AtlasRoadSegment> forecast, List<AtlasRoadSegment> built) {
        if (forecast.isEmpty() || built.isEmpty()) return forecast;
        List<BuiltInterval> intervals = new ArrayList<>();
        for (AtlasRoadSegment segment : built) {
            Projection start = project(forecast, segment.fromX(), segment.fromZ());
            Projection end = project(forecast, segment.toX(), segment.toZ());
            if (start == null || end == null) continue;
            if (order(start) > order(end)) intervals.add(new BuiltInterval(end, start));
            else if (order(start) < order(end)) intervals.add(new BuiltInterval(start, end));
        }
        intervals.sort(Comparator.comparingDouble(interval -> order(interval.start())));
        List<AtlasRoadSegment> remaining = new ArrayList<>();
        Projection cursor = boundary(forecast, 0, false);
        for (BuiltInterval interval : intervals) {
            if (order(interval.start()) > order(cursor) + .0001)
                appendForecast(remaining, forecast, cursor, interval.start());
            if (order(interval.end()) > order(cursor)) cursor = interval.end();
        }
        Projection finish = boundary(forecast, forecast.size() - 1, true);
        if (order(cursor) < order(finish)) appendForecast(remaining, forecast, cursor, finish);
        return remaining;
    }

    private static Projection project(List<AtlasRoadSegment> forecast, int x, int z) {
        Projection best = null;
        double minimum = MAX_FIT_SHIFT * MAX_FIT_SHIFT;
        for (int i = 0; i < forecast.size(); i++) {
            AtlasRoadSegment leg = forecast.get(i);
            double dx = leg.toX() - leg.fromX(), dz = leg.toZ() - leg.fromZ(), length = dx * dx + dz * dz;
            if (length == 0) continue;
            double px = x - leg.fromX(), pz = z - leg.fromZ();
            double t = Math.clamp((px * dx + pz * dz) / length, 0, 1);
            double rx = px - t * dx, rz = pz - t * dz, distance = rx * rx + rz * rz;
            if (distance < minimum) {
                minimum = distance;
                best = new Projection(i, t, x, z);
            }
        }
        return best;
    }

    private static double order(Projection point) {
        return point.leg() + point.progress();
    }

    private static Projection boundary(List<AtlasRoadSegment> forecast, int index, boolean end) {
        AtlasRoadSegment leg = forecast.get(index);
        return end ? new Projection(index, 1, leg.toX(), leg.toZ()) : new Projection(index, 0, leg.fromX(), leg.fromZ());
    }

    private static void appendForecast(List<AtlasRoadSegment> result, List<AtlasRoadSegment> forecast, Projection start, Projection end) {
        for (int i = start.leg(); i <= end.leg(); i++) {
            AtlasRoadSegment leg = forecast.get(i);
            if (i == start.leg() && start.progress() == 1 && i < end.leg() || i == end.leg() && end.progress() == 0 && i > start.leg())
                continue;
            int x1 = i == start.leg() ? start.x() : leg.fromX(), z1 = i == start.leg() ? start.z() : leg.fromZ();
            int x2 = i == end.leg() ? end.x() : leg.toX(), z2 = i == end.leg() ? end.z() : leg.toZ();
            if (x1 != x2 || z1 != z2) result.add(new AtlasRoadSegment(x1, z1, x2, z2, leg.ferry()));
        }
    }

    public static Map<Long, AtlasRoadSegment> byChunk(AtlasRoadSegment segment) {
        int dx = segment.toX() - segment.fromX(), dz = segment.toZ() - segment.fromZ();
        ArrayList<Double> boundaries = new ArrayList<>(List.of(0.0, 1.0));
        crossings(segment.fromX(), segment.toX(), boundaries);
        crossings(segment.fromZ(), segment.toZ(), boundaries);
        boundaries.sort(Double::compare);
        Map<Long, AtlasRoadSegment> result = new LinkedHashMap<>();
        for (int i = 1; i < boundaries.size(); i++) {
            double from = boundaries.get(i - 1), to = boundaries.get(i);
            if (to <= from) continue;
            double middle = (from + to) * .5;
            int x = (int) Math.floor(segment.fromX() + dx * middle), z = (int) Math.floor(segment.fromZ() + dz * middle);
            int x1 = segment.fromX() + (int) Math.round(dx * from), z1 = segment.fromZ() + (int) Math.round(dz * from);
            int x2 = segment.fromX() + (int) Math.round(dx * to), z2 = segment.fromZ() + (int) Math.round(dz * to);
            if (x1 != x2 || z1 != z2)
                result.put(ChunkPos.pack(x >> 4, z >> 4), new AtlasRoadSegment(x1, z1, x2, z2, segment.ferry()));
        }
        return result;
    }

    public static List<AtlasRoadSegment> simplifyForecast(List<AtlasRoadSegment> trace) {
        if (trace.size() < 2) return trace;
        ArrayList<AtlasRoadSegment> result = new ArrayList<>();
        for (int start = 0; start < trace.size(); ) {
            AtlasRoadSegment segment = trace.get(start);
            int end = start + 1;
            if (!segment.ferry()) {
                while (end < trace.size()) {
                    AtlasRoadSegment previous = trace.get(end - 1);
                    AtlasRoadSegment next = trace.get(end);
                    if (next.ferry() || previous.toX() != next.fromX() || previous.toZ() != next.fromZ()) break;
                    end++;
                }
            }
            if (end == start + 1) result.add(segment);
            else simplifyRun(trace, start, end, result);
            start = end;
        }
        return List.copyOf(result);
    }

    private record Range(int start, int end) {
    }

    private static void simplifyRun(List<AtlasRoadSegment> trace, int start, int end, List<AtlasRoadSegment> output) {
        ArrayDeque<Range> ranges = new ArrayDeque<>();
        ranges.push(new Range(start, end));
        while (!ranges.isEmpty()) {
            Range range = ranges.pop();
            AtlasRoadSegment first = trace.get(range.start());
            AtlasRoadSegment last = trace.get(range.end() - 1);
            double dx = (double) last.toX() - first.fromX(), dz = (double) last.toZ() - first.fromZ();
            double lengthSquared = dx * dx + dz * dz;
            double farthest = FORECAST_TOLERANCE * FORECAST_TOLERANCE;
            int split = -1;
            for (int i = range.start(); i < range.end() - 1; i++) {
                AtlasRoadSegment point = trace.get(i);
                double x = (double) point.toX() - first.fromX(), z = (double) point.toZ() - first.fromZ();
                double t = lengthSquared == 0 ? 0 : Math.clamp((x * dx + z * dz) / lengthSquared, 0, 1);
                double offX = x - t * dx, offZ = z - t * dz;
                double distance = offX * offX + offZ * offZ;
                if (distance > farthest) {
                    farthest = distance;
                    split = i + 1;
                }
            }
            if (split >= 0) {
                ranges.push(new Range(split, range.end()));
                ranges.push(new Range(range.start(), split));
            } else if (lengthSquared > 0) {
                output.add(new AtlasRoadSegment(first.fromX(), first.fromZ(), last.toX(), last.toZ()));
            } else {
                output.addAll(trace.subList(range.start(), range.end()));
            }
        }
    }

    public static AtlasRoadCoverage split(List<AtlasRoadSegment> trace, List<Long> chunks) {
        if (chunks.isEmpty()) return new AtlasRoadCoverage(List.of(), trace);
        HashSet<Long> visited = new HashSet<>(chunks);
        ArrayList<AtlasRoadSegment> paved = new ArrayList<>();
        ArrayList<AtlasRoadSegment> unpaved = new ArrayList<>();
        for (AtlasRoadSegment segment : trace) splitSegment(segment, visited::contains, true, paved, unpaved);
        return new AtlasRoadCoverage(paved, unpaved);
    }

    private static void splitSegment(AtlasRoadSegment segment, LongPredicate coveredChunk, boolean keepCovered,
                                     List<AtlasRoadSegment> coveredParts, List<AtlasRoadSegment> remainingParts) {
        if (segment.ferry()) {
            remainingParts.add(segment);
            return;
        }
        int dx = segment.toX() - segment.fromX(), dz = segment.toZ() - segment.fromZ();
        if (dx == 0 && dz == 0) return;
        ArrayList<Double> boundaries = new ArrayList<>(List.of(0.0, 1.0));
        crossings(segment.fromX(), segment.toX(), boundaries);
        crossings(segment.fromZ(), segment.toZ(), boundaries);
        boundaries.sort(Double::compare);
        double start = 0;
        boolean covered = false;
        for (int i = 1; i < boundaries.size(); i++) {
            double from = boundaries.get(i - 1), to = boundaries.get(i);
            if (to <= from) continue;
            double middle = (from + to) * .5;
            int x = (int) Math.floor(segment.fromX() + dx * middle), z = (int) Math.floor(segment.fromZ() + dz * middle);
            boolean nextCovered = coveredChunk.test(ChunkPos.pack(x >> 4, z >> 4));
            if (covered == nextCovered) continue;
            if (!covered || keepCovered) append(covered ? coveredParts : remainingParts, segment, start, from);
            start = from;
            covered = nextCovered;
        }
        if (!covered || keepCovered) append(covered ? coveredParts : remainingParts, segment, start, 1);
    }

    private static void crossings(int from, int to, List<Double> boundaries) {
        int min = Math.min(from, to), max = Math.max(from, to);
        for (int point = (Math.floorDiv(min, 16) + 1) * 16; point < max; point += 16)
            boundaries.add((point - from) / (double) (to - from));
    }

    private static void append(List<AtlasRoadSegment> output, AtlasRoadSegment segment, double from, double to) {
        if (from >= to) return;
        if (from == 0 && to == 1) {
            output.add(segment);
            return;
        }
        int dx = segment.toX() - segment.fromX(), dz = segment.toZ() - segment.fromZ();
        int x1 = segment.fromX() + (int) Math.round(dx * from), z1 = segment.fromZ() + (int) Math.round(dz * from);
        int x2 = segment.fromX() + (int) Math.round(dx * to), z2 = segment.fromZ() + (int) Math.round(dz * to);
        if (x1 != x2 || z1 != z2) output.add(new AtlasRoadSegment(x1, z1, x2, z2, segment.ferry()));
    }
}
