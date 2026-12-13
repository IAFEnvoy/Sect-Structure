package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.world.material.MaterialSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.*;

import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainRoutes.*;
import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainTopology.*;
import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorks.Material.*;

/**
 * Phase 6: compile the reserved layers to bounded, grade-specific construction instructions.
 */
public final class MountainRoadworks {
    private static final int HEADROOM = 3, PIER_SPACING = 6, MAX_INFILL_GRADE = 2;
    private static final Direction[] GAP_AXES = {Direction.EAST, Direction.SOUTH};

    public record Plan(List<Route> routes, List<MountainWorks.Run> runs, Set<Node> unserved, long volume,
                       List<BlockPos> plazas) {
    }

    private record Lane(Route route, Point point, int step, int offset) {
        int y() {
            return this.point.pos().getY();
        }

        Layer layer() {
            return this.point.layer();
        }

        boolean center() {
            return this.offset == 0;
        }
    }

    private static final class Slope {
        int down, up, centerDown;
    }

    private MountainRoadworks() {
    }

    public static Optional<Plan> compile(TerrainView view, MountainEarthworks.Plan earth, long budget, MountainRoadMaterials materials) {
        if (!earth.complete() || !earth.network().completeSpine()) return Optional.empty();
        long left = budget - earth.roadsReserved();
        if (left < 0) return Optional.empty();
        HashSet<Long> protectedSites = new HashSet<>();
        for (MountainEarthworks.Site site : earth.sites()) {
            for (MountainWorks.Run run : site.runs()) protectedSites.add(ChunkPos.pack(run.x(), run.z()));
            if (site.building() == null) continue;
            BoundingBox box = site.building().bounds();
            for (int z = box.minZ(); z <= box.maxZ(); z++)
                for (int x = box.minX(); x <= box.maxX(); x++)
                    protectedSites.add(ChunkPos.pack(x, z));
        }
        for (MountainWorks.Run run : earth.humps()) protectedSites.add(ChunkPos.pack(run.x(), run.z()));
        LinkedHashSet<Node> omitted = new LinkedHashSet<>(earth.omitted());
        ArrayList<Route> candidates = new ArrayList<>(earth.network().routes());
        while (true) {
            List<Route> routes = connected(candidates, earth.network().facilities(), omitted);
            MountainRoutes.Plan network = earth.network();
            Network topology = network.facilities().topology();
            ArrayList<BlockPos> squares = new ArrayList<>();
            List<MountainWorks.Run> operations = paving(view, routes, materials, protectedSites, left, topology.plains(), squares);
            long volume = MountainWorks.volume(operations);
            if (!squares.isEmpty() && volume > left) {
                squares.clear();
                operations = paving(view, routes, materials, protectedSites, left, topology.plains(), null);
                volume = MountainWorks.volume(operations);
            }
            if (volume <= left) {
                LinkedHashSet<Node> unserved = new LinkedHashSet<>(omitted);
                HashSet<Node> served = new HashSet<>();
                for (Route r : routes) if (r.edge().a().type() != Type.POI) served.add(r.edge().b());
                for (MountainEarthworks.Site site : earth.sites())
                    if (site.node().type() == Type.POI && !served.contains(site.node())) unserved.add(site.node());
                ArrayList<MountainWorks.Run> lit = new ArrayList<>(operations);
                lights(view, lit, protectedSites, materials.road().value(), left - volume);
                return Optional.of(new Plan(routes, List.copyOf(lit), Set.copyOf(unserved), MountainWorks.volume(lit), List.copyOf(squares)));
            }
            Route last = routes.stream().filter(r -> r.edge().grade() != Grade.MAIN).reduce((a, b) -> b).orElse(null);
            if (last == null) return Optional.empty(); // A partial main spine is never emitted.
            candidates.remove(last);
        }
    }

