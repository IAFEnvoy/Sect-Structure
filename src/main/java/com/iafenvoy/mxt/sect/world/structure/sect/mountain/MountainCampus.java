package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Name;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Pool;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNaming;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;

import java.util.*;
import java.util.function.Predicate;

/** One immutable plan per root, distributed onto the existing aligned district grid. */
public final class MountainCampus {
    private static final int STEP = MountainSect.SECTOR_CHUNKS;
    private record District(BlockPos locator, List<StructurePiece> pieces) {}
    private static final class Pieces {
        final List<MountainWorks.Run> earth = new ArrayList<>(), roads = new ArrayList<>();
        final List<MountainWorks.Run> facilities = new ArrayList<>();
        final List<MountainWorks.Run> retaining = new ArrayList<>();
        final List<MountainHall> buildings = new ArrayList<>();
        final List<MountainWorksPiece> planting = new ArrayList<>();
        final List<SectMapMarker> interests = new ArrayList<>();
    }

    public static final class Plan {
        private final Map<ChunkPos, District> districts;
        private final List<BoundingBox> reservations;

        private Plan(Map<ChunkPos, District> districts, List<BoundingBox> reservations) {
            this.districts = Collections.unmodifiableMap(districts);
            this.reservations = List.copyOf(reservations);
        }
        public List<BoundingBox> reservations() { return reservations; }
        public List<ChunkPos> districts(ChunkPos root) { return districts.keySet().stream().filter(c -> !c.equals(root)).toList(); }
        public Optional<Structure.GenerationStub> start(ChunkPos chunk) {
            return Optional.ofNullable(districts.get(chunk)).map(d -> new Structure.GenerationStub(d.locator(),
                    builder -> d.pieces().forEach(builder::addPiece)));
        }
    }

    private MountainCampus() {}

