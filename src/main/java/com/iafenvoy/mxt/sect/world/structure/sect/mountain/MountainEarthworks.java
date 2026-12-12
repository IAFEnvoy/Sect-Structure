package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.Sect;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.*;

import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainTopology.*;
import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorks.Material.*;

/** Phase 5: prepare independent, budgeted batches before putting a template on a site. */
public final class MountainEarthworks {
    public record Building(Identifier id, BlockPos origin, Rotation rotation, BoundingBox bounds,
                           BlockPos door, BlockPos landing, Direction outward, MountainSect.Peak school) {}
    public record Site(Node node, MountainFacilities.Kind kind, Building building, List<MountainWorks.Run> runs,
                       List<BlockPos> localApproach) {
        Site(Node node, MountainFacilities.Kind kind, Building building, List<MountainWorks.Run> runs) {
            this(node, kind, building, runs, List.of());
        }
        public long volume() { return MountainWorks.volume(runs); }
    }
    public record Plan(MountainRoutes.Plan network, List<Site> sites, List<Node> omitted, List<MountainWorks.Run> humps,
                       List<MountainWorks.Run> retaining, long peaksUsed, long facilitiesUsed, long roadsReserved) {
        public boolean complete() { return network.facilities().topology().nodes().stream().noneMatch(omitted::contains); }
    }
    record CrossSection(MountainRoutes.Point point, int distance) {}

    private MountainEarthworks() {}