    private static List<Route> connected(List<Route> candidates, MountainFacilities.Plan facilities, Set<Node> omitted) {
        HashMap<Edge, Route> routeByEdge = new HashMap<>();
        candidates.forEach(r -> routeByEdge.put(r.edge(), r));
        HashSet<Edge> access = new HashSet<>();
        HashSet<Edge> connected = new HashSet<>();
        for (MountainFacilities.Satellite sat : facilities.satellites()) {
            access.add(sat.feeder());
            access.add(sat.terminal());
            if (omitted.contains(sat.facility().node()) || !routeByEdge.containsKey(sat.feeder())
                    || !routeByEdge.containsKey(sat.terminal())) continue;
            connected.add(sat.feeder());
            connected.add(sat.terminal());
        }
        // A removed satellite can still have a feeder serving other plots. Trace required
        // ground sockets backwards in build order before checking reachability forwards.
        HashSet<BlockPos> sockets = new HashSet<>();
        for (Route route : candidates.reversed()) {
            Edge edge = route.edge();
            if (omitted.contains(edge.a()) || omitted.contains(edge.b())) continue;
            if (access.contains(edge) && !connected.contains(edge)) {
                if (edge.b().type() != Type.JUNCTION || route.path().stream().noneMatch(p ->
                        p.layer() == Layer.GROUND && sockets.contains(p.pos()))) continue;
                connected.add(edge);
            }
            if (edge.a().type() == Type.JUNCTION && edge.a().radius() == 0) sockets.add(route.path().getFirst().pos());
        }
        ArrayList<Route> accepted = new ArrayList<>();
        HashSet<BlockPos> surfaces = new HashSet<>();
        HashSet<Node> reached = new HashSet<>();
        for (Route route : candidates) {
            Edge edge = route.edge();
            if (omitted.contains(edge.a()) || omitted.contains(edge.b())) continue;
            if (access.contains(edge) && !connected.contains(edge)) continue;
            if (edge.a().type() == Type.POI && (!reached.contains(edge.a()) || !reached.contains(edge.b()))) continue;
            if (edge.a().type() == Type.JUNCTION && edge.a().radius() == 0 && !surfaces.contains(route.path().getFirst().pos()))
                continue;
            accepted.add(route);
            if (edge.a().type() != Type.POI) reached.add(edge.b());
            for (Point p : route.path()) if (p.layer() == Layer.GROUND) surfaces.add(p.pos());
        }
        return List.copyOf(accepted);
    }

    /**
     * Compile with explicit site reservations and a ceiling for optional infill.
     */
    public static List<MountainWorks.Run> paving(TerrainView view, List<Route> routes, MountainRoadMaterials materials,
                                                 Set<Long> protectedSites, long budget) {
        return paving(view, routes, materials, protectedSites, budget, false, new ArrayList<>());
    }