    public static Optional<Plan> plan(Structure.GenerationContext context, ChunkPos root, double scale, int reach,
                                      int hallsPerPeak, List<MountainSect.Peak> schools, int maxPeaks, MountainRoadMaterials materials,
                                      Predicate<BlockPos> validGate, Predicate<List<BoundingBox>> clear) {
        if (!(context.chunkGenerator() instanceof CultivationRealmChunkGenerator generator) || reach < 48) return Optional.empty();
        BlockPos center = root.getMiddleBlockPosition(0);
        MountainProfile.begin(root, 0);
        int margin = 32;
        TerrainView terrain = new TerrainView(new NoiseSnapshot(generator, context.randomState()),
                center.getX() - reach - margin, center.getZ() - reach - margin,
                center.getX() + reach + margin, center.getZ() + reach + margin);
        long seed = HashCommon.murmurHash3(context.seed() ^ root.pack() ^ 0x2ed9648e5c0869dbL);
        int plannedPeaks = 1 + MountainSect.drawSchools(Math.max(1, maxPeaks - 1), schools,
                RandomSource.create(seed ^ 0x2c98e372bb318f51L)).size();
        List<MountainSect.Peak> roster = MountainSect.drawSchools(maxPeaks, schools, RandomSource.create(seed));
        MountainProfile.split(0, "noise_grid");
        // If an ambitious plan cannot build every MAIN link or fits poorly near a
        // competing reservation, retry a tighter group of building clusters on the same cache.
        var unbuildable = new HashSet<BlockPos>();
        var rejectedGates = new ArrayList<BlockPos>();
        var connectionCosts = new HashMap<MountainPeaks.Pair, Double>();
        boolean spineFailed = false, swapPeak = false;
        for (int attempt = 0; attempt < 4; attempt++) {
            // A remote group can be naturally prominent but impossible to connect. In that case
            // try a compact main complex rather than emit a cut spine.
            boolean compact = attempt == 3;
            if (compact && !spineFailed) break;
            // Keep room for peripheral districts beyond the peak group. If the widest
            // group fails, retry at a noticeably tighter radius before dropping peaks.
            MountainProfile.begin(root, attempt + 1);
            int searchReach = Math.max(48, reach * switch (attempt) { case 0 -> 7; case 1 -> swapPeak ? 7 : 5; default -> 4; } / 8);
            int count = compact ? 1 : Math.max(1, Math.min(maxPeaks, plannedPeaks) - Math.max(0, attempt - 1) * 2);
            var chosen = MountainPeaks.select(terrain, center, searchReach, scale, count, seed, unbuildable, connectionCosts).orElse(null);
            MountainProfile.split(1, "peak_selection");
            if (chosen == null) { rejected(root, attempt, "no suitable building group"); continue; }
            var topology = MountainTopology.build(terrain, center, chosen, p -> rejectedGates.stream()
                    .noneMatch(gate -> MountainPeaks.planarDistance(p, gate) < 32) && validGate.test(p)).orElse(null);
            MountainProfile.split(2, "topology");
            if (topology == null) { rejected(root, attempt, "no valid campus gate"); continue; }
            var facilities = MountainFacilities.place(terrain, topology, chosen.facilityBudget(), hallsPerPeak);
            MountainProfile.split(3, "facilities");
            var network = MountainRoutes.route(terrain, facilities);
            MountainProfile.split(4, network.completeSpine() ? "links" : "failed_spine");
            if (!network.completeSpine()) {
                spineFailed = true;
                // Do not pick the same isolated summit again at a smaller search radius.
                // Replace it with another natural candidate before shrinking the campus.
                swapPeak = false;
                for (var edge : network.unbuilt()) for (var node : List.of(edge.a(), edge.b())) {
                    if (node.type() != MountainTopology.Type.PEAK || network.routes().stream()
                            .anyMatch(route -> route.edge().a().equals(node) || route.edge().b().equals(node))) continue;
                    swapPeak |= unbuildable.add(node.pos().atY(0));
                }
                rejected(root, attempt, "incomplete MAIN spine: " + network.unbuilt().stream()
                        .map(e -> e.a().type() + " " + e.a().pos().toShortString() + " -> " + e.b().type() + " " + e.b().pos().toShortString()).toList());
                continue;
            }
            var earth = MountainEarthworks.prepare(terrain, chosen, network, context.structureTemplateManager(), roster, seed, hallsPerPeak, materials);
            MountainProfile.split(5, "facilities_and_retaining");
            if (!earth.complete()) {
                if (earth.omitted().contains(topology.gate())) rejectedGates.add(topology.gate().pos());
                earth.omitted().stream().filter(n -> n.type() == MountainTopology.Type.PEAK || n.type() == MountainTopology.Type.MAIN_HALL)
                        .forEach(n -> unbuildable.add(n.pos().atY(0)));
                Sect.LOGGER.debug("Mountain campus {} omitted required pads: {} (used {} of {})", root,
                        earth.omitted().stream().filter(topology.nodes()::contains).toList(), earth.peaksUsed(), chosen.peakBudget());
                continue;
            }
            var roads = MountainRoadworks.compile(terrain, earth, chosen.roadBudget(), materials).orElse(null);
            MountainProfile.split(6, "roadworks");
            if (roads == null) { rejected(root, attempt, "road construction exceeds its hard budget"); continue; }
            var baked = assemble(context, terrain, root, reach, seed, chosen, earth, roads, materials);
            MountainProfile.split(6, "assembly");
            if (baked.isEmpty()) { rejected(root, attempt, "outside reservation/reference range"); continue; }
            Plan plan = baked.orElseThrow();
            if (!validGate.test(plan.districts.get(root).locator())) { rejected(root, attempt, "rotated gate entrance outside biome"); continue; }
            if (!clear.test(plan.reservations())) { rejected(root, attempt, "occupied reservation"); continue; }
            MountainProfile.split(6, "validation");
            return baked;
        }
        return Optional.empty();
    }

    private static void rejected(ChunkPos root, int attempt, String reason) {
        Sect.LOGGER.debug("Mountain campus {} plan {} rejected: {}", root, attempt + 1, reason);
    }