    public static Plan prepare(TerrainView view, MountainPeaks.Selection budget, MountainRoutes.Plan network,
                               StructureTemplateManager templates, List<MountainSect.Peak> schools, long seed,
                               int hallsPerPeak, MountainRoadMaterials materials) {
        var sites = new ArrayList<Site>();
        var omitted = new ArrayList<Node>();
        var roads = occupation(network);
        var terrain = network.facilities().topology();
        long peaksUsed = 0, facilitiesUsed = 0;
        var required = new ArrayList<>(terrain.nodes());
        required.sort(Comparator.comparing(n -> !n.equals(terrain.gate())));
        int peak = 0;
        for (Node node : required) {
            boolean gate = node.equals(terrain.gate());
            MountainSect.Peak school = node.type() != Type.PEAK || schools.isEmpty() ? null : schools.get(peak++ % schools.size());
            String family = gate ? "gate" : node.type() == Type.MAIN_HALL ? "great_hall" : schoolFamily(school);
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
        for (var facility : network.facilities().facilities()) {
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
            var courts = MountainPeakCourts.build(view, templates, materials, roads, sites, terrain.gate(),
                    hallsPerPeak, seed, budget.peakBudget() - peaksUsed);
            MountainProfile.split(5, "peak_courts");
            peaksUsed += courts.volume();
            omitted.addAll(courts.missing());
            for (var site : sites) if (site.kind() == null) for (var run : site.runs()) {
                if (run.material() != PATH) continue;
                var p = new BlockPos(run.x(), run.high(), run.z());
                roads.computeIfAbsent(ChunkPos.pack(run.x(), run.z()), ignored -> new ArrayList<>())
                        .add(new CrossSection(new MountainRoutes.Point(p, MountainRoutes.Layer.GROUND, Grade.TRAIL), 0));
            }
        }
        var facilities = new ArrayList<>(network.facilities().facilities().stream().filter(f -> !district(f.kind())).toList());
        var ranked = new HashMap<Node, Integer>();
        for (var f : facilities) {
            boolean link = network.routes().stream().anyMatch(r -> r.edge().grade() == Grade.TRAIL && r.edge().a().type() == Type.POI
                    && (r.edge().a().equals(f.node()) || r.edge().b().equals(f.node())));
            int priority = f.kind() == MountainFacilities.Kind.GROTTO || link ? 1 : network.facilities().infill().contains(f.node()) ? 2 : 3;
            ranked.put(f.node(), priority);
        }
        facilities.sort(Comparator.comparingInt(f -> ranked.get(f.node())));
        for (var facility : facilities) {
            Site site = placeFacility(view, templates, network, roads, sites, facility, seed, budget.facilityBudget() - facilitiesUsed);
            if (site == null) omitted.add(facility.node());
            else {
                facilitiesUsed += site.volume();
                sites.add(site);
            }
        }
        var retaining = MountainRetainingWalls.plan(view, sites, roads.keySet(), budget.peakBudget() - peaksUsed);
        peaksUsed += MountainWorks.volume(retaining);
        peaksUsed += MountainTerraceRailings.add(sites, roads.keySet(), retaining, budget.peakBudget() - peaksUsed);
        List<MountainWorks.Run> humps = clearHumps(view, roads, sites, budget.roadBudget() / 8);
        return new Plan(network, List.copyOf(sites), List.copyOf(omitted), humps, retaining, peaksUsed, facilitiesUsed, MountainWorks.volume(humps));
    }

    private static Site placeFacility(TerrainView view, StructureTemplateManager templates, MountainRoutes.Plan network,
                                      Map<Long, List<CrossSection>> roads, List<Site> sites,
                                      MountainFacilities.Facility facility, long seed, long left) {
        Node node = facility.node();
        if (network.routes().stream().noneMatch(r -> r.edge().b().equals(node) && r.edge().a().type() != Type.POI)) return null;
        var kind = facility.kind();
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
        return kind == MountainFacilities.Kind.ARENA || kind == MountainFacilities.Kind.RESIDENCE
                || kind == MountainFacilities.Kind.HERB_GARDEN;
    }

    static String schoolFamily(MountainSect.Peak school) {
        return school == null ? "pavilion" : switch (school) {
            case ALCHEMY -> "alchemy";
            case SWORD -> "sword";
            case SCRIPTURE -> "scripture";
            case MEDITATION -> "pavilion";
            case HERBALISM -> "herb_garden";
        };
    }

    private static Site fit(TerrainView view, StructureTemplateManager templates, MountainRoutes.Plan network,
                            Map<Long, List<CrossSection>> roads, List<Site> accepted, Node node, MountainFacilities.Kind kind,
                            String family, MountainSect.Peak school, boolean gate, long seed, long budget) {
        if (budget <= 0) return null;
        var older = new HashSet<Long>();
        for (var site : accepted) for (var run : site.runs())
            if (run.material() == COURTYARD || run.material() == PAVING || run.material() == PATH)
                older.add(ChunkPos.pack(run.x(), run.z()));
        var port = network.ports().get(node);
        var incoming = network.routes().stream().filter(r -> r.edge().b().equals(node) && r.edge().a().type() != Type.POI).findFirst().orElse(null);
        BlockPos landing = port != null ? port.pos() : node.pos();
        Direction outward = port != null ? port.outward() : incoming != null ? arrival(incoming) : Direction.SOUTH;
        if (family == null) {
            for (int radius : new int[]{node.radius(), Math.max(3, node.radius() - 2)}) {
                var operations = grade(view, roads, node, kind, null, landing, outward, radius);
                if (!operations.isEmpty() && MountainWorks.volume(operations) <= budget) return new Site(node, kind, null, operations);
            }
            return null;
        }
        int variant = Math.floorMod(Long.hashCode(seed ^ node.pos().asLong()), 4);
        int[] variants = family.equals("great_hall") ? new int[]{1, 2, 4} :
                new int[]{variant + 1, (variant + 1) % 4 + 1, (variant + 2) % 4 + 1, (variant + 3) % 4 + 1};
        for (int number : variants) {
            Identifier id = Sect.id("mountain/" + family + "_" + number);
            var optional = templates.get(id);
            if (optional.isEmpty()) continue;
            var template = optional.orElseThrow();
            var size = template.getSize();
            if (gate && size.getX() > 2 * node.radius() + 1) continue;
            for (Direction front : !gate && (port == null || kind == null) ? List.of(outward, outward.getClockWise(), outward.getCounterClockWise(), outward.getOpposite()) : List.of(outward)) {
                Rotation rotation = rotation(gate ? front.getOpposite() : front);
                int preferred = port == null ? 2 : Math.max(2, node.radius() - 4 - size.getZ() / 2);
                for (int setback = Math.max(1, preferred - 2); setback <= preferred + (gate ? 22 : 6); setback++) {
                    BlockPos door = landing.relative(front.getOpposite(), setback);
                    BlockPos localDoor = new BlockPos(size.getX() / 2, 2, gate ? 0 : size.getZ() - 1);
                    BlockPos origin = door.subtract(localDoor.rotate(rotation));
                    BlockPos twin = origin.offset(new BlockPos(size.getX() - 1, size.getY() - 1, size.getZ() - 1).rotate(rotation));
                    var bounds = BoundingBox.fromCorners(origin, twin);
                    if (!view.contains(bounds.minX() - 3, bounds.minZ() - 3) || !view.contains(bounds.maxX() + 3, bounds.maxZ() + 3)
                            || bounds.minY() - 2 < view.minY() || bounds.maxY() + 2 > view.maxY()
                            || accepted.stream().anyMatch(s -> s.building != null && s.building.bounds().intersects(bounds))
                            || collides(bounds, roads, gate ? door : null, front)) continue;
                    var building = new Building(id, origin, rotation, bounds, door, landing, front, school);
                    var operations = grade(view, roads, node, kind, building, landing, front, node.radius());
                    if (!operations.isEmpty() && MountainWorks.volume(operations) <= budget
                            && operations.stream().noneMatch(r -> older.contains(ChunkPos.pack(r.x(), r.z()))))
                        return new Site(node, kind, building, operations);
                }
            }
        }
        return null;
    }

    private static Direction arrival(MountainRoutes.Route incoming) {
        var path = incoming.path();
        if (path.size() < 2) return Direction.SOUTH;
        var last = path.getLast().pos();
        var previous = path.get(path.size() - 2).pos();
        for (Direction d : Direction.Plane.HORIZONTAL) if (last.relative(d).atY(previous.getY()).equals(previous)) return d;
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

    private static Map<Long, List<CrossSection>> occupation(MountainRoutes.Plan network) {
        var roads = new LinkedHashMap<Long, List<CrossSection>>();
        for (var route : network.routes()) {
            var path = route.path();
            for (int i = 0; i < path.size(); i++) {
                var point = path.get(i);
                MountainRoutes.treadColumns(path, i, (x, z, distance) -> roads
                        .computeIfAbsent(ChunkPos.pack(x, z), ignored -> new ArrayList<>()).add(new CrossSection(point, distance)));
            }
        }
        return roads;
    }

    private static boolean collides(BoundingBox bounds, Map<Long, List<CrossSection>> roads, BlockPos gateDoor, Direction front) {
        Direction side = front.getClockWise();
        for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
            for (var c : roads.getOrDefault(ChunkPos.pack(x, z), List.of())) {
                int floor = c.point.pos().getY();
                if (floor + 3 < bounds.minY() || floor > bounds.maxY()) continue;
                if (gateDoor != null && c.point.layer() == MountainRoutes.Layer.GROUND && floor == gateDoor.getY()
                        && Math.abs((x - gateDoor.getX()) * side.getStepX() + (z - gateDoor.getZ()) * side.getStepZ()) <= 2) continue;
                return true;
            }
        }
        return false;
    }

    static List<MountainWorks.Run> grade(TerrainView view, Map<Long, List<CrossSection>> roads, Node node,
                                                  MountainFacilities.Kind kind, Building building, BlockPos landing,
                                                  Direction front, int radius) {
        var center = node.pos();
        int y = building == null ? center.getY() : building.door().getY(), x0 = center.getX(), z0 = center.getZ();
        var bounds = building == null ? null : building.bounds();
        int rim = MountainTerraceRailings.rim(kind, building);
        int ring = Math.max(1, (int) Math.ceil(radius * .10));
        int reach = bounds == null ? radius + 2 * ring : 0;
        int border = rim > 0 ? rim : 2;
        int minX = bounds == null ? x0 - reach : Math.min(landing.getX() - 1, bounds.minX() - border);
        int maxX = bounds == null ? x0 + reach : Math.max(landing.getX() + 1, bounds.maxX() + border);
        int minZ = bounds == null ? z0 - reach : Math.min(landing.getZ() - 1, bounds.minZ() - border);
        int maxZ = bounds == null ? z0 + reach : Math.max(landing.getZ() + 1, bounds.maxZ() + border);
        boolean grotto = kind == MountainFacilities.Kind.GROTTO;
        // Rectangular pads have disjoint vertical bands. Save the coarse envelopes directly;
        // expanding a TreeMap entry per Y here would repeat work for every rejected plot.
        var runs = new ArrayList<MountainWorks.Run>();
        Direction side = front.getClockWise();
        for (int z = minZ; z <= maxZ; z++) for (int x = minX; x <= maxX; x++) {
            if (!view.contains(x, z)) continue;
            double distance = bounds == null ? Math.hypot(x - x0, z - z0) : 0;
            boolean footprint = bounds != null && x >= bounds.minX() && x <= bounds.maxX() && z >= bounds.minZ() && z <= bounds.maxZ();
            boolean apron = building != null
                    && Math.abs((x - landing.getX()) * side.getStepX() + (z - landing.getZ()) * side.getStepZ()) <= 1
                    && (x - landing.getX()) * front.getStepX() + (z - landing.getZ()) * front.getStepZ() <= 0
                    && (x - building.door().getX()) * front.getStepX() + (z - building.door().getZ()) * front.getStepZ() >= 0;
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
            var occupied = roads.getOrDefault(ChunkPos.pack(x, z), List.of());
            if (!occupied.isEmpty()) {
                // The road compiler owns these columns. No platform may seal an underpass.
                if (!footprint && !apron && !chamber) continue;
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
        var occupied = new HashSet<Long>();
        for (var site : sites) for (var run : site.runs) occupied.add(ChunkPos.pack(run.x(), run.z()));
        var humps = new LinkedHashSet<Long>();
        for (var column : roads.values()) for (var c : column) {
            var p = c.point.pos();
            if (c.distance != 0 || c.point.grade() != Grade.MAIN || c.point.layer() != MountainRoutes.Layer.GROUND) continue;
            int cx = view.cellX(p.getX()), cz = view.cellZ(p.getZ());
            if (view.clearable(cx, cz) && view.sample(p.getX(), p.getZ()) > p.getY()) humps.add(ChunkPos.pack(cx, cz));
        }
        var result = new ArrayList<MountainWorks.Run>();
        for (long key : humps) {
            var cell = ChunkPos.unpack(key);
            int x0 = view.x(cell.x()), z0 = view.z(cell.z());
            int base = view.localBase(cell.x(), cell.z());
            var trial = new ArrayList<MountainWorks.Run>();
            for (int dz = -8; dz <= 8; dz++) for (int dx = -8; dx <= 8; dx++) {
                int x = x0 + dx, z = z0 + dz;
                double distance = Math.hypot(dx, dz);
                long column = ChunkPos.pack(x, z);
                if (distance >= 8 || !view.contains(x, z) || roads.containsKey(column) || occupied.contains(column)) continue;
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
}
