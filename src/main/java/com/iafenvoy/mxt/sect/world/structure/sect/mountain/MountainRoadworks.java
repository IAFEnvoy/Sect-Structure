package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.world.material.MaterialSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.*;

import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainRoutes.*;
import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainTopology.*;
import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorks.Material.*;

/** Phase 6: compile the reserved layers to bounded, grade-specific construction instructions. */
public final class MountainRoadworks {
    private static final int HEADROOM = 3, PIER_SPACING = 6, MAX_INFILL_GRADE = 2;
    private static final Direction[] GAP_AXES = {Direction.EAST, Direction.SOUTH};
    public record Plan(List<Route> routes, List<MountainWorks.Run> runs, Set<Node> unserved, long volume) {}
    private record Lane(Route route, Point point, int step, int offset) {
        int y() { return point.pos().getY(); }
        Layer layer() { return point.layer(); }
        boolean center() { return offset == 0; }
    }

    private static final class Slope {
        int down, up, centerDown;
    }

    private MountainRoadworks() {}

    public static Optional<Plan> compile(TerrainView view, MountainEarthworks.Plan earth, long budget, MountainRoadMaterials materials) {
        if (!earth.complete() || !earth.network().completeSpine()) return Optional.empty();
        long left = budget - earth.roadsReserved();
        if (left < 0) return Optional.empty();
        var protectedSites = new HashSet<Long>();
        for (var site : earth.sites()) {
            for (var run : site.runs()) protectedSites.add(ChunkPos.pack(run.x(), run.z()));
            if (site.building() == null) continue;
            var box = site.building().bounds();
            for (int z = box.minZ(); z <= box.maxZ(); z++) for (int x = box.minX(); x <= box.maxX(); x++)
                protectedSites.add(ChunkPos.pack(x, z));
        }
        for (var run : earth.humps()) protectedSites.add(ChunkPos.pack(run.x(), run.z()));
        var omitted = new LinkedHashSet<>(earth.omitted());
        var candidates = new ArrayList<>(earth.network().routes());
        while (true) {
            List<Route> routes = connected(candidates, earth.network().facilities(), omitted);
            var operations = paving(view, routes, materials, protectedSites, left, earth.network().facilities().topology().plains());
            long volume = MountainWorks.volume(operations);
            if (volume <= left) {
                var unserved = new LinkedHashSet<>(omitted);
                var served = new HashSet<Node>();
                for (Route r : routes) if (r.edge().a().type() != Type.POI) served.add(r.edge().b());
                for (var site : earth.sites()) if (site.node().type() == Type.POI && !served.contains(site.node())) unserved.add(site.node());
                var lit = new ArrayList<>(operations);
                lights(view, lit, protectedSites, materials.road().value(), left - volume);
                return Optional.of(new Plan(routes, List.copyOf(lit), Set.copyOf(unserved), MountainWorks.volume(lit)));
            }
            Route last = routes.stream().filter(r -> r.edge().grade() != Grade.MAIN).reduce((a, b) -> b).orElse(null);
            if (last == null) return Optional.empty(); // A partial main spine is never emitted.
            candidates.remove(last);
        }
    }

    private static List<Route> connected(List<Route> candidates, MountainFacilities.Plan facilities, Set<Node> omitted) {
        var routeByEdge = new HashMap<Edge, Route>();
        candidates.forEach(r -> routeByEdge.put(r.edge(), r));
        var access = new HashSet<Edge>();
        var connected = new HashSet<Edge>();
        for (var sat : facilities.satellites()) {
            access.add(sat.feeder());
            access.add(sat.terminal());
            if (omitted.contains(sat.facility().node()) || !routeByEdge.containsKey(sat.feeder())
                    || !routeByEdge.containsKey(sat.terminal())) continue;
            connected.add(sat.feeder());
            connected.add(sat.terminal());
        }
        // A removed satellite can still have a feeder serving other plots. Trace required
        // ground sockets backwards in build order before checking reachability forwards.
        var sockets = new HashSet<BlockPos>();
        for (var route : candidates.reversed()) {
            var edge = route.edge();
            if (omitted.contains(edge.a()) || omitted.contains(edge.b())) continue;
            if (access.contains(edge) && !connected.contains(edge)) {
                if (edge.b().type() != Type.JUNCTION || route.path().stream().noneMatch(p ->
                        p.layer() == Layer.GROUND && sockets.contains(p.pos()))) continue;
                connected.add(edge);
            }
            if (edge.a().type() == Type.JUNCTION && edge.a().radius() == 0) sockets.add(route.path().getFirst().pos());
        }
        var accepted = new ArrayList<Route>();
        var surfaces = new HashSet<BlockPos>();
        var reached = new HashSet<Node>();
        for (Route route : candidates) {
            Edge edge = route.edge();
            if (omitted.contains(edge.a()) || omitted.contains(edge.b())) continue;
            if (access.contains(edge) && !connected.contains(edge)) continue;
            if (edge.a().type() == Type.POI && (!reached.contains(edge.a()) || !reached.contains(edge.b()))) continue;
            if (edge.a().type() == Type.JUNCTION && edge.a().radius() == 0 && !surfaces.contains(route.path().getFirst().pos())) continue;
            accepted.add(route);
            if (edge.a().type() != Type.POI) reached.add(edge.b());
            for (Point p : route.path()) if (p.layer() == Layer.GROUND) surfaces.add(p.pos());
        }
        return List.copyOf(accepted);
    }