    private static Optional<Plan> assemble(Structure.GenerationContext context, TerrainView terrain, ChunkPos root, int reach, long seed, MountainPeaks.Selection budget,
                                          MountainEarthworks.Plan earth, MountainRoadworks.Plan road, MountainRoadMaterials materials) {
        BlockPos center = root.getMiddleBlockPosition(0);
        var map = new LinkedHashMap<ChunkPos, Pieces>();
        map.put(root, new Pieces());
        addRuns(root, map, earth.humps(), false);
        addRuns(root, map, road.runs(), true);
        var vocabulary = context.registryAccess().lookupOrThrow(Pool.REGISTRY);
        var names = new HashSet<Name>();
        var random = RandomSource.create(seed ^ 0x55770fe44314090bL);
        BlockPos gate = earth.network().facilities().topology().gate().pos().below();
        var served = earth.sites().stream().filter(site -> !road.unserved().contains(site.node())).toList();
        var roadColumns = new HashSet<Long>();
        road.runs().forEach(r -> roadColumns.add(ChunkPos.pack(r.x(), r.z())));
        var paving = materials.road().value().block().defaultBlockState();
        for (var site : served) {
            var b = site.building();
            var buildingSector = b == null ? null : map.computeIfAbsent(owner(root, b.bounds().getCenter().getX(), b.bounds().getCenter().getZ()), ignored -> new Pieces());
            var siteRuns = site.runs().stream()
                    .filter(run -> (run.material() != MountainWorks.Material.COURTYARD_CAP && run.material() != MountainWorks.Material.COURTYARD_RAIL)
                            || !roadColumns.contains(ChunkPos.pack(run.x(), run.z())))
                    .map(run -> (run.material() == MountainWorks.Material.PAVING || run.material() == MountainWorks.Material.COURTYARD || run.material() == MountainWorks.Material.PLINTH)
                    ? new MountainWorks.Run(run.x(), run.z(), run.low(), run.high(), run.material(), paving)
                    : run).toList();
            for (var run : siteRuns) {
                var sector = b != null && b.bounds().intersects(run.x(), run.z(), run.x(), run.z()) ? buildingSector
                        : map.computeIfAbsent(owner(root, run.x(), run.z()), ignored -> new Pieces());
                (site.kind() == null ? sector.earth : sector.facilities).add(run.embedded());
            }
            if (b != null) {
                Name name = null;
                if (b.school() != null) {
                    boolean flat = !terrain.mountainSite(site.node().pos().getX(), site.node().pos().getZ());
                    Pool pool = AtlasNaming.readPool(vocabulary, "peaks/" + b.school().getSerializedName());
                    name = drawName(pool, random.nextLong(), flat);
                    for (int retry = 0; retry < 8 && names.contains(name); retry++) name = drawName(pool, random.nextLong(), flat);
                    if (names.contains(name)) name = new Name(name.prefix(), name.root(), name.suffix(), Integer.toString(names.size() + 1));
                    names.add(name);
                }
                var piece = MountainHall.onPlatform(context.structureTemplateManager(), b.id(), b.origin().below(), b.rotation(), name, b.school());
                buildingSector.buildings.add(piece);
                if (piece.isGate()) gate = b.door().below();
            } else if (site.kind() != null) {
                BlockPos pos = site.node().pos().below();
                var district = map.computeIfAbsent(owner(root, pos.getX(), pos.getZ()), ignored -> new Pieces());
                if (district.interests.size() < SectMapMarker.LIMIT) district.interests.add(new SectMapMarker(pos,
                        site.kind() == MountainFacilities.Kind.COURT ? SectMapMarker.Kind.COURT : SectMapMarker.Kind.LANDMARK,
                        switch (site.kind()) {
                            case COURT -> "";
                            case GROTTO -> "洞府";
                            case LOOKOUT -> "瞭望台";
                            default -> "";
                        }));
            }
        }
        var protectedForPlanting = new ArrayList<>(road.runs());
        for (var run : earth.retaining()) {
            // The final road compiler can add a landing outside the original path footprint.
            if (roadColumns.contains(ChunkPos.pack(run.x(), run.z()))) continue;
            var sector = map.get(owner(root, run.x(), run.z()));
            if (sector == null) continue; // Do not introduce a district start solely for one edge treatment.
            sector.retaining.add(run.embedded());
            protectedForPlanting.add(run);
        }
        protectedForPlanting.addAll(earth.humps());
        // Do not introduce a district start just for vegetation at an outer boundary.
        for (var plant : MountainCampusGroves.plant(terrain, served, protectedForPlanting, seed, p -> {
            var sector = map.get(owner(root, p.getX(), p.getZ()));
            return sector != null && (!sector.earth.isEmpty() || !sector.facilities.isEmpty() || !sector.roads.isEmpty() || !sector.buildings.isEmpty());
        })) {
            var stem = plant.getFirst();
            map.get(owner(root, stem.x(), stem.z())).planting.add(new MountainWorksPiece(plant));
        }
        var districts = new LinkedHashMap<ChunkPos, District>();
        var roadFit = new FitAllowance(budget.roadBudget() - earth.roadsReserved() - road.volume(), map.values().stream().mapToLong(p -> p.roads.size()).sum());
        var peakFit = new FitAllowance(budget.peakBudget() - earth.peaksUsed(), map.values().stream().mapToLong(p -> p.earth.size()).sum());
        var facilityFit = new FitAllowance(budget.facilityBudget() - earth.facilitiesUsed(), map.values().stream().mapToLong(p -> p.facilities.size()).sum());
        var reservations = new ArrayList<BoundingBox>();
        for (var entry : map.entrySet()) {
            ChunkPos anchor = entry.getKey();
            if (!anchor.equals(root) && (Math.abs(anchor.x() - root.x()) * 16 > reach || Math.abs(anchor.z() - root.z()) * 16 > reach)) return Optional.empty();
            Pieces sector = entry.getValue();
            // A peripheral gate can be several districts away. Its locator must not stretch
            // the primary piece beyond vanilla's eight-chunk structure reference radius.
            BlockPos locator = anchor.equals(owner(root, gate.getX(), gate.getZ())) ? gate : locate(anchor, sector);
            var pieces = new ArrayList<StructurePiece>();
            pieces.add(new MountainWorksPiece(sector.earth, locator, OptionalLong.of(root.pack()), sector.interests, false,
                    peakFit.share(sector.earth), anchor.equals(root) ? OptionalLong.of(gate.asLong()) : OptionalLong.empty()));
            if (!sector.facilities.isEmpty()) pieces.add(new MountainWorksPiece(sector.facilities, null, OptionalLong.empty(), List.of(), false, facilityFit.share(sector.facilities)));
            if (!sector.retaining.isEmpty()) pieces.add(new MountainWorksPiece(sector.retaining));
            if (!sector.roads.isEmpty()) pieces.add(new MountainWorksPiece(sector.roads, null, OptionalLong.empty(), List.of(), true, roadFit.share(sector.roads)));
            pieces.addAll(sector.buildings);
            pieces.addAll(sector.planting); // Groundwork and paving must precede template placement.
            BoundingBox box = BoundingBox.encapsulatingBoxes(pieces.stream().map(StructurePiece::getBoundingBox).toList()).orElseThrow();
            if (box.minX() < center.getX() - reach || box.maxX() > center.getX() + reach || box.minZ() < center.getZ() - reach || box.maxZ() > center.getZ() + reach)
                return Optional.empty();
            if (Math.abs(ChunkPos.containing(new BlockPos(box.minX(), 0, box.minZ())).x() - anchor.x()) > 8
                    || Math.abs(ChunkPos.containing(new BlockPos(box.maxX(), 0, box.maxZ())).x() - anchor.x()) > 8
                    || Math.abs(ChunkPos.containing(new BlockPos(box.minX(), 0, box.minZ())).z() - anchor.z()) > 8
                    || Math.abs(ChunkPos.containing(new BlockPos(box.maxX(), 0, box.maxZ())).z() - anchor.z()) > 8) return Optional.empty();
            districts.put(anchor, new District(locator, List.copyOf(pieces)));
            reservations.add(box);
        }
        return Optional.of(new Plan(districts, reservations));
    }

