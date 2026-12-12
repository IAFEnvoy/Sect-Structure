package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.Sect;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.*;

import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainEarthworks.*;
import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainTopology.*;
import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorks.Material.*;

/** Local groups of distinct pads and footpaths; never replaces the mountain with one large platform. */
final class MountainPeakCourts {
    private static final int WALK_RADIUS = 76, MAX_GRADE = 5;
    private record Label(BlockPos pos, double cost, Label from) {}
    private record Candidate(Footprint footprint, Label stop, double cost, int order) implements Comparable<Candidate> {
        @Override public int compareTo(Candidate other) {
            int comparison = Double.compare(cost, other.cost);
            return comparison == 0 ? Integer.compare(order, other.order) : comparison;
        }
    }

    /** Rotated offsets relative to a candidate landing. Allocate world geometry only for shortlisted plots. */
    private record Footprint(Model model, Direction front, Rotation rotation, BlockPos origin, BoundingBox box, BlockPos center) {
        static Footprint of(Model model, Direction front) {
            var size = model.size();
            var rotation = MountainEarthworks.rotation(front);
            var door = BlockPos.ZERO.relative(front.getOpposite(), 2);
            var origin = door.subtract(new BlockPos(size.getX() / 2, 2, size.getZ() - 1).rotate(rotation));
            var box = BoundingBox.fromCorners(origin, origin.offset(new BlockPos(size.getX() - 1, size.getY() - 1, size.getZ() - 1).rotate(rotation)));
            return new Footprint(model, front, rotation, origin, box, box.getCenter());
        }

        Building at(BlockPos landing) {
            var bounds = box.moved(landing.getX(), landing.getY(), landing.getZ());
            return new Building(model.id(), landing.offset(origin), rotation, bounds, landing.relative(front.getOpposite(), 2), landing, front, null);
        }
    }
    private record Model(Identifier id, BlockPos size, int variant) {}
    record Result(long volume, List<Node> missing) {}

    private final TerrainView view;
    private final StructureTemplateManager templates;
    private final MountainRoadMaterials materials;
    private final LongOpenHashSet publicRoads;
    private final Map<Long, List<CrossSection>> roadSections;
    private final LongOpenHashSet buildings = new LongOpenHashSet();
    private final Long2IntOpenHashMap floors = new Long2IntOpenHashMap();
    private final LongOpenHashSet paths = new LongOpenHashSet();
    private final Map<Node, List<BlockPos>> approaches = new LinkedHashMap<>();
    private final Map<Node, List<Label>> cachedWalks = new HashMap<>(), fallbackWalks = new HashMap<>();

    private MountainPeakCourts(TerrainView view, StructureTemplateManager templates, MountainRoadMaterials materials,
                               Map<Long, List<CrossSection>> roads, List<Site> required) {
        this.view = view;
        this.templates = templates;
        this.materials = materials;
        this.roadSections = roads;
        this.publicRoads = new LongOpenHashSet(roads.keySet());
        this.floors.defaultReturnValue(Integer.MIN_VALUE);
        required.forEach(this::reserve);
    }

