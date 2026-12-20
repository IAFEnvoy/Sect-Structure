package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.world.structure.sect.data.SectPeak;
import com.iafenvoy.mxt.sect.world.structure.sect.data.SectTemplates;
import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.*;

import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainTopology.*;
import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorks.Material.*;

/**
 * Phase 5: prepare independent, budgeted batches before putting a template on a site.
 */
public final class MountainEarthworks {
    private MountainEarthworks() {
    }

    public static Plan prepare(TerrainView view, MountainPeaks.Selection budget, MountainRoutes.Plan network, StructureTemplateManager templates, Registry<StructureTemplatePool> templatePools, List<Identifier> schools, Registry<SectPeak> peakDefinitions, long seed, int hallsPerPeak, MountainRoadMaterials materials) {
        List<Site> sites = new LinkedList<>();
        List<Node> omitted = new LinkedList<>();
        Long2ObjectMap<List<CrossSection>> roads = occupation(network);
        Network terrain = network.facilities().topology();
        long peaksUsed = 0, facilitiesUsed = 0;
        List<Node> required = new LinkedList<>(terrain.nodes());
        required.sort(Comparator.comparing(n -> !n.equals(terrain.gate())));
        int peak = 0;
        for (Node node : required) {
            boolean gate = node.equals(terrain.gate());
            Identifier school = node.type() != Type.PEAK || schools.isEmpty() ? null : schools.get(peak++ % schools.size());
            Object family = gate ? "gate" : node.type() == Type.MAIN_HALL ? "great_hall" : schoolFamily(peakDefinitions, templatePools, school);
            Site site = fit(view, templates, network, roads, sites, node, null, family, school, gate, seed, budget.peakBudget() - peaksUsed);
            if (site == null) omitted.add(node);
            else {
                peaksUsed += site.volume();
                sites.add(site);
            }
        }
        // Claim the large outlying pads before optional buildings spread from the peaks.
        // The buildings still use the already-routed entrances and their own hard budget.
        long districtBudget = budget.facilityBudget() * 2 / 3;
        for (MountainFacilities.Facility facility : network.facilities().facilities()) {
            if (!district(facility.kind())) continue;
            Site site = placeFacility(view, templates, network, roads, sites, facility, seed, districtBudget - facilitiesUsed);
            if (site == null) omitted.add(facility.node());
            else {
                facilitiesUsed += site.volume();
                sites.add(site);
            }
        }
        MountainProfile.split(5, "required_pads");
        if (omitted.stream().noneMatch(required::contains)) {
            MountainPeakCourts.Result courts = MountainPeakCourts.build(view, templates, templatePools, materials, roads, sites, terrain.gate(), peakDefinitions, hallsPerPeak, seed, budget.peakBudget() - peaksUsed);
            MountainProfile.split(5, "peak_courts");
            peaksUsed += courts.volume();
            // Peak-court buildings are best-effort additions. Only failures to place the
            // topology's root pads above can invalidate a campus plan.
            for (Site site : sites)
                if (site.kind() == null) for (MountainWorks.Run run : site.runs()) {
                    if (run.material() != PATH) continue;
                    BlockPos p = new BlockPos(run.x(), run.high(), run.z());
                    roads.computeIfAbsent(ChunkPos.pack(run.x(), run.z()), ignored -> new LinkedList<>()).add(new CrossSection(new MountainRoutes.Point(p, MountainRoutes.Layer.GROUND, Grade.TRAIL), 0));
                }
        }
        List<MountainFacilities.Facility> facilities = new LinkedList<>(network.facilities().facilities().stream().filter(f -> !district(f.kind())).toList());
        Map<Node, Integer> ranked = new HashMap<>();
        for (MountainFacilities.Facility f : facilities) {
            boolean link = network.routes().stream().anyMatch(r -> r.edge().grade() == Grade.TRAIL && r.edge().a().type() == Type.POI && (r.edge().a().equals(f.node()) || r.edge().b().equals(f.node())));
            int priority = f.kind() == MountainFacilities.Kind.GROTTO || link ? 1 : network.facilities().infill().contains(f.node()) ? 2 : 3;
            ranked.put(f.node(), priority);
        }
        facilities.sort(Comparator.comparingInt(f -> ranked.get(f.node())));
        for (MountainFacilities.Facility facility : facilities) {
            Site site = placeFacility(view, templates, network, roads, sites, facility, seed, budget.facilityBudget() - facilitiesUsed);
            if (site == null) omitted.add(facility.node());
            else {
                facilitiesUsed += site.volume();
                sites.add(site);
            }
        }
        List<MountainWorks.Run> retaining = MountainRetainingWalls.plan(view, sites, roads.keySet(), budget.peakBudget() - peaksUsed);
        peaksUsed += MountainWorks.volume(retaining);
        peaksUsed += MountainTerraceRailings.add(sites, roads, retaining, budget.peakBudget() - peaksUsed);
        List<MountainWorks.Run> humps = clearHumps(view, roads, sites, budget.roadBudget() / 8);
        return new Plan(network, List.copyOf(sites), List.copyOf(omitted), humps, retaining, peaksUsed, facilitiesUsed, MountainWorks.volume(humps));
    }