    // Round down at both district and chunk boundaries. No shared counter or order dependence.
    private record FitAllowance(long remaining, long spans) {
        long share(List<MountainWorks.Run> part) {
            return Math.max(0, remaining) * part.size() / Math.max(1, spans);
        }
    }

    private static Name drawName(Pool pool, long seed, boolean plains) {
        Name name = pool.drawPeak(seed);
        return plains ? new Name(name.prefix(), name.root(), Sect.id("department"), name.qualifier()) : name;
    }

    private static void addRuns(ChunkPos root, Map<ChunkPos, Pieces> map, List<MountainWorks.Run> runs, boolean roads) {
        for (var run : runs) {
            var piece = map.computeIfAbsent(owner(root, run.x(), run.z()), ignored -> new Pieces());
            // Embed the entire cross-section, including all layers and their clearance.
            (roads ? piece.roads : piece.earth).add(run.embedded());
        }
    }

    private static BlockPos locate(ChunkPos anchor, Pieces sector) {
        if (!sector.buildings.isEmpty()) return sector.buildings.getFirst().getLocatorPosition();
        var middle = anchor.getMiddleBlockPosition(0);
        return (!sector.roads.isEmpty() ? sector.roads : sector.earth.isEmpty() ? sector.facilities : sector.earth).stream()
                .min(Comparator.comparingDouble(r -> Math.hypot(r.x() - middle.getX(), r.z() - middle.getZ())))
                .map(r -> new BlockPos(r.x(), r.low(), r.z())).orElse(middle);
    }

    private static ChunkPos owner(ChunkPos root, int x, int z) {
        var center = root.getMiddleBlockPosition(0);
        int size = STEP * 16, shift = size / 2 + 8;
        return new ChunkPos(root.x() + STEP * Math.floorDiv(x - center.getX() + shift, size),
                root.z() + STEP * Math.floorDiv(z - center.getZ() + shift, size));
    }
}