    static Result build(TerrainView view, StructureTemplateManager templates, MountainRoadMaterials materials,
                        Map<Long, List<CrossSection>> roads, List<Site> sites, Node gate, int hallsPerPeak, long seed, long left) {
        var roots = sites.stream().filter(s -> s.building() != null).toList();
        var courts = new MountainPeakCourts(view, templates, materials, roads, roots);
        var queues = new LinkedHashMap<Site, List<List<String>>>();
        Map<Node, Integer> built = new HashMap<>();
        for (var root : roots) {
            Node node = root.node();
            if (node.type() == Type.MAIN_HALL) {
                queues.put(root, List.of(List.of("rear_garden"), List.of("ancestral_hall"), List.of("pavilion"), List.of("pavilion", "lodging"), List.of("steward_office", "pavilion"), List.of("tea_shelter", "wayside_pavilion")));
            } else if (node.equals(gate)) {
                queues.put(root, List.of(List.of("steward_office"), List.of("dining_hall"), List.of("lodging"), List.of("lodging"), List.of("tea_shelter", "pavilion"), List.of("lodging", "wayside_pavilion")));
            } else if (node.type() == Type.PEAK) {
                String school = schoolFamily(root.building().school());
                String peer = switch (school) {
                    case "alchemy" -> "herb_garden";
                    case "herb_garden" -> "alchemy";
                    case "sword" -> "training_yard";
                    case "scripture" -> "scripture";
                    default -> "pavilion";
                };
                var lineup = new ArrayList<List<String>>();
                lineup.add(List.of(peer, "lodging", "pavilion", "tea_shelter", "wayside_pavilion"));
                lineup.add(List.of("lodging", "pavilion"));
                lineup.add(List.of(school, "pavilion", "lodging"));
                for (int i = 3; i < Math.clamp(hallsPerPeak, 4, 11); i++)
                    lineup.add(i % 2 == 0 ? List.of("lodging", "pavilion", "wayside_pavilion") : List.of("pavilion", peer, "tea_shelter"));
                // Try an extra small court only where an open-air approach reaches the hillside.
                if (courts.hasGroundApproach(node)) lineup.add(List.of("lodging", "tea_shelter", "wayside_pavilion"));
                queues.put(root, List.copyOf(lineup));
            }
        }
        long used = 0;
        // One court per peak per pass so early sites cannot consume the whole budget.
        int count = queues.values().stream().mapToInt(List::size).max().orElse(0);
        for (int i = 0; i < count; i++) for (var entry : queues.entrySet()) {
            var root = entry.getKey();
            var agenda = entry.getValue();
            if (i >= agenda.size() || left - used < 256) continue;
            for (String family : agenda.get(i)) {
                long salt = seed ^ (i * 0xb3e23d7e4c3d619dL);
                var site = courts.place(root, family, salt, Math.min(left - used, family.equals("ancestral_hall") ? 16_000 : 5_400));
                if (site == null && (family.equals("rear_garden") || family.equals("ancestral_hall")))
                    site = courts.place(root, family, salt, Math.min(left - used, family.equals("ancestral_hall") ? 16_000 : 5_400), true);
                if (site == null && i == 0 && family.equals(agenda.get(i).getLast()) && root.node().type() == Type.PEAK) {
                    site = courts.place(root, "wayside_pavilion", salt, Math.min(left - used, 5_400), true);
                }
                if (site == null) continue;
                used += site.volume();
                sites.add(site);
                built.merge(root.node(), 1, Integer::sum);
                break;
            }
        }
        var missing = new ArrayList<Node>();
        for (Site root : roots) {
            if (root.node().type() == Type.PEAK && built.getOrDefault(root.node(), 0) < 1) {
                // A paved apron can fence off the first ring of candidate plots. Let a fallback
                // footpath reuse those treads and reach a small shelter on the next shoulder.
                Site extra = null;
                for (String family : List.of("wayside_pavilion", "tea_shelter", "pavilion")) {
                    extra = courts.place(root, family, seed, Math.min(left - used, 5_400), true);
                    if (extra != null) break;
                }
                if (extra == null) missing.add(root.node());
                else {
                    used += extra.volume();
                    sites.add(extra);
                }
            }
            if (root.node().type() == Type.MAIN_HALL && (!has(sites, root.node(), "rear_garden") || !has(sites, root.node(), "ancestral_hall")))
                missing.add(root.node());
        }
        return new Result(used, List.copyOf(missing));
    }

    private boolean hasGroundApproach(Node node) {
        int count = 0;
        for (var section : this.roadSections.values()) for (var lane : section) {
            if (lane.distance() != 0 || lane.point().layer() != MountainRoutes.Layer.GROUND) continue;
            var p = lane.point().pos();
            int dx = p.getX() - node.pos().getX(), dz = p.getZ() - node.pos().getZ();
            int distance = dx * dx + dz * dz;
            if (distance > 24 * 24 && distance < WALK_RADIUS * WALK_RADIUS && ++count >= 16) return true;
        }
        return false;
    }

    private static boolean has(List<Site> sites, Node node, String family) {
        return sites.stream().anyMatch(s -> s.node().equals(node) && s.building() != null && s.building().id().getPath().startsWith("mountain/" + family + "_"));
    }

