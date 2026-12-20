package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Name;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Pool;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNaming;
import com.iafenvoy.mxt.sect.registry.SectResourceKeys;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.structure.sect.data.SectPeak;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.Object2DoubleMap;
import it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;

import java.util.*;
import java.util.function.Predicate;

/**
 * One immutable plan per root, distributed onto the existing aligned district grid.
 */
public final class MountainCampus {
    private static final int STEP = MountainSect.SECTOR_CHUNKS;

    private MountainCampus() {
    }

    public static Optional<Plan> plan(Structure.GenerationContext context, ChunkPos root, double scale, int reach, int hallsPerPeak, List<Identifier> schools, int maxPeaks, MountainRoadMaterials materials, Predicate<BlockPos> validGate, Predicate<List<BoundingBox>> clear, Identifier structure, Identifier dimension) {
        if (!(context.chunkGenerator() instanceof CultivationRealmChunkGenerator generator) || reach < 48)
            return Optional.empty();
        BlockPos center = root.getMiddleBlockPosition(0);
        MountainProfile.begin(root, 0);
        int margin = 32;
        TerrainView terrain = new TerrainView(new NoiseSnapshot(generator, context.randomState()),
                center.getX() - reach - margin, center.getZ() - reach - margin,
                center.getX() + reach + margin, center.getZ() + reach + margin);
        long seed = HashCommon.murmurHash3(context.seed() ^ root.pack() ^ 0x2ed9648e5c0869dbL);
        Registry<SectPeak> peakDefinitions = context.registryAccess().lookupOrThrow(SectResourceKeys.SECT_PEAK);
        Registry<StructureTemplatePool> templatePools = context.registryAccess().lookupOrThrow(Registries.TEMPLATE_POOL);
        Registry<Pool> vocabulary = context.registryAccess().lookupOrThrow(SectResourceKeys.ATLAS_NAME_POOL);
        Pool commonPeakPool = AtlasNaming.readPoolEntry(vocabulary, "peaks");
        Name sectName = AtlasNameRules.drawSect(AtlasNaming.readPool(vocabulary, "sects"), context.seed(), dimension, structure, root);
        boolean rootFirst = (HashCommon.murmurHash3(seed ^ 0x6e4f1b2a9c7d5311L) & 1L) != 0;
        int plannedPeaks = 1 + MountainSect.drawSchools(Math.max(1, maxPeaks - 1), schools, peakDefinitions, sectName, RandomSource.create(seed ^ 0x2c98e372bb318f51L)).size();
        List<Identifier> roster = MountainSect.drawSchools(maxPeaks, schools, peakDefinitions, sectName, RandomSource.create(seed));
        MountainProfile.split(0, "noise_grid");
        // If an ambitious plan cannot build every MAIN link or fits poorly near a
        // competing reservation, retry a tighter group of building clusters on the same cache.
        Set<BlockPos> unbuildable = new HashSet<>();
        List<BlockPos> rejectedGates = new LinkedList<>();
        Object2DoubleMap<MountainPeaks.Pair> connectionCosts = new Object2DoubleOpenHashMap<>();
        boolean spineFailed = false, swapPeak = false;
        for (int attempt = 0; attempt < 4; attempt++) {
            // A remote group can be naturally prominent but impossible to connect. In that case
            // try a compact main complex rather than emit a cut spine.
            boolean compact = attempt == 3;
            if (compact && !spineFailed) break;
            // Keep room for peripheral districts beyond the peak group. If the widest
            // group fails, retry at a noticeably tighter radius before dropping peaks.
            MountainProfile.begin(root, attempt + 1);
            int searchReach = Math.max(48, reach * switch (attempt) {
                case 0 -> 7;
                case 1 -> swapPeak ? 7 : 5;
                default -> 4;
            } / 8);
            int count = compact ? 1 : Math.max(1, Math.min(maxPeaks, plannedPeaks) - Math.max(0, attempt - 1) * 2);
            MountainPeaks.Selection chosen = MountainPeaks.select(terrain, center, searchReach, scale, count, seed, unbuildable, connectionCosts).orElse(null);
            MountainProfile.split(1, "peak_selection");
            if (chosen == null) {
                continue;
            }
            MountainTopology.Network topology = MountainTopology.build(terrain, chosen, p -> rejectedGates.stream().noneMatch(gate -> MountainPeaks.planarDistance(p, gate) < 32) && validGate.test(p)).orElse(null);
            MountainProfile.split(2, "topology");
            if (topology == null) {
                continue;
            }
            MountainFacilities.Plan facilities = MountainFacilities.place(terrain, topology, chosen.facilityBudget(), hallsPerPeak);
            MountainProfile.split(3, "facilities");
            MountainRoutes.Plan network = MountainRoutes.route(terrain, facilities);
            MountainProfile.split(4, network.completeSpine() ? "links" : "failed_spine");
            if (!network.completeSpine()) {
                spineFailed = true;
                // Do not pick the same isolated summit again at a smaller search radius.
                // Replace it with another natural candidate before shrinking the campus.
                swapPeak = false;
                for (MountainTopology.Edge edge : network.unbuilt())
                    for (MountainTopology.Node node : List.of(edge.a(), edge.b())) {
                        if (node.type() != MountainTopology.Type.PEAK || network.routes().stream().anyMatch(route -> route.edge().a().equals(node) || route.edge().b().equals(node)))
                            continue;
                        swapPeak |= unbuildable.add(node.pos().atY(0));
                    }
                continue;
            }
            MountainEarthworks.Plan earth = MountainEarthworks.prepare(terrain, chosen, network, context.structureTemplateManager(), templatePools, roster, peakDefinitions, seed, hallsPerPeak, materials);
            MountainProfile.split(5, "facilities_and_retaining");
            if (!earth.complete()) {
                if (earth.omitted().contains(topology.gate())) rejectedGates.add(topology.gate().pos());
                earth.omitted().stream().filter(n -> n.type() == MountainTopology.Type.PEAK || n.type() == MountainTopology.Type.MAIN_HALL).forEach(n -> unbuildable.add(n.pos().atY(0)));
                continue;
            }
            MountainRoadworks.Plan roads = MountainRoadworks.compile(terrain, earth, chosen.roadBudget(), materials).orElse(null);
            MountainProfile.split(6, "roadworks");
            if (roads == null) {
                continue;
            }
            Optional<Plan> baked = assemble(context, terrain, root, reach, seed, chosen, earth, roads, materials, commonPeakPool, peakDefinitions, sectName, rootFirst);
            MountainProfile.split(6, "assembly");
            if (baked.isEmpty()) {
                continue;
            }
            Plan plan = baked.orElseThrow();
            if (!validGate.test(plan.districts.get(root).locator())) {
                continue;
            }
            if (!clear.test(plan.reservations())) {
                continue;
            }
            MountainProfile.split(6, "validation");
            return baked;
        }
        return Optional.empty();
    }

