package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.List;

import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainRoutes.*;

/**
 * Select crossings before the ordinary ground roads are split into chunk-local guides.
 */
public final class MountainValleyBridges {
    static final int MAX_SPAN = 144, MIN_SPAN = 8;
    private static final int DROP = 4, CLEARANCE = 5;

    private MountainValleyBridges() {
    }

    static List<Route> promote(TerrainView terrain, List<Route> routes, LongSet protectedSites) {
        return promote(routes, protectedSites, column -> {
            ChunkPos p = ChunkPos.unpack(column);
            return terrain.contains(p.x(), p.z()) ? terrain.sample(p.x(), p.z()) : Integer.MAX_VALUE;
        });
    }

    public static List<Route> promote(List<Route> routes, LongSet protectedSites, Long2IntFunction terrain) {
        Long2ObjectMap<List<Claim>> claims = new Long2ObjectOpenHashMap<>();
        routes.forEach(route -> claim(claims, route));
        List<Route> result = new ArrayList<>(routes.size());
        boolean changed = false;
        for (Route route : routes) {
            Route raised = bypass(route, claims, protectedSites, terrain);
            if (raised != route) {
                changed = true;
                claim(claims, raised); // Retain the old claims conservatively for later routes.
            }
            result.add(raised);
        }
        return changed ? List.copyOf(result) : routes;
    }

    private static Route bypass(Route route, Long2ObjectMap<List<Claim>> claims, LongSet protectedSites, Long2IntFunction terrain) {
        List<Point> original = route.path(), result = new ArrayList<>(original.size());
        LongSet reserved = new LongOpenHashSet();
        int[] ground = new int[original.size()];
        boolean[] junction = new boolean[original.size()];
        for (int i = 0; i < original.size(); i++) {
            Point point = original.get(i);
            ground[i] = terrain.get(column(point.pos()));
            junction[i] = joinsAnotherRoute(claims, route, point);
        }
        for (int start = 0; start < original.size(); start++) {
            Point shore = original.get(start);
            result.add(shore);
            if (!bank(shore, ground[start])) continue;
            // A short existing deck inside a valley is not a bank. Only stop at a real connection.
            int limit = start, bottom = ground[start];
            while (limit + 1 < original.size() && limit - start < MAX_SPAN * 2) {
                if (limit > start && junction[limit] || original.get(limit + 1).layer() == Layer.TUNNEL) break;
                bottom = Math.min(bottom, ground[++limit]);
            }
            if (bottom > shore.pos().getY() - DROP) continue;
            for (int end = limit; end >= start + MIN_SPAN; end--) {
                Point far = original.get(end);
                if (!bank(far, ground[end]) || bottom > far.pos().getY() - DROP) continue;
                double length = Math.hypot(shore.pos().getX() - far.pos().getX(), shore.pos().getZ() - far.pos().getZ());
                if (length < MIN_SPAN || length > MAX_SPAN || Math.abs(far.pos().getY() - shore.pos().getY()) * 2 > length)
                    continue;
                List<Point> bridge = chord(shore, far, route, start, end, claims, protectedSites, reserved, terrain);
                if (bridge.isEmpty()) continue;
                for (int i = 1; i + 1 < bridge.size(); i++) {
                    result.add(bridge.get(i));
                    treadColumns(bridge, i, (x, z, _) -> reserved.add(ChunkPos.pack(x, z)));
                }
                start = end - 1;
                break;
            }
        }
        return result.equals(original) ? route : new Route(route.edge(), List.copyOf(result), route.cost());
    }

    private static List<Point> chord(Point shore, Point far, Route route, int start, int end, Long2ObjectMap<List<Claim>> claims, LongSet protectedSites, LongSet reserved, Long2IntFunction terrain) {
        BlockPos a = shore.pos(), b = far.pos();
        int span = flatDistance(a, b);
        List<Point> chord = new ArrayList<>(span + 1);
        chord.add(shore);
        int gap = 0, largestGap = 0, suspended = 0;
        for (int step = 1; step < span; step++) {
            BlockPos pos = linePoint(a, b, step, span);
            int y = pos.getY();
            int floor = terrain.get(column(pos));
            gap = floor <= y - DROP ? gap + 1 : 0;
            largestGap = Math.max(gap, largestGap);
            if (gap > 0) suspended++;
            if (floor >= y && (Math.min(step, span - step) > 3 || floor > y + 1)) return List.of();
            chord.add(new Point(pos, Layer.BRIDGE, shore.grade()));
        }
        if (largestGap < 4 || suspended * 2 < span) return List.of();
        chord.add(far);
        for (int i = 1; i + 1 < chord.size(); i++) {
            int y = chord.get(i).pos().getY();
            boolean abutment = Math.min(i, span - i) <= 3;
            boolean[] valid = {true};
            treadColumns(chord, i, (x, z, _) -> {
                long key = ChunkPos.pack(x, z);
                if (!valid[0]) return;
                if (protectedSites.contains(key) || reserved.contains(key) || terrain.get(key) > (abutment ? y + 1 : y - 1)) {
                    valid[0] = false;
                    return;
                }
                for (Claim other : claims.getOrDefault(key, List.of())) {
                    if (other.route() == route && other.step() >= start - 1 && other.step() <= end + 1) continue;
                    if (other.point().layer() == Layer.BRIDGE || Math.abs(other.point().pos().getY() - y) < CLEARANCE) {
                        valid[0] = false;
                        return;
                    }
                }
            });
            if (!valid[0]) return List.of();
        }
        return chord;
    }

    private static void claim(Long2ObjectMap<List<Claim>> claims, Route route) {
        for (int i = 0; i < route.path().size(); i++) {
            Claim claim = new Claim(route, i, route.path().get(i));
            treadColumns(route.path(), i, (x, z, _) -> claims.computeIfAbsent(ChunkPos.pack(x, z), _k -> new ArrayList<>()).add(claim));
        }
    }

    private static boolean joinsAnotherRoute(Long2ObjectMap<List<Claim>> claims, Route route, Point at) {
        for (Claim claim : claims.getOrDefault(column(at.pos()), List.of()))
            if (claim.route() != route && claim.point().layer() == at.layer()
                    && Math.abs(claim.point().pos().getY() - at.pos().getY()) <= 1) return true;
        return false;
    }

    private static boolean bank(Point p, int height) {
        if (p.layer() != Layer.GROUND) return false;
        return height != Integer.MAX_VALUE && Math.abs((long) p.pos().getY() - 1 - height) <= 4;
    }

    // Rasterize once from bank to bank. Rounding the X step first keeps diagonal cells face-adjacent.
    static BlockPos linePoint(BlockPos a, BlockPos b, int step, int span) {
        int dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ();
        int x = (Math.abs(dx) * step + span / 2) / span;
        int y = Math.floorDiv(a.getY() * (span - step) + b.getY() * step + span / 2, span);
        return a.offset(Integer.signum(dx) * x, y - a.getY(), Integer.signum(dz) * (step - x));
    }

    private static long column(BlockPos p) {
        return ChunkPos.pack(p.getX(), p.getZ());
    }

    private static int flatDistance(BlockPos a, BlockPos b) {
        return Math.abs(a.getX() - b.getX()) + Math.abs(a.getZ() - b.getZ());
    }

    private record Claim(Route route, int step, Point point) {
    }
}