    private void reserve(Site site) {
        var b = site.building();
        var box = b.bounds();
        for (int z = box.minZ(); z <= box.maxZ(); z++) for (int x = box.minX(); x <= box.maxX(); x++) this.buildings.add(ChunkPos.pack(x, z));
        int minX = box.minX(), minZ = box.minZ(), maxX = box.maxX(), maxZ = box.maxZ();
        for (var r : site.runs()) {
            boolean path = r.material() == PAVING || r.material() == PATH;
            if (!path && r.material() != TERRACE && r.material() != COURTYARD) continue;
            long col = ChunkPos.pack(r.x(), r.z());
            if (path) this.paths.add(col);
            this.floors.put(col, r.high());
            minX = Math.min(minX, r.x()); minZ = Math.min(minZ, r.z());
            maxX = Math.max(maxX, r.x()); maxZ = Math.max(maxZ, r.z());
        }
        var home = this.approaches.computeIfAbsent(site.node(), ignored -> new ArrayList<>());
        for (BlockPos p = b.door().relative(b.outward()); !p.equals(b.landing().relative(b.outward())); p = p.relative(b.outward())) {
            for (int dx = -1; dx <= 1; dx++) {
                BlockPos side = p.relative(b.outward().getClockWise(), dx);
                if (!this.buildings.contains(column(side)) && this.floors.getOrDefault(column(side), Integer.MIN_VALUE) == side.getY()) home.add(side);
            }
        }
        // The search never visits columns outside the peak's disk. Keep walks for
        // distant peaks on the shared noise view; they cannot see this reservation.
        invalidate(this.cachedWalks, site.node(), minX, minZ, maxX, maxZ, 0);
        invalidate(this.fallbackWalks, site.node(), minX, minZ, maxX, maxZ, 18);
    }

    private static void invalidate(Map<Node, List<Label>> walks, Node owner, int minX, int minZ, int maxX, int maxZ, int extra) {
        walks.keySet().removeIf(node -> {
            if (node.equals(owner)) return true; // The source door set also changed.
            int x = node.pos().getX(), z = node.pos().getZ(), radius = radius(node) + extra;
            int dx = x - Math.clamp(x, minX, maxX), dz = z - Math.clamp(z, minZ, maxZ);
            return dx * dx + dz * dz <= radius * radius;
        });
    }

    private Site place(Site root, String family, long seed, long left) {
        return this.place(root, family, seed, left, false);
    }