    private static Site placeFacility(TerrainView view, StructureTemplateManager templates, MountainRoutes.Plan network, Map<Long, List<CrossSection>> roads, List<Site> sites, MountainFacilities.Facility facility, long seed, long left) {
        Node node = facility.node();
        if (network.routes().stream().noneMatch(r -> r.edge().b().equals(node) && r.edge().a().type() != Type.POI))
            return null;
        MountainFacilities.Kind kind = facility.kind();
        // Count only pads that actually fit. Reserve the remaining court slots for road junctions.
        if (kind == MountainFacilities.Kind.COURT && sites.stream().anyMatch(site -> site.kind() == MountainFacilities.Kind.COURT))
            return null;
        return fit(view, templates, network, roads, sites, node, kind, switch (kind) {
            case ARENA -> "training_yard";
            case RESIDENCE -> "lodging";
            case HERB_GARDEN -> "herb_garden";
            case SHRINE -> "stone_shrine";
            case TEA_SHELTER -> "tea_shelter";
            case PAVILION -> "wayside_pavilion";
            case COURT, GROTTO, LOOKOUT -> null;
        }, null, false, seed, left);
    }

    private static boolean district(MountainFacilities.Kind kind) {
        return kind == MountainFacilities.Kind.ARENA || kind == MountainFacilities.Kind.RESIDENCE || kind == MountainFacilities.Kind.HERB_GARDEN;
    }

    static SectTemplates.TemplateSet schoolFamily(Registry<SectPeak> definitions, Registry<StructureTemplatePool> templatePools, Identifier school) {
        return school == null ? SectTemplates.set("pavilion") : SectTemplates.resolve(templatePools, definitions.get(SectPeak.key(school)).orElseThrow().value().primaryTemplate());
    }

