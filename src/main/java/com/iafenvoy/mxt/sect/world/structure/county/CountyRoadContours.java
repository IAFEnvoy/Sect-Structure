package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain.Ground;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.Predicate;

final class CountyRoadContours {
    private static final int SURVEY_STEP = 10, BANK_BUFFER = 18;
    private static final double STEEP_GRADE = .36, TARGET_GRADE = .24;
    private static final int ALTITUDE_MARGIN = 6;

    private CountyRoadContours() {
    }

    static Ground surveyGround(CultivationRealmPlan geography) {
        return new Ground() {
            private final Long2LongOpenHashMap heights = new Long2LongOpenHashMap();

            private long height(int x, int z) {
                return this.heights.computeIfAbsent(ChunkPos.pack(x, z), _ -> {
                    CultivationRealmPlan.Column column = geography.sample(x, z);
                    int floor = Mth.floor(column.floor());
                    return (long) Math.max(floor, column.waterLevel() > 0 ? column.waterLevel() - 1 : floor) << 32
                            | Integer.toUnsignedLong(floor);
                });
            }

            @Override
            public int at(int x, int z) {
                return (int) (this.height(x, z) >> 32);
            }

            @Override
            public int solidAt(int x, int z) {
                return (int) this.height(x, z);
            }
        };
    }

    record Survey(List<BlockPos> controls, boolean needsDetour) {
    }

    private record Sample(BlockPos point, int height, boolean dry) {
    }

    private record Window(int segment, BlockPos from, BlockPos to, double grade) {
    }