    private Site place(Site root, String family, long seed, long left, boolean fallback) {
        if (left < 256) return null;
        var models = new ArrayList<Model>();
        int first = Math.floorMod(Long.hashCode(seed ^ root.building().door().asLong()), 4);
        for (int i = 0; i < 4; i++) {
            var id = Sect.id("mountain/" + family + "_" + ((first + i) % 4 + 1));
            var model = this.templates.get(id).orElse(null);
            if (model == null) continue;
            var size = model.getSize();
            // Width/depth are common for many variant sets. Keep a different footprint only if useful.
            if (models.stream().anyMatch(p -> p.size().getX() == size.getX() && p.size().getZ() == size.getZ())) continue;
            models.add(new Model(id, new BlockPos(size), i));
        }
        var center = root.node().pos();
        int radius = radius(root.node()) + (fallback ? 18 : 0);
        if (models.isEmpty()) return null;
        var walks = fallback ? this.fallbackWalks : this.cachedWalks;
        List<Label> walked = walks.computeIfAbsent(root.node(), ignored -> this.walk(root, fallback));
        if (walked.isEmpty()) return null;
        int padding = models.stream().mapToInt(m -> Math.max(m.size().getX(), m.size().getZ())).max().orElseThrow() + 2;
        var room = new RoomIndex(center, radius + padding);
        var primary = root.building();
        var anchor = primary.bounds().getCenter();
        var footprints = new ArrayList<Footprint>();
        for (Direction front : Direction.Plane.HORIZONTAL) for (var model : models) footprints.add(Footprint.of(model, front));
        boolean formal = family.equals("rear_garden") || family.equals("ancestral_hall");
        int gradeLimit = fallback || family.equals("ancestral_hall") ? 10 : 7;
        int separation = root.node().type() == Type.MAIN_HALL ? 39 : 26;
        var candidates = new ArrayList<Candidate>();
        int reach = radius - 7;
        for (Label stop : walked) {
            // Walk labels are ordered by access cost. Bound optional searches without starving formal courts.
            if (!formal && !fallback && candidates.size() >= 384) break;
            var landing = stop.pos();
            int x = landing.getX(), y = landing.getY(), z = landing.getZ();
            if ((!fallback && ((x | z) & 1) != 0) || stop.from() == null || stop.cost() < 9) continue;
            int dx = x - center.getX(), dz = z - center.getZ();
            if (dx * dx + dz * dz > reach * reach) continue;
            for (var plot : footprints) {
                var box = plot.box();
                int cx = x + plot.center().getX(), cz = z + plot.center().getZ();
                int rx = cx - center.getX(), rz = cz - center.getZ();
                if (rx * rx + rz * rz > radius * radius || Math.abs(y + plot.center().getY() - anchor.getY()) > separation) continue;
                if (box.maxY() + y > this.view.maxY() - 1 || box.minY() + y < this.view.minY() + 2) continue;
                if (!room.clear(box, x, z)) continue;
                if (!this.view.contains(box.minX() + x - 2, box.minZ() + z - 2)
                        || !this.view.contains(box.maxX() + x + 2, box.maxZ() + z + 2)) continue;
                // The door approach lies inside the already checked two-block hard rim.
                if (this.paths.contains(ChunkPos.pack(x - plot.front().getStepX(), z - plot.front().getStepZ()))) continue;
                double rough = this.shelfCost(plot, x, y, z, gradeLimit);
                if (!Double.isFinite(rough)) continue;
                int rear = (cx - anchor.getX()) * primary.outward().getStepX() + (cz - anchor.getZ()) * primary.outward().getStepZ();
                if (root.node().type() == Type.JUNCTION && rear < 8) continue;
                double procession = formal ? Math.max(0, rear + 6) * .75 : 0;
                int towardCourt = (anchor.getX() - cx) * plot.front().getStepX() + (anchor.getZ() - cz) * plot.front().getStepZ();
                double alignment = plot.front() == primary.outward() || towardCourt > 0 ? 0 : 9;
                double cost = rough + stop.cost() * .55 + Math.hypot(rx, rz) * .38 + plot.model().variant() * .20 + procession + alignment;
                candidates.add(new Candidate(plot, stop, cost, candidates.size()));
            }
        }
        // Linear heap construction; only the candidates we actually try need to be ordered.
        var proposals = new PriorityQueue<>(candidates);
        int tested = 0, limit = fallback ? 128 : 48;
        while (!proposals.isEmpty()) {
            var proposal = proposals.remove();
            var b = proposal.footprint().at(proposal.stop().pos());
            var box = b.bounds();
            var cells = new LongOpenHashSet();
            var reversed = new ArrayList<BlockPos>();
            boolean valid = true;
            for (Label label = proposal.stop(); label != null; label = label.from()) {
                BlockPos p = label.pos();
                if (inside(box, p.getX(), p.getZ()) || !cells.add(column(p))
                        || p.getY() != b.door().getY() && p.getX() >= box.minX() - 2 && p.getX() <= box.maxX() + 2
                        && p.getZ() >= box.minZ() - 2 && p.getZ() <= box.maxZ() + 2) {
                    valid = false;
                    break;
                }
                reversed.add(p);
            }
            // Reconstruct and validate only the few best approach paths.
            if (!valid) continue;
            if (tested++ == limit) break;
            // A rectangular courtyard necessarily paves its rim, so an occupied rim
            // cannot pass grade(). Skip materializing the per-column envelope for it.
            if (!room.pavedRimClear(box, MountainTerraceRailings.rim(null, b))) continue;
            List<BlockPos> walk = List.copyOf(reversed.reversed());
            long budget = left;
            var padNode = new Node(root.node().id(), root.node().type(), b.bounds().getCenter().atY(b.door().getY()), 13);
            var pad = grade(this.view, Map.of(), padNode, null, b, b.landing(), b.outward(), 13);
            if (pad.isEmpty() || pad.stream().anyMatch(r -> {
                long col = ChunkPos.pack(r.x(), r.z());
                return this.publicRoads.contains(col) || this.paths.contains(col) || this.buildings.contains(col) || this.floors.containsKey(col);
            })) continue;
            budget -= MountainWorks.volume(pad);
            if (budget < 0) continue;
            var path = walk.stream().map(p -> new MountainRoutes.Point(p, MountainRoutes.Layer.GROUND, Grade.TRAIL)).toList();
            var edge = new Edge(root.node(), padNode, Grade.TRAIL, new MountainPeaks.Coarse(walk, proposal.cost()));
            var connector = MountainRoadworks.paving(this.view, List.of(new MountainRoutes.Route(edge, path, proposal.cost())), this.materials, Set.of(), 0);
            // The seed tread already belongs to an older apron; the new path ends flush with it.
            BlockPos start = walk.getFirst();
            var newFloor = new LongOpenHashSet();
            for (var r : pad) if (r.material() == COURTYARD || r.material() == PAVING) newFloor.add(ChunkPos.pack(r.x(), r.z()));
            var extensions = connector.stream().filter(r -> !this.publicRoads.contains(ChunkPos.pack(r.x(), r.z()))
                    && !this.floors.containsKey(ChunkPos.pack(r.x(), r.z()))
                    && !newFloor.contains(ChunkPos.pack(r.x(), r.z()))
                    && (r.x() != start.getX() || r.z() != start.getZ())).toList();
            if (MountainWorks.volume(extensions) > budget) continue;
            var runs = new ArrayList<>(pad);
            runs.addAll(extensions);
            var placed = new Site(root.node(), null, b, List.copyOf(runs), walk);
            this.reserve(placed);
            return placed;
        }
        return null;
    }

