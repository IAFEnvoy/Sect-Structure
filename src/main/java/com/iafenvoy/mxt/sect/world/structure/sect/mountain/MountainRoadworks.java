package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.world.MaterialSet;
import com.iafenvoy.mxt.sect.world.road.SectRoadLamp;
import it.unimi.dsi.fastutil.longs.*;
import it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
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
    static final int PIER_SPACING = 6, MAX_PIER_DEPTH = 96;
    static final int HEADROOM = 3;
    static final int TUNNEL_HEIGHT = HEADROOM + 2;
    static final int TUNNEL_LIGHT_SPACING = 8;
    private static final int MAX_INFILL_GRADE = 2;
    static final int MAX_ROAD_FILL = 5;
    private static final int CLIFF_DROP = 6, MAX_CLIFF_PIER_DEPTH = 24;
    private static final int MAX_PLAZA_GRADE = 8;
    private static final int MAX_FOOTHILL_COURTS = 3, COURT_SPACING = 64;
    private static final Direction[] GAP_AXES = {Direction.EAST, Direction.SOUTH};

    private MountainRoadworks() {
    }

    public static Optional<Plan> compile(TerrainView view, MountainEarthworks.Plan earth, long budget, MountainRoadMaterials materials) {
        if (!earth.complete() || !earth.network().completeSpine()) return Optional.empty();
        long left = budget - earth.roadsReserved();
        if (left < 0) return Optional.empty();
        Long2IntMap siteTops = siteTops(earth);
        LongSet protectedSites = siteTops.keySet();
        Set<Node> omitted = new LinkedHashSet<>(earth.omitted());
        List<Route> candidates = new ArrayList<>(earth.network().routes());
        MountainRoadLayout layout = new MountainRoadLayout(view, earth.sites(), protectedSites);
        // Standalone courts already own their pads and map markers. Count them during
        // junction selection, but return only the new road surfaces to the district planner.
        List<BlockPos> courts = earth.sites().stream().filter(site -> site.kind() == MountainFacilities.Kind.COURT)
                .map(site -> site.node().pos()).toList();
        while (true) {
            List<Route> routes = connected(candidates, earth.network().facilities(), omitted);
            MountainRoutes.Plan network = earth.network();
            Network topology = network.facilities().topology();
            List<BlockPos> squares = new ArrayList<>(courts);
            boolean plains = topology.plains();
            List<Route> groundRoutes = routes;
            if (!plains) routes = layout.align(MountainValleyBridges.promote(view, routes, protectedSites),
                    network.ports().get(topology.gate()));
            List<MountainRoadLayout.Seam> seams = plains ? List.of() : layout.seams(routes);
            List<MountainWorks.Run> operations = paving(view, routes, materials, protectedSites, siteTops, left, plains, squares, !plains, seams);
            squares.subList(0, courts.size()).clear();
            long volume = MountainWorks.volume(operations);
            if (!squares.isEmpty() && volume > left) {
                squares.clear();
                operations = paving(view, routes, materials, protectedSites, siteTops, left, plains, null, !plains, seams);
                volume = MountainWorks.volume(operations);
            }
            if (volume > left && routes != groundRoutes) {
                routes = groundRoutes;
                seams = layout.seams(routes);
                squares.clear();
                operations = paving(view, routes, materials, protectedSites, siteTops, left, false, null, true, seams);
                volume = MountainWorks.volume(operations);
            }
            if (volume <= left) {
                Set<Node> unserved = new LinkedHashSet<>(omitted);
                Set<Node> served = new HashSet<>();
                for (Route r : routes) if (r.edge().a().type() != Type.POI) served.add(r.edge().b());
                for (MountainEarthworks.Site site : earth.sites())
                    if (site.node().type() == Type.POI && !served.contains(site.node())) unserved.add(site.node());
                List<MountainWorks.Run> lit = new ArrayList<>(operations);
                lights(view, lit, protectedSites, materials.road().value(), left - volume);
                List<MountainEarthworks.Site> sites = plains ? earth.sites() : layout.localWalks(earth.sites(), materials);
                return Optional.of(new Plan(routes, List.copyOf(lit), Set.copyOf(unserved), MountainWorks.volume(lit), List.copyOf(squares), protectedSites, List.copyOf(sites)));
            }
            Route last = groundRoutes.stream().filter(r -> r.edge().grade() != Grade.MAIN).reduce((a, b) -> b).orElse(null);
            if (last == null) return Optional.empty(); // A partial main spine is never emitted.
            candidates.remove(last);
        }
    }

    private static Long2IntMap siteTops(MountainEarthworks.Plan earth) {
        Long2IntMap tops = new Long2IntOpenHashMap();
        for (MountainEarthworks.Site site : earth.sites()) {
            for (MountainWorks.Run run : site.runs())
                tops.mergeInt(ChunkPos.pack(run.x(), run.z()), run.high(), Math::max);
            if (site.building() == null) continue;
            BoundingBox box = site.building().bounds();
            for (int z = box.minZ(); z <= box.maxZ(); z++)
                for (int x = box.minX(); x <= box.maxX(); x++)
                    tops.mergeInt(ChunkPos.pack(x, z), box.maxY(), Math::max);
        }
        for (MountainWorks.Run run : earth.humps())
            tops.mergeInt(ChunkPos.pack(run.x(), run.z()), run.high(), Math::max);
        return tops;
    }

    private static List<Route> connected(List<Route> candidates, MountainFacilities.Plan facilities, Set<Node> omitted) {
        Map<Edge, Route> routeByEdge = new HashMap<>();
        candidates.forEach(r -> routeByEdge.put(r.edge(), r));
        Set<Edge> access = new HashSet<>();
        Set<Edge> connected = new HashSet<>();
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
        Set<BlockPos> sockets = new HashSet<>();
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
        List<Route> accepted = new ArrayList<>();
        Set<BlockPos> surfaces = new HashSet<>();
        Set<Node> reached = new HashSet<>();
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
    public static List<MountainWorks.Run> paving(TerrainView view, List<Route> routes, MountainRoadMaterials materials, LongSet protectedSites, long budget) {
        return paving(view, routes, materials, protectedSites, Long2IntMaps.EMPTY_MAP, budget, false, new ArrayList<>(), true, List.of());
    }

    private static List<MountainWorks.Run> paving(TerrainView view, List<Route> routes, MountainRoadMaterials materials, LongSet protectedSites, Long2IntMap siteTops, long budget, boolean plains, List<BlockPos> squares, boolean cliffFinish, List<MountainRoadLayout.Seam> seams) {
        Long2ObjectMap<List<Lane>> columns = new Long2ObjectLinkedOpenHashMap<>();
        for (Route route : routes) {
            Map<Integer, Ramp> ramps = ramps(route.path(), protectedSites);
            if (!plains) alignSteepFlights(route.path(), protectedSites, ramps);
            for (int i = 0; i < route.path().size(); i++) {
                Point point = route.path().get(i);
                BlockPos p = point.pos();
                int r = point.grade().width / 2;
                int step = i;
                Ramp ramp = ramps.get(i);
                treadColumns(route.path(), i, (x, z, distance) -> {
                    Point tread = ramp == null || protectedSites.contains(ChunkPos.pack(x, z)) ? point
                            : ramp.rowAtJoin(point, x, z, step, ramps);
                    add(columns, view, x, z, new Lane(route, tread, step, distance));
                });
                if (point.layer() == Layer.TUNNEL) {
                    Direction side = heading(route.path(), i).getClockWise();
                    BlockPos edge = p.relative(side, r + 1);
                    add(columns, view, edge.getX(), edge.getZ(), new Lane(route, point, i, (r + 1) * (r + 1) + 1));
                }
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
            // Layer describes construction, not elevation: two bridges may cross.
            ArrayList<Lane> lanes = new ArrayList<>(2);
            for (Lane claim : claims) {
                if (lanes.stream().anyMatch(other -> Math.abs(claim.y() - other.y()) <= HEADROOM))
                    continue;
                lanes.add(claim);
            }
            lanes.sort(Comparator.comparingInt(Lane::y));
            return lanes;
        });
        int previousSquares = squares == null ? 0 : squares.size();
        if (squares != null && budget > 0)
            addPlazas(view, routes, columns, protectedSites, budget - (long) columns.size() * (HEADROOM + 2), squares);
        Map<Route, Cliff[]> cliffs = new IdentityHashMap<>();
        if (!plains) for (Route route : routes)
            cliffs.put(route, cliffSections(view, route, protectedSites, cliffFinish));
        Map<Route, BitSet> guardRuns = new IdentityHashMap<>();
        for (Route route : routes) guardRuns.put(route, guardedSections(route, cliffs.get(route)));
        Long2ObjectMap<Slope> slopes = slopes(columns, routes);
        MountainWorks.Batch batch = new MountainWorks.Batch();
        Long2ObjectMap<List<Integer>> shoulders = new Long2ObjectOpenHashMap<>();
        MaterialSet road = materials.road().value(), bridge = materials.bridge().value();
        BlockState rock = road.block().defaultBlockState(), trail = materials.trail(), timber = bridge.block().defaultBlockState(), pier = bridge.pillar().defaultBlockState(), rail = bridge.fence().defaultBlockState();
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
                        if (neighbor.stream().noneMatch(other -> other.y() + TUNNEL_HEIGHT >= y && other.y() <= y + TUNNEL_HEIGHT))
                            batch.set(x, z, y, Math.min(view.maxY(), y + TUNNEL_HEIGHT), LINING, rock);
                    }
                }
        });
        // Reserve shoulders before any support or excavation. An upper pier must
        // miss a lower rail even when the upper route was inserted first.
        columns.forEach((key, lanes) -> {
            ChunkPos column = ChunkPos.unpack(key);
            int x = column.x(), z = column.z();
            for (int index = 0; index < lanes.size(); index++) {
                Lane lane = lanes.get(index);
                if (lane.step() < 0 || lane.square() != null) continue;
                int y = lane.y();
                int roof = index + 1 >= lanes.size() ? view.maxY() + 1 : lanes.get(index + 1).y();
                Cliff cliff = !plains && !protectedSites.contains(key) ? cliffs.get(lane.route())[lane.step()] : null;
                boolean bank = lane.point().bank() != null;
                boolean guarded = !bank && guardRuns.get(lane.route()).get(lane.step());
                // Short cliffs beside a ground lane may never qualify as a bridge or a long ledge.
                // Only propose a lateral shoulder, never a post on the walkable lane.
                boolean groundEdge = cliffFinish && !bank && cliff == null && !guarded
                        && lane.layer() == Layer.GROUND && lane.step() > 0 && lane.step() + 1 < lane.route().path().size();
                // Only the two-block shoulder may overhang a lower site. Foundations and cuts
                // still respect its full footprint. Unmeasured reservations stay protected.
                boolean elevated = lane.layer() == Layer.BRIDGE || cliff != null;
                if (y + 1 < roof && (guarded || cliff != null || groundEdge)
                        && (!protectedSites.contains(key) || elevated && siteTops.getOrDefault(key, Integer.MAX_VALUE) < y - HEADROOM)) {
                    Direction lateral = heading(lane.route().path(), lane.step()).getClockWise();
                    for (Direction side : Direction.Plane.HORIZONTAL) {
                        boolean alongEdge = side.getAxis() == lateral.getAxis();
                        if (!((guarded || groundEdge) && alongEdge || cliff != null && cliff.exposed(side))) continue;
                        int nx = x + side.getStepX(), nz = z + side.getStepZ();
                        long outside = ChunkPos.pack(nx, nz);
                        if (!view.contains(nx, nz)) continue;
                        if (protectedSites.contains(outside) && (!elevated || siteTops.getOrDefault(outside, Integer.MAX_VALUE) >= y - HEADROOM))
                            continue;
                        List<Lane> adjacent = columns.get(outside);
                        if (adjacent != null && (!elevated || adjacent.stream().anyMatch(other ->
                                Math.abs(other.y() - y) <= HEADROOM || other.layer() == Layer.TUNNEL
                                        && other.y() < y && other.y() + TUNNEL_HEIGHT + 1 >= y)))
                            continue;
                        if (groundEdge) {
                            int ox = nx + side.getStepX(), oz = nz + side.getStepZ();
                            if (!view.contains(ox, oz) || view.sample(nx, nz) > y - 3 || view.sample(ox, oz) > y - 3
                                    || protectedSites.contains(ChunkPos.pack(ox, oz)) || columns.containsKey(ChunkPos.pack(ox, oz)))
                                continue;
                        }
                        List<Integer> levels = shoulders.computeIfAbsent(outside, ignored -> new ArrayList<>(1));
                        if (levels.stream().anyMatch(level -> Math.abs(level - y) <= HEADROOM)) continue;
                        levels.add(y);
                        boolean stoneApproach = elevated && lowApproach(view, lane);
                        boolean stone = stoneApproach || cliff == null && lane.layer() == Layer.GROUND;
                        batch.set(nx, nz, y, y, cliff != null && !cliff.bridge() ? WALKWAY : DECK, stone ? rock : timber);
                        batch.set(nx, nz, y + 1, y + 1, RAIL, rail);
                    }
                }
            }
        });
        List<MountainWorks.Run> deepPiers = new ArrayList<>();
        columns.forEach((key, lanes) -> {
            ChunkPos column = ChunkPos.unpack(key);
            int x = column.x(), z = column.z(), natural = view.sample(x, z);
            for (int index = 0; index < lanes.size(); index++) {
                Lane lane = lanes.get(index);
                int y = lane.y();
                Lane lower = index == 0 ? null : lanes.get(index - 1);
                int protectedBelow = lower == null ? view.minY() : lower.y() + (lower.layer() != Layer.GROUND || cliffs.containsKey(lower.route()) && lower.step() >= 0 && cliffs.get(lower.route())[lower.step()] != null ? TUNNEL_HEIGHT : HEADROOM) + 1;
                int roof = index + 1 >= lanes.size() ? view.maxY() + 1 : lanes.get(index + 1).y();
                boolean supportClear = lower == null;
                List<Integer> edges = shoulders.get(key);
                if (edges != null) for (int edge : edges) {
                    if (edge > y) roof = Math.min(roof, edge);
                    else {
                        supportClear = false;
                        protectedBelow = Math.max(protectedBelow, edge + HEADROOM + 1);
                    }
                }
                Slope slope = slopes.get(BlockPos.asLong(x, y, z));
                if (lane.square() != null) {
                    // A low approach meets a half step of the plaza's border material.
                    BlockState tile = slope != null && slope.down != 0 ? Blocks.POLISHED_DEEPSLATE_SLAB.defaultBlockState() : lane.square().tile(x, z);
                    ground(batch, view, x, y, z, protectedBelow, roof, PLAZA, tile, true);
                    continue;
                }
                Cliff cliff = !plains && lane.step() >= 0 && !protectedSites.contains(key) ? cliffs.get(lane.route())[lane.step()] : null;
                boolean bank = lane.point().bank() != null;
                boolean stoneApproach = bank || (lane.layer() == Layer.BRIDGE || cliff != null)
                        && lowApproach(view, lane) && lane.layer() != Layer.TUNNEL;
                if (!bank && supportClear && lane.center() && (lane.layer() == Layer.BRIDGE || cliff != null)
                        && y - natural > MAX_CLIFF_PIER_DEPTH && y - natural <= MAX_PIER_DEPTH
                        && natural > view.minY() && !protectedSites.contains(key) && pierAt(lane)) {
                    boolean beam = cliff == null && tread(slope, stoneApproach ? rock : timber, stoneApproach ? road : bridge).hasProperty(BlockStateProperties.SLAB_TYPE);
                    int top = beam ? y - 2 : y - 1;
                    deepPiers.add(new MountainWorks.Run(x, z, natural, top, PIER, pier));
                }
                // Reserve the cut in the same height map as the raised garden.
                // Stacked crossings still need free space underneath.
                if (bank && lanes.size() == 1 && !protectedSites.contains(key) && view.fluid(x, z) <= natural) {
                    ground(batch, view, x, y, z, protectedBelow, roof, PAVING, tread(slope, rock, road), true);
                    continue;
                }
                if (cliff != null && lane.layer() != Layer.TUNNEL) {
                    boolean walkway = !cliff.bridge();
                    if (walkway && lane.layer() == Layer.GROUND && natural >= y - 2)
                        ground(batch, view, x, y, z, protectedBelow, roof, WALKWAY, tread(slope, stoneApproach ? rock : timber, stoneApproach ? road : bridge), true);
                    else {
                        batch.set(x, z, y, y, walkway ? WALKWAY : DECK, tread(slope, stoneApproach ? rock : timber, stoneApproach ? road : bridge));
                        batch.set(x, z, y + 1, Math.min(y + TUNNEL_HEIGHT, roof - 1), AIR);
                    }
                    if (supportClear && !walkway && lane.center() && pierAt(lane) && y - natural <= MAX_CLIFF_PIER_DEPTH)
                        batch.set(x, z, natural, y - 1, PIER, pier);
                    for (Direction side : Direction.Plane.HORIZONTAL) {
                        if (!cliff.exposed(side) || !openEdge(columns, x, z, lane, side)) continue;
                        if (supportClear && walkway && lane.step() % PIER_SPACING == 0 && y - natural <= MAX_CLIFF_PIER_DEPTH)
                            batch.set(x, z, natural, y - 1, PIER, pier);
                    }
                    continue;
                }
                switch (lane.layer()) {
                    case GROUND -> {
                        boolean small = lane.point().grade() == Grade.TRAIL;
                        ground(batch, view, x, y, z, protectedBelow, roof, small ? PATH : PAVING,
                                tread(slope, small ? trail : rock, road), lanes.size() == 1);
                    }
                    case BRIDGE -> {
                        if (supportClear && lane.center() && pierAt(lane) && y - natural <= MAX_CLIFF_PIER_DEPTH)
                            batch.set(x, z, Math.max(view.minY(), natural), y - 1, PIER, pier);
                        BlockState deck = tread(slope, stoneApproach ? rock : timber, stoneApproach ? road : bridge);
                        if (deck.hasProperty(BlockStateProperties.SLAB_TYPE) && y - 1 >= protectedBelow && natural < y - 1)
                            batch.set(x, z, y - 1, y - 1, PIER, stoneApproach ? rock : timber);
                        batch.set(x, z, y, y, DECK, deck);
                        batch.set(x, z, y + 1, Math.min(y + TUNNEL_HEIGHT, roof - 1), AIR);
                    }
                    case TUNNEL -> {
                        batch.set(x, z, Math.max(protectedBelow, y - 1), y - 1, LINING, rock);
                        batch.set(x, z, y, y, LINING, tread(slope, rock, road));
                        int ceiling = y + TUNNEL_HEIGHT + 1;
                        boolean lined = ceiling < roof && ceiling <= view.maxY();
                        boolean light = lined && lane.center() && tunnelLight(lane);
                        batch.set(x, z, y + 1, Math.min(ceiling - (light ? 2 : 1), roof - 1), AIR);
                        if (lined) batch.set(x, z, ceiling, ceiling, LINING, rock);
                        if (light)
                            batch.set(x, z, ceiling - 1, ceiling - 1, LIGHT);
                    }
                }
            }
        });
        LongSet guardExtensions = new LongOpenHashSet(shoulders.keySet());
        for (MountainRoadLayout.Seam seam : seams) {
            BlockPos p = seam.top();
            long column = ChunkPos.pack(p.getX(), p.getZ());
            if (columns.containsKey(column) || !guardExtensions.add(column)) continue;
            ground(batch, view, p.getX(), p.getY(), p.getZ(), view.minY(), view.maxY() + 1, INFILL, rock, true);
            if (seam.base() < p.getY()) {
                batch.set(p.getX(), p.getZ(), seam.base(), p.getY() - 1, RETAINING_JOINT, rock);
                batch.set(p.getX(), p.getZ(), p.getY() + 1, p.getY() + 1, RAIL, rail);
            }
        }
        List<MountainWorks.Run> runs = new ArrayList<>(clamp(view, batch.runs()));
        long remaining = budget - MountainWorks.volume(runs);
        if (cliffFinish && remaining < 0) {
            if (squares != null) squares.subList(previousSquares, squares.size()).clear();
            return paving(view, routes, materials, protectedSites, siteTops, budget, plains, squares, false, seams);
        }
        // Shape from the original footprint only. Never let a previous fill extend the next one.
        if (remaining > 0)
            for (Point gap : gaps(view, columns, protectedSites)) {
                if (remaining <= 0) break;
                if (guardExtensions.contains(ChunkPos.pack(gap.pos().getX(), gap.pos().getZ()))) continue;
                MountainWorks.Batch fill = new MountainWorks.Batch();
                ground(fill, view, gap.pos().getX(), gap.pos().getY(), gap.pos().getZ(), view.minY(), view.maxY() + 1, INFILL, gap.grade() == Grade.TRAIL ? trail : rock, true);
                List<MountainWorks.Run> addition = clamp(view, fill.runs());
                long volume = MountainWorks.volume(addition);
                if (volume <= remaining) {
                    runs.addAll(addition);
                    remaining -= volume;
                }
            }
        // A deep support is optional and must never displace a crossing or end in midair.
        for (MountainWorks.Run support : deepPiers) {
            if (support.volume() > remaining) continue;
            runs.add(support);
            remaining -= support.volume();
        }
        joinSteppedRails(runs, remaining);
        connectRails(runs);
        return List.copyOf(runs);
    }

    private static void lights(TerrainView view, List<MountainWorks.Run> runs, LongSet sites, MaterialSet road, long left) {
        LongSet occupied = new LongOpenHashSet(sites);
        for (MountainWorks.Run run : runs) occupied.add(ChunkPos.pack(run.x(), run.z()));
        LongSet fencePosts = new LongOpenHashSet();
        for (MountainWorks.Run run : runs)
            if (run.material() == RAIL) fencePosts.add(BlockPos.asLong(run.x(), run.high(), run.z()));
        LongSet lit = new LongOpenHashSet();
        int count = runs.size();
        // Bridge rails already have headroom. Ground lamps sit outside the full paved width.
        for (int pass = 0; pass < 2; pass++)
            for (int i = 0; i < count && left > 0; i++) {
                MountainWorks.Run run = runs.get(i);
                boolean bridge = pass == 0;
                if (bridge ? run.material() != RAIL : run.material() != PAVING && run.material() != PATH) continue;
                int x = run.x(), z = run.z(), y = run.high();
                if (bridge && fencePosts.contains(BlockPos.asLong(x, y + 1, z))) continue;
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
                int gx = Math.floorDiv(x, 4), gz = Math.floorDiv(z, 4);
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
                runs.add(new MountainWorks.Run(x, z, y + 1, y + 1, LIGHT,
                        bridge && run.state().getBlock() instanceof FenceBlock ? Blocks.LANTERN.defaultBlockState() : SectRoadLamp.stoneLamp()));
                left--;
            }
    }

    // At a one-block rise the lower fence must reach the next post's arms.
    private static void joinSteppedRails(List<MountainWorks.Run> runs, long budget) {
        LongSet fences = new LongOpenHashSet();
        for (MountainWorks.Run run : runs)
            if (run.material() == RAIL && run.state().getBlock() instanceof FenceBlock)
                fences.add(BlockPos.asLong(run.x(), run.high(), run.z()));
        int count = runs.size();
        for (int i = 0; i < count && budget > 0; i++) {
            MountainWorks.Run run = runs.get(i);
            if (run.material() != RAIL || !(run.state().getBlock() instanceof FenceBlock)) continue;
            int y = run.high() + 1;
            for (Direction d : Direction.Plane.HORIZONTAL)
                if (fences.contains(BlockPos.asLong(run.x() + d.getStepX(), y, run.z() + d.getStepZ()))) {
                    runs.add(new MountainWorks.Run(run.x(), run.z(), y, y, RAIL, run.state()));
                    budget--;
                    break;
                }
        }
    }

    private static void connectRails(List<MountainWorks.Run> runs) {
        Long2ObjectMap<BlockState> rails = new Long2ObjectOpenHashMap<>();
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
                .map(r -> new MountainWorks.Run(r.x(), r.z(), Math.max(r.low(), view.minY()), Math.min(r.high(), view.maxY()), r.material(), r.state())).toList();
    }

    private static void ground(MountainWorks.Batch batch, TerrainView view, int x, int y, int z, int bottom, int roof, MountainWorks.Material role, BlockState state, boolean fitSurface) {
        int natural = fitSurface ? y : view.sample(x, z);
        batch.set(x, z, Math.max(bottom, Math.min(natural, y) - 1), y - 1, fitSurface ? ROAD_FOOTING : EARTH);
        // Bank-supported walkways need the same clearance as suspended decks.
        int clearance = role == WALKWAY ? TUNNEL_HEIGHT : HEADROOM;
        int clear = Math.max(y + clearance, Math.max(natural, view.fluid(x, z)) + 1);
        batch.set(x, z, y + 1, Math.min(clear, roof - 1), fitSurface ? FIT_CUT : AIR);
        batch.set(x, z, y, y, role, state);
    }

    private static List<Point> gaps(TerrainView view, Long2ObjectMap<List<Lane>> columns, Set<Long> protectedSites) {
        Set<Long> tested = new HashSet<>();
        List<Point> result = new ArrayList<>();
        for (Long2ObjectMap.Entry<List<Lane>> entry : columns.long2ObjectEntrySet()) {
            if (groundOnly(entry.getValue()) == null) continue;
            ChunkPos p = ChunkPos.unpack(entry.getLongKey());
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

    private static void add(Long2ObjectMap<List<Lane>> columns, TerrainView view, int x, int z, Lane lane) {
        if (view.contains(x, z)) columns.computeIfAbsent(ChunkPos.pack(x, z), ignored -> new LinkedList<>()).add(lane);
    }

    // Count distinct arms on the built centerlines, not the number of overlapping road strips.
    private static void addPlazas(TerrainView view, List<Route> routes, Long2ObjectMap<List<Lane>> columns,
                                  LongSet protectedSites, long budget, List<BlockPos> built) {
        Object2IntMap<BlockPos> arms = new Object2IntLinkedOpenHashMap<>();
        for (Route route : routes) {
            List<Point> points = route.path();
            for (int i = 1; i < points.size(); i++) {
                Point a = points.get(i - 1), b = points.get(i);
                if (a.layer() != Layer.GROUND || b.layer() != Layer.GROUND || !hasLane(columns, a) || !hasLane(columns, b))
                    continue;
                if (Math.abs(a.pos().getX() - b.pos().getX()) + Math.abs(a.pos().getZ() - b.pos().getZ()) != 1)
                    continue;
                Direction d = direction(a.pos(), b.pos());
                arms.merge(a.pos(), bit(d), (x, y) -> x | y);
                arms.merge(b.pos(), bit(d.getOpposite()), (x, y) -> x | y);
            }
        }
        List<BlockPos> forks = arms.object2IntEntrySet().stream().filter(e -> Integer.bitCount(e.getIntValue()) >= 3)
                .map(Map.Entry::getKey).sorted(Comparator.comparingInt(p -> -Integer.bitCount(arms.getInt(p)))).toList();
        for (BlockPos fork : forks) {
            if (budget <= 0 || built.size() >= MAX_FOOTHILL_COURTS) break;
            if (built.stream().anyMatch(p -> MountainPeaks.planarDistance(p, fork) < COURT_SPACING)) continue;
            for (int radius = 6; radius >= 4; radius--) {
                int added = plaza(view, columns, protectedSites, new Square(fork, radius), budget);
                if (added < 0) continue;
                budget -= added;
                built.add(fork);
                break;
            }
        }
    }

    static boolean inside(BlockPos center, BlockPos p, int radius) {
        return squareDistance(center, p.getX(), p.getZ(), radius) <= radius;
    }

    private static int squareDistance(BlockPos center, int x, int z, int radius) {
        int dx = Math.abs(x - center.getX()), dz = Math.abs(z - center.getZ());
        return Math.max(Math.max(dx, dz), dx + dz - radius / 2);
    }

    // Commit the octagon as a unit. Keep protected pads, abutments and other layers untouched.
    private static int plaza(TerrainView view, Long2ObjectMap<List<Lane>> columns, LongSet protectedSites, Square square, long budget) {
        BlockPos center = square.center();
        int radius = square.radius(), y = center.getY();
        if (y + HEADROOM > view.maxY() || y <= view.minY()) return -1;
        Lane owner = groundOnly(columns.get(ChunkPos.pack(center.getX(), center.getZ())));
        if (owner == null || owner.y() != y || owner.square() != null) return -1;
        int added = 0;
        List<BlockPos> cells = new ArrayList<>();
        for (int dz = -radius - 1; dz <= radius + 1; dz++)
            for (int dx = -radius - 1; dx <= radius + 1; dx++) {
                BlockPos p = center.offset(dx, 0, dz);
                int x = p.getX(), z = p.getZ();
                boolean floor = square.contains(x, z);
                if (!floor && !square.touches(x, z)) continue;
                long key = ChunkPos.pack(x, z);
                List<Lane> lanes = columns.get(key);
                Lane lane = groundOnly(lanes);
                if (lanes != null && (lane == null || lane.square() != null || Math.abs(lane.y() - y) > 1)) return -1;
                if (!floor) continue;
                if (protectedSites.contains(key) || !view.contains(x, z)) return -1;
                int natural = view.sample(x, z);
                if (view.fluid(x, z) >= Math.min(y, natural) || Math.abs(natural - y) > MAX_PLAZA_GRADE) return -1;
                if (lane != null && lane.y() != y && (lane.step() == 0 || lane.step() == lane.route().path().size() - 1))
                    return -1;
                if (lane == null) added += MountainWorks.FIT_DEPTH + 3;
                cells.add(p);
            }
        if (added > budget) return -1;
        for (BlockPos p : cells) {
            Lane flat = new Lane(owner.route(), new Point(p, Layer.GROUND, Grade.MAIN), -1, 0, square);
            columns.put(ChunkPos.pack(p.getX(), p.getZ()), List.of(flat));
        }
        return added;
    }

    // Carry both rails across short stone landings between spans, without changing
    // the road bed. Junctions keep their openings through the final column mask.
    private static BitSet guardedSections(Route route, Cliff[] cliffs) {
        List<Point> path = route.path();
        BitSet guarded = new BitSet(path.size());
        int previous = -1;
        for (int i = 0; i < path.size(); i++) {
            Point point = path.get(i);
            if (point.layer() == Layer.TUNNEL) {
                previous = -1;
                continue;
            }
            if (point.layer() != Layer.BRIDGE && (cliffs == null || cliffs[i] == null || !cliffs[i].bridge())) continue;
            if (previous >= 0 && i - previous <= 17 && straightSpan(path, previous, i + 1))
                guarded.set(previous, i + 1);
            guarded.set(i);
            previous = i;
        }
        return guarded;
    }

    // Use one material across the tread, including its outside rail supports.
    // A buried deck is a tunnel, not a shallow approach.
    private static boolean lowApproach(TerrainView view, Lane lane) {
        BlockPos axis = lane.route().path().get(lane.step()).pos();
        if (!view.contains(axis.getX(), axis.getZ())) return false;
        int rise = lane.y() - view.sample(axis.getX(), axis.getZ());
        return rise >= 0 && rise < 4;
    }

    private static boolean tunnelLight(Lane lane) {
        List<Point> path = lane.route().path();
        int step = lane.step();
        // Anchor spacing to the portal, even when the approach starts in another chunk.
        int start = step;
        while (start > 0 && path.get(start - 1).layer() == Layer.TUNNEL) start--;
        int distance = (step - start) % TUNNEL_LIGHT_SPACING;
        boolean exit = step + 1 == path.size() || path.get(step + 1).layer() != Layer.TUNNEL;
        return distance == 0 || exit && distance >= TUNNEL_LIGHT_SPACING / 2;
    }

    private static boolean pierAt(Lane lane) {
        int i = lane.step;
        return i % PIER_SPACING == 0 || lane.layer() == Layer.BRIDGE && lane.route.path().get(i - 1).layer() != Layer.BRIDGE;
    }

    private static boolean openEdge(Long2ObjectMap<List<Lane>> columns, int x, int z, Lane lane, Direction side) {
        List<Lane> adjacent = columns.get(ChunkPos.pack(x + side.getStepX(), z + side.getStepZ()));
        return adjacent == null || adjacent.stream().noneMatch(p -> Math.abs(lane.y() - p.y()) <= 1);
    }

    private static Cliff[] cliffSections(TerrainView view, Route route, LongSet protectedSites, boolean cliffFinish) {
        List<Point> path = route.path();
        Cliff[] samples = new Cliff[path.size()];
        for (int i = 1; cliffFinish && i < path.size() - 1; i++) {
            Point point = path.get(i);
            if (point.layer() == Layer.TUNNEL || protectedSites.contains(ChunkPos.pack(point.pos().getX(), point.pos().getZ())))
                continue;
            Direction side = heading(path, i).getClockWise();
            // Probe beyond the local shoulder. A narrow mesa can stay high beside
            // the road for several blocks before dropping into the valley; probing
            // only the road edge sees its own cut bank and misclassifies the ridge
            // as ordinary ground, which then gets a solid road footing.
            int reach = point.grade().width / 2 + 6;
            int right = sideHeight(view, point.pos(), side, reach);
            int left = sideHeight(view, point.pos(), side.getOpposite(), reach);
            int y = point.pos().getY();
            if (right <= y - CLIFF_DROP && left <= y - CLIFF_DROP) samples[i] = new Cliff(side, true);
            else if (right <= y - CLIFF_DROP && left >= y - 2) samples[i] = new Cliff(side, false);
            else if (left <= y - CLIFF_DROP && right >= y - 2) samples[i] = new Cliff(side.getOpposite(), false);
        }
        Cliff[] sections = new Cliff[samples.length];
        for (int start = 1; start < samples.length - 1; start++) {
            Cliff here = samples[start];
            if (here == null) continue;
            int end = start + 1;
            while (end < samples.length && here.matches(samples[end])) end++;
            // Ignore isolated samples. Only upgrade to a bridge when the accepted alignment is already straight.
            if (end - start >= 2 && (!here.bridge() || straightSpan(path, start, end)))
                System.arraycopy(samples, start, sections, start, end - start);
            start = end - 1;
        }
        // Split high runs at changes of bearing so one bend cannot veto both straight spans.
        for (int start = 0; start < path.size(); ) {
            if (!highAboveGround(view, path.get(start), protectedSites)) {
                start++;
                continue;
            }
            int end = start + 1;
            while (end < path.size() && highAboveGround(view, path.get(end), protectedSites)
                    && straightSpan(path, start, end + 1)) end++;
            Arrays.fill(sections, start, end, Cliff.VIADUCT);
            start = end;
        }
        // A cut along a raised bank is a stone shelf even if the original
        // survey saw a deep gap. Only its downhill edge needs a railing.
        for (int i = 0; i < path.size(); i++) {
            Direction bank = path.get(i).bank();
            if (bank != null) sections[i] = new Cliff(bank.getOpposite(), false);
        }
        return sections;
    }

    static boolean highAboveGround(TerrainView view, Point point, LongSet protectedSites) {
        BlockPos p = point.pos();
        return point.layer() == Layer.GROUND && view.contains(p.getX(), p.getZ())
                && !protectedSites.contains(ChunkPos.pack(p.getX(), p.getZ()))
                && p.getY() - view.sample(p.getX(), p.getZ()) > MAX_ROAD_FILL;
    }

    private static int sideHeight(TerrainView view, BlockPos center, Direction side, int reach) {
        int dx = side.getStepX(), dz = side.getStepZ();
        int x = center.getX() + dx * reach, z = center.getZ() + dz * reach;
        int outerX = x + dx * 2, outerZ = z + dz * 2;
        if (!view.contains(x, z) || !view.contains(outerX, outerZ)) return center.getY() - 3;
        return Math.max(view.sample(x, z), view.sample(outerX, outerZ));
    }

    // On an oblique climb a sideways raster step must not introduce an extra
    // rise. Project every shoulder onto the same row as the center tread.
    private record Ramp(BlockPos start, BlockPos end, boolean alongX) {
        Point rowAtJoin(Point point, int x, int z, int step, Map<Integer, Ramp> ramps) {
            // An outer tread at the seam can belong to the next flight's row.
            int axis = this.alongX ? x : z;
            int a = this.alongX ? this.start.getX() : this.start.getZ();
            int b = this.alongX ? this.end.getX() : this.end.getZ();
            if (axis < Math.min(a, b) || axis > Math.max(a, b)) {
                boolean before = Math.abs(axis - a) < Math.abs(axis - b);
                for (int i = 1; i <= point.grade().width; i++) {
                    Ramp other = ramps.get(step + (before ? -i : i));
                    if (other == null || other.alongX != this.alongX) break;
                    if (other == this) continue;
                    BlockPos edge = before ? other.end : other.start;
                    if (edge.distManhattan(before ? this.start : this.end) <= 2)
                        return other.row(point, x, z);
                    break;
                }
            }
            return this.row(point, x, z);
        }

        Point row(Point point, int x, int z) {
            int origin = this.alongX ? this.start.getX() : this.start.getZ();
            int span = (this.alongX ? this.end.getX() : this.end.getZ()) - origin;
            int length = Math.abs(span);
            int progress = Math.clamp((long) ((this.alongX ? x : z) - origin) * Integer.signum(span), 0, length);
            int rise = this.end.getY() - this.start.getY();
            int y = this.start.getY() + Integer.signum(rise) * ((Math.abs(rise) * progress + length / 2) / length);
            return new Point(point.pos().atY(y), point.layer(), point.grade(), point.bank());
        }
    }

    private static void alignSteepFlights(List<Point> path, LongSet sites, Map<Integer, Ramp> ramps) {
        for (int start = 0; start + 10 < path.size(); start++) {
            Point first = path.get(start);
            if (first.layer() != Layer.GROUND || ramps.containsKey(start)) continue;
            BlockPos a = first.pos();
            int end = start;
            while (end + 1 < path.size() && end - start < MountainValleyBridges.MAX_SPAN) {
                Point next = path.get(end + 1);
                BlockPos p = next.pos();
                if (next.layer() != Layer.GROUND || next.grade() != first.grade() || ramps.containsKey(end + 1)
                        || sites.contains(ChunkPos.pack(p.getX(), p.getZ()))
                        || Math.abs(p.getX() - a.getX()) + Math.abs(p.getZ() - a.getZ()) != end + 1 - start) break;
                end++;
            }
            for (; end >= start + 10; end--) {
                BlockPos b = path.get(end).pos();
                int dx = Math.abs(b.getX() - a.getX()), dz = Math.abs(b.getZ() - a.getZ());
                int length = Math.max(dx, dz), rise = Math.abs(b.getY() - a.getY());
                if (Math.min(dx, dz) < 2) break;
                if (rise * 2 < length || rise > length || Math.min(dx, dz) * 2 > length) continue;
                Ramp ramp = new Ramp(a, b, dx > dz);
                boolean fits = true;
                for (int i = start; i <= end; i++) {
                    Point point = path.get(i);
                    BlockPos p = point.pos();
                    int lateral = dx > dz ? Math.abs(p.getZ() - a.getZ()) : Math.abs(p.getX() - a.getX());
                    int progress = i - start - lateral;
                    // Keep square corners and switchback landings level.
                    if (i > start && i < end && heading(path, i - 1) == heading(path, i)
                            && (heading(path, i).getAxis() == Direction.Axis.X) != (dx > dz)) {
                        fits = false;
                        break;
                    }
                    if (Math.abs(lateral * length - progress * Math.min(dx, dz)) > 2 * length
                            || Math.abs(ramp.row(point, p.getX(), p.getZ()).pos().getY() - p.getY()) > 1) {
                        fits = false;
                        break;
                    }
                }
                if (!fits) continue;
                for (int i = start; i <= end; i++) ramps.put(i, ramp);
                start = end;
                break;
            }
        }
    }

    private static Map<Integer, Ramp> ramps(List<Point> path, LongSet protectedSites) {
        Map<Integer, Ramp> result = new HashMap<>();
        for (int i = 0; i + 8 < path.size(); i++) {
            if (path.get(i).layer() != Layer.GROUND) continue;
            Direction first = heading(path, i), second = heading(path, i + 1);
            if (first.getAxis() == second.getAxis()) continue;
            int end = i;
            while (end + 1 < path.size() && path.get(end + 1).layer() == Layer.GROUND
                    && heading(path, end) == ((end - i) % 2 == 0 ? first : second)) {
                BlockPos p = path.get(end + 1).pos();
                if (protectedSites.contains(ChunkPos.pack(p.getX(), p.getZ()))) break;
                end++;
            }
            if (end - i < 8) continue;
            Ramp ramp = new Ramp(path.get(i).pos(), path.get(end).pos(), false);
            boolean fits = Math.abs(ramp.end.getY() - ramp.start.getY()) <= Math.abs(ramp.end.getZ() - ramp.start.getZ());
            for (int j = i; fits && j <= end; j++) {
                Point p = path.get(j);
                fits = Math.abs(ramp.row(p, p.pos().getX(), p.pos().getZ()).pos().getY() - p.pos().getY()) <= 1;
            }
            if (fits) for (int j = i; j <= end; j++) result.put(j, ramp);
            i = end - 1;
        }
        return result;
    }

    private static Long2ObjectMap<Slope> slopes(Long2ObjectMap<List<Lane>> columns, List<Route> routes) {
        Long2ObjectMap<Slope> slopes = new Long2ObjectOpenHashMap<>();
        // Match adjacent treads on the actual (resolved) cross-sections, not just the original centerline.
        columns.forEach((key, lanes) -> {
            ChunkPos p = ChunkPos.unpack(key);
            for (Lane high : lanes)
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    int x = p.x() + d.getStepX(), z = p.z() + d.getStepZ();
                    for (Lane low : columns.getOrDefault(ChunkPos.pack(x, z), List.of())) {
                        if (high.layer() != low.layer() || high.y() != low.y() + 1) continue;
                        if (high.route() == low.route() && high.step() >= 0 && low.step() >= 0) {
                            if (Math.abs(high.step() - low.step()) > 2 * high.point().grade().width) continue;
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
        return columns.getOrDefault(ChunkPos.pack(point.pos().getX(), point.pos().getZ()), List.of()).stream().anyMatch(lane -> lane.y() == point.pos().getY() && lane.layer() == point.layer());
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

    public record Plan(List<Route> routes, List<MountainWorks.Run> runs, Set<Node> unserved, long volume,
                       List<BlockPos> plazas, LongSet protectedSites, List<MountainEarthworks.Site> sites) {
    }

    private record Lane(Route route, Point point, int step, int offset, Square square) {
        Lane(Route route, Point point, int step, int offset) {
            this(route, point, step, offset, null);
        }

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

    private record Square(BlockPos center, int radius) {
        boolean touches(int x, int z) {
            for (Direction side : Direction.Plane.HORIZONTAL)
                if (this.contains(x + side.getStepX(), z + side.getStepZ())) return true;
            return false;
        }

        boolean contains(int x, int z) {
            return squareDistance(this.center, x, z, this.radius) <= this.radius;
        }

        BlockState tile(int x, int z) {
            int dx = Math.abs(x - this.center.getX()), dz = Math.abs(z - this.center.getZ());
            int edge = squareDistance(this.center, x, z, this.radius);
            if (edge == this.radius) return Blocks.POLISHED_DEEPSLATE.defaultBlockState();
            if (edge == this.radius - 1) return Blocks.POLISHED_DIORITE.defaultBlockState();
            if (dx + dz <= 1) return Blocks.SMOOTH_STONE.defaultBlockState();
            if (dx == 0 || dz == 0) return Blocks.POLISHED_GRANITE.defaultBlockState();
            return Blocks.POLISHED_ANDESITE.defaultBlockState();
        }
    }

    private record Cliff(Direction lowSide, boolean bridge) {
        // Every open edge can be lateral on a rasterized diagonal.
        static final Cliff VIADUCT = new Cliff(null, true);

        boolean exposed(Direction side) {
            return this == VIADUCT || side == this.lowSide || this.bridge && side == this.lowSide.getOpposite();
        }

        boolean matches(Cliff other) {
            return other != null && this.bridge == other.bridge && (this.bridge || this.lowSide == other.lowSide);
        }
    }

    private static final class Slope {
        int down, up, centerDown;
    }
}
