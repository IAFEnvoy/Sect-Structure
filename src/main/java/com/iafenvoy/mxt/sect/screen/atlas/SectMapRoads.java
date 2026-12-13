package com.iafenvoy.mxt.sect.screen.atlas;

import com.iafenvoy.mxt.sect.atlas.model.SectMapChart;
import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker;
import com.iafenvoy.mxt.sect.network.payload.SectMapS2CPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.material.MapColor;

import java.util.*;

final class SectMapRoads {
    private static final int SIDE = SectMapChart.SIDE;
    private static final int[] OFFSETS = {-SIDE, -SIDE + 1, 1, SIDE + 1, SIDE, SIDE - 1, -1, -SIDE - 1};
    private static final byte STONE = MapColor.STONE.getPackedId(MapColor.Brightness.NORMAL);
    private static final byte WOOD = MapColor.WOOD.getPackedId(MapColor.Brightness.NORMAL);

    static Layers trace(SectMapS2CPayload chart) {
        byte[] pixels = chart.pixels();
        byte[] background = pixels.clone();
        boolean[] mask = new boolean[pixels.length];
        for (int i = 0; i < pixels.length; i++) {
            if (!isRoad(pixels[i])) continue;
            if (interior(i)) mask[i] = true;
            background[i] = groundBeside(pixels, i);
        }
        thin(mask);
        int[] edges = new int[mask.length], used = new int[mask.length];
        for (int i = 0; i < mask.length; i++) {
            if (!mask[i]) continue;
            int bits = neighbors(mask, i);
            for (int d = 0; d < 8; d++) {
                if ((d & 1) != 0 && (bits & (1 << ((d + 7) % 8) | 1 << ((d + 1) % 8))) != 0) continue;
                edges[i] |= bits & (1 << d);
            }
        }
        List<Line> lines = new ArrayList<>();
        for (int i = 0; i < mask.length; i++)
            if (Integer.bitCount(edges[i]) != 2) follow(i, pixels, edges, used, lines);
        for (int i = 0; i < mask.length; i++)
            if (edges[i] != used[i]) follow(i, pixels, edges, used, lines);
        return new Layers(background, List.copyOf(lines), strokes(lines, chart));
    }

