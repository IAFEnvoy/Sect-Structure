package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;

import java.util.*;

import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainTopology.*;

/**
 * Phase 3: the spine owns the candidate positions; facilities don't get to move it.
 */
public final class MountainFacilities {
    public static final int SEARCH_RADIUS = 16, DISTRICT_SPUR_LIMIT = 144, SPACING = 28;
    private static final int ORDINARY_LIMIT = 18, HILLTOP_LIMIT = 4, INFILL_LIMIT = 42;

    private MountainFacilities() {
    }

    public static Plan place(TerrainView view, Network network, long facilityBudget) {
        return place(view, network, facilityBudget, 8);
    }

    public static Plan place(TerrainView view, Network network, long facilityBudget, int hallsPerPeak) {
        List<Facility> facilities = new LinkedList<>();
        List<Edge> edges = new LinkedList<>(network.edges());
        List<Node> busy = new LinkedList<>(network.nodes());
        GateLine entrance = network.entrance();
        EnumMap<Kind, Integer> counts = new EnumMap<>(Kind.class);
        int nextId = network.nodes().size();
        long cost = 0;
        List<Satellite> satelliteList = new LinkedList<>();
        for (Hill hill : hilltops(view, network, busy)) {
            Site site = hill.site;
            if (!entrance.fits(site.pos, hill.kind.radius) || cost + site.earth > facilityBudget || covered(site.pos, hill.kind.radius, busy))
                continue;
            Node node = new Node(nextId++, Type.POI, site.pos, hill.kind.radius);
            Node junction = new Node(nextId++, Type.JUNCTION, hill.junction, 0);
            facilities.add(new Facility(node, hill.kind, hill.host, junction, site.entrance, site.earth, true));
            edges.add(new Edge(junction, node, hill.kind.grade, MountainPeaks.coarse(view, junction.pos(), node.pos(), true)));
            busy.add(node);
            counts.merge(hill.kind, 1, Integer::sum);
            cost += site.earth;
            if (facilities.size() == HILLTOP_LIMIT) break;
        }
        // A clipped perpendicular bisector is a Voronoi edge only while no third cluster is closer.
        for (Edge edge : network.edges()) {
            if (network.plains() || satelliteList.size() >= 4 || edge.grade() != Grade.MAIN || edge.a().type() == Type.JUNCTION || edge.b().type() == Type.JUNCTION)
                continue;
            BlockPos a = edge.a().pos();
            BlockPos b = edge.b().pos();
            double length = MountainPeaks.planarDistance(a, b);
            List<BlockPos> points = edge.guide().points();
            BlockPos mid = points.get(points.size() / 2);
            for (int offset : new int[]{52, -52, 44, -44, 68, -68, 84, -84}) {
                int x = (int) Math.round((a.getX() + b.getX()) * .5 + offset * (a.getZ() - b.getZ()) / length);
                int z = (int) Math.round((a.getZ() + b.getZ()) * .5 + offset * (b.getX() - a.getX()) / length);
                if (!view.contains(x - 42, z - 42) || !view.contains(x + 42, z + 42)) continue;
                BlockPos dock = new BlockPos(x, view.sample(x, z), z);
                if (!entrance.fits(dock, 2) || view.fluid(x, z) >= dock.getY() || covered(dock, 3, busy)
                        || network.nodes().stream().anyMatch(n -> n.type() != Type.JUNCTION
                        && MountainPeaks.planarDistance(n.pos(), dock) + 1 < MountainPeaks.planarDistance(a, dock)))
                    continue;
                Node host = new Node(nextId++, Type.JUNCTION, mid, 0);
                Node access = new Node(nextId++, Type.JUNCTION, dock, 0);
                Edge feeder = new Edge(host, access, Grade.BRANCH, MountainPeaks.coarse(view, mid, dock, true));
                int before = satelliteList.size();
                for (int side : new int[]{1, -1}) {
                    Kind kind = side == 1 ? Kind.HERB_GARDEN : Kind.RESIDENCE;
                    int px = x + (int) Math.round(side * 20 * (b.getX() - a.getX()) / length);
                    int pz = z + (int) Math.round(side * 20 * (b.getZ() - a.getZ()) / length);
                    int y = Math.clamp(view.sample(px, pz), dock.getY() - 3, dock.getY() + 3);
                    if (y >= Math.max(a.getY(), b.getY()) - 5) continue;
                    BlockPos p = new BlockPos(px, y, pz);
                    if (!entrance.fits(p, kind.radius) || covered(p, kind.radius, busy) || !dryPad(view, p, kind.radius, 32))
                        continue;
                    int earth = MountainPeaks.shapeCost(view, px, pz, y, 8) + 475;
                    if (earth > 3600 || cost + earth > facilityBudget) continue;
                    Node node = new Node(nextId++, Type.POI, p, kind.radius);
                    Edge terminal = new Edge(access, node, Grade.BRANCH, MountainPeaks.coarse(view, dock, p, true));
                    Facility f = new Facility(node, kind, edge, access, front(p, dock), earth, false);
                    if (satelliteList.size() == before) edges.add(feeder);
                    satelliteList.add(new Satellite(f, feeder, terminal));
                    facilities.add(f);
                    busy.add(node);
                    edges.add(terminal);
                    cost += earth;
                }
                if (satelliteList.size() > before) break;
            }
        }
        for (Edge edge : network.edges()) {
            int next = SPACING;
            double distance = 0;
            List<BlockPos> samples = edge.guide().points();
            for (int i = 1; i + 1 < samples.size(); i++) {
                BlockPos p = samples.get(i);
                distance += MountainPeaks.planarDistance(samples.get(i - 1), p);
                if (distance < next) continue;
                next += SPACING;
                if (facilities.size() >= ORDINARY_LIMIT || covered(p, 2, busy)) continue;
                BlockPos a = samples.get(i - 1), b = samples.get(i + 1);
                int dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ();
                if (dx == 0 && dz == 0) continue;
                double norm = Math.hypot(dx, dz);
                List<Kind> kinds = Arrays.stream(Kind.values()).filter(k -> k.radius < 16).sorted(Comparator.comparingInt(k -> counts.getOrDefault(k, 0))).toList();
                for (Kind kind : kinds) {
                    if (counts.getOrDefault(kind, 0) >= 3) continue;
                    Site site = find(view, p, -dz / norm, dx / norm, kind, busy, entrance);
                    if (site == null || cost + site.earth() > facilityBudget) continue;
                    Node node = new Node(nextId++, Type.POI, site.pos, kind.radius);
                    Node junction = new Node(nextId++, Type.JUNCTION, p, 0);
                    facilities.add(new Facility(node, kind, edge, junction, site.entrance, site.earth, false));
                    edges.add(new Edge(junction, node, kind.grade, MountainPeaks.coarse(view, p, node.pos(), true)));
                    busy.add(node);
                    counts.merge(kind, 1, Integer::sum);
                    cost += site.earth;
                    break;
                }
            }
        }
        List<Shelf> shelves = shelves(view, network, busy);
        shelves.removeIf(s -> !entrance.fits(s.center, Kind.ARENA.radius));
        for (int pick = 0; pick < Math.clamp(hallsPerPeak - 2, 4, 8); pick++) {
            Kind kind = pick % 3 == 0 ? Kind.ARENA : pick % 3 == 1 ? Kind.RESIDENCE : Kind.HERB_GARDEN;
            long remaining = facilityBudget - cost;
            int preferredDistance = pick < 4 ? 54 : 102;
            List<Shelf> chosen = new LinkedList<>(shelves);
            chosen.removeIf(shelf -> shelf.volume > remaining || covered(shelf.center, kind.radius, busy));
            chosen.sort(Comparator.comparingDouble(shelf -> shelf.volume * .024 + Math.abs(shelf.distance - preferredDistance) * 1.35
                    + Math.abs(shelf.center.getY() - shelf.dock.pos.getY()) * 1.5
                    - Math.min(86, satelliteList.stream().mapToDouble(site -> MountainPeaks.planarDistance(shelf.center, site.facility.node.pos()))
                    .min().orElse(0)) * .70));
            for (Shelf shelf : chosen) {
                BlockPos p = shelf.center, origin = shelf.dock.pos;
                Direction front = front(p, origin);
                BlockPos dock = null;
                double lowest = Double.POSITIVE_INFINITY;
                for (int shift = -6; shift <= 6; shift += 3)
                    for (int offset : new int[]{18, 21, 24}) {
                        BlockPos q = p.relative(front, offset).relative(front.getClockWise(), shift);
                        if (!entrance.fits(q, 2) || !view.contains(q.getX(), q.getZ())) continue;
                        int y = view.sample(q.getX(), q.getZ());
                        q = q.atY(y);
                        if (view.fluid(q.getX(), q.getZ()) > y || q.distManhattan(p) > 27 || covered(q, 0, busy))
                            continue;
                        double g = Math.abs(y - p.getY()) * 4 + view.slope(view.cellX(q.getX()), view.cellZ(q.getZ())) * 10 + q.distManhattan(origin) * .3;
                        if (g < lowest) {
                            lowest = g;
                            dock = q;
                        }
                    }
                if (dock == null) continue;
                Node access = new Node(nextId++, Type.JUNCTION, dock, 0);
                Node host = new Node(nextId++, Type.JUNCTION, origin, 0);
                Node node = new Node(nextId++, Type.POI, p, kind.radius);
                Edge feeder = new Edge(host, access, Grade.BRANCH, MountainPeaks.coarse(view, origin, dock, true));
                Edge terminal = new Edge(access, node, Grade.BRANCH, MountainPeaks.coarse(view, dock, p, true));
                Facility facility = new Facility(node, kind, shelf.dock.edge, access, front, shelf.volume, false);
                satelliteList.add(new Satellite(facility, feeder, terminal));
                facilities.add(facility);
                busy.add(node);
                edges.add(feeder);
                edges.add(terminal);
                cost += shelf.volume;
                break;
            }
        }
        // Join nearby foothill buildings along the terrain-aware coarse guide. Similar pad
        // heights keep these links close to a contour; steep switchbacks are shaped later.
        List<Edge> links = new LinkedList<>();
        for (int i = 0; i < facilities.size(); i++)
            for (int j = 0; j < i; j++) {
                Facility a = facilities.get(j), b = facilities.get(i);
                if (a.kind.grade != Grade.BRANCH || b.kind.grade != Grade.BRANCH || a.kind == Kind.GROTTO || b.kind == Kind.GROTTO)
                    continue;
                boolean foothillPair = !a.hilltop && !b.hilltop;
                int elevationDelta = Math.abs(a.node.pos().getY() - b.node.pos().getY());
                boolean contourPair = foothillPair && elevationDelta <= 8;
                double length = MountainPeaks.planarDistance(a.node.pos(), b.node.pos());
                if (length < 29 || length > 125) continue;
                boolean sameShoulder = foothillPair && a.host.equals(b.host) && a.junction.pos().distManhattan(b.junction.pos()) < 32;
                if (sameShoulder && (!contourPair || length > 72)) continue;
                links.add(new Edge(a.node, b.node, Grade.BRANCH, MountainPeaks.coarse(view, a.node.pos(), b.node.pos(), true)));
            }
        links.sort(Comparator.comparingDouble(e -> e.guide().cost()));
        Object2IntMap<Node> branchDegree = new Object2IntOpenHashMap<>();
        int branches = 0;
        for (Edge link : links) {
            if (branchDegree.getOrDefault(link.a(), 0) >= 2 || branchDegree.getOrDefault(link.b(), 0) >= 2) continue;
            edges.add(link);
            branchDegree.merge(link.a(), 1, Integer::sum);
            branchDegree.merge(link.b(), 1, Integer::sum);
            if (++branches >= 13) break;
        }
        List<Edge> accessEdges = new LinkedList<>(network.edges());
        satelliteList.forEach(satellite -> accessEdges.add(satellite.feeder()));
        List<Pocket> pockets = pockets(view, accessEdges, busy);
        pockets.removeIf(p -> !entrance.fits(p.site.pos, p.kind.radius));
        Set<Node> infill = new LinkedHashSet<>();
        // Variable-radius Poisson-style best-candidate sampling. Existing sites seed the sample;
        // choose among valid dry pockets by clearance from selected footprints, then cost.
        for (int n = 0; n < Math.min(INFILL_LIMIT, Math.max(2, hallsPerPeak * 4)); n++) {
            final long left = facilityBudget - cost;
            Optional<Pocket> best = pockets.stream().filter(p -> p.site.earth <= left && freeRadius(p, busy) >= 0)
                    .max(Comparator.comparingDouble(p -> Math.min(42, freeRadius(p, busy)) - p.site.score * .08));
            if (best.isEmpty()) break;
            Pocket pocket = best.orElseThrow();
            Site site = pocket.site;
            Sample dock = pocket.host;
            Node node = new Node(nextId++, Type.POI, site.pos, pocket.kind.radius);
            Node junction = new Node(nextId++, Type.JUNCTION, dock.pos, 0);
            facilities.add(new Facility(node, pocket.kind, dock.edge, junction, site.entrance, site.earth, false));
            edges.add(new Edge(junction, node, Grade.TRAIL, MountainPeaks.coarse(view, dock.pos, node.pos(), true)));
            busy.add(node);
            infill.add(node);
            cost += site.earth;
        }
        // Add cross-links between nearby POIs with different host routes, not redundant branches
        // between points already sharing the same short section of spine.
        List<Edge> connectors = new LinkedList<>();
        for (int i = 0; i < facilities.size(); i++)
            for (int j = 0; j < i; j++) {
                Facility a = facilities.get(j);
                Facility b = facilities.get(i);
                if ((!infill.contains(a.node) && !infill.contains(b.node))
                        || a.host.equals(b.host) && a.junction.pos().distManhattan(b.junction.pos()) < 22
                        || a.kind == Kind.GROTTO || b.kind == Kind.GROTTO) continue;
                int distance = a.node.pos().distManhattan(b.node.pos());
                if (distance < 13 || distance > 68) continue;
                connectors.add(new Edge(a.node, b.node, Grade.TRAIL, MountainPeaks.coarse(view, a.node.pos(), b.node.pos(), true)));
            }
        Object2IntMap<Node> degree = new Object2IntOpenHashMap<>();
        connectors.sort(Comparator.comparingDouble(e -> e.guide().cost()));
        int count = 0;
        for (Edge edge : connectors) {
            if (degree.getOrDefault(edge.a(), 0) >= 2 || degree.getOrDefault(edge.b(), 0) >= 2) continue;
            edges.add(edge);
            degree.merge(edge.a(), 1, Integer::sum);
            degree.merge(edge.b(), 1, Integer::sum);
            if (++count >= 24) break;
        }
        return new Plan(network, List.copyOf(facilities), List.copyOf(edges), List.copyOf(satelliteList), shelves.stream().map(Shelf::center).toList(), Set.copyOf(infill));
    }