    private static void reserveOpening(LongSet openings, int x, int y, int z) {
        for (int dy = -1; dy <= 1; dy++) openings.add(BlockPos.asLong(x, y + dy, z));
    }

    private static Optional<Plan> assemble(Structure.GenerationContext context, TerrainView terrain, ChunkPos root, int reach, long seed, MountainPeaks.Selection budget, MountainEarthworks.Plan earth, MountainRoadworks.Plan road, MountainRoadMaterials materials, Pool commonPeakPool, Registry<SectPeak> peakDefinitions, Name sectName, boolean rootFirst) {
        BlockPos center = root.getMiddleBlockPosition(0);
        Map<ChunkPos, Pieces> map = new LinkedHashMap<>();
        map.put(root, new Pieces());
        addRuns(root, map, earth.humps(), false);
        long roadHeadroom = budget.roadBudget() - earth.roadsReserved() - road.volume();
        addRuns(root, map, road.runs(), true);
        Set<Name> names = new HashSet<>();
        Set<Identifier> nameModifiers = new HashSet<>();
        RandomSource random = RandomSource.create(seed ^ 0x55770fe44314090bL);
        BlockPos gate = earth.network().facilities().topology().gate().pos().below();
        List<MountainEarthworks.Site> served = road.sites().stream().filter(site -> !road.unserved().contains(site.node())).toList();
        LongSet roadColumns = new LongOpenHashSet();
        road.runs().forEach(r -> roadColumns.add(ChunkPos.pack(r.x(), r.z())));
        // A path in the valley below is not an entrance to the upper courtyard.
        LongSet openings = new LongOpenHashSet();
        for (MountainWorks.Run run : road.runs())
            switch (run.material()) {
                case PAVING, PATH, PLAZA, INFILL, DECK, WALKWAY, STAIRS_NORTH, STAIRS_SOUTH, STAIRS_WEST, STAIRS_EAST ->
                        reserveOpening(openings, run.x(), run.high(), run.z());
            }
        for (MountainEarthworks.Site site : served)
            for (BlockPos point : site.localApproach())
                for (int dx = -1; dx <= 1; dx++)
                    for (int dz = -1; dz <= 1; dz++)
                        reserveOpening(openings, point.getX() + dx, point.getY(), point.getZ() + dz);
        BlockState paving = materials.road().value().block().defaultBlockState();
        for (MountainEarthworks.Site site : served) {
            MountainEarthworks.Building b = site.building();
            Pieces buildingSector = b == null ? null : map.computeIfAbsent(owner(root, b.bounds().getCenter().getX(), b.bounds().getCenter().getZ()), ignored -> new Pieces());
            List<MountainWorks.Run> siteRuns = site.runs().stream()
                    .filter(run -> (run.material() != MountainWorks.Material.COURTYARD_CAP && run.material() != MountainWorks.Material.COURTYARD_RAIL) || !openings.contains(BlockPos.asLong(
                            run.x(), run.low() - (run.material() == MountainWorks.Material.COURTYARD_RAIL ? 1 : 0), run.z())))
                    .map(run -> (run.material() == MountainWorks.Material.PAVING || run.material() == MountainWorks.Material.COURTYARD || run.material() == MountainWorks.Material.PLINTH) ? new MountainWorks.Run(run.x(), run.z(), run.low(), run.high(), run.material(), paving) : run).toList();
            for (MountainWorks.Run run : siteRuns) {
                Pieces sector = b != null && b.bounds().intersects(run.x(), run.z(), run.x(), run.z()) ? buildingSector : map.computeIfAbsent(owner(root, run.x(), run.z()), ignored -> new Pieces());
                (site.kind() == null ? sector.earth : sector.facilities).add(run.embedded());
            }
            if (b != null) {
                Name name = null;
                if (b.school() != null) {
                    BlockPos groupCenter = site.node().pos();
                    boolean flat = !terrain.qualifiesForPeakName(groupCenter.getX(), groupCenter.getZ());
                    Pool pool = peakPool(commonPeakPool, peakDefinitions, b.school());
                    name = drawUniqueName(pool, random, flat, rootFirst, names, nameModifiers);
                    names.add(name);
                    nameModifiers.add(nameModifier(name, rootFirst));
                }
                MountainHall piece = MountainHall.onPlatform(context.structureTemplateManager(), b.id(), b.origin().below(), b.rotation(), name, b.school());
                buildingSector.buildings.add(piece);
                if (piece.isGate()) gate = b.door().below();
            } else if (site.kind() != null) {
                BlockPos pos = site.node().pos().below();
                Pieces district = map.computeIfAbsent(owner(root, pos.getX(), pos.getZ()), ignored -> new Pieces());
                if (district.interests.size() < SectMapMarker.LIMIT)
                    district.interests.add(new SectMapMarker(pos, site.kind() == MountainFacilities.Kind.COURT ? SectMapMarker.Kind.COURT : SectMapMarker.Kind.LANDMARK, ""));
            }
        }
        for (BlockPos plaza : road.plazas()) {
            Pieces district = map.get(owner(root, plaza.getX(), plaza.getZ()));
            if (district.interests.size() < SectMapMarker.LIMIT)
                district.interests.add(new SectMapMarker(plaza.below(), SectMapMarker.Kind.COURT, ""));
        }
        ArrayList<MountainWorks.Run> protectedForPlanting = new ArrayList<>(road.runs());
        for (MountainWorks.Run run : earth.retaining()) {
            // The final road compiler can add a landing outside the original path footprint.
            if (roadColumns.contains(ChunkPos.pack(run.x(), run.z()))) continue;
            Pieces sector = map.get(owner(root, run.x(), run.z()));
            if (sector == null) continue; // Do not introduce a district start solely for one edge treatment.
            sector.retaining.add(run.embedded());
            protectedForPlanting.add(run);
        }
        protectedForPlanting.addAll(earth.humps());
        // Do not introduce a district start just for vegetation at an outer boundary.
        for (List<MountainWorks.Run> plant : MountainCampusGroves.plant(terrain, served, protectedForPlanting, seed, p -> {
            Pieces sector = map.get(owner(root, p.getX(), p.getZ()));
            return sector != null && (!sector.earth.isEmpty() || !sector.facilities.isEmpty() || !sector.roads.isEmpty() || !sector.buildings.isEmpty());
        })) {
            MountainWorks.Run stem = plant.getFirst();
            map.get(owner(root, stem.x(), stem.z())).planting.add(new MountainWorksPiece(plant));
        }
        LinkedHashMap<ChunkPos, District> districts = new LinkedHashMap<>();
        FitAllowance roadFit = new FitAllowance(roadHeadroom, map.values().stream().mapToLong(p -> p.roads.size()).sum());
        FitAllowance peakFit = new FitAllowance(budget.peakBudget() - earth.peaksUsed(), map.values().stream().mapToLong(p -> p.earth.size()).sum());
        FitAllowance facilityFit = new FitAllowance(budget.facilityBudget() - earth.facilitiesUsed(), map.values().stream().mapToLong(p -> p.facilities.size()).sum());
        ArrayList<BoundingBox> reservations = new ArrayList<>();
        for (Map.Entry<ChunkPos, Pieces> entry : map.entrySet()) {
            ChunkPos anchor = entry.getKey();
            if (!anchor.equals(root) && (Math.abs(anchor.x() - root.x()) * 16 > reach || Math.abs(anchor.z() - root.z()) * 16 > reach))
                return Optional.empty();
            Pieces sector = entry.getValue();
            // A peripheral gate can be several districts away. Its locator must not stretch
            // the primary piece beyond vanilla's eight-chunk structure reference radius.
            BlockPos locator = anchor.equals(owner(root, gate.getX(), gate.getZ())) ? gate : locate(anchor, sector);
            ArrayList<StructurePiece> pieces = new ArrayList<>();
            pieces.add(new MountainWorksPiece(sector.earth, locator, OptionalLong.of(root.pack()), sector.interests, false, peakFit.share(sector.earth), anchor.equals(root) ? OptionalLong.of(gate.asLong()) : OptionalLong.empty()));
            if (!sector.facilities.isEmpty())
                pieces.add(new MountainWorksPiece(sector.facilities, null, OptionalLong.empty(), List.of(), false, facilityFit.share(sector.facilities)));
            if (!sector.retaining.isEmpty()) pieces.add(new MountainWorksPiece(sector.retaining));
            if (!sector.roads.isEmpty())
                pieces.add(new MountainWorksPiece(sector.roads, null, OptionalLong.empty(), List.of(), true, roadFit.share(sector.roads)));
            for (StructurePiece piece : pieces)
                if (piece instanceof MountainWorksPiece works) works.extendShoulder(anchor, center, reach);
            pieces.addAll(sector.buildings);
            pieces.addAll(sector.planting); // Groundwork and paving must precede template placement.
            BoundingBox box = BoundingBox.encapsulatingBoxes(pieces.stream().map(StructurePiece::getBoundingBox).toList()).orElseThrow();
            if (box.minX() < center.getX() - reach || box.maxX() > center.getX() + reach || box.minZ() < center.getZ() - reach || box.maxZ() > center.getZ() + reach)
                return Optional.empty();
            if (Math.abs(ChunkPos.containing(new BlockPos(box.minX(), 0, box.minZ())).x() - anchor.x()) > 8
                    || Math.abs(ChunkPos.containing(new BlockPos(box.maxX(), 0, box.maxZ())).x() - anchor.x()) > 8
                    || Math.abs(ChunkPos.containing(new BlockPos(box.minX(), 0, box.minZ())).z() - anchor.z()) > 8
                    || Math.abs(ChunkPos.containing(new BlockPos(box.maxX(), 0, box.maxZ())).z() - anchor.z()) > 8)
                return Optional.empty();
            districts.put(anchor, new District(locator, List.copyOf(pieces)));
            reservations.add(box);
        }
        return Optional.of(new Plan(districts, reservations));
    }