    private double shelfCost(Footprint plot, int x, int y, int z, int limit) {
        var box = plot.box();
        double cost = 0;
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) {
            int sx = x + (i == 0 ? box.minX() : i == 1 ? plot.center().getX() : box.maxX());
            int sz = z + (j == 0 ? box.minZ() : j == 1 ? plot.center().getZ() : box.maxZ());
            int ground = this.view.sample(sx, sz);
            if (this.view.fluid(sx, sz) > ground || !this.view.highland(sx, sz) && Math.abs(ground - y) > limit) return Double.POSITIVE_INFINITY;
            cost += Math.abs(ground - y) * .08;
        }
        return cost;
    }

    /** Reuse summed occupancy for every proposal in this pass. The chosen site is reserved only after scoring. */
    private final class RoomIndex {
        private final int x0, z0, stride;
        private final int[] hard, paved;

        RoomIndex(BlockPos center, int radius) {
            this.x0 = center.getX() - radius;
            this.z0 = center.getZ() - radius;
            this.stride = radius * 2 + 2;
            this.hard = new int[this.stride * this.stride];
            this.paved = new int[this.hard.length];
            for (int z = 1; z < this.stride; z++) {
                int blocked = 0, floorsInRow = 0;
                for (int x = 1; x < this.stride; x++) {
                    long col = ChunkPos.pack(this.x0 + x - 1, this.z0 + z - 1);
                    if (buildings.contains(col) || publicRoads.contains(col)) blocked++;
                    if (floors.containsKey(col)) floorsInRow++;
                    int i = z * this.stride + x;
                    this.hard[i] = this.hard[i - this.stride] + blocked;
                    this.paved[i] = this.paved[i - this.stride] + floorsInRow;
                }
            }
        }

        boolean clear(BoundingBox box, int dx, int dz) {
            int x = box.minX() + dx - this.x0, z = box.minZ() + dz - this.z0;
            int right = box.maxX() + dx - this.x0 + 1, far = box.maxZ() + dz - this.z0 + 1;
            return empty(this.hard, x - 2, z - 2, right + 2, far + 2) && empty(this.paved, x, z, right, far);
        }

        boolean pavedRimClear(BoundingBox box, int rim) {
            return empty(this.paved, box.minX() - this.x0 - rim, box.minZ() - this.z0 - rim,
                    box.maxX() - this.x0 + 1 + rim, box.maxZ() - this.z0 + 1 + rim);
        }

        private boolean empty(int[] sums, int x, int z, int right, int far) {
            int near = z * this.stride, end = far * this.stride;
            return sums[end + right] - sums[end + x] == sums[near + right] - sums[near + x];
        }
    }

    private record Tread(int ground, int fixed) {}
    private static final Tread BLOCKED = new Tread(0, 0);

    private Tread tread(int x, int z, boolean fallback) {
        long key = ChunkPos.pack(x, z);
        if (!this.view.contains(x, z) || this.buildings.contains(key) || !fallback && this.paths.contains(key)) return BLOCKED;
        int ground = this.view.sample(x, z);
        if (!this.publicRoads.contains(key)) return this.view.fluid(x, z) > ground ? BLOCKED : new Tread(ground, this.floors.get(key));
        if (!fallback) return BLOCKED;
        // Match the road compiler's winning tread. Never use an overpass as a shortcut.
        var lanes = this.roadSections.get(key);
        if (lanes.stream().anyMatch(l -> l.point().layer() != MountainRoutes.Layer.GROUND)) return BLOCKED;
        var lane = lanes.stream().min(Comparator.comparingInt(CrossSection::distance)
                .thenComparing(l -> l.point().grade()).thenComparingInt(l -> l.point().pos().getY())).orElseThrow();
        return new Tread(ground, lane.point().pos().getY());
    }

    private List<Label> walk(Site root, boolean fallback) {
        var labels = new Long2ObjectOpenHashMap<Label>();
        var queue = new PriorityQueue<Label>((a, b) -> {
            int cmp = Double.compare(a.cost(), b.cost());
            return cmp != 0 ? cmp : Long.compare(a.pos().asLong(), b.pos().asLong());
        });
        // All doors of this court group are already connected to the original road via their own approach.
        for (BlockPos start : this.approaches.getOrDefault(root.node(), List.of())) {
            var label = new Label(start, 0, null);
            labels.put(start.asLong(), label);
            queue.add(label);
        }
        var reached = new ArrayList<Label>();
        int radius = radius(root.node()) + (fallback ? 18 : 0), side = 2 * radius + 1;
        // All height states of a column see the same road, floor and terrain until reserve().
        var treads = new Tread[side * side];
        // Local arms are ground-only. Keep one surface per XZ; required plots can retry in 3D.
        var surface = new Label[treads.length];
        var settled = new boolean[treads.length];
        BlockPos center = root.node().pos();
        while (!queue.isEmpty()) {
            var next = queue.remove();
            if (next.cost() > (fallback ? radius + 50 : 75)) break;
            if (fallback) {
                if (labels.get(next.pos().asLong()) != next) continue;
            } else if (next.from() != null) {
                int index = next.pos().getX() - center.getX() + radius + (next.pos().getZ() - center.getZ() + radius) * side;
                if (surface[index] != next || settled[index]) continue;
                settled[index] = true;
            }
            reached.add(next);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int x = next.pos().getX() + d.getStepX(), z = next.pos().getZ() + d.getStepZ();
                int dx = x - center.getX(), dz = z - center.getZ();
                if (dx * dx + dz * dz > radius * radius) continue;
                int at = dx + radius + (dz + radius) * side;
                if (settled[at] || !fallback && surface[at] != null && surface[at].cost() <= next.cost() + 1) continue;
                var tread = treads[at];
                if (tread == null) treads[at] = tread = this.tread(x, z, fallback);
                if (tread == BLOCKED) continue;
                int ground = center.getY(), fixed = tread.fixed();
                int rise = Integer.compare(fixed == Integer.MIN_VALUE ? ground : fixed, next.pos().getY());
                if (next.from() == null && rise < 0) rise = 0;
                for (int dy = fallback ? -1 : rise; dy <= (fallback ? 1 : rise); dy++) {
                    int y = next.pos().getY() + dy;
                    // Keep an existing apron intact. Fresh road generally tolerates only a shallow cut/fill.
                    if (fixed != Integer.MIN_VALUE ? y != fixed : Math.abs(ground - y) > MAX_GRADE + (next.cost() < 14 ? 2 : 0)) continue;
                    if (next.from() == null && dy < 0) continue; // never lower an existing entrance tread to fit the arm
                    long key = BlockPos.asLong(x, y, z);
                    double cost = next.cost() + 1.0 + Math.abs(dy) * 1.9 + Math.abs(ground - y) * .44;
                    if (dy != 0 && next.from() != null && next.from().pos().getY() != next.pos().getY()) cost += 1.2;
                    var old = fallback ? labels.get(key) : surface[at];
                    if (old != null && old.cost() <= cost) continue;
                    var label = new Label(new BlockPos(x, y, z), cost, next);
                    if (fallback) labels.put(key, label);
                    else surface[at] = label;
                    queue.add(label);
                }
            }
        }
        return reached;
    }

    private static int radius(Node root) { return root.type() == Type.MAIN_HALL ? 100 : WALK_RADIUS; }

    private static long column(BlockPos p) { return ChunkPos.pack(p.getX(), p.getZ()); }
    private static boolean inside(BoundingBox b, int x, int z) { return x >= b.minX() && x <= b.maxX() && z >= b.minZ() && z <= b.maxZ(); }
}