    private static List<Pocket> pockets(TerrainView view, List<Edge> hosts, List<Node> busy) {
        Long2ObjectMap<Sample> candidates = new Long2ObjectLinkedOpenHashMap<>();
        for (Edge edge : hosts)
            for (BlockPos sample : edge.guide().points()) {
                int baseX = Math.floorDiv(sample.getX(), 5) * 5, baseZ = Math.floorDiv(sample.getZ(), 5) * 5;
                for (int dz = -20; dz <= 20; dz += 5)
                    for (int dx = -20; dx <= 20; dx += 5) {
                        long lattice = ChunkPos.pack(baseX + dx, baseZ + dz);
                        int hash = Long.hashCode(mix(lattice));
                        int x = baseX + dx + Math.floorMod(hash, 5), z = baseZ + dz + Math.floorMod(hash >>> 8, 5);
                        int distance = Math.abs(x - sample.getX()) + Math.abs(z - sample.getZ());
                        if (distance > 23) continue;
                        long column = ChunkPos.pack(x, z);
                        Sample previous = candidates.get(column);
                        if (previous == null || Math.abs(previous.pos.getX() - x) + Math.abs(previous.pos.getZ() - z) > distance)
                            candidates.put(column, new Sample(edge, sample));
                    }
            }
        List<Pocket> result = new LinkedList<>();
        for (Long2ObjectMap.Entry<Sample> entry : candidates.long2ObjectEntrySet()) {
            ChunkPos column = ChunkPos.unpack(entry.getLongKey());
            int x = column.x(), z = column.z();
            if (!view.contains(x - 8, z - 8) || !view.contains(x + 8, z + 8)) continue;
            Sample dock = entry.getValue();
            BlockPos source = dock.pos;
            int natural = view.sample(x, z);
            int y = natural;
            BlockPos pos = new BlockPos(x, y, z);
            int horizontal = Math.abs(source.getX() - x) + Math.abs(source.getZ() - z), distance = pos.distManhattan(source);
            Kind kind = switch ((int) Math.floorMod(mix(entry.getLongKey()), 3L)) {
                case 0 -> Kind.SHRINE;
                case 1 -> Kind.TEA_SHELTER;
                default -> Kind.PAVILION;
            };
            if (horizontal <= kind.radius + 3 || distance > 31 || y > view.maxY() - 18 || view.fluid(x, z) > natural || view.slope(view.cellX(x), view.cellZ(z)) > 1.65f)
                continue;
            int earth = MountainPeaks.shapeCost(view, x, z, y, kind.radius + 1) + 24;
            // A small shoulder can be a useful terrace without needing its crest as the floor.
            // Keep the cut local, and rank the cut together with the climb from the dock.
            if (earth > 230 || Math.abs(y - source.getY()) > 9) {
                y = Math.clamp(MountainPeaks.median(view, x, z, kind.radius), natural - 4, natural + 2);
                pos = pos.atY(y);
                distance = pos.distManhattan(source);
                earth = MountainPeaks.shapeCost(view, x, z, y, kind.radius + 1) + 24;
            }
            if (distance > 29 || Math.abs(y - source.getY()) > 10 || earth > 350 || !dryPad(view, pos, kind.radius))
                continue;
            Pocket pocket = new Pocket(new Site(pos, front(pos, source), earth, earth * .15 + distance), kind, dock);
            if (freeRadius(pocket, busy) >= 0) result.add(pocket);
        }
        return result;
    }