    private static Site fit(TerrainView view, StructureTemplateManager templates, MountainRoutes.Plan network, Map<Long, List<CrossSection>> roads, List<Site> accepted, Node node, MountainFacilities.Kind kind, Object family, Identifier school, boolean gate, long seed, long budget) {
        if (budget <= 0) return null;
        HashSet<Long> older = new HashSet<>();
        for (Site site : accepted)
            for (MountainWorks.Run run : site.runs())
                if (run.material() == COURTYARD || run.material() == PAVING || run.material() == PATH)
                    older.add(ChunkPos.pack(run.x(), run.z()));
        // The required gate is placed first. Its actual inner doorway can move with the template setback.
        Building entry = accepted.isEmpty() || !accepted.getFirst().node().equals(network.facilities().topology().gate()) ? null : accepted.getFirst().building();
        GateLine line = entry == null ? null : new GateLine(entry.door(), entry.outward());
        MountainRoutes.Port port = network.ports().get(node);
        MountainRoutes.Route incoming = network.routes().stream().filter(r -> r.edge().b().equals(node) && r.edge().a().type() != Type.POI).findFirst().orElse(null);
        BlockPos landing = port != null ? port.pos() : node.pos();
        Direction outward = port != null ? port.outward() : incoming != null ? arrival(incoming) : Direction.SOUTH;
        if (family == null) {
            for (int radius : new int[]{node.radius(), Math.max(3, node.radius() - 2)}) {
                List<MountainWorks.Run> operations = grade(view, roads, node, kind, null, landing, outward, radius);
                if (!operations.isEmpty() && MountainWorks.volume(operations) <= budget)
                    return new Site(node, kind, null, operations);
            }
            return null;
        }
        List<Identifier> variants = SectTemplates.asSet(family).resolved();
        int first = Math.floorMod(Long.hashCode(seed ^ node.pos().asLong()), variants.size());
        for (int i = 0; i < variants.size(); i++) {
            Identifier id = variants.get((first + i) % variants.size());
            Optional<StructureTemplate> optional = templates.get(id);
            if (optional.isEmpty()) continue;
            StructureTemplate template = optional.orElseThrow();
            Vec3i size = template.getSize();
            if (gate && size.getX() > 2 * node.radius() + 1) continue;
            for (Direction front : !gate && (port == null || kind == null) ? List.of(outward, outward.getClockWise(), outward.getCounterClockWise(), outward.getOpposite()) : List.of(outward)) {
                Rotation rotation = rotation(gate ? front.getOpposite() : front);
                int preferred = port == null ? 2 : Math.max(2, node.radius() - 4 - size.getZ() / 2);
                for (int setback = Math.max(1, preferred - 2); setback <= preferred + (gate ? 22 : 6); setback++) {
                    BlockPos door = landing.relative(front.getOpposite(), setback);
                    BlockPos localDoor = new BlockPos(size.getX() / 2, 2, gate ? 0 : size.getZ() - 1);
                    BlockPos origin = door.subtract(localDoor.rotate(rotation));
                    BlockPos twin = origin.offset(new BlockPos(size.getX() - 1, size.getY() - 1, size.getZ() - 1).rotate(rotation));
                    BoundingBox bounds = BoundingBox.fromCorners(origin, twin);
                    if (line != null && !line.fits(bounds, 0, 0)) continue;
                    if (!view.contains(bounds.minX() - 3, bounds.minZ() - 3) || !view.contains(bounds.maxX() + 3, bounds.maxZ() + 3)
                            || bounds.minY() - 2 < view.minY() || bounds.maxY() + 2 > view.maxY()
                            || accepted.stream().anyMatch(s -> s.building != null && s.building.bounds().intersects(bounds)))
                        continue;
                    // The road router deliberately terminates at a building port. Keep
                    // that short, same-level entrance connection legal for every building,
                    // not only the outer gate; otherwise the main-hall footprint rejects
                    // its own road before terrain rewriting gets a chance to sculpt it.
                    if (collides(bounds, roads, door, front)) continue;
                    Building building = new Building(id, origin, rotation, bounds, door, landing, front, school);
                    List<MountainWorks.Run> operations = grade(view, roads, node, kind, building, landing, front, node.radius());
                    if (operations.isEmpty()) continue;
                    if (MountainWorks.volume(operations) > budget) continue;
                    if (operations.stream().anyMatch(r -> older.contains(ChunkPos.pack(r.x(), r.z())))) continue;
                    return new Site(node, kind, building, operations);
                }
            }
        }
        return null;
    }

    private static Direction arrival(MountainRoutes.Route incoming) {
        List<MountainRoutes.Point> path = incoming.path();
        if (path.size() < 2) return Direction.SOUTH;
        BlockPos last = path.getLast().pos();
        BlockPos previous = path.get(path.size() - 2).pos();
        for (Direction d : Direction.Plane.HORIZONTAL)
            if (last.relative(d).atY(previous.getY()).equals(previous)) return d;
        return Direction.SOUTH;
    }