    /** Compile with explicit site reservations and a ceiling for optional infill. */
    public static List<MountainWorks.Run> paving(TerrainView view, List<Route> routes, MountainRoadMaterials materials,
                                                  Set<Long> protectedSites, long budget) {
        return paving(view, routes, materials, protectedSites, budget, false);
    }

    private static List<MountainWorks.Run> paving(TerrainView view, List<Route> routes, MountainRoadMaterials materials,
                                                   Set<Long> protectedSites, long budget, boolean plains) {
        var columns = new LinkedHashMap<Long, List<Lane>>();
        for (Route route : routes) for (int i = 0; i < route.path().size(); i++) {
            Point point = route.path().get(i);
            BlockPos p = point.pos();
            int r = point.grade().width / 2;
            int step = i;
            treadColumns(route.path(), i, (x, z, distance) -> add(columns, view, x, z, new Lane(route, point, step, distance)));
            if (point.layer() == Layer.TUNNEL) {
                Direction side = heading(route.path(), i).getClockWise();
                var edge = p.relative(side, r + 1);
                add(columns, view, edge.getX(), edge.getZ(), new Lane(route, point, i, (r + 1) * (r + 1) + 1));
            }
        }
        Comparator<Lane> priority = Comparator.comparingInt(Lane::offset).thenComparing(l -> l.point().grade()).thenComparingInt(Lane::y);
        columns.replaceAll((ignored, claims) -> {
            claims.sort(priority);
            if (plains) return new ArrayList<>(List.of(claims.getFirst()));
            var lanes = new ArrayList<Lane>(2);
            for (Lane claim : claims) {
                if (lanes.stream().anyMatch(other -> claim.layer() == other.layer() || Math.abs(claim.y() - other.y()) <= HEADROOM)) continue;
                lanes.add(claim);
            }
            lanes.sort(Comparator.comparingInt(Lane::y));
            return lanes;
        });
        var slopes = slopes(columns, routes);
        var batch = new MountainWorks.Batch();
        MaterialSet road = materials.road().value();
        MaterialSet bridge = materials.bridge().value();
        var rock = road.block().defaultBlockState();
        var trail = materials.trail();
        var timber = bridge.block().defaultBlockState();
        var pier = bridge.pillar().defaultBlockState();
        var rail = bridge.fence().defaultBlockState();
        // Lining outside travel volume first. Never write a wall in another layer's free volume.
        columns.forEach((key, lanes) -> {
            var col = ChunkPos.unpack(key);
            for (Lane lane : lanes) if (lane.layer() == Layer.TUNNEL) {
                int y = lane.y();
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    int x = col.x() + side.getStepX(), z = col.z() + side.getStepZ();
                    if (!view.contains(x, z) || view.sample(x, z) < y + 2) continue;
                    var neighbor = columns.getOrDefault(ChunkPos.pack(x, z), List.of());
                    if (neighbor.stream().noneMatch(other -> other.y() + HEADROOM >= y && other.y() <= y + HEADROOM))
                        batch.set(x, z, y, Math.min(view.maxY(), y + HEADROOM), LINING, rock);
                }
            }
        });
        columns.forEach((key, lanes) -> {
            var column = ChunkPos.unpack(key);
            int x = column.x(), z = column.z(), natural = view.sample(x, z);
            for (int index = 0; index < lanes.size(); index++) {
                Lane lane = lanes.get(index);
                int y = lane.y();
                int protectedBelow = index == 0 ? view.minY() : lanes.get(index - 1).y() + HEADROOM + 1;
                int roof = index + 1 >= lanes.size() ? view.maxY() + 1 : lanes.get(index + 1).y();
                var slope = slopes.get(BlockPos.asLong(x, y, z));
                switch (lane.layer()) {
                    case GROUND -> {
                        boolean small = lane.point().grade() == Grade.TRAIL;
                        ground(batch, view, x, y, z, protectedBelow, roof, small ? PATH : PAVING,
                                tread(slope, small ? trail : rock, road), lanes.size() == 1);
                    }
                    case BRIDGE -> {
                        if (index == 0 && lane.center() && pierAt(lane))
                            batch.set(x, z, Math.max(view.minY(), natural), y - 1, PIER, pier);
                        batch.set(x, z, y, y, DECK, tread(slope, timber, bridge));
                        batch.set(x, z, y + 1, Math.min(y + HEADROOM, roof - 1), AIR);
                        if (!lane.center() && lane.point().grade().width >= 3 && y + 1 < roof
                                && bridgeEdge(columns, x, z, lane)) batch.set(x, z, y + 1, y + 1, RAIL, rail);
                    }
                    case TUNNEL -> {
                        batch.set(x, z, Math.max(protectedBelow, y - 1), y - 1, LINING, rock);
                        batch.set(x, z, y, y, LINING, tread(slope, rock, road));
                        batch.set(x, z, y + 1, Math.min(y + HEADROOM, roof - 1), AIR);
                        if (y + HEADROOM + 1 < roof) batch.set(x, z, y + HEADROOM + 1, y + HEADROOM + 1, LINING, rock);
                    }
                }
            }
        });
        var runs = new ArrayList<>(clamp(view, batch.runs()));
        connectRails(runs);
        long remaining = budget - MountainWorks.volume(runs);
        // Shape from the original footprint only. Never let a previous fill extend the next one.
        if (remaining <= 0) return List.copyOf(runs);
        for (var gap : gaps(view, columns, protectedSites)) {
            if (remaining <= 0) break;
            var fill = new MountainWorks.Batch();
            ground(fill, view, gap.pos().getX(), gap.pos().getY(), gap.pos().getZ(), view.minY(), view.maxY() + 1,
                    INFILL, gap.grade() == Grade.TRAIL ? trail : rock, true);
            var addition = clamp(view, fill.runs());
            long volume = MountainWorks.volume(addition);
            if (volume <= remaining) {
                runs.addAll(addition);
                remaining -= volume;
            }
        }
        return List.copyOf(runs);
    }

    private static void lights(TerrainView view, List<MountainWorks.Run> runs, Set<Long> sites, MaterialSet road, long left) {
        var occupied = new HashSet<>(sites);
        for (var run : runs) occupied.add(ChunkPos.pack(run.x(), run.z()));
        var lit = new HashSet<Long>();
        int count = runs.size();
        // Bridge rails already have headroom. Ground lamps sit outside the full paved width.
        for (int pass = 0; pass < 2; pass++) for (int i = 0; i < count && left > 0; i++) {
            var run = runs.get(i);
            boolean bridge = pass == 0;
            if (bridge ? run.material() != RAIL : run.material() != PAVING && run.material() != PATH) continue;
            int x = run.x(), z = run.z(), y = run.high();
            if (bridge && sites.contains(ChunkPos.pack(x, z))) continue;
            if (!bridge) {
                if (left < 2) return;
                Direction edge = null;
                for (var d : Direction.Plane.HORIZONTAL) {
                    int nx = x + d.getStepX(), nz = z + d.getStepZ();
                    if (occupied.contains(ChunkPos.pack(nx, nz)) || !view.contains(nx, nz)
                            || Math.abs(view.sample(nx, nz) - y) > 1 || view.fluid(nx, nz) >= y - 1) continue;
                    edge = d;
                    break;
                }
                if (edge == null) continue;
                x += edge.getStepX();
                z += edge.getStepZ();
                y++;
            }
            int gx = Math.floorDiv(x, 5), gz = Math.floorDiv(z, 5);
            boolean close = false;
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
                if (lit.contains(ChunkPos.pack(gx + dx, gz + dz))) close = true;
            if (close || y + 1 > view.maxY()) continue;
            lit.add(ChunkPos.pack(gx, gz));
            if (!bridge) {
                runs.add(new MountainWorks.Run(x, z, y, y, LAMP_BASE, road.block().defaultBlockState()));
                left--;
            }
            runs.add(new MountainWorks.Run(x, z, y + 1, y + 1, LANTERN));
            left--;
        }
    }

    private static void connectRails(List<MountainWorks.Run> runs) {
        var rails = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<BlockState>();
        for (var run : runs) if (run.material() == RAIL && run.state().getBlock() instanceof FenceBlock)
            for (int y = run.low(); y <= run.high(); y++) rails.put(BlockPos.asLong(run.x(), y, run.z()), run.state());
        // Derive the four arms from the final bridge footprint before splitting it into pieces.
        // This includes neighboring districts without querying or loading their chunks.
        for (var it = runs.listIterator(); it.hasNext(); ) {
            var run = it.next();
            if (run.material() != RAIL || !(run.state().getBlock() instanceof FenceBlock)) continue;
            it.remove();
            for (int y = run.low(); y <= run.high(); y++) {
                var state = run.state();
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    var neighbor = rails.get(BlockPos.asLong(run.x() + side.getStepX(), y, run.z() + side.getStepZ()));
                    state = state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side), neighbor != null && neighbor.is(state.getBlock()));
                }
                it.add(new MountainWorks.Run(run.x(), run.z(), y, y, RAIL, state));
            }
        }
    }

    private static List<MountainWorks.Run> clamp(TerrainView view, List<MountainWorks.Run> runs) {
        return runs.stream().filter(run -> run.high() >= view.minY() && run.low() <= view.maxY())
                .map(r -> new MountainWorks.Run(r.x(), r.z(), Math.max(r.low(), view.minY()), Math.min(r.high(), view.maxY()),
                        r.material(), r.state())).toList();
    }

    private static void ground(MountainWorks.Batch batch, TerrainView view, int x, int y, int z, int bottom, int roof,
                               MountainWorks.Material role, BlockState state, boolean fitSurface) {
        int natural = fitSurface ? y : view.sample(x, z);
        batch.set(x, z, Math.max(bottom, Math.min(natural, y) - 1), y - 1, fitSurface ? ROAD_FOOTING : EARTH);
        int clear = Math.max(y + HEADROOM, Math.max(natural, view.fluid(x, z)) + 1);
        batch.set(x, z, y + 1, Math.min(clear, roof - 1), fitSurface ? FIT_CUT : AIR);
        batch.set(x, z, y, y, role, state);
    }

    private static List<Point> gaps(TerrainView view, Map<Long, List<Lane>> columns, Set<Long> protectedSites) {
        var tested = new HashSet<Long>();
        var result = new ArrayList<Point>();
        for (var entry : columns.entrySet()) {
            if (groundOnly(entry.getValue()) == null) continue;
            var p = ChunkPos.unpack(entry.getKey());
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int x = p.x() + d.getStepX(), z = p.z() + d.getStepZ();
                long key = ChunkPos.pack(x, z);
                if (columns.containsKey(key) || protectedSites.contains(key) || !tested.add(key) || !view.contains(x, z)) continue;
                int natural = view.sample(x, z);
                if (view.fluid(x, z) > natural) continue;
                // Preserve transitions, bridge rails and tunnel wall/ceiling volumes.
                boolean layered = false;
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    var neighbor = columns.get(ChunkPos.pack(x + side.getStepX(), z + side.getStepZ()));
                    if (neighbor != null && groundOnly(neighbor) == null) layered = true;
                }
                if (layered) continue;
                for (Direction axis : GAP_AXES) {
                    Lane a = groundOnly(columns.get(ChunkPos.pack(x - axis.getStepX(), z - axis.getStepZ())));
                    Lane b = groundOnly(columns.get(ChunkPos.pack(x + axis.getStepX(), z + axis.getStepZ())));
                    if (a == null || b == null || Math.abs(a.y() - b.y()) > 1) continue;
                    int y = Math.min(a.y(), b.y());
                    if (Math.abs(natural - y) > MAX_INFILL_GRADE || y + HEADROOM > view.maxY()) continue;
                    Grade grade = a.point().grade().compareTo(b.point().grade()) <= 0 ? a.point().grade() : b.point().grade();
                    result.add(new Point(new BlockPos(x, y, z), Layer.GROUND, grade));
                    break;
                }
            }
        }
        return result;
    }

    private static Lane groundOnly(List<Lane> lanes) {
        return lanes != null && lanes.size() == 1 && lanes.getFirst().layer() == Layer.GROUND ? lanes.getFirst() : null;
    }

    private static void add(Map<Long, List<Lane>> columns, TerrainView view, int x, int z, Lane lane) {
        if (view.contains(x, z)) columns.computeIfAbsent(ChunkPos.pack(x, z), ignored -> new ArrayList<>()).add(lane);
    }

    private static boolean pierAt(Lane lane) {
        int i = lane.step;
        return i % PIER_SPACING == 0 || i == 0 || lane.route.path().get(i - 1).layer() != Layer.BRIDGE;
    }

    private static boolean bridgeEdge(Map<Long, List<Lane>> columns, int x, int z, Lane lane) {
        Direction side = heading(lane.route.path(), lane.step).getClockWise();
        for (Direction d : new Direction[]{side, side.getOpposite()}) {
            var adjacent = columns.getOrDefault(ChunkPos.pack(x + d.getStepX(), z + d.getStepZ()), List.of());
            if (adjacent.stream().noneMatch(p -> Math.abs(lane.y() - p.y()) <= 1)) return true;
        }
        return false;
    }

    private static Map<Long, Slope> slopes(Map<Long, List<Lane>> columns, List<Route> routes) {
        var slopes = new HashMap<Long, Slope>();
        // Match adjacent treads on the actual (resolved) cross-sections, not just the original centerline.
        columns.forEach((key, lanes) -> {
            var p = ChunkPos.unpack(key);
            for (Lane high : lanes) for (Direction d : Direction.Plane.HORIZONTAL) {
                int x = p.x() + d.getStepX(), z = p.z() + d.getStepZ();
                for (Lane low : columns.getOrDefault(ChunkPos.pack(x, z), List.of())) {
                    if (high.route() != low.route() || high.layer() != low.layer() || Math.abs(high.step() - low.step()) != 1
                            || high.y() != low.y() + 1) continue;
                    markSlope(slopes, new BlockPos(p.x(), high.y(), p.z()), new BlockPos(x, low.y(), z), d, false);
                }
            }
        });
        // Keep explicit path connections at layer transitions and where another route owns a shared tread.
        for (Route route : routes) for (int i = 1; i < route.path().size(); i++) {
            var a = route.path().get(i - 1);
            var b = route.path().get(i);
            if (Math.abs(a.pos().getY() - b.pos().getY()) != 1 || !hasLane(columns, a) || !hasLane(columns, b)) continue;
            BlockPos high = a.pos().getY() > b.pos().getY() ? a.pos() : b.pos();
            BlockPos low = high == a.pos() ? b.pos() : a.pos();
            markSlope(slopes, high, low, direction(high, low), true);
        }
        return slopes;
    }

    private static boolean hasLane(Map<Long, List<Lane>> columns, Point point) {
        return columns.getOrDefault(ChunkPos.pack(point.pos().getX(), point.pos().getZ()), List.of()).stream()
                .anyMatch(lane -> lane.y() == point.pos().getY() && lane.layer() == point.layer());
    }

    private static int bit(Direction direction) { return 1 << direction.ordinal(); }

    private static void markSlope(Map<Long, Slope> slopes, BlockPos high, BlockPos low, Direction down, boolean center) {
        var upper = slopes.computeIfAbsent(high.asLong(), ignored -> new Slope());
        upper.down |= bit(down);
        if (center) upper.centerDown |= bit(down);
        slopes.computeIfAbsent(low.asLong(), ignored -> new Slope()).up |= bit(down.getOpposite());
    }

    private static BlockState tread(Slope slope, BlockState flat, MaterialSet material) {
        if (slope == null || slope.down == 0) return flat;
        if (slope.up == 0) return material.slab().defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.BOTTOM);
        // The same cell must meet a lower and a higher tread. A flat half slab would leave a full
        // block rise to the next tread, so use an oriented stair only at this steep pinch point.
        int down = slope.centerDown == 0 ? slope.down : slope.centerDown;
        for (Direction direction : Direction.Plane.HORIZONTAL) if ((down & bit(direction)) != 0)
            return material.stairs().defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, direction.getOpposite());
        return flat;
    }

    private static Direction heading(List<Point> path, int i) {
        if (i + 1 < path.size()) return direction(path.get(i).pos(), path.get(i + 1).pos());
        return i > 0 ? direction(path.get(i - 1).pos(), path.get(i).pos()) : Direction.SOUTH;
    }

    private static Direction direction(BlockPos a, BlockPos b) {
        for (Direction d : Direction.Plane.HORIZONTAL) if (a.relative(d).atY(b.getY()).equals(b)) return d;
        return Direction.SOUTH;
    }
}