    private static boolean dryPad(TerrainView view, BlockPos center, int radius) {
        return dryPad(view, center, radius, 8);
    }

    private static boolean dryPad(TerrainView view, BlockPos center, int radius, int relief) {
        for (int dz : new int[]{-radius, 0, radius})
            for (int dx : new int[]{-radius, 0, radius}) {
                int x = center.getX() + dx, z = center.getZ() + dz, y = view.sample(x, z);
                if (view.fluid(x, z) > y || Math.abs(y - center.getY()) > relief) return false;
            }
        return true;
    }

    private static double freeRadius(Pocket p, List<Node> busy) {
        return busy.stream().mapToDouble(n -> MountainPeaks.planarDistance(p.site.pos, n.pos())
                - p.kind.radius - n.radius() - (n.radius() >= 13 ? 6 : 3)).min().orElse(42);
    }

    private static long mix(long x) {
        x ^= x >>> 33;
        x *= 0xff51afd7ed558ccdL;
        x ^= x >>> 33;
        return x;
    }

    private static List<Shelf> shelves(TerrainView view, Network network, List<Node> busy) {
        ArrayList<Sample> spine = new ArrayList<>();
        for (Edge e : network.edges())
            if (e.grade() == Grade.MAIN)
                for (BlockPos p : e.guide().points()) spine.add(new Sample(e, p));
        if (spine.isEmpty()) return List.of();
        ArrayList<Shelf> shelves = new ArrayList<>();
        int r = Kind.ARENA.radius;
        for (int z = view.originZ() + 40; z <= view.maxZ() - 40; z += 8)
            for (int x = view.originX() + 40; x <= view.maxX() - 40; x += 8) {
                int natural = view.sample(x, z);
                BlockPos site = new BlockPos(x, natural, z);
                if (covered(site, r + 3, busy) || natural > view.maxY() - 18 || view.fluid(x, z) > natural) continue;
                Sample nearest = null;
                int distance = 127 * 127;
                for (Sample sample : spine) {
                    int dx = sample.pos.getX() - x, dz = sample.pos.getZ() - z, sq = dx * dx + dz * dz;
                    if (sq < distance) {
                        nearest = sample;
                        distance = sq;
                    }
                }
                if (nearest == null || distance < 32 * 32 || Math.abs(natural - nearest.pos.getY()) > 43) continue;
                boolean dry = true;
                int min = natural, max = natural;
                for (int dz = -12; dz <= 12 && dry; dz += 8)
                    for (int dx = -12; dx <= 12; dx += 8) {
                        int h = view.sample(x + dx, z + dz);
                        dry &= view.fluid(x + dx, z + dz) <= h;
                        min = Math.min(min, h);
                        max = Math.max(max, h);
                    }
                if (!dry || max - min > 13 || view.slope(view.cellX(x), view.cellZ(z)) > 1.5) continue;
                int y = MountainPeaks.median(view, x, z, r);
                int earth = MountainPeaks.shapeCost(view, x, z, y, r + 2) + 475;
                if (earth <= 3300) shelves.add(new Shelf(site.atY(y), nearest, earth, (int) Math.sqrt(distance)));
            }
        return shelves;
    }