    private static Pool peakPool(Pool common, Registry<SectPeak> definitions, Identifier school) {
        return definitions.get(SectPeak.key(school))
                .map(holder -> holder.value().mergedNamePool(common))
                .orElseThrow(() -> new IllegalStateException("Missing sect_peak definition " + school));
    }

    private static Name drawName(Pool pool, long seed, boolean plains, boolean rootFirst) {
        Name name = pool.drawPeak(seed, rootFirst);
        return plains ? new Name(name.prefix(), name.root(), Sect.id("hall"), name.qualifier()) : name;
    }

    /**
     * Keeps the extra, randomly selected peak character unique across one campus.
     * The fixed school character is allowed to repeat only when the data pack has
     * no unused modifier left; in that exhausted case a qualifier still keeps the
     * rendered names distinct.
     */
    private static Name drawUniqueName(Pool pool, RandomSource random, boolean plains, boolean rootFirst, Set<Name> names, Set<Identifier> modifiers) {
        Name candidate = null;
        int attempts = Math.max(16, pool.prefixes().size() * 4);
        for (int retry = 0; retry < attempts; retry++) {
            candidate = drawName(pool, random.nextLong(), plains, rootFirst);
            if (!names.contains(candidate) && !modifiers.contains(nameModifier(candidate, rootFirst))) return candidate;
        }

        // Deterministically use an unused modifier if random retries happened to miss it.
        for (Identifier modifier : pool.prefixes()) {
            if (modifiers.contains(modifier)) continue;
            Name replacement = withNameModifier(candidate, modifier, rootFirst);
            if (!names.contains(replacement)) return replacement;
        }

        // The modifier pool is exhausted. Keep the existing visible form and use
        // the established qualifier convention as the final collision breaker.
        int qualifier = names.size() + 1;
        Name numbered = new Name(candidate.prefix(), candidate.root(), candidate.suffix(), Integer.toString(qualifier));
        while (names.contains(numbered)) {
            numbered = new Name(candidate.prefix(), candidate.root(), candidate.suffix(), Integer.toString(++qualifier));
        }
        return numbered;
    }