    static Survey follow(List<BlockPos> path, Ground ground, Predicate<BlockPos> clear, boolean surveyCut) {
        if (path.size() < 2) return new Survey(path, false);
        List<Window> windows = new ArrayList<>();
        Map<Long, Sample> samples = new HashMap<>();
        int reference = Math.max(sample(path.getFirst(), ground, samples).height(), sample(path.getLast(), ground, samples).height());
        for (int i = 1; i < path.size(); i++) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            BlockPos from = path.get(i - 1), to = path.get(i);
            double length = CountyRoadCurves.distance(from, to);
            if (length < 20) continue;
            int steps = (int) Math.ceil(length / SURVEY_STEP);
            List<Sample> line = new ArrayList<>(steps + 1);
            for (int j = 0; j <= steps; j++)
                line.add(sample(offset(from, to, length, j / (double) steps, 0), ground, samples));
            findWindows(i, line, ground, samples, surveyCut, reference, windows);
        }
        if (windows.isEmpty()) return new Survey(path, false);
        Map<Window, List<BlockPos>> changes = new HashMap<>();
        for (Window window : windows) {
            List<BlockPos> detour = traverse(window, ground, clear, samples, surveyCut, reference);
            if (!detour.isEmpty()) changes.put(window, detour);
        }
        if (changes.isEmpty()) return new Survey(path, true);
        // Restore route order, including near gates and beside bridge approaches.
        windows.sort(Comparator.comparingInt(Window::segment).thenComparingDouble(window ->
                CountyRoadCurves.distance(path.get(window.segment() - 1), window.from())));
        List<BlockPos> result = new ArrayList<>();
        result.add(path.getFirst());
        int next = 0;
        for (int i = 1; i < path.size(); i++) {
            while (next < windows.size() && windows.get(next).segment() == i) {
                for (BlockPos point : changes.getOrDefault(windows.get(next++), List.of()))
                    if (!point.atY(0).equals(result.getLast().atY(0))) result.add(point);
            }
            BlockPos end = path.get(i);
            if (end.atY(0).equals(result.getLast().atY(0))) result.set(result.size() - 1, end);
            else result.add(end);
        }
        return new Survey(result, true);
    }

    private static void findWindows(int segment, List<Sample> line, Ground ground, Map<Long, Sample> samples,
                                    boolean surveyCut, int reference, List<Window> output) {
        BlockPos from = line.getFirst().point(), to = line.getLast().point();
        Direction heading = heading(from, to);
        int first = -1, last = -1;
        double peak = 0;
        for (int i = 1; i <= line.size(); i++) {
            boolean dry = i < line.size() && line.get(i - 1).dry() && line.get(i).dry();
            double grade = dry ? grade(line.get(i - 1), line.get(i)) : 0;
            if (dry && Math.min(line.get(i - 1).height(), line.get(i).height()) > reference + ALTITUDE_MARGIN)
                grade = Math.max(grade, STEEP_GRADE);
            if (dry && surveyCut && crossfall(line.get(i).point(), heading, ground, samples) > 0)
                grade = Math.max(grade, .5);
            if (first >= 0 && (!dry || i - last > 4)) {
                addWindow(segment, line, first, last, peak, output);
                first = -1;
                peak = 0;
            }
            if (grade < STEEP_GRADE) continue;
            if (first < 0) first = i - 1;
            last = i;
            peak = Math.max(peak, grade);
        }
    }

    private static void addWindow(int segment, List<Sample> line, int first, int last, double peak, List<Window> output) {
        if (first + 1 == last && peak < .5) return;
        int from = first, to = last;
        while (from > Math.max(0, first - 2) && line.get(from - 1).dry()) from--;
        while (to < Math.min(line.size() - 1, last + 2) && line.get(to + 1).dry()) to++;
        while (from < to && from > 0 && !clearOfWater(line, from, -1)) from++;
        while (to > from && to < line.size() - 1 && !clearOfWater(line, to, 1)) to--;
        if (CountyRoadCurves.distance(line.get(from).point(), line.get(to).point()) >= 20)
            output.add(new Window(segment, line.get(from).point(), line.get(to).point(), peak));
    }

    private static boolean clearOfWater(List<Sample> line, int index, int direction) {
        BlockPos point = line.get(index).point();
        for (int i = index + direction; i >= 0 && i < line.size(); i += direction) {
            if (CountyRoadCurves.distance(point, line.get(i).point()) >= BANK_BUFFER) break;
            if (!line.get(i).dry()) return false;
        }
        return true;
    }

    private static List<BlockPos> traverse(Window window, Ground ground, Predicate<BlockPos> clear, Map<Long, Sample> samples,
                                           boolean surveyCut, int reference) {
        BlockPos from = window.from(), to = window.to();
        double length = CountyRoadCurves.distance(from, to);
        double baseline = score(List.of(from, to), ground, _ -> true, samples, surveyCut, reference);
        double best = baseline - length * .12;
        List<BlockPos> selected = List.of();
        for (int turns : new int[]{2, 4, 0}) {
            if (turns == 4 && (length < 72 || window.grade() < .47)) continue;
            double[] widths = turns == 0 && length >= 64 ? new double[]{8, 16, length * .25, length * .44}
                    : new double[]{length * .25, length * .44};
            for (double width : widths) {
                for (int side : new int[]{-1, 1}) {
                    double reach = Math.min(80, width) * side;
                    List<BlockPos> controls = CountyRoadCurves.openCorners(shape(from, to, length, turns, reach));
                    if (controls.isEmpty() || !CountyRoadCurves.reasonable(controls)) continue;
                    List<BlockPos> curve = CountyRoadCurves.round(controls);
                    double score = score(curve, ground, clear, samples, surveyCut, reference);
                    if (score >= best) continue;
                    selected = controls;
                    best = score;
                }
            }
        }
        return selected;
    }

    private static List<BlockPos> shape(BlockPos from, BlockPos to, double length, int turns, double width) {
        ArrayList<BlockPos> points = new ArrayList<>();
        points.add(from);
        if (turns == 0) {
            points.add(offset(from, to, length, .27, width));
            points.add(offset(from, to, length, .73, width));
        }
        for (int i = 1; i <= turns; i++) {
            points.add(offset(from, to, length, (i - .18) / (turns + 1), width));
            points.add(offset(from, to, length, (i + .18) / (turns + 1), width));
            width = -width;
        }
        points.add(to);
        return points;
    }

    private static double score(List<BlockPos> path, Ground ground, Predicate<BlockPos> clear, Map<Long, Sample> cache,
                                boolean surveyCut, int reference) {
        Sample first = sample(path.getFirst(), ground, cache);
        if (!first.dry() || !clear.test(first.point())) return Double.POSITIVE_INFINITY;
        int previousHeight = first.height();
        double distance = 0, total = 0, peak = 0;
        for (int i = 1; i < path.size(); i++) {
            BlockPos from = path.get(i - 1), to = path.get(i);
            double length = CountyRoadCurves.distance(from, to);
            int steps = (int) Math.ceil(length / SURVEY_STEP);
            Direction heading = heading(from, to);
            for (int j = 1; j <= steps; j++) {
                BlockPos point = offset(from, to, length, j / (double) steps, 0);
                if (!clear.test(point)) return Double.POSITIVE_INFINITY;
                Sample current = sample(point, ground, cache);
                if (!current.dry()) return Double.POSITIVE_INFINITY;
                int cut = crossfall(point, heading, ground, cache);
                OptionalInt ledge = cut > 0 ? SectStairway.surveyedCliffDeck(point, heading, ground, clear) : OptionalInt.empty();
                int height = ledge.orElse(current.height());
                total += length / steps * heightCost(height, reference);
                if (surveyCut && ledge.isEmpty()) total += length / steps * 3 * cut * cut;
                // Sample the rounded path, but measure grade across several blocks to ignore individual terrain steps.
                distance += length / steps;
                if (distance < SURVEY_STEP * .75 && (i != path.size() - 1 || j != steps)) continue;
                int change = Math.abs(height - previousHeight);
                double slope = change / distance;
                double excess = Math.max(0, slope - TARGET_GRADE);
                total += distance * (1 + 48 * excess * excess) + change;
                peak = Math.max(peak, slope);
                previousHeight = height;
                distance = 0;
            }
        }
        return total + 45 * Math.max(0, peak - TARGET_GRADE);
    }

    static double heightCost(double height, double reference) {
        double excess = Math.max(0, height - reference - ALTITUDE_MARGIN);
        double ridge = Math.max(0, excess - 12);
        return .30 * excess + .012 * ridge * ridge;
    }

    private static Direction heading(BlockPos from, BlockPos to) {
        int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        if (Math.abs(dx) >= Math.abs(dz)) return dx >= 0 ? Direction.EAST : Direction.WEST;
        return dz >= 0 ? Direction.SOUTH : Direction.NORTH;
    }

    private static int crossfall(BlockPos point, Direction heading, Ground ground, Map<Long, Sample> cache) {
        int halfWidth = SectStairway.COUNTY_ROAD_HALF_WIDTH;
        Direction across = heading.getClockWise();
        Sample left = sample(point.relative(across, halfWidth), ground, cache);
        Sample right = sample(point.relative(across, -halfWidth), ground, cache);
        int height = sample(point, ground, cache).height();
        int high = Math.max(height, Math.max(left.height(), right.height()));
        int low = Math.min(height, Math.min(left.height(), right.height()));
        // A two-block fill plus the surface cut covers modest side slopes.
        return Math.max(0, high - low - 2 - SectStairway.COUNTY_SURFACE_CUT);
    }

    static long excavation(List<SectStairway.Tread> surface, Ground ground) {
        long cost = 0;
        for (SectStairway.Tread tread : surface) {
            if (tread.bridge()) continue;
            BlockPos p = tread.position();
            int cut = Math.max(0, ground.solidAt(p.getX(), p.getZ()) - p.getY() - SectStairway.COUNTY_SURFACE_CUT);
            cost += (long) cut * cut;
        }
        return cost;
    }

    private static double grade(Sample a, Sample b) {
        return Math.abs(a.height() - b.height()) / CountyRoadCurves.distance(a.point(), b.point());
    }

    private static Sample sample(BlockPos point, Ground ground, Map<Long, Sample> cache) {
        int x = point.getX(), z = point.getZ();
        return cache.computeIfAbsent(ChunkPos.pack(x, z), _ -> new Sample(point, ground.at(x, z), ground.waterDepth(x, z) == 0));
    }

    private static BlockPos offset(BlockPos from, BlockPos to, double length, double t, double lateral) {
        double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        return new BlockPos(from.getX() + (int) Math.round(dx * t - dz * lateral / length), 0,
                from.getZ() + (int) Math.round(dz * t + dx * lateral / length));
    }
}