    private static List<Hill> hilltops(TerrainView view, Network network, List<Node> busy) {
        // A separate catchment search, not a perpendicular road-shoulder projection. A small summit
        // may be outside SEARCH_RADIUS so long as its entire spur still fits the 32-block limit.
        record Dock(Edge edge, BlockPos anchor, int distance) {
        }
        Map<BlockPos, Dock> docks = new LinkedHashMap<>();
        for (Edge edge : network.edges())
            for (BlockPos anchor : edge.guide().points()) {
                for (int dz = -28; dz <= 28; dz += TerrainView.CELL)
                    for (int dx = -28; dx <= 28; dx += TerrainView.CELL) {
                        int horizontal = Math.abs(dx) + Math.abs(dz);
                        if (horizontal > SEARCH_RADIUS * 2) continue;
                        int x = anchor.getX() + dx, z = anchor.getZ() + dz;
                        if (!view.contains(x - 12, z - 12) || !view.contains(x + 12, z + 12)) continue;
                        BlockPos p = new BlockPos(x, view.sample(x, z), z);
                        int distance = p.distManhattan(anchor);
                        if (distance > 2 * SEARCH_RADIUS || distance == 0) continue;
                        Dock previous = docks.get(p);
                        if (previous == null || previous.distance > distance)
                            docks.put(p, new Dock(edge, anchor, distance));
                    }
            }
        List<Hill> hills = new ArrayList<>();
        for (Map.Entry<BlockPos, Dock> entry : docks.entrySet()) {
            BlockPos p = entry.getKey();
            Dock dock = entry.getValue();
            int x = p.getX(), z = p.getZ(), y = p.getY();
            if (dock.distance < 10 || covered(p, 6, busy) || y > view.maxY() - 17 || view.fluid(x, z) > y) continue;
            int max = Integer.MIN_VALUE, min = Integer.MAX_VALUE, ring = 0;
            for (int dz = -8; dz <= 8; dz += TerrainView.CELL)
                for (int dx = -8; dx <= 8; dx += TerrainView.CELL) {
                    int sample = view.sample(x + dx, z + dz);
                    max = Math.max(max, sample);
                    if (Math.max(Math.abs(dx), Math.abs(dz)) == 8) {
                        ring += sample;
                        min = Math.min(min, sample);
                    }
                }
            double relief = y - ring / 16.0;
            if (max > y || relief < 1 || y - min > 14) continue;
            Kind kind = relief >= 2.0 ? Kind.LOOKOUT : Kind.SHRINE;
            int earth = MountainPeaks.shapeCost(view, x, z, y, kind.radius + 1) + 24;
            if (earth > 380) continue;
            Direction entrance = front(p, dock.anchor);
            hills.add(new Hill(new Site(p, entrance, earth, earth * .22 + dock.distance - 5 * relief), kind, dock.edge, dock.anchor));
        }
        hills.sort(Comparator.comparingDouble(h -> h.site.score));
        return hills;
    }