    private static Identifier nameModifier(Name name, boolean rootFirst) {
        return rootFirst ? name.root() : name.prefix();
    }

    private static Name withNameModifier(Name name, Identifier modifier, boolean rootFirst) {
        return rootFirst ? new Name(name.prefix(), modifier, name.suffix(), name.qualifier()) : new Name(modifier, name.root(), name.suffix(), name.qualifier());
    }

    private static void addRuns(ChunkPos root, Map<ChunkPos, Pieces> map, List<MountainWorks.Run> runs, boolean roads) {
        for (MountainWorks.Run run : runs) {
            Pieces piece = map.computeIfAbsent(owner(root, run.x(), run.z()), ignored -> new Pieces());
            // Embed the entire cross-section, including all layers and their clearance.
            (roads ? piece.roads : piece.earth).add(run.embedded());
        }
    }

    private static BlockPos locate(ChunkPos anchor, Pieces sector) {
        if (!sector.buildings.isEmpty()) return sector.buildings.getFirst().getLocatorPosition();
        BlockPos middle = anchor.getMiddleBlockPosition(0);
        return (!sector.roads.isEmpty() ? sector.roads : sector.earth.isEmpty() ? sector.facilities : sector.earth).stream()
                .min(Comparator.comparingDouble(r -> Math.hypot(r.x() - middle.getX(), r.z() - middle.getZ())))
                .map(r -> new BlockPos(r.x(), r.low(), r.z())).orElse(middle);
    }