    static Rotation rotation(Direction outward) {
        return switch (outward) {
            case NORTH -> Rotation.CLOCKWISE_180;
            case EAST -> Rotation.COUNTERCLOCKWISE_90;
            case WEST -> Rotation.CLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    private static Long2ObjectMap<List<CrossSection>> occupation(MountainRoutes.Plan network) {
        Long2ObjectMap<List<CrossSection>> roads = new Long2ObjectLinkedOpenHashMap<>();
        for (MountainRoutes.Route route : network.routes()) {
            List<MountainRoutes.Point> path = route.path();
            for (int i = 0; i < path.size(); i++) {
                MountainRoutes.Point point = path.get(i);
                MountainRoutes.treadColumns(path, i, (x, z, distance) -> roads.computeIfAbsent(ChunkPos.pack(x, z), ignored -> new ArrayList<>()).add(new CrossSection(point, distance)));
            }
        }
        return roads;
    }

    private static boolean collides(BoundingBox bounds, Map<Long, List<CrossSection>> roads, BlockPos door, Direction front) {
        Direction side = front.getClockWise();
        for (int z = bounds.minZ(); z <= bounds.maxZ(); z++)
            for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
                for (CrossSection c : roads.getOrDefault(ChunkPos.pack(x, z), List.of())) {
                    int floor = c.point.pos().getY();
                    if (floor + 3 < bounds.minY() || floor > bounds.maxY()) continue;
                    int across = Math.abs((x - door.getX()) * side.getStepX() + (z - door.getZ()) * side.getStepZ());
                    int outward = (x - door.getX()) * front.getStepX() + (z - door.getZ()) * front.getStepZ();
                    if (c.point.layer() == MountainRoutes.Layer.GROUND && floor == door.getY() && across <= 2 && outward >= -1)
                        continue;
                    return true;
                }
            }
        return false;
    }

    static List<MountainWorks.Run> grade(TerrainView view, Map<Long, List<CrossSection>> roads, Node node, MountainFacilities.Kind kind, Building building, BlockPos landing, Direction front, int radius) {
        BlockPos center = node.pos();
        int y = building == null ? center.getY() : building.door().getY(), x0 = center.getX(), z0 = center.getZ();
        BoundingBox bounds = building == null ? null : building.bounds();
        int rim = MountainTerraceRailings.rim(kind, building);
        int ring = Math.max(1, (int) Math.ceil(radius * .10));
        int reach = bounds == null ? radius + 2 * ring : 0;
        int border = rim > 0 ? rim : 2;
        int minX = bounds == null ? x0 - reach : Math.min(landing.getX() - 1, bounds.minX() - border);
        int maxX = bounds == null ? x0 + reach : Math.max(landing.getX() + 1, bounds.maxX() + border);
        int minZ = bounds == null ? z0 - reach : Math.min(landing.getZ() - 1, bounds.minZ() - border);
        int maxZ = bounds == null ? z0 + reach : Math.max(landing.getZ() + 1, bounds.maxZ() + border);
        boolean gate = building != null && node.type() == Type.JUNCTION && SectTemplates.set("gate").contains(building.id());
        BlockPos plaza = landing.relative(front, 4);
        if (gate) {
            minX = Math.min(minX, plaza.getX() - 5);
            minZ = Math.min(minZ, plaza.getZ() - 5);
            maxX = Math.max(maxX, plaza.getX() + 5);
            maxZ = Math.max(maxZ, plaza.getZ() + 5);
        }
        boolean grotto = kind == MountainFacilities.Kind.GROTTO;
        // Rectangular pads have disjoint vertical bands. Save the coarse envelopes directly;
        // expanding a TreeMap entry per Y here would repeat work for every rejected plot.
        ArrayList<MountainWorks.Run> runs = new ArrayList<>();
        Direction side = front.getClockWise();
        for (int z = minZ; z <= maxZ; z++)
            for (int x = minX; x <= maxX; x++) {
                if (!view.contains(x, z)) continue;
                double distance = bounds == null ? Math.hypot(x - x0, z - z0) : 0;
                boolean footprint = bounds != null && x >= bounds.minX() && x <= bounds.maxX() && z >= bounds.minZ() && z <= bounds.maxZ();
                boolean apron = building != null
                        && Math.abs((x - landing.getX()) * side.getStepX() + (z - landing.getZ()) * side.getStepZ()) <= 1
                        && (x - landing.getX()) * front.getStepX() + (z - landing.getZ()) * front.getStepZ() <= 0
                        && (x - building.door().getX()) * front.getStepX() + (z - building.door().getZ()) * front.getStepZ() >= 0;
                if (gate && MountainRoadworks.inside(plaza, new BlockPos(x, y, z), 5)) apron = true;
                int apronGap = bounds == null ? Integer.MAX_VALUE : Math.max(Math.max(bounds.minX() - x, x - bounds.maxX()),
                        Math.max(bounds.minZ() - z, z - bounds.maxZ()));
                if (!footprint && !apron && (bounds != null ? apronGap > border : distance > reach)) continue;
                int natural = view.sample(x, z);
                int fore = (x - x0) * front.getStepX() + (z - z0) * front.getStepZ();
                boolean chamber = grotto && fore >= -Math.min(8, radius + 2) && fore <= 1
                        && Math.abs((x - x0) * side.getStepX() + (z - z0) * side.getStepZ()) <= 2;
                if (grotto && !chamber && fore < 0) continue;
                int target = y;
                if (bounds == null && distance > radius) {
                    int step = 2 * (int) Math.ceil((distance - radius) / ring);
                    target = Math.clamp(natural, y - step, y + step);
                }
                List<CrossSection> occupied = roads.getOrDefault(ChunkPos.pack(x, z), List.of());
                if (!occupied.isEmpty()) {
                    // The road compiler owns these columns. No platform may seal an underpass.
                    if (!footprint && (gate || !apron && !chamber)) continue;
                    if (occupied.stream().anyMatch(c -> c.point.layer() != MountainRoutes.Layer.GROUND || Math.abs(c.point.pos().getY() - y) > 1)) {
                        // collides() already verified the vertical separation. Replace just the
                        // removed template floor, without filling the clearance of the lower layer.
                        if (footprint) band(runs, x, z, y, y, PLINTH);
                        continue;
                    }
                }
                int water = view.fluid(x, z);
                boolean fitSurface = !grotto && occupied.isEmpty();
                // The noise raster owns the bulk fill/cut. Reserve a shallow construction skin only.
                if (fitSurface) natural = target - 2;
                int top = target - 1;
                int foundation = Math.min(natural + 1, fitSurface ? top : target);
                band(runs, x, z, Math.max(view.minY(), foundation), top, fitSurface ? FIT_FOUNDATION : EARTH);
                if (chamber) {
                    band(runs, x, z, y, y, LINING);
                    band(runs, x, z, y + 1, y + 3, AIR);
                    band(runs, x, z, y + 4, y + 4, LINING);
                } else {
                    int clear = Math.min(view.maxY(), Math.max(target + (target == y ? 3 : 1), Math.max(natural, water) + 1));
                    band(runs, x, z, target, target, footprint ? PLINTH : apron ? PAVING : rim > 0 ? COURTYARD : TERRACE);
                    if (footprint) clear = Math.min(view.maxY(), Math.max(target + 1, Math.max(natural, water)));
                    band(runs, x, z, target + 1, clear, fitSurface ? FIT_CUT : AIR);
                }
            }
        return List.copyOf(runs);
    }

    private static void band(List<MountainWorks.Run> runs, int x, int z, int low, int high, MountainWorks.Material material) {
        if (low <= high) runs.add(new MountainWorks.Run(x, z, low, high, material));
    }

    private static List<MountainWorks.Run> clearHumps(TerrainView view, Map<Long, List<CrossSection>> roads, List<Site> sites, long budget) {
        LongSet occupied = new LongOpenHashSet(), humps = new LongLinkedOpenHashSet();
        for (Site site : sites) for (MountainWorks.Run run : site.runs) occupied.add(ChunkPos.pack(run.x(), run.z()));
        for (List<CrossSection> column : roads.values())
            for (CrossSection c : column) {
                BlockPos p = c.point.pos();
                if (c.distance != 0 || c.point.grade() != Grade.MAIN || c.point.layer() != MountainRoutes.Layer.GROUND)
                    continue;
                int cx = view.cellX(p.getX()), cz = view.cellZ(p.getZ());
                if (view.clearable(cx, cz) && view.sample(p.getX(), p.getZ()) > p.getY())
                    humps.add(ChunkPos.pack(cx, cz));
            }
        ArrayList<MountainWorks.Run> result = new ArrayList<>();
        for (long key : humps) {
            ChunkPos cell = ChunkPos.unpack(key);
            int x0 = view.x(cell.x()), z0 = view.z(cell.z());
            int base = view.localBase(cell.x(), cell.z());
            ArrayList<MountainWorks.Run> trial = new ArrayList<>();
            for (int dz = -8; dz <= 8; dz++)
                for (int dx = -8; dx <= 8; dx++) {
                    int x = x0 + dx, z = z0 + dz;
                    double distance = Math.hypot(dx, dz);
                    long column = ChunkPos.pack(x, z);
                    if (distance >= 8 || !view.contains(x, z) || roads.containsKey(column) || occupied.contains(column))
                        continue;
                    int y = view.sample(x, z), cut = (int) Math.round(Math.max(0, y - base) * (1 - distance / 8));
                    if (cut > 0) trial.add(new MountainWorks.Run(x, z, y - cut + 1, y, AIR));
                }
            long cost = MountainWorks.volume(trial);
            if (cost > budget) continue;
            budget -= cost;
            trial.forEach(r -> occupied.add(ChunkPos.pack(r.x(), r.z())));
            result.addAll(trial);
        }
        return List.copyOf(result);
    }

    public record Building(Identifier id, BlockPos origin, Rotation rotation, BoundingBox bounds, BlockPos door,
                           BlockPos landing, Direction outward, Identifier school) {
    }

    public record Site(Node node, MountainFacilities.Kind kind, Building building, List<MountainWorks.Run> runs,
                       List<BlockPos> localApproach) {
        Site(Node node, MountainFacilities.Kind kind, Building building, List<MountainWorks.Run> runs) {
            this(node, kind, building, runs, List.of());
        }

        public long volume() {
            return MountainWorks.volume(this.runs);
        }
    }

    public record Plan(MountainRoutes.Plan network, List<Site> sites, List<Node> omitted, List<MountainWorks.Run> humps,
                       List<MountainWorks.Run> retaining, long peaksUsed, long facilitiesUsed, long roadsReserved) {
        public boolean complete() {
            return this.network.facilities().topology().nodes().stream().noneMatch(this.omitted::contains);
        }
    }

    record CrossSection(MountainRoutes.Point point, int distance) {
    }
}