    private static Direction front(BlockPos p, BlockPos anchor) {
        return Math.abs(anchor.getX() - p.getX()) >= Math.abs(anchor.getZ() - p.getZ()) ? (anchor.getX() < p.getX() ? Direction.WEST : Direction.EAST) : (anchor.getZ() < p.getZ() ? Direction.NORTH : Direction.SOUTH);
    }

    private static Site find(TerrainView view, BlockPos anchor, double dx, double dz, Kind kind, List<Node> busy, GateLine line) {
        Site best = null;
        for (int side : new int[]{1, -1})
            for (int offset = 8; offset <= SEARCH_RADIUS; offset += 2) {
                for (int slide = -3; slide <= 3; slide += 3) {
                    int x = anchor.getX() + (int) Math.round(dx * side * offset + dz * slide);
                    int z = anchor.getZ() + (int) Math.round(dz * side * offset - dx * slide);
                    int room = kind.radius + 4;
                    if (!view.contains(x - room, z - room) || !view.contains(x + room, z + room)) continue;
                    int y = view.sample(x, z);
                    BlockPos p = new BlockPos(x, y, z);
                    if (!line.fits(p, kind.radius) || y < view.minY() + 12 || y > view.maxY() - 17 || covered(p, kind.radius, busy)
                            || view.fluid(x, z) > y || MountainPeaks.planarDistance(anchor, p) > SEARCH_RADIUS)
                        continue;
                    int vertical = Math.abs(y - anchor.getY());
                    if (Math.abs(x - anchor.getX()) + Math.abs(z - anchor.getZ()) + vertical > SEARCH_RADIUS * 2)
                        continue;
                    float slope = view.slope(view.cellX(x), view.cellZ(z));
                    if (slope >= (kind == Kind.GROTTO ? 2.35 : kind == Kind.LOOKOUT ? 1.75 : 1.35)) continue;
                    Direction entrance = front(p, anchor);
                    int front = relativeHeight(view, p, entrance, kind.radius + 2);
                    int back = relativeHeight(view, p, entrance.getOpposite(), kind.radius + 3);
                    if (kind == Kind.GROTTO && (back < y + 4 || front >= back - 3)) continue;
                    if (kind == Kind.LOOKOUT && Math.min(front, back) > y - 2 && vertical < 3) continue;
                    // Reserve the floor, 1–2 apron steps and clearance, including a grotto's chamber.
                    int earth = MountainPeaks.shapeCost(view, x, z, y, kind.radius + 1) + 24 + (kind == Kind.GROTTO ? 85 : 0);
                    if (earth > (kind == Kind.GROTTO ? 460 : 300)) continue;
                    double score = earth + 1.2 * offset + 2.2 * vertical;
                    if (best == null || score < best.score) best = new Site(p, entrance, earth, score);
                }
            }
        return best;
    }