    private static ChunkPos owner(ChunkPos root, int x, int z) {
        BlockPos center = root.getMiddleBlockPosition(0);
        int size = STEP * 16, shift = size / 2 + 8;
        return new ChunkPos(root.x() + STEP * Math.floorDiv(x - center.getX() + shift, size), root.z() + STEP * Math.floorDiv(z - center.getZ() + shift, size));
    }

    private record District(BlockPos locator, List<StructurePiece> pieces) {
    }

    private static final class Pieces {
        final List<MountainWorks.Run> earth = new ArrayList<>(), roads = new ArrayList<>(), facilities = new ArrayList<>(), retaining = new ArrayList<>();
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

        public List<BoundingBox> reservations() {
            return this.reservations;
        }

        public List<ChunkPos> districts(ChunkPos root) {
            return this.districts.keySet().stream().filter(c -> !c.equals(root)).toList();
        }

        public Optional<Structure.GenerationStub> start(ChunkPos chunk) {
            return Optional.ofNullable(this.districts.get(chunk)).map(d -> new Structure.GenerationStub(d.locator(), builder -> d.pieces().forEach(builder::addPiece)));
        }
    }

    // Round down at both district and chunk boundaries. No shared counter or order dependence.
    private record FitAllowance(long remaining, long spans) {
        long share(List<MountainWorks.Run> part) {
            return Math.max(0, this.remaining) * part.size() / Math.max(1, this.spans);
        }
    }
}