    private static List<Stroke> strokes(List<Line> lines, SectMapS2CPayload chart) {
        Map<Integer, List<Integer>> junctions = new HashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            junctions.computeIfAbsent(line.from(), ignored -> new ArrayList<>()).add(i);
            junctions.computeIfAbsent(line.to(), ignored -> new ArrayList<>()).add(i);
        }
        boolean[] main = mainRoutes(lines, junctions, chart);
        List<Stroke> result = new ArrayList<>();
        Point[][] ends = new Point[lines.size()][2];
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            ends[i][0] = tangent(line.from(), line.to(), lines, junctions);
            ends[i][1] = tangent(line.to(), line.from(), lines, junctions);
            result.add(new Stroke(ends[i][0], ends[i][1], line.timber(), main[i]));
        }
        junctions.forEach((node, links) -> {
            if (links.size() != 2) return;
            int a = links.getFirst(), b = links.getLast();
            Point start = ends[a][lines.get(a).from() == node ? 0 : 1];
            Point end = ends[b][lines.get(b).from() == node ? 0 : 1];
            Point control = point(node);
            Point previous = start;
            // Each corner uses a quadratic Bézier with tangent connections to both straight segments.
            for (int step = 1; step <= 8; step++) {
                double t = step / 8.0;
                Point next = start.toward(control, t).toward(control.toward(end, t), t);
                int section = step <= 4 ? a : b;
                result.add(new Stroke(previous, next, lines.get(section).timber(), main[section]));
                previous = next;
            }
        });
        return List.copyOf(result);
    }

    private static Point tangent(int node, int other, List<Line> lines, Map<Integer, List<Integer>> junctions) {
        Point p = point(node);
        List<Integer> links = junctions.get(node);
        if (links.size() != 2) return p;
        Point next = point(other);
        double length = p.distance(next);
        double shortSide = length;
        for (int index : links)
            shortSide = Math.min(shortSide, p.distance(point(opposite(lines.get(index), node))));
        return p.toward(next, Math.min(3.2, shortSide * .47) / length);
    }

    private static boolean[] mainRoutes(List<Line> lines, Map<Integer, List<Integer>> junctions, SectMapS2CPayload chart) {
        boolean[] main = new boolean[lines.size()];
        if (junctions.isEmpty()) return main;
        Optional<SectMapMarker> gate = chart.markers().stream().filter(marker -> marker.kind() == SectMapMarker.Kind.GATE).findFirst();
        if (gate.isEmpty()) return main;
        int start = nearest(gate.get(), chart, junctions);
        int[] parent = new int[SIDE * SIDE];
        double[] distance = new double[parent.length];
        Arrays.fill(parent, -1);
        Arrays.fill(distance, Double.POSITIVE_INFINITY);
        PriorityQueue<Station> queue = new PriorityQueue<>(Comparator.comparingDouble(Station::distance).thenComparingInt(Station::node));
        distance[start] = 0;
        queue.add(new Station(start, 0));
        while (!queue.isEmpty()) {
            Station station = queue.remove();
            if (station.distance() > distance[station.node()]) continue;
            for (int index : junctions.get(station.node())) {
                Line line = lines.get(index);
                int to = opposite(line, station.node());
                double cost = station.distance() + point(station.node()).distance(point(to));
                if (cost >= distance[to]) continue;
                distance[to] = cost;
                parent[to] = index;
                queue.add(new Station(to, cost));
            }
        }
        for (SectMapMarker marker : chart.markers()) {
            boolean destination = switch (marker.kind()) {
                case HALL, ANCESTRAL, ALCHEMY, SWORD, SCRIPTURE, MEDITATION, HERBALISM -> true;
                default -> false;
            };
            if (!destination) continue;
            int node = nearest(marker, chart, junctions);
            while (parent[node] >= 0 && !main[parent[node]]) {
                int index = parent[node];
                main[index] = true;
                node = opposite(lines.get(index), node);
            }
        }
        return main;
    }

    private static int nearest(SectMapMarker marker, SectMapS2CPayload chart, Map<Integer, List<Integer>> junctions) {
        BlockPos pos = marker.position();
        Point target = new Point(SIDE / 2.0 - .5 + (pos.getX() - chart.centerX() + .5) / chart.unitsPerPixel(),
                SIDE / 2.0 - .5 + (pos.getZ() - chart.centerZ() + .5) / chart.unitsPerPixel());
        return junctions.keySet().stream().min(Comparator.<Integer>comparingDouble(node -> point(node).distance(target))
                .thenComparingInt(Integer::intValue)).orElseThrow();
    }

    private static int opposite(Line line, int node) {
        return line.from() == node ? line.to() : line.from();
    }

    private static Point point(int node) {
        return new Point(node % SIDE, node / SIDE);
    }

    private static void follow(int start, byte[] pixels, int[] edges, int[] used, List<Line> lines) {
        while (edges[start] != used[start]) {
            ArrayList<Integer> trail = new ArrayList<>();
            int point = start;
            trail.add(point);
            do {
                int dir = Integer.numberOfTrailingZeros(edges[point] & ~used[point]);
                if (dir == 32) break;
                used[point] |= 1 << dir;
                point += OFFSETS[dir];
                used[point] |= 1 << ((dir + 4) % 8);
                trail.add(point);
            } while (point != start && Integer.bitCount(edges[point]) == 2);
            int first = 0;
            while (first < trail.size() - 1) {
                int last = first + 1;
                boolean timber = pixels[trail.get(first)] == WOOD || pixels[trail.get(last)] == WOOD;
                while (last + 1 < trail.size()
                        && (pixels[trail.get(last)] == WOOD || pixels[trail.get(last + 1)] == WOOD) == timber
                        && followsLine(trail, first, last + 1)) last++;
                lines.add(new Line(trail.get(first), trail.get(last), timber));
                first = last;
            }
        }
    }

    private static boolean followsLine(List<Integer> points, int from, int to) {
        int a = points.get(from), b = points.get(to);
        int dx = b % SIDE - a % SIDE, dz = b / SIDE - a / SIDE;
        int lengthSquared = dx * dx + dz * dz;
        if (lengthSquared == 0) return false;
        for (int i = from + 1; i < to; i++) {
            int p = points.get(i);
            int cross = dx * (p / SIDE - a / SIDE) - dz * (p % SIDE - a % SIDE);
            if (cross * cross > .66 * lengthSquared) return false;
        }
        return true;
    }

    // Thin the paved footprint in two passes while preserving connections at forks and loops.
    private static void thin(boolean[] mask) {
        ArrayList<Integer> remove = new ArrayList<>();
        boolean changed;
        do {
            changed = false;
            for (int pass = 0; pass < 2; pass++) {
                for (int i = SIDE + 1; i < mask.length - SIDE - 1; i++) {
                    if (!mask[i]) continue;
                    int bits = neighbors(mask, i), count = Integer.bitCount(bits);
                    if (count < 2 || count > 6 || Integer.bitCount(bits & ~((bits << 1) | (bits >>> 7))) != 1) continue;
                    int first = pass == 0 ? 0b00010101 : 0b01000101;
                    int second = pass == 0 ? 0b01010100 : 0b01010001;
                    if ((bits & first) != first && (bits & second) != second) remove.add(i);
                }
                if (!remove.isEmpty()) changed = true;
                for (int i : remove) mask[i] = false;
                remove.clear();
            }
        } while (changed);
    }

    private static int neighbors(boolean[] mask, int i) {
        int bits = 0;
        for (int d = 0; d < OFFSETS.length; d++)
            if (mask[i + OFFSETS[d]]) bits |= 1 << d;
        return bits;
    }

    private static boolean interior(int i) {
        return i >= SIDE && i < SIDE * (SIDE - 1) && i % SIDE > 0 && i % SIDE < SIDE - 1;
    }

    private static boolean isRoad(byte pixel) {
        return pixel == STONE || pixel == WOOD;
    }

    private static byte groundBeside(byte[] pixels, int i) {
        int x = i % SIDE, z = i / SIDE;
        for (int radius = 1; radius <= 9; radius++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    if (Math.abs(dx) != radius && Math.abs(dz) != radius) continue;
                    if (x + dx < 0 || x + dx >= SIDE || z + dz < 0 || z + dz >= SIDE) continue;
                    byte pixel = pixels[(z + dz) * SIDE + x + dx];
                    if (!isRoad(pixel)) return pixel;
                }
            }
        }
        return MapColor.SAND.getPackedId(MapColor.Brightness.NORMAL);
    }

    record Line(int from, int to, boolean timber) {
    }

    record Point(double x, double z) {
        Point toward(Point next, double t) {
            return new Point(this.x + t * (next.x - this.x), this.z + t * (next.z - this.z));
        }

        double distance(Point next) {
            return Math.hypot(next.x - this.x, next.z - this.z);
        }
    }

    record Stroke(Point from, Point to, boolean timber, boolean main) {
    }

    record Layers(byte[] background, List<Line> lines, List<Stroke> strokes) {
    }

    private record Station(int node, double distance) {
    }
}