    private static int relativeHeight(TerrainView view, BlockPos origin, Direction direction, int n) {
        BlockPos other = origin.relative(direction, n);
        return view.sample(other.getX(), other.getZ());
    }

    private static boolean covered(BlockPos p, int radius, List<Node> busy) {
        return busy.stream().anyMatch(n -> MountainPeaks.planarDistance(p, n.pos()) < radius + n.radius() * 1.2 + 5);
    }

    public enum Kind {
        COURT(7, Grade.BRANCH), GROTTO(5, Grade.BRANCH), LOOKOUT(6, Grade.BRANCH),
        PAVILION(6, Grade.TRAIL), TEA_SHELTER(6, Grade.TRAIL), SHRINE(5, Grade.TRAIL),
        ARENA(17, Grade.BRANCH), RESIDENCE(16, Grade.BRANCH), HERB_GARDEN(16, Grade.BRANCH);

        public final int radius;
        public final Grade grade;

        Kind(int radius, Grade grade) {
            this.radius = radius;
            this.grade = grade;
        }
    }

    public record Facility(Node node, Kind kind, Edge host, Node junction, Direction entrance, int shapeCost,
                           boolean hilltop) {
    }

    public record Satellite(Facility facility, Edge feeder, Edge terminal) {
    }

    public record Plan(Network topology, List<Facility> facilities, List<Edge> edges, List<Satellite> satellites,
                       List<BlockPos> eligibleShelves, Set<Node> infill) {
    }

    private record Site(BlockPos pos, Direction entrance, int earth, double score) {
    }

    private record Hill(Site site, Kind kind, Edge host, BlockPos junction) {
    }

    private record Sample(Edge edge, BlockPos pos) {
    }

    private record Shelf(BlockPos center, Sample dock, int volume, int distance) {
    }

    private record Pocket(Site site, Kind kind, Sample host) {
    }
}