    private static List<MountainWorks.Run> paving(TerrainView view, List<Route> routes, MountainRoadMaterials materials,
                                                  Set<Long> protectedSites, long budget, boolean plains, List<BlockPos> squares) {
        LinkedHashMap<Long, List<Lane>> columns = new LinkedHashMap<>();
        for (Route route : routes)
            for (int i = 0; i < route.path().size(); i++) {
                Point point = route.path().get(i);
                BlockPos p = point.pos();
                int r = point.grade().width / 2;
                int step = i;
                treadColumns(route.path(), i, (x, z, distance) -> add(columns, view, x, z, new Lane(route, point, step, distance)));
                if (point.layer() == Layer.TUNNEL) {
                    Direction side = heading(route.path(), i).getClockWise();
                    BlockPos edge = p.relative(side, r + 1);
                    add(columns, view, edge.getX(), edge.getZ(), new Lane(route, point, i, (r + 1) * (r + 1) + 1));
                }
            }
        Comparator<Lane> priority = Comparator.comparingInt(Lane::offset).thenComparing(l -> l.point().grade()).thenComparingInt(Lane::y);
        Comparator<Lane> junction = Comparator.comparing((Lane l) -> l.point().grade()).thenComparing(priority);
        columns.replaceAll((key, claims) -> {
            // Preserve the full width of a level crossing. A trail center must not cut
            // a narrow trench through the outer treads of a wider road.
            Lane first = claims.getFirst();
            boolean shared = false, atGrade = first.layer() == Layer.GROUND;
            int low = first.y(), high = low;
            for (Lane claim : claims) {
                shared |= claim.route() != first.route();
                atGrade &= claim.layer() == Layer.GROUND;
                low = Math.min(low, claim.y());
                high = Math.max(high, claim.y());
            }
            claims.sort(shared && atGrade && high - low <= 1 && !protectedSites.contains(key) ? junction : priority);
            if (plains) return new ArrayList<>(List.of(claims.getFirst()));
            ArrayList<Lane> lanes = new ArrayList<>(2);
            for (Lane claim : claims) {
                if (lanes.stream().anyMatch(other -> claim.layer() == other.layer() || Math.abs(claim.y() - other.y()) <= HEADROOM))
                    continue;
                lanes.add(claim);
            }
            lanes.sort(Comparator.comparingInt(Lane::y));
            return lanes;
        });
        if (squares != null && budget > 0 && routes.size() > 1)
            squares.addAll(plazas(view, routes, columns, protectedSites, budget - (long) columns.size() * (HEADROOM + 2)));
        Map<Long, Slope> slopes = slopes(columns, routes);
        MountainWorks.Batch batch = new MountainWorks.Batch();
        MaterialSet road = materials.road().value();
        MaterialSet bridge = materials.bridge().value();
        BlockState rock = road.block().defaultBlockState();
        BlockState trail = materials.trail();
        BlockState timber = bridge.block().defaultBlockState();
        BlockState pier = bridge.pillar().defaultBlockState();
        BlockState rail = bridge.fence().defaultBlockState();
        // Lining outside travel volume first. Never write a wall in another layer's free volume.
        columns.forEach((key, lanes) -> {
            ChunkPos col = ChunkPos.unpack(key);
            for (Lane lane : lanes)
                if (lane.layer() == Layer.TUNNEL) {
                    int y = lane.y();
                    for (Direction side : Direction.Plane.HORIZONTAL) {
                        int x = col.x() + side.getStepX(), z = col.z() + side.getStepZ();
                        if (!view.contains(x, z) || view.sample(x, z) < y + 2) continue;
                        List<Lane> neighbor = columns.getOrDefault(ChunkPos.pack(x, z), List.of());
                        if (neighbor.stream().noneMatch(other -> other.y() + HEADROOM >= y && other.y() <= y + HEADROOM))
                            batch.set(x, z, y, Math.min(view.maxY(), y + HEADROOM), LINING, rock);
                    }
                }
        });
        columns.forEach((key, lanes) -> {
            ChunkPos column = ChunkPos.unpack(key);
            int x = column.x(), z = column.z(), natural = view.sample(x, z);
            for (int index = 0; index < lanes.size(); index++) {
                Lane lane = lanes.get(index);
                int y = lane.y();
                int protectedBelow = index == 0 ? view.minY() : lanes.get(index - 1).y() + HEADROOM + 1;
                int roof = index + 1 >= lanes.size() ? view.maxY() + 1 : lanes.get(index + 1).y();
                Slope slope = slopes.get(BlockPos.asLong(x, y, z));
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
        ArrayList<MountainWorks.Run> runs = new ArrayList<>(clamp(view, batch.runs()));
        connectRails(runs);
        long remaining = budget - MountainWorks.volume(runs);
        // Shape from the original footprint only. Never let a previous fill extend the next one.
        if (remaining <= 0) return List.copyOf(runs);
        for (Point gap : gaps(view, columns, protectedSites)) {
            if (remaining <= 0) break;
            MountainWorks.Batch fill = new MountainWorks.Batch();
            ground(fill, view, gap.pos().getX(), gap.pos().getY(), gap.pos().getZ(), view.minY(), view.maxY() + 1,
                    INFILL, gap.grade() == Grade.TRAIL ? trail : rock, true);
            List<MountainWorks.Run> addition = clamp(view, fill.runs());
            long volume = MountainWorks.volume(addition);
            if (volume <= remaining) {
                runs.addAll(addition);
                remaining -= volume;
            }
        }
        return List.copyOf(runs);
    }

    private static void lights(TerrainView view, List<MountainWorks.Run> runs, Set<Long> sites, MaterialSet road, long left) {
        HashSet<Long> occupied = new HashSet<>(sites);
        for (MountainWorks.Run run : runs) occupied.add(ChunkPos.pack(run.x(), run.z()));
        HashSet<Long> lit = new HashSet<>();
        int count = runs.size();
        // Bridge rails already have headroom. Ground lamps sit outside the full paved width.
        for (int pass = 0; pass < 2; pass++)
            for (int i = 0; i < count && left > 0; i++) {
                MountainWorks.Run run = runs.get(i);
                boolean bridge = pass == 0;
                if (bridge ? run.material() != RAIL : run.material() != PAVING && run.material() != PATH) continue;
                int x = run.x(), z = run.z(), y = run.high();
                if (bridge && sites.contains(ChunkPos.pack(x, z))) continue;
                if (!bridge) {
                    if (left < 2) return;
                    Direction edge = null;
                    for (Direction d : Direction.Plane.HORIZONTAL) {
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
                for (int dx = -1; dx <= 1; dx++)
                    for (int dz = -1; dz <= 1; dz++)
                        if (lit.contains(ChunkPos.pack(gx + dx, gz + dz))) {
                            close = true;
                            break;
                        }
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
        Long2ObjectOpenHashMap<BlockState> rails = new Long2ObjectOpenHashMap<>();
        for (MountainWorks.Run run : runs)
            if (run.material() == RAIL && run.state().getBlock() instanceof FenceBlock)
                for (int y = run.low(); y <= run.high(); y++)
                    rails.put(BlockPos.asLong(run.x(), y, run.z()), run.state());
        // Derive the four arms from the final bridge footprint before splitting it into pieces.
        // This includes neighboring districts without querying or loading their chunks.
        for (ListIterator<MountainWorks.Run> it = runs.listIterator(); it.hasNext(); ) {
            MountainWorks.Run run = it.next();
            if (run.material() != RAIL || !(run.state().getBlock() instanceof FenceBlock)) continue;
            it.remove();
            for (int y = run.low(); y <= run.high(); y++) {
                BlockState state = run.state();
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    BlockState neighbor = rails.get(BlockPos.asLong(run.x() + side.getStepX(), y, run.z() + side.getStepZ()));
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
        HashSet<Long> tested = new HashSet<>();
        ArrayList<Point> result = new ArrayList<>();
        for (Map.Entry<Long, List<Lane>> entry : columns.entrySet()) {
            if (groundOnly(entry.getValue()) == null) continue;
            ChunkPos p = ChunkPos.unpack(entry.getKey());
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int x = p.x() + d.getStepX(), z = p.z() + d.getStepZ();
                long key = ChunkPos.pack(x, z);
                if (columns.containsKey(key) || protectedSites.contains(key) || !tested.add(key) || !view.contains(x, z))
                    continue;
                int natural = view.sample(x, z);
                if (view.fluid(x, z) > natural) continue;
                // Preserve transitions, bridge rails and tunnel wall/ceiling volumes.
                boolean layered = false;
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    List<Lane> neighbor = columns.get(ChunkPos.pack(x + side.getStepX(), z + side.getStepZ()));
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

    // Count distinct arms on the built centerlines, not the number of overlapping road strips.
    private static List<BlockPos> plazas(TerrainView view, List<Route> routes, Map<Long, List<Lane>> columns,
                                         Set<Long> protectedSites, long budget) {
        Map<BlockPos, Integer> arms = new LinkedHashMap<>();
        for (Route route : routes) {
            List<Point> points = route.path();
            for (int i = 1; i < points.size(); i++) {
                Point a = points.get(i - 1), b = points.get(i);
                if (a.layer() != Layer.GROUND || b.layer() != Layer.GROUND) continue;
                Direction d = direction(a.pos(), b.pos());
                arms.merge(a.pos(), bit(d), (x, y) -> x | y);
                arms.merge(b.pos(), bit(d.getOpposite()), (x, y) -> x | y);
            }
        }
        List<BlockPos> forks = arms.entrySet().stream().filter(e -> Integer.bitCount(e.getValue()) >= 3)
                .map(Map.Entry::getKey).toList();
        List<BlockPos> built = new ArrayList<>();

        for (BlockPos fork : forks) {
            BlockPos nearby = null;
            for (BlockPos other : forks) {
                if (other.equals(fork) || Math.abs(other.getY() - fork.getY()) > 1 || other.distSqr(fork) > 64)
                    continue;
                if (nearby == null || other.distSqr(fork) < nearby.distSqr(fork)) nearby = other;
            }
            if (nearby == null && Integer.bitCount(arms.get(fork)) < 4) continue;
            BlockPos center = nearby == null ? fork : fork.offset(Math.floorDiv(nearby.getX() - fork.getX(), 2), 0,
                    Math.floorDiv(nearby.getZ() - fork.getZ(), 2));
            if (built.stream().anyMatch(p -> p.distSqr(center) <= 100)) continue;
            for (int radius = 5; radius >= 3; radius--) {
                if (nearby != null && (!inside(center, fork, radius) || !inside(center, nearby, radius))) continue;
                int added = plaza(view, columns, protectedSites, center, radius, budget);
                if (added < 0) continue;
                budget -= added;
                built.add(center);
                break;
            }
        }
        return List.copyOf(built);
    }

    static boolean inside(BlockPos center, BlockPos p, int radius) {
        int x = Math.abs(center.getX() - p.getX()), z = Math.abs(center.getZ() - p.getZ());
        return Math.max(x, z) <= radius && x + z <= radius + radius / 2;
    }

    // Commit the octagon as a unit. Keep protected pads, abutments and other layers untouched.
    private static int plaza(TerrainView view, Map<Long, List<Lane>> columns, Set<Long> protectedSites,
                             BlockPos center, int radius, long budget) {
        int added = 0;
        Lane owner = null;
        List<BlockPos> cells = new ArrayList<>();
        for (int dz = -radius - 1; dz <= radius + 1; dz++)
            for (int dx = -radius - 1; dx <= radius + 1; dx++) {
                BlockPos p = center.offset(dx, 0, dz);
                int x = p.getX(), z = p.getZ();
                long key = ChunkPos.pack(x, z);
                List<Lane> lanes = columns.get(key);
                Lane lane = groundOnly(lanes);
                if (lanes != null && (lane == null || Math.abs(lane.y() - center.getY()) > 1)) return -1;
                if (lane != null && lane.y() != center.getY() && (lane.step() == 0 || lane.step() == lane.route().path().size() - 1))
                    return -1;
                if (!inside(center, p, radius)) continue;
                if (!view.contains(x, z) || view.fluid(x, z) > view.sample(x, z)) return -1;
                if (protectedSites.contains(key)) {
                    if (lane == null || lane.y() != center.getY()) return -1;
                    continue;
                }
                if (lane == null) added += HEADROOM + 2;
                else owner = lane;
                cells.add(p);
            }
        if (owner == null || added > budget) return -1;
        for (BlockPos p : cells) {
            Lane flat = new Lane(owner.route(), new Point(p, Layer.GROUND, Grade.MAIN), -1, 0);
            columns.put(ChunkPos.pack(p.getX(), p.getZ()), List.of(flat));
        }
        return added;
    }

    private static boolean pierAt(Lane lane) {
        int i = lane.step;
        return i % PIER_SPACING == 0 || lane.route.path().get(i - 1).layer() != Layer.BRIDGE;
    }

    private static boolean bridgeEdge(Map<Long, List<Lane>> columns, int x, int z, Lane lane) {
        Direction side = heading(lane.route.path(), lane.step).getClockWise();
        for (Direction d : new Direction[]{side, side.getOpposite()}) {
            List<Lane> adjacent = columns.getOrDefault(ChunkPos.pack(x + d.getStepX(), z + d.getStepZ()), List.of());
            if (adjacent.stream().noneMatch(p -> Math.abs(lane.y() - p.y()) <= 1)) return true;
        }
        return false;
    }

    private static Map<Long, Slope> slopes(Map<Long, List<Lane>> columns, List<Route> routes) {
        HashMap<Long, Slope> slopes = new HashMap<>();
        // Match adjacent treads on the actual (resolved) cross-sections, not just the original centerline.
        columns.forEach((key, lanes) -> {
            ChunkPos p = ChunkPos.unpack(key);
            for (Lane high : lanes)
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    int x = p.x() + d.getStepX(), z = p.z() + d.getStepZ();
                    for (Lane low : columns.getOrDefault(ChunkPos.pack(x, z), List.of())) {
                        if (high.layer() != low.layer() || high.y() != low.y() + 1) continue;
                        if (high.route() == low.route() && high.step() >= 0 && low.step() >= 0) {
                            if (Math.abs(high.step() - low.step()) != 1) continue;
                        } else if (high.layer() != Layer.GROUND || lanes.size() != 1) continue;
                        markSlope(slopes, new BlockPos(p.x(), high.y(), p.z()), new BlockPos(x, low.y(), z), d, false);
                    }
                }
        });
        // Keep explicit path connections at layer transitions and where another route owns a shared tread.
        for (Route route : routes)
            for (int i = 1; i < route.path().size(); i++) {
                Point a = route.path().get(i - 1);
                Point b = route.path().get(i);
                if (Math.abs(a.pos().getY() - b.pos().getY()) != 1 || !hasLane(columns, a) || !hasLane(columns, b))
                    continue;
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

    private static int bit(Direction direction) {
        return 1 << direction.ordinal();
    }

    private static void markSlope(Map<Long, Slope> slopes, BlockPos high, BlockPos low, Direction down, boolean center) {
        Slope upper = slopes.computeIfAbsent(high.asLong(), ignored -> new Slope());
        upper.down |= bit(down);
        if (center) upper.centerDown |= bit(down);
        slopes.computeIfAbsent(low.asLong(), ignored -> new Slope()).up |= bit(down.getOpposite());
    }

    private static BlockState tread(Slope slope, BlockState flat, MaterialSet material) {
        if (slope == null || slope.down == 0) return flat;
        if (slope.up == 0)
            return material.slab().defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.BOTTOM);
        // The same cell must meet a lower and a higher tread. A flat half slab would leave a full
        // block rise to the next tread, so use an oriented stair only at this steep pinch point.
        int down = slope.centerDown == 0 ? slope.down : slope.centerDown;
        for (Direction direction : Direction.Plane.HORIZONTAL)
            if ((down & bit(direction)) != 0)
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
