package com.iafenvoy.mxt.sect.gametest.cultivation;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Name;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Pool;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNaming;
import com.iafenvoy.mxt.sect.gametest.GameTestSupport;
import com.iafenvoy.mxt.sect.registry.SectResourceKeys;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.WorldgenPriority;
import com.iafenvoy.mxt.sect.world.MaterialSet;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.*;
import com.iafenvoy.mxt.sect.world.structure.sect.data.SectPeak;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.NonNull;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

public final class MountainPhaseGameTests {
    private static final long SEED = 5199145417872916283L;
    private static final int X = 7 * 16 + 8, Z = 21 * 16 + 8, REACH = 384;
    private static final Path DEBUG = Path.of(System.getProperty("sect.mountainDebugDir", "build/mountain-views"));

    private MountainPhaseGameTests() {
    }

    private static NoiseSnapshot snapshot(GameTestHelper helper) {
        CultivationRealmChunkGenerator generator = CultivationRealmGameTests.defaultGenerator(helper);
        RandomState random = RandomState.create(generator.generatorSettings().value(),
                helper.getLevel().registryAccess().lookupOrThrow(Registries.NOISE), SEED);
        return new NoiseSnapshot(generator, random);
    }

    public static TerrainView districtTerrain(GameTestHelper helper, ChunkPos root) {
        CultivationRealmChunkGenerator generator = CultivationRealmGameTests.defaultGenerator(helper);
        RandomState random = RandomState.create(generator.generatorSettings().value(),
                helper.getLevel().registryAccess().lookupOrThrow(Registries.NOISE), 41777L);
        int x = root.getMiddleBlockX(), z = root.getMiddleBlockZ();
        return new TerrainView(new NoiseSnapshot(generator, random), x - 736, z - 736, x + 736, z + 736);
    }

    private static TerrainView terrain(NoiseSnapshot noise, int reach) {
        return new TerrainView(noise, X - reach - 32, Z - reach - 32, X + reach + 32, Z + reach + 32);
    }

    public static void phase0(GameTestHelper helper) {
        NoiseSnapshot noise = snapshot(helper);
        ServerLevel level = helper.getLevel();
        long started = System.nanoTime();
        int loaded = level.getChunkSource().getLoadedChunksCount();
        TerrainView view = terrain(noise, 1024);
        long elapsed = (System.nanoTime() - started) / 1_000_000;
        helper.assertTrue(level.getChunkSource().getLoadedChunksCount() == loaded, "The Phase 0 survey loaded a chunk");
        MountainDebugData.terrain(DEBUG, "phase-0-grid", SEED, view);
        LevelHeightAccessor height = LevelHeightAccessor.create(noise.minY(), noise.maxY() - noise.minY() + 1);
        int[] error = new int[48];
        for (int i = 0; i < error.length; i++) {
            int x = view.x((i * 191 + 29) % view.sizeX()), z = view.z((i * 89 + 13) % view.sizeZ());
            int y = noise.generator().getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, height, noise.random()) - 1;
            int planned = view.sample(x, z);
            helper.assertTrue(view.rawHeight(view.cellX(x), view.cellZ(z)) == noise.sampleHeight(x, z), "The source lattice differs from the seeded noise at " + x + "," + z);
            error[i] = Math.abs(y - planned);
            helper.assertTrue(Float.isFinite(view.erosion(view.cellX(x), view.cellZ(z))), "Missing erosion noise");
            if (x + 4 <= view.maxX() && z + 4 <= view.maxZ()) {
                int expected = Math.round((view.sample(x, z) + view.sample(x + 4, z) + view.sample(x, z + 4) + view.sample(x + 4, z + 4)) / 4f);
                helper.assertTrue(expected == view.sample(x + 2, z + 2), "Bilinear midpoint");
            }
        }
        Arrays.sort(error);
        Sect.LOGGER.info("Mountain planning survey {} x {} in {} ms; terrain error median {} blocks, max {}", view.sizeX(), view.sizeZ(),
                elapsed, error[error.length / 2], error[error.length - 1]);
        helper.assertTrue(error[error.length / 2] <= 8, "Planning height no longer follows the generated terrain on the reference seed");
        helper.succeed();
    }

    public static void peakData(GameTestHelper helper) {
        Registry<SectPeak> peaks = helper.getLevel().registryAccess().lookupOrThrow(SectResourceKeys.SECT_PEAK);
        Identifier alchemyId = Sect.id("alchemy");
        SectPeak alchemy = peaks.get(SectPeak.key(alchemyId)).orElseThrow().value();
        helper.assertTrue(alchemy.primaryTemplate().contains(Sect.id("sect/cultivation/alchemy_1"))
                        && alchemy.auxiliaryTemplate().contains(Sect.id("sect/cultivation/herb_garden_1")),
                "Peak template paths must come from sect_peak data");
        Name special = new Name(Sect.id("torch"), Sect.id("cinnabar_dan"), Sect.id("sect"), "");
        Name prefixOnly = new Name(Sect.id("torch"), Sect.id("cloud"), Sect.id("sect"), "");
        Name rootOnly = new Name(Sect.id("azure_qing"), Sect.id("cinnabar_dan"), Sect.id("sect"), "");
        Name ordinary = new Name(Sect.id("azure_qing"), Sect.id("cloud"), Sect.id("sect"), "");
        helper.assertTrue(alchemy.effectiveWeight(special) > alchemy.effectiveWeight(ordinary),
                "A matched sect name must raise the configured peak weight");
        helper.assertTrue(alchemy.effectiveWeight(prefixOnly) > alchemy.effectiveWeight(ordinary),
                "A matching prefix alone must raise the configured peak weight");
        helper.assertTrue(alchemy.effectiveWeight(rootOnly) > alchemy.effectiveWeight(ordinary),
                "A matching root alone must raise the configured peak weight");

        List<Identifier> drawn = MountainSect.drawSchools(5, MountainSect.allSchools(peaks), peaks,
                special, RandomSource.create(17L));
        helper.assertTrue(drawn.size() >= 4 && drawn.size() <= 5, "Weighted peak draw returned an invalid roster");

        Registry<Pool> vocabulary = helper.getLevel().registryAccess().lookupOrThrow(SectResourceKeys.ATLAS_NAME_POOL);
        Pool pool = alchemy.mergedNamePool(AtlasNaming.readPoolEntry(vocabulary, "peaks"));
        Name prefixFirst = pool.drawPeak(23L, false);
        Name rootFirst = pool.drawPeak(23L, true);
        helper.assertTrue(prefixFirst.prefix().equals(rootFirst.root()) && prefixFirst.root().equals(rootFirst.prefix()),
                "A campus-wide peak name order must swap the two terms as one unit");
        helper.succeed();
    }

    public static void phase1(GameTestHelper helper) {
        TerrainView view = terrain(snapshot(helper), REACH);
        MountainPeaks.Selection chosen = peaks(view);
        helper.assertTrue(chosen.peaks().size() == 5, "The fixture should support five peaks");
        helper.assertTrue(chosen.objective() >= chosen.initialScore(), "The joint optimizer must not worsen the seed selection");
        for (MountainPeaks.Cluster p : chosen.peaks()) {
            helper.assertTrue(view.mountainSite(p.pos().getX(), p.pos().getZ()) == p.mountain(), "Cluster biome mismatch");
            helper.assertTrue(p.mountain() || p.pos().getY() == p.ground(), "Raised a plains cluster");
            if (p.mountain()) helper.assertTrue(p.pos().getY() > p.ground() && p.pos().getY() <= view.maxY() - 40,
                    "Summit must rise above local ground with headroom for its buildings: " + p);
            for (MountainPeaks.Cluster other : chosen.peaks())
                if (other != p)
                    helper.assertTrue(p.pos().atY(0).distSqr(other.pos().atY(0)) >= 100 * 100, "Overlapping clusters");
        }
        helper.assertTrue(chosen.candidates().stream().filter(MountainPeaks.Cluster::mountain)
                        .mapToInt(p -> p.pos().getY() - p.ground()).distinct().count() >= 3,
                "The varied noise fixture should give different summit prominences");
        helper.assertTrue(chosen.equals(peaks(view)), "Peak selection must be deterministic");
        helper.succeed();
    }

    private static MountainPeaks.Selection peaks(TerrainView view) {
        return MountainPeaks.select(view, new BlockPos(X, 0, Z), REACH, 1.4, 5, SEED).orElseThrow();
    }

    public static void phase2(GameTestHelper helper) {
        TerrainView view = terrain(snapshot(helper), REACH);
        MountainPeaks.Selection chosen = peaks(view);
        MountainTopology.Network network = network(view, chosen);
        List<MountainTopology.Edge> main = network.edges().stream().filter(e -> e.grade() == MountainTopology.Grade.MAIN).toList();
        HashSet<MountainTopology.Node> reached = new HashSet<>();
        reached.add(network.hall());
        int previous;
        do {
            previous = reached.size();
            for (MountainTopology.Edge e : main)
                if (reached.contains(e.a()) || reached.contains(e.b())) {
                    reached.add(e.a());
                    reached.add(e.b());
                }
        } while (previous < reached.size());
        helper.assertTrue(reached.containsAll(network.nodes()) && main.size() == reached.size() - 1, "MAIN must be a spanning tree");
        helper.assertTrue(network.edges().size() - main.size() >= 2, "The terrain fixture should offer at least two bypass loops");
        BlockPos gate = network.gate().pos();
        helper.assertTrue(Direction.Plane.HORIZONTAL.stream().anyMatch(side -> network.nodes().stream()
                        .filter(n -> n.type() == MountainTopology.Type.PEAK || n.equals(network.hall()))
                        .allMatch(n -> (n.pos().getX() - gate.getX()) * side.getStepX()
                                + (n.pos().getZ() - gate.getZ()) * side.getStepZ() >= n.radius() + 40)),
                "Gate is inside the cluster of peak terraces");
        helper.assertTrue(network.edges().stream().filter(e -> e.a().equals(network.gate()) || e.b().equals(network.gate())).count() == 1,
                "The entrance cannot be a through junction");
        BlockPos nearest = network.nodes().stream().filter(n -> n.type() == MountainTopology.Type.PEAK || n.equals(network.hall()))
                .min(Comparator.comparingDouble(n -> n.pos().atY(0).distSqr(gate.atY(0)))).orElseThrow().pos();
        long higher = network.nodes().stream().filter(n -> n.type() == MountainTopology.Type.PEAK || n.equals(network.hall()))
                .filter(n -> n.pos().getY() > gate.getY()).count();
        helper.assertTrue(gate.getY() < nearest.getY() && higher * 2 > chosen.peaks().size(),
                "The reference gate should be below its nearest peak and most of the campus peaks");
        helper.assertTrue(view.fluid(gate.getX(), gate.getZ()) <= view.sample(gate.getX(), gate.getZ()), "The reference gate must be dry");
        helper.assertTrue(network.equals(network(view, chosen)), "Topology must be deterministic");
        helper.succeed();
    }

    private static MountainTopology.Network network(TerrainView view, MountainPeaks.Selection chosen) {
        return MountainTopology.build(view, chosen, p -> true).orElseThrow();
    }

    public static void phase3(GameTestHelper helper) {
        TerrainView view = terrain(snapshot(helper), REACH);
        MountainPeaks.Selection chosen = peaks(view);
        MountainTopology.Network network = network(view, chosen);
        MountainFacilities.Plan plan = MountainFacilities.place(view, network, chosen.facilityBudget());
        HashSet<MountainFacilities.Kind> types = new HashSet<>();
        for (MountainFacilities.Facility f : plan.facilities()) {
            BlockPos p = f.node().pos();
            types.add(f.kind());
            boolean district = plan.satellites().stream().anyMatch(satellite -> satellite.facility() == f);
            int distance = p.distManhattan(f.junction().pos());
            helper.assertTrue(distance <= 2 * MountainFacilities.SEARCH_RADIUS && (district || f.host().guide().points().contains(f.junction().pos())),
                    "POI slipped off its Phase 2 spine");
        }
        helper.assertTrue(plan.satellites().stream().anyMatch(s -> {
            BlockPos p = s.feeder().b().pos().atY(0);
            MountainTopology.Edge host = s.facility().host();
            return Math.abs(Math.sqrt(p.distSqr(host.a().pos().atY(0))) - Math.sqrt(p.distSqr(host.b().pos().atY(0)))) < 2;
        }) && types.contains(MountainFacilities.Kind.HERB_GARDEN), "No Voronoi foot road or herb garden");
        helper.assertTrue(types.containsAll(List.of(MountainFacilities.Kind.ARENA, MountainFacilities.Kind.RESIDENCE)) && plan.satellites().size() >= 2, "Expected an arena and housing beyond the roadside bands");
        helper.assertTrue(plan.facilities().stream().anyMatch(MountainFacilities.Facility::hilltop), "A small summit should host a POI");
        helper.assertTrue(types.containsAll(List.of(MountainFacilities.Kind.COURT, MountainFacilities.Kind.GROTTO, MountainFacilities.Kind.LOOKOUT)),
                "The fixture needs courts, grottoes and overlooks: " + types);
        helper.assertTrue(plan.facilities().stream().mapToLong(MountainFacilities.Facility::shapeCost).sum() <= chosen.facilityBudget(), "POI budget overflow");
        helper.assertTrue(new HashSet<>(plan.edges()).containsAll(network.edges()), "Placing facilities cannot move the spine");
        helper.assertTrue(plan.infill().size() >= 8, "Too few infill POIs");
        for (MountainTopology.Node infill : plan.infill())
            for (MountainFacilities.Facility other : plan.facilities()) {
                if (other.node().equals(infill)) continue;
                double distance = Math.hypot(infill.pos().getX() - other.node().pos().getX(), infill.pos().getZ() - other.node().pos().getZ());
                helper.assertTrue(distance >= infill.radius() + other.node().radius() + 3, "Poisson hard-core radius was violated");
            }
        helper.succeed();
    }

    public static void phase4(GameTestHelper helper) {
        TerrainView view = terrain(snapshot(helper), REACH);
        MountainPeaks.Selection chosen = peaks(view);
        MountainFacilities.Plan facilities = MountainFacilities.place(view, network(view, chosen), chosen.facilityBudget());
        int loaded = helper.getLevel().getChunkSource().getLoadedChunksCount();
        MountainRoutes.Plan plan = MountainRoutes.route(view, facilities);
        helper.assertTrue(plan.routes().stream().flatMap(r -> r.path().stream()).noneMatch(p -> p.layer() == MountainRoutes.Layer.TUNNEL),
                "Open-air routing produced a tunnel");
        helper.assertTrue(helper.getLevel().getChunkSource().getLoadedChunksCount() == loaded, "Routing loaded chunks");
        helper.assertTrue(plan.completeSpine(), "A MAIN edge failed: " + plan.unbuilt().stream().map(e -> e.a().id() + "->" + e.b().id()).toList());
        helper.assertTrue(plan.routes().stream().anyMatch(r -> r.edge().grade() == MountainTopology.Grade.BRANCH), "Missing branches");
        helper.assertTrue(plan.crossings().stream().allMatch(c -> c.upper().getY() - c.lower().getY() >= 4 && c.upperLayer() != c.lowerLayer()), "Invalid separation");
        MountainRoutes.Layer bridge = MountainRoutes.Layer.BRIDGE;
        MountainTopology.Grade grade = MountainTopology.Grade.TRAIL;
        List<BlockPos> diagonal = List.of(new BlockPos(0, 0, 0), new BlockPos(1, 0, 0), new BlockPos(1, 0, 1), new BlockPos(2, 0, 1), new BlockPos(2, 0, 2));
        List<BlockPos> shallow = List.of(new BlockPos(0, 0, 0), new BlockPos(1, 0, 0), new BlockPos(2, 0, 0), new BlockPos(2, 0, 1),
                new BlockPos(3, 0, 1), new BlockPos(4, 0, 1), new BlockPos(4, 0, 2));
        List<BlockPos> elbow = List.of(new BlockPos(0, 0, 0), new BlockPos(1, 0, 0), new BlockPos(2, 0, 0), new BlockPos(2, 0, 1), new BlockPos(2, 0, 2));
        helper.assertTrue(MountainRoutes.straightBridges(route(diagonal, grade, bridge).path())
                        && MountainRoutes.straightBridges(route(diagonal.reversed(), grade, bridge).path())
                        && MountainRoutes.straightBridges(route(shallow, grade, bridge).path())
                        && !MountainRoutes.straightBridges(route(elbow, grade, bridge).path()),
                "Bridge alignment should accept a rasterized diagonal, but not a right-angle elbow");
        int connectedFacilities = 0;
        for (MountainRoutes.Route route : plan.routes()) {
            helper.assertTrue(MountainRoutes.straightBridges(route.path()), "A generated bridge changed heading between landings");
            for (int i = 1; i < route.path().size(); i++) {
                MountainRoutes.Point a = route.path().get(i - 1);
                MountainRoutes.Point b = route.path().get(i);
                helper.assertTrue(Math.abs(a.pos().getY() - b.pos().getY()) <= 1 && (Math.abs(a.pos().getX() - b.pos().getX()) + Math.abs(a.pos().getZ() - b.pos().getZ()) == 1)
                        && b.grade() == route.edge().grade(), "Route step failed validation");
            }
            if (route.edge().a().type() == MountainTopology.Type.JUNCTION && route.edge().b().type() == MountainTopology.Type.POI) {
                connectedFacilities++;
                boolean district = facilities.satellites().stream().anyMatch(sat -> sat.facility().node().equals(route.edge().b()));
                helper.assertTrue(route.path().size() - 1 <= (district ? MountainFacilities.DISTRICT_SPUR_LIMIT : MountainFacilities.SEARCH_RADIUS * 2), "POI spur is too long");
            }
        }
        helper.assertTrue(connectedFacilities > 0, "Every POI spur failed");
        EnumSet<MountainFacilities.Kind> connectedKinds = EnumSet.noneOf(MountainFacilities.Kind.class);
        for (MountainFacilities.Satellite satellite : facilities.satellites()) {
            Optional<MountainRoutes.Route> feeder = plan.routes().stream().filter(r -> r.edge().equals(satellite.feeder())).findFirst();
            Optional<MountainRoutes.Route> terminal = plan.routes().stream().filter(r -> r.edge().equals(satellite.terminal())).findFirst();
            boolean shared = facilities.satellites().stream().anyMatch(s -> s != satellite && s.feeder().equals(satellite.feeder())
                    && plan.routes().stream().anyMatch(r -> r.edge().equals(s.terminal())));
            helper.assertTrue(feeder.isPresent() == (terminal.isPresent() || shared), "An incomplete district link was kept");
            Optional<MountainRoutes.Route> arrival = plan.routes().stream().filter(r -> r.edge().b().equals(satellite.facility().node())
                    && r.edge().a().type() != MountainTopology.Type.POI).findFirst();
            if (arrival.isEmpty()) continue;
            List<MountainRoutes.Point> first = feeder.orElseGet(arrival::orElseThrow).path();
            if (feeder.isPresent())
                helper.assertTrue(first.getLast().pos().equals(terminal.orElseThrow().path().getFirst().pos()),
                        "District feeder and terminal don't meet");
            helper.assertTrue(plan.routes().stream().filter(r -> r.edge().grade() == MountainTopology.Grade.MAIN)
                            .flatMap(r -> r.path().stream()).anyMatch(p -> p.pos().equals(first.getFirst().pos()) && p.layer() == MountainRoutes.Layer.GROUND),
                    "District feeder isn't docked at the built spine");
            connectedKinds.add(satellite.facility().kind());
        }
        helper.assertTrue(connectedKinds.containsAll(List.of(MountainFacilities.Kind.ARENA, MountainFacilities.Kind.RESIDENCE)),
                "Expected routed links to both an arena and housing; connected " + connectedKinds);
        long infill = plan.routes().stream().filter(r -> r.edge().a().type() == MountainTopology.Type.JUNCTION
                && facilities.infill().contains(r.edge().b())).count();
        long shortcuts = plan.routes().stream().filter(r -> r.edge().grade() == MountainTopology.Grade.TRAIL
                && r.edge().a().type() == MountainTopology.Type.POI && r.edge().b().type() == MountainTopology.Type.POI).count();
        helper.assertTrue(infill >= 8 && shortcuts >= 2, "Need more traversable infill and cross-links; got " + infill + "/" + shortcuts);
        helper.succeed();
    }

    public static void phase5(GameTestHelper helper) {
        TerrainView view = terrain(snapshot(helper), REACH);
        MountainPeaks.Selection chosen = peaks(view);
        MountainFacilities.Plan facilities = MountainFacilities.place(view, network(view, chosen), chosen.facilityBudget());
        MountainRoutes.Plan network = MountainRoutes.route(view, facilities);
        ServerLevel level = helper.getLevel();
        Registry<SectPeak> peakDefinitions = level.registryAccess().lookupOrThrow(SectResourceKeys.SECT_PEAK);
        MountainEarthworks.Plan plan = MountainEarthworks.prepare(view, chosen, network, level.getStructureManager(), MountainSect.allSchools(peakDefinitions),
                peakDefinitions, SEED, 8, phaseMaterials(helper));
        EnumSet<MountainFacilities.Kind> kinds = EnumSet.noneOf(MountainFacilities.Kind.class);
        MountainEarthworks.Site entry = plan.sites().getFirst();
        helper.assertTrue(entry.node().equals(facilities.topology().gate()), "Missing entrance pad");
        MountainEarthworks.Building gate = entry.building();
        Direction inward = gate.outward();
        for (MountainEarthworks.Site site : plan.sites()) {
            if (site == entry || site.building() == null) continue;
            BoundingBox box = site.building().bounds();
            int x = inward.getStepX() < 0 ? box.maxX() : box.minX();
            int z = inward.getStepZ() < 0 ? box.maxZ() : box.minZ();
            int clearance = (x - gate.door().getX()) * inward.getStepX() + (z - gate.door().getZ()) * inward.getStepZ();
            helper.assertTrue(clearance >= 4, "Building crosses the gate: " + site.building().id() + " " + box);
        }
        for (MountainEarthworks.Site site : plan.sites()) {
            if (site.kind() != null) kinds.add(site.kind());
            MountainEarthworks.Building building = site.building();
            if (building == null) continue;
            BoundingBox b = building.bounds();
            helper.assertTrue(b.isInside(building.door()) && building.door().getY() == building.landing().getY(), "Template entrance is not aligned with approach");
        }
        List<MountainWorks.Run> caps = plan.sites().stream().flatMap(site -> site.runs().stream())
                .filter(run -> run.material() == MountainWorks.Material.COURTYARD_CAP).toList();
        long hillside = plan.sites().stream().filter(s -> s.node().type() == MountainTopology.Type.PEAK
                && s.building() != null && !s.localApproach().isEmpty()
                && s.building().landing().getY() <= s.node().pos().getY() - 4
                && s.building().landing().getY() > view.sample(s.building().landing().getX(), s.building().landing().getZ())).count();
        helper.assertTrue(plan.complete(), "A required pad failed: " + plan.omitted());
        MountainEarthworks.Site hall = plan.sites().stream().filter(site -> site.node().type() == MountainTopology.Type.MAIN_HALL).findFirst().orElseThrow();
        helper.assertTrue(hall.building().id().equals(Sect.id("sect/main_court/great_hall_1")), "Unexpected seeded two-tier main hall");
        helper.assertTrue(plan.sites().stream().anyMatch(site -> site.node().equals(hall.node()) && site.building() != null
                        && site.building().id().equals(Sect.id("sect/main_court/side_hall_1"))
                        && !site.building().bounds().intersects(hall.building().bounds())),
                "The single-tier side hall should have its own plot in the main court");
        LinkedHashMap<MountainTopology.Node, List<MountainEarthworks.Site>> groups = new LinkedHashMap<>();
        for (MountainEarthworks.Site site : plan.sites())
            if (site.building() != null)
                groups.computeIfAbsent(site.node(), ignored -> new ArrayList<>()).add(site);
        for (MountainTopology.Node node : network.facilities().topology().nodes()) {
            if (node.type() != MountainTopology.Type.PEAK && node.type() != MountainTopology.Type.MAIN_HALL) continue;
            List<MountainEarthworks.Site> courts = groups.getOrDefault(node, List.of());
            helper.assertTrue(courts.size() >= (node.type() == MountainTopology.Type.MAIN_HALL ? 3 : 2), "Isolated building on peak " + node);
            if (node.type() == MountainTopology.Type.MAIN_HALL) {
                for (String family : List.of("rear_garden", "ancestral_hall"))
                    helper.assertTrue(courts.stream().anyMatch(site -> site.building().id().getPath().startsWith("sect/main_court/" + family + "_")),
                            "Main summit is missing " + family);
            }
        }
        helper.assertTrue(hillside > 0, "Expected a connected court partway down a mountain");
        HashSet<BlockPos> apron = new HashSet<>();
        ArrayList<BoundingBox> boxes = new ArrayList<>();
        for (MountainEarthworks.Site site : plan.sites()) {
            if (site.building() == null) continue;
            BoundingBox box = site.building().bounds();
            helper.assertTrue(boxes.stream().noneMatch(box::intersects), "Building envelopes overlap at " + box);
            boxes.add(box);
            List<BlockPos> walk = site.localApproach();
            if (!walk.isEmpty()) {
                helper.assertTrue(apron.contains(walk.getFirst()) && walk.getLast().equals(site.building().landing()),
                        "Local trail misses the old apron or new landing: " + site.building().id());
                for (int i = 1; i < walk.size(); i++) {
                    BlockPos a = walk.get(i - 1);
                    BlockPos b = walk.get(i);
                    helper.assertTrue(Math.abs(a.getX() - b.getX()) + Math.abs(a.getZ() - b.getZ()) == 1 && Math.abs(a.getY() - b.getY()) <= 1,
                            "A peak-court trail has an unwalkable step");
                }
            }
            for (MountainWorks.Run run : site.runs())
                if (run.material() == MountainWorks.Material.PAVING)
                    apron.add(new BlockPos(run.x(), run.high(), run.z()));
        }
        BoundingBox boundary = hall.building().bounds();
        HashSet<Long> paving = new HashSet<>();
        for (MountainWorks.Run run : hall.runs()) {
            if (run.material() != MountainWorks.Material.COURTYARD) continue;
            helper.assertTrue(run.low() == hall.building().door().getY(), "Summit courtyard is not flat");
            paving.add(ChunkPos.pack(run.x(), run.z()));
        }
        for (int x : new int[]{boundary.minX() - 3, boundary.maxX() + 3})
            for (int z : new int[]{boundary.minZ() - 3, boundary.maxZ() + 3})
                helper.assertTrue(paving.contains(ChunkPos.pack(x, z)), "Main hall platform lost a rectangular corner at " + x + "," + z
                        + "; column runs=" + hall.runs().stream().filter(r -> r.x() == x && r.z() == z).toList()
                        + "; route points=" + network.routes().stream().flatMap(r -> r.path().stream())
                        .filter(p -> p.pos().getX() == x && p.pos().getZ() == z)
                        .map(p -> p.layer() + "/" + p.grade() + "@" + p.pos().getY()).toList());
        List<MountainWorks.Run> rails = hall.runs().stream().filter(r -> r.material() == MountainWorks.Material.COURTYARD_RAIL).toList();
        Identifier marbleId = Identifier.fromNamespaceAndPath("ultramarine", "white_marble_railing");
        helper.assertTrue(!rails.isEmpty() && rails.stream().allMatch(r ->
                        BuiltInRegistries.BLOCK.getKey(r.state().getBlock()).equals(marbleId)),
                "Main courtyard did not use white marble railings: candidates=" + rails.size()
                        + ", blocks=" + rails.stream().map(r -> BuiltInRegistries.BLOCK.getKey(r.state().getBlock())).distinct().toList()
                        + ", peak work=" + plan.peaksUsed() + "/" + chosen.peakBudget());
        BooleanProperty up = BlockStateProperties.UP;
        helper.assertTrue(rails.stream().anyMatch(r -> r.state().getValue(up)) && rails.stream().anyMatch(r -> !r.state().getValue(up)),
                "The courtyard needs both posts and uninterrupted railing panels");
        StructurePieceSerializationContext ctx = StructurePieceSerializationContext.fromLevel(level);
        MountainWorksPiece terrace = new MountainWorksPiece(hall.runs());
        helper.assertTrue(new MountainWorksPiece(terrace.createTag(ctx)).runs().equals(terrace.runs()),
                "Marble railing post/connection states did not survive serialization");
        for (MountainEarthworks.Site site : plan.sites())
            for (BlockPos pos : site.localApproach())
                helper.assertTrue(plan.sites().stream().noneMatch(t -> t.runs().stream().anyMatch(r ->
                        r.material() == MountainWorks.Material.COURTYARD_RAIL && r.contains(pos.above()))), "Fence blocks a peak path");
        List<BoundingBox> templateBoxes = plan.sites().stream().filter(s -> s.building() != null).map(s -> s.building().bounds()).toList();
        for (MountainEarthworks.Site site : plan.sites())
            for (MountainWorks.Run run : site.runs())
                if (run.material() == MountainWorks.Material.COURTYARD_RAIL) {
                    BlockPos p = new BlockPos(run.x(), run.low(), run.z());
                    helper.assertTrue(templateBoxes.stream().noneMatch(box -> box.isInside(p)
                                    || Direction.Plane.HORIZONTAL.stream().anyMatch(side -> box.isInside(p.relative(side)))),
                            "Terrace railing touches a planned building envelope: " + p);
                }
        helper.assertTrue(kinds.containsAll(List.of(MountainFacilities.Kind.ARENA, MountainFacilities.Kind.RESIDENCE, MountainFacilities.Kind.HERB_GARDEN, MountainFacilities.Kind.GROTTO)),
                "Missing built districts or grotto: " + kinds);
        helper.assertTrue(!plan.retaining().isEmpty(), "Missing retaining faces from real terrain bench cuts");
        helper.assertTrue(!caps.isEmpty(), "The courtyard fixture did not move any supported railing outward");
        for (MountainEarthworks.Site site : plan.sites())
            for (MountainWorks.Run cap : site.runs())
                if (cap.material() == MountainWorks.Material.COURTYARD_CAP) {
                    BlockPos p = new BlockPos(cap.x(), cap.high(), cap.z());
                    helper.assertTrue(plan.retaining().stream().anyMatch(wall -> wall.material() == MountainWorks.Material.RETAINING_JOINT
                                    && wall.contains(p.below()) && wall.high() == p.getY() - 1)
                                    && site.runs().stream().anyMatch(r -> r.material() == MountainWorks.Material.COURTYARD_RAIL && r.contains(p.above()))
                                    && Direction.Plane.HORIZONTAL.stream().anyMatch(side -> site.runs().stream()
                                    .anyMatch(r -> r.material() == MountainWorks.Material.COURTYARD && r.contains(p.relative(side)))),
                            "Shifted railing is not on coping one block outside the paving and directly over the retaining joint: " + p);
                }
        helper.assertTrue(plan.peaksUsed() <= chosen.peakBudget() && plan.facilitiesUsed() <= chosen.facilityBudget()
                && plan.roadsReserved() <= chosen.roadBudget(), "Earthwork exceeded a hard allocation");
        long infill = plan.sites().stream().filter(site -> facilities.infill().contains(site.node())).count();
        helper.assertTrue(infill >= 6, "Too few infill templates survived the hard budget: " + infill);
        MountainWorksPiece piece = new MountainWorksPiece(plan.sites().getFirst().runs());
        MountainWorksPiece restored = new MountainWorksPiece(piece.createTag(ctx));
        helper.assertTrue(restored.runs().equals(piece.runs()) && restored.getBoundingBox().equals(piece.getBoundingBox()), "Earthwork instructions did not round trip");
        helper.succeed();
    }

    public static void terraceRailings(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos anchor = helper.absolutePos(new BlockPos(2, 4, 2));
        Block marble = BuiltInRegistries.BLOCK.getOptional(
                Identifier.fromNamespaceAndPath("ultramarine", "white_marble_railing")).orElseThrow();
        BooleanProperty east = BlockStateProperties.EAST;
        BooleanProperty west = BlockStateProperties.WEST;
        BooleanProperty south = BlockStateProperties.SOUTH;
        BooleanProperty north = BlockStateProperties.NORTH;
        BooleanProperty up = BlockStateProperties.UP;
        ArrayList<MountainWorks.Run> runs = new ArrayList<>();
        for (int x = 0; x <= 8; x++) {
            BlockPos p = anchor.east(x);
            level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(p.north(), Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(p.south(), Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(p.below(), Blocks.AIR.defaultBlockState(), 2);
            if (x != 5) runs.add(new MountainWorks.Run(p.getX(), p.getZ(), p.getY() - 1, p.getY() - 1,
                    MountainWorks.Material.COURTYARD, Blocks.STONE_BRICKS.defaultBlockState()));
            if (x != 7)
                runs.add(new MountainWorks.Run(p.getX(), p.getZ(), p.getY(), p.getY(), MountainWorks.Material.COURTYARD_RAIL,
                        marble.defaultBlockState().setValue(north, false).setValue(south, x == 0).setValue(west, x > 0 && x < 7)
                                .setValue(east, x < 6).setValue(up, false)));
        }
        BlockPos corner = anchor.south();
        level.setBlock(corner.south(), Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(corner.west(), Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(anchor.west(), Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(corner.below(), Blocks.STONE_BRICKS.defaultBlockState(), 2);
        runs.add(new MountainWorks.Run(corner.getX(), corner.getZ(), corner.getY(), corner.getY(), MountainWorks.Material.COURTYARD_RAIL,
                marble.defaultBlockState().setValue(north, true).setValue(south, false).setValue(west, false).setValue(east, false)));
        StructurePieceSerializationContext context = StructurePieceSerializationContext.fromLevel(level);
        MountainWorksPiece piece = new MountainWorksPiece(new MountainWorksPiece(runs).createTag(context));
        BoundingBox bounds = BoundingBox.fromCorners(anchor.offset(-1, -1, -1), anchor.offset(9, 1, 2));
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        ChunkPos chunk = ChunkPos.containing(anchor);
        piece.postProcess(level, level.structureManager(), generator, level.getRandom(), bounds, chunk, anchor);
        helper.assertTrue(level.getBlockState(anchor).isAir() && level.getBlockState(anchor.below()).is(Blocks.STONE_BRICKS),
                "Groundwork placed railings before the building pass");

        // These walls appear after groundwork, as they do when the templates are placed.
        level.setBlock(anchor.east(3).north(), Blocks.CALCITE.defaultBlockState(), 2);
        level.setBlock(anchor.east(4), Blocks.STONE_BRICK_WALL.defaultBlockState(), 2);
        Structure structure = level.registryAccess().lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("large_district"))).value();
        structure.afterPlace(level, level.structureManager(), generator, level.getRandom(), bounds, chunk, new PiecesContainer(List.of(piece)));
        BlockState cornerRail = level.getBlockState(anchor);
        helper.assertTrue(cornerRail.is(marble) && cornerRail.getValue(up) && cornerRail.getValue(south) && cornerRail.getValue(east),
                "Exposed corner lost its post or connections: " + cornerRail);
        BlockState panel = level.getBlockState(anchor.east());
        helper.assertTrue(panel.is(marble) && !panel.getValue(up) && panel.getValue(west) && panel.getValue(east),
                "Exposed straight rail lost its continuous panel: " + panel);
        BlockState endpoint = level.getBlockState(anchor.east(2));
        helper.assertTrue(endpoint.is(marble) && endpoint.getValue(up) && endpoint.getValue(west) && !endpoint.getValue(east),
                "Rail still connects into a suppressed candidate: " + endpoint);
        helper.assertTrue(level.getBlockState(anchor.east(3)).isAir() && level.getBlockState(anchor.east(3).north()).is(Blocks.CALCITE)
                        && level.getBlockState(anchor.east(4)).is(Blocks.STONE_BRICK_WALL),
                "Post-placement railing obstructed or replaced a wall");
        helper.assertTrue(level.getBlockState(anchor.east(5)).isAir() && level.getBlockState(anchor.east(7)).isAir()
                        && level.getBlockState(anchor.east(6)).is(marble) && level.getBlockState(anchor.east(8)).is(marble),
                "Unsupported edge or open entrance did not remain clear");
        helper.succeed();
    }

    public static void retainingWall(GameTestHelper helper) {
        TerrainView view = terrain(snapshot(helper), 32);
        int x = X, z = Z, low = view.sample(x + 1, z + 6) - 3;
        int footing = view.sample(x + 1, z + 12) - 4;
        MountainWorks.Material floor = MountainWorks.Material.COURTYARD;
        List<MountainWorks.Run> paving = List.of(new MountainWorks.Run(x, z, low, low, floor),
                new MountainWorks.Run(x + 1, z, low + 3, low + 3, floor),
                new MountainWorks.Run(x, z + 6, low, low, floor),
                new MountainWorks.Run(x + 2, z + 6, low + 4, low + 4, floor),
                new MountainWorks.Run(x, z + 12, footing, footing, floor));
        MountainTopology.Node node = new MountainTopology.Node(0, MountainTopology.Type.PEAK, new BlockPos(x, low, z), 8);
        List<MountainEarthworks.Site> sites = List.of(new MountainEarthworks.Site(node, null, null, paving, List.of()));
        HashSet<Long> sealed = new HashSet<>();
        for (MountainWorks.Run run : paving)
            for (Direction dir : Direction.Plane.HORIZONTAL)
                sealed.add(ChunkPos.pack(run.x() + dir.getStepX(), run.z() + dir.getStepZ()));
        for (MountainWorks.Run run : paving) sealed.remove(ChunkPos.pack(run.x(), run.z()));
        for (int dz : new int[]{6, 12}) sealed.remove(ChunkPos.pack(x + 1, z + dz));
        List<MountainWorks.Run> works = MountainRetainingWalls.plan(view, sites, sealed, 12);
        MountainWorks.Material joint = MountainWorks.Material.RETAINING_JOINT;
        MountainWorks.Material facing = MountainWorks.Material.RETAINING_FACING;
        helper.assertTrue(works.contains(new MountainWorks.Run(x + 1, z, low, low + 2, joint)),
                "Direct joint did not tie the lower floor to the underside of the upper shelf");
        helper.assertTrue(works.contains(new MountainWorks.Run(x + 1, z + 6, low, low + 3, joint)),
                "One-block seam was not keyed into the raised shelf");
        helper.assertTrue(works.contains(new MountainWorks.Run(x + 1, z + 12, footing, footing + 4, facing))
                        && works.stream().noneMatch(r -> sealed.contains(ChunkPos.pack(r.x(), r.z()))),
                "Cut face was missing or wall intruded on reserved approaches");
        helper.assertTrue(MountainRetainingWalls.plan(view, sites, sealed, 6).stream().mapToInt(MountainWorks.Run::volume).sum() <= 6,
                "Wall construction exceeded the hard budget");

        ServerLevel level = helper.getLevel();
        BlockPos anchor = helper.absolutePos(new BlockPos(3, 3, 2));
        Map<Integer, Integer> heightFor = Map.of(z, low, z + 6, low, z + 12, footing);
        List<MountainWorks.Run> placed = works.stream().map(r -> {
            int y = heightFor.get(r.z());
            return new MountainWorks.Run(anchor.getX(), anchor.getZ() + r.z() - z, anchor.getY() + r.low() - y,
                    anchor.getY() + r.high() - y, r.material());
        }).toList();
        StructurePieceSerializationContext context = StructurePieceSerializationContext.fromLevel(level);
        MountainWorksPiece piece = new MountainWorksPiece(new MountainWorksPiece(placed).createTag(context));
        BlockPos bank = anchor.south(12);
        level.setBlock(bank, Blocks.DIRT.defaultBlockState(), 2);
        level.setBlock(bank.above(), Blocks.ANDESITE.defaultBlockState(), 2);
        level.setBlock(bank.above(2), Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(bank.above(3), Blocks.OAK_PLANKS.defaultBlockState(), 2);
        level.setBlock(anchor.above(3), Blocks.CHISELED_STONE_BRICKS.defaultBlockState(), 2);
        piece.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), level.getRandom(),
                piece.getBoundingBox(), ChunkPos.containing(anchor), anchor);
        helper.assertTrue(level.getBlockState(anchor).is(Blocks.STONE_BRICKS)
                        && level.getBlockState(anchor.above(2)).is(Blocks.STONE_BRICKS)
                        && level.getBlockState(anchor.above(3)).is(Blocks.CHISELED_STONE_BRICKS)
                        && level.getBlockState(anchor.south(6).above(3)).is(Blocks.STONE_BRICKS),
                "Masonry joint did not meet both levels or changed the cap");
        helper.assertTrue(level.getBlockState(bank).is(Blocks.STONE_BRICKS) && level.getBlockState(bank.above()).is(Blocks.STONE_BRICKS)
                        && level.getBlockState(bank.above(2)).isAir() && level.getBlockState(bank.above(3)).is(Blocks.OAK_PLANKS),
                "Natural cut facing should replace dirt/rock, not air or template blocks");
        helper.succeed();
    }

    private static LargeSectStructure campusStructure(RegistryAccess access) {
        return (LargeSectStructure) access.lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("large"))).value();
    }

    private static MountainRoadMaterials phaseMaterials(GameTestHelper helper) {
        RegistryAccess access = helper.getLevel().registryAccess();
        return campusStructure(access).roadMaterials(access);
    }

    private static void roadShoulder(GameTestHelper helper) {
        ArrayList<MountainWorks.Run> runs = new ArrayList<>();
        for (int x = -5; x <= 5; x++) {
            runs.add(new MountainWorks.Run(x, x + 7, 83, 83, MountainWorks.Material.PATH));
            runs.add(new MountainWorks.Run(x, x + 8, 83, 83, MountainWorks.Material.PAVING));
            for (int z = x + 10; z <= x + 16; z++)
                runs.add(new MountainWorks.Run(x, z, 79, 79, MountainWorks.Material.COURTYARD));
        }
        runs.add(new MountainWorks.Run(1, 10, 84, 84, MountainWorks.Material.DECK));
        SectHeightMap west = new SectHeightMap(new ChunkPos(-1, 0));
        SectHeightMap east = new SectHeightMap(new ChunkPos(0, 0));
        west.include(runs);
        east.include(runs.reversed());
        for (int x = -4; x <= 4; x++) {
            SectHeightMap field = x < 0 ? west : east;
            int z = x + 9;
            int y = field.height(x, z, 80);
            helper.assertTrue(!field.locked(x, z), "Road shoulder should not become a paved column");
            helper.assertTrue(field.height(x, z - 1, 80) == 83 && field.height(x, z + 1, 80) == 79,
                    "Road shoulder moved a locked surface");
            helper.assertTrue(x == 1 ? y <= 80 : y == 82,
                    "Unexpected road shoulder at (" + x + ", " + z + "): " + y);
        }
        SectHeightMap valley = new SectHeightMap(new ChunkPos(0, 0));
        valley.include(List.of(new MountainWorks.Run(8, 8, 92, 92, MountainWorks.Material.PAVING),
                new MountainWorks.Run(8, 10, 89, 89, MountainWorks.Material.COURTYARD)));
        helper.assertTrue(valley.height(8, 9, 70) == 90, "Road shoulder should not lift deep natural ground");
        SectHeightMap crossing = new SectHeightMap(new ChunkPos(0, 0));
        crossing.include(List.of(new MountainWorks.Run(8, 8, 83, 83, MountainWorks.Material.PAVING),
                new MountainWorks.Run(8, 8, 91, 91, MountainWorks.Material.DECK),
                new MountainWorks.Run(8, 10, 79, 79, MountainWorks.Material.COURTYARD)));
        helper.assertTrue(crossing.height(8, 9, 80) < 82, "Layered road should not contribute a road shoulder");

    }

    public static void phase6(GameTestHelper helper) {
        NoiseSnapshot noise = snapshot(helper);
        TerrainView view = terrain(noise, REACH);
        MountainPeaks.Selection chosen = peaks(view);
        MountainFacilities.Plan facilities = MountainFacilities.place(view, network(view, chosen), chosen.facilityBudget());
        MountainRoutes.Plan network = MountainRoutes.route(view, facilities);
        MountainRoadMaterials palette = phaseMaterials(helper);
        Registry<SectPeak> peakDefinitions = helper.getLevel().registryAccess().lookupOrThrow(SectResourceKeys.SECT_PEAK);
        MountainEarthworks.Plan earth = MountainEarthworks.prepare(view, chosen, network, helper.getLevel().getStructureManager(), MountainSect.allSchools(peakDefinitions),
                peakDefinitions, SEED, 8, palette);
        MountainRoadworks.Plan compiled = MountainRoadworks.compile(view, earth, chosen.roadBudget(), palette).orElseThrow();
        MountainWorks.Run lip = new MountainWorks.Run(-1, 0, 102, 102, MountainWorks.Material.PLINTH);
        MountainWorks.Run testDeck = new MountainWorks.Run(3, 0, 92, 92, MountainWorks.Material.DECK);
        SectHeightMap west = new SectHeightMap(new ChunkPos(-1, 0));
        SectHeightMap east = new SectHeightMap(new ChunkPos(0, 0));
        west.include(List.of(lip, testDeck));
        east.include(List.of(testDeck, lip));
        helper.assertTrue(west.height(-1, 0, 70) == 102 && east.height(0, 0, 70) >= 101
                && east.height(10, 0, 70) > 70 && east.height(15, 0, 70) == 70, "Broken district shoulder");
        helper.assertTrue(east.height(3, 0, 70) <= 88, "Filled under a bridge deck");
        east.include(List.of(new MountainWorks.Run(3, 0, 77, 77, MountainWorks.Material.PATH)));
        helper.assertTrue(east.height(3, 0, 70) == 77, "Lost the lower road at a crossing");
        ArrayList<MountainWorks.Run> pad = new ArrayList<>();
        for (int x = -23; x <= -4; x++)
            for (int z = -12; z <= 12; z++)
                pad.add(new MountainWorks.Run(x, z, 102, 102, MountainWorks.Material.COURTYARD));
        SectHeightMap shoulder = new SectHeightMap(new ChunkPos(0, 0));
        SectHeightMap fringe = new SectHeightMap(new ChunkPos(1, 0));
        shoulder.include(pad);
        fringe.include(pad.reversed());
        int previous = 102;
        for (int x = 0; x < 32; x++) {
            int y = (x < 16 ? shoulder : fringe).height(x, 0, 70);
            helper.assertTrue(y <= previous && previous - y <= 3, "Abrupt shoulder at x=" + x + ": " + previous + " -> " + y);
            if (x == 13) helper.assertTrue(y > 70, "Broad pad must extend beyond the near rim");
            previous = y;
        }
        helper.assertTrue(previous == 70, "Shoulder did not return to natural terrain");
        roadShoulder(helper);
        MountainDebugData.phases(DEBUG, SEED, view, chosen, earth, compiled);
        long slabs = compiled.runs().stream().filter(r -> r.state().getBlock() instanceof SlabBlock).count();
        long stairs = compiled.runs().stream().filter(r -> r.state().getBlock() instanceof StairBlock).count();
        long links = compiled.routes().stream().filter(r -> r.edge().grade() == MountainTopology.Grade.TRAIL
                && r.edge().a().type() == MountainTopology.Type.POI && r.edge().b().type() == MountainTopology.Type.POI).count();
        List<MountainRoutes.Crossing> crossings = MountainRoutes.crossings(compiled.routes());
        helper.assertTrue(slabs > stairs, "Expected half steps to replace the majority of stairs");
        long lamps = compiled.runs().stream().filter(r -> r.material() == MountainWorks.Material.LANTERN).count();
        helper.assertTrue(lamps > 0, "Missing roadside lamps");
        HashSet<Long> supports = new HashSet<>();
        for (MountainWorks.Run r : compiled.runs())
            if (r.material() == MountainWorks.Material.LAMP_BASE || r.material() == MountainWorks.Material.RAIL)
                supports.add(BlockPos.asLong(r.x(), r.high() + 1, r.z()));
        for (MountainWorks.Run r : compiled.runs())
            if (r.material() == MountainWorks.Material.LANTERN)
                helper.assertTrue(supports.contains(BlockPos.asLong(r.x(), r.low(), r.z())), "Unsupported road lamp");
        helper.assertTrue(compiled.volume() + earth.roadsReserved() <= chosen.roadBudget(), "Roads exceeded their hard budget");
        helper.assertTrue(links >= 2, "Expected two completed path shortcuts, got " + links);
        MountainRoutes.Port gatePort = earth.network().ports().get(earth.network().facilities().topology().gate());
        BlockPos plaza = gatePort.pos().relative(gatePort.outward(), 4);
        for (int dx = -3; dx <= 3; dx++)
            for (int dz = -3; dz <= 3; dz++) {
                BlockPos p = plaza.offset(dx, 0, dz);
                helper.assertTrue(earth.sites().getFirst().runs().stream().anyMatch(r -> r.material() == MountainWorks.Material.PAVING && r.contains(p))
                                || compiled.runs().stream().anyMatch(r -> r.material() == MountainWorks.Material.PAVING && r.contains(p)),
                        "Gap in gate plaza at " + p);
            }
        helper.assertTrue(compiled.plazas().size() >= 2, "Missing shared junction plaza");
        for (MountainRoutes.Crossing crossing : crossings) {
            int ground = crossing.lower().getY(), deck = crossing.upper().getY();
            switch (crossing.upperLayer()) {
                case BRIDGE -> assertMaterial(helper, compiled.runs(), crossing.upper(), MountainWorks.Material.DECK);
                case TUNNEL -> assertMaterial(helper, compiled.runs(), crossing.upper(), MountainWorks.Material.LINING);
                case GROUND -> {
                    // When two grades share a junction tread, the wider road owns its surface.
                    MountainWorks.Material role = compiled.runs().stream().filter(r -> r.contains(crossing.upper())).findFirst().orElseThrow().material();
                    helper.assertTrue(role == MountainWorks.Material.PAVING || role == MountainWorks.Material.PATH,
                            "Ground crossing lost its tread at " + crossing.upper());
                }
            }
            for (int y = ground + 1; y < Math.min(deck, ground + 4); y++)
                assertMaterial(helper, compiled.runs(), crossing.lower().atY(y), MountainWorks.Material.AIR);
        }
        // Independent section with a bridge over a buried path. Check actual written blocks after round trip.
        int x = X, z = Z, floor = view.sample(x, z) - 8;
        MountainRoutes.Route tunnel = section(x, z, floor, false, MountainTopology.Grade.TRAIL, MountainRoutes.Layer.TUNNEL);
        MountainRoutes.Route bridge = section(x, z, floor + 4, true, MountainTopology.Grade.BRANCH, MountainRoutes.Layer.BRIDGE);
        List<MountainWorks.Run> work = MountainRoadworks.paving(view, List.of(tunnel, bridge), palette, LongSet.of(), Long.MAX_VALUE);
        BlockPos center = new BlockPos(x, floor, z);
        assertMaterial(helper, work, center, MountainWorks.Material.LINING);
        for (int i = 1; i <= 3; i++) assertMaterial(helper, work, center.above(i), MountainWorks.Material.AIR);
        assertMaterial(helper, work, center.above(4), MountainWorks.Material.DECK);
        BlockPos actual = helper.absolutePos(new BlockPos(1, 3, 1));
        List<MountainWorks.Run> local = work.stream().filter(r -> r.x() == x && r.z() == z)
                .map(r -> new MountainWorks.Run(actual.getX(), actual.getZ(), actual.getY() + r.low() - floor,
                        actual.getY() + r.high() - floor, r.material(), r.state())).toList();
        ServerLevel level = helper.getLevel();
        StructurePieceSerializationContext ctx = StructurePieceSerializationContext.fromLevel(level);
        MountainWorksPiece restored = new MountainWorksPiece(new MountainWorksPiece(local).createTag(ctx));
        for (int i = 0; i <= 4; i++)
            level.setBlock(actual.above(i), Blocks.COBBLESTONE.defaultBlockState(), 2);
        restored.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), level.getRandom(),
                restored.getBoundingBox(), ChunkPos.containing(actual), actual);
        helper.assertTrue(level.getBlockState(actual).is(palette.road().value().block()), "Tunnel floor not placed");
        for (int i = 1; i <= 3; i++) helper.assertTrue(level.isEmptyBlock(actual.above(i)), "Tunnel headroom blocked");
        helper.assertTrue(level.getBlockState(actual.above(4)).is(palette.bridge().value().block()), "Bridge deck not placed");
        helper.succeed();
    }

    public static void surfaceFit(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos floor = helper.absolutePos(new BlockPos(2, 17, 2));
        BlockPos cut = floor.east();
        BlockPos protectedBlock = cut.above(4);
        BlockPos shelf = cut.east();
        BlockPos deep = floor.south();
        BlockPos road = deep.east();
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        level.setBlock(floor.below(4), stone, 2);
        for (int i = 1; i <= 3; i++) level.setBlock(floor.below(i), air, 2);
        for (int i = 1; i <= 3; i++) level.setBlock(cut.above(i), stone, 2);
        level.setBlock(cut.above(2), Blocks.SNOW_BLOCK.defaultBlockState(), 2);
        level.setBlock(cut.above(3), Blocks.PACKED_ICE.defaultBlockState(), 2);
        level.setBlock(protectedBlock, Blocks.STONE_BRICKS.defaultBlockState(), 2);
        for (int i = 1; i <= 6; i++) level.setBlock(shelf.below(i), air, 2);
        level.setBlock(shelf.below(3), Blocks.STONE_BRICKS.defaultBlockState(), 2);
        for (int i = 1; i <= 11; i++) level.setBlock(deep.below(i), air, 2);
        level.setBlock(deep.below(12), stone, 2);
        for (int i = 1; i <= 12; i++) level.setBlock(road.below(i), air, 2);
        level.setBlock(road.below(13), Blocks.STONE_BRICKS.defaultBlockState(), 2);
        MountainWorksPiece piece = new MountainWorksPiece(List.of(
                new MountainWorks.Run(floor.getX(), floor.getZ(), floor.getY() - 1, floor.getY() - 1, MountainWorks.Material.FIT_FOUNDATION),
                new MountainWorks.Run(shelf.getX(), shelf.getZ(), shelf.getY() - 6, shelf.getY() - 1, MountainWorks.Material.FIT_FOUNDATION),
                new MountainWorks.Run(deep.getX(), deep.getZ(), deep.getY() - 1, deep.getY() - 1, MountainWorks.Material.FIT_FOUNDATION),
                new MountainWorks.Run(road.getX(), road.getZ(), road.getY() - 1, road.getY() - 1, MountainWorks.Material.ROAD_FOOTING),
                new MountainWorks.Run(cut.getX(), cut.getZ(), cut.getY() + 1, cut.getY() + 1, MountainWorks.Material.FIT_CUT)));
        StructurePieceSerializationContext codec = StructurePieceSerializationContext.fromLevel(level);
        MountainWorksPiece restored = new MountainWorksPiece(piece.createTag(codec));
        BoundingBox box = restored.getBoundingBox();
        for (ChunkPos chunk : ChunkPos.rangeClosed(ChunkPos.containing(new BlockPos(box.minX(), box.minY(), box.minZ())),
                ChunkPos.containing(new BlockPos(box.maxX(), box.maxY(), box.maxZ()))).toList()) {
            BoundingBox local = new BoundingBox(chunk.getMinBlockX(), box.minY(), chunk.getMinBlockZ(),
                    chunk.getMaxBlockX(), box.maxY(), chunk.getMaxBlockZ());
            restored.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), level.getRandom(), local, chunk, floor);
        }
        for (int i = 1; i <= 4; i++)
            helper.assertTrue(level.getBlockState(floor.below(i)).is(Blocks.STONE), "Missing fitted footing");
        for (int i = 1; i <= 3; i++)
            helper.assertTrue(level.isEmptyBlock(cut.above(i)), "Terrain blocks the fitted clearance");
        helper.assertTrue(level.getBlockState(protectedBlock).is(Blocks.STONE_BRICKS), "Optional terrain fitting cut masonry");
        for (int i = 1; i <= 2; i++)
            helper.assertTrue(level.getBlockState(shelf.below(i)).is(Blocks.STONE), "Fitted footing did not reach the actual support");
        helper.assertTrue(level.getBlockState(shelf.below(3)).is(Blocks.STONE_BRICKS) && level.isEmptyBlock(shelf.below(4)),
                "Fitting must stop at the existing support instead of filling below it");
        for (int i = 2; i <= 11; i++)
            helper.assertTrue(level.isEmptyBlock(deep.below(i)), "Fitting went into a deep cave");
        for (int i = 1; i <= 12; i++)
            helper.assertTrue(level.getBlockState(road.below(i)).is(Blocks.STONE), "Ground road left floating above its support");
        helper.assertTrue(level.getBlockState(road.below(13)).is(Blocks.STONE_BRICKS), "Road fitting replaced its own support");
        CompoundTag limited = new MountainWorksPiece(List.of(new MountainWorks.Run(cut.getX(), cut.getZ(), cut.getY() + 1, cut.getY() + 1, MountainWorks.Material.FIT_CUT))).createTag(codec);
        limited.putLong("fit_budget", 1);
        for (int i = 1; i <= 3; i++) level.setBlock(cut.above(i), Blocks.SNOW_BLOCK.defaultBlockState(), 2);
        MountainWorksPiece capped = new MountainWorksPiece(limited);
        capped.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), level.getRandom(), capped.getBoundingBox(), ChunkPos.containing(cut), cut);
        helper.assertTrue(level.isEmptyBlock(cut.above(2)) && level.getBlockState(cut.above(3)).is(Blocks.SNOW_BLOCK), "Extra cutting exceeded saved allowance");
        // Clip the real hall to individual columns so the test does not touch adjacent fixtures.
        Rotation rotation = Rotation.CLOCKWISE_90;
        List<BlockPos> samples = List.of(new BlockPos(17, 2, 24), new BlockPos(10, 2, 16), new BlockPos(9, 2, 16));
        List<Block> expected = List.of(Blocks.PRISMARINE_BRICKS, Blocks.SEA_LANTERN, Blocks.WATER);
        for (int i = 0; i < samples.size(); i++) {
            BlockPos point = floor.above(4).east(i);
            BlockPos origin = point.subtract(samples.get(i).rotate(rotation));
            MountainHall hall = MountainHall.onPlatform(level.getStructureManager(), Sect.id("sect/main_court/great_hall_1"), origin, rotation, null, null);
            MountainHall shell = new MountainHall(level.getStructureManager(), hall.createTag(codec));
            for (int dy = 0; dy <= 2; dy++)
                level.setBlock(point.below(dy), Blocks.PRISMARINE_BRICKS.defaultBlockState(), 2);
            shell.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), level.getRandom(),
                    BoundingBox.fromCorners(point.below(2), point), ChunkPos.containing(point), point);
            helper.assertTrue(level.getBlockState(point).is(expected.get(i)), "Incorrect hall overlay at " + samples.get(i));
            helper.assertTrue(level.getBlockState(point.below()).is(Blocks.PRISMARINE_BRICKS)
                    && level.getBlockState(point.below(2)).is(Blocks.PRISMARINE_BRICKS), "Template overwrote prepared footing");
        }
        helper.succeed();
    }

    public static void roadFinish(GameTestHelper helper) {
        NoiseSnapshot noise = snapshot(helper);
        TerrainView view = terrain(noise, 64);
        MountainRoadMaterials palette = overridePalette(helper);
        MountainTopology.Grade grade = MountainTopology.Grade.TRAIL;
        MountainRoutes.Layer ground = MountainRoutes.Layer.GROUND;
        // Find a dry, nearly level strip in the pure noise survey for the side-by-side road fixture.
        BlockPos slot = null;
        for (int z = Z - 54; z <= Z + 54 && slot == null; z++)
            for (int x = X - 54; x <= X + 54; x++) {
                int floor = view.sample(x, z);
                boolean flat = true;
                for (int dx = -4; dx <= 4; dx++)
                    for (int dz = -2; dz <= 2; dz++) {
                        int natural = view.sample(x + dx, z + dz);
                        flat &= Math.abs(floor - natural) <= 2 && view.fluid(x + dx, z + dz) <= natural;
                    }
                if (flat) {
                    slot = new BlockPos(x, floor, z);
                    break;
                }
            }
        if (slot == null) throw new AssertionError("No dry strip in the gap fixture");
        BlockPos gap = slot;
        List<MountainRoutes.Route> parallel = Stream.of(-2, 1).map(dz -> route(IntStream.rangeClosed(-4, 4)
                .mapToObj(dx -> gap.offset(dx, 0, dz)).toList(), grade, ground)).toList();
        List<MountainWorks.Run> unfilled = MountainRoadworks.paving(view, parallel, palette, LongSet.of(), 0);
        List<MountainWorks.Run> smoothed = MountainRoadworks.paving(view, parallel, palette, LongSet.of(), Long.MAX_VALUE);
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz : new int[]{-2, -1, 1, 2})
                assertMaterial(helper, unfilled, gap.offset(dx, 0, dz), MountainWorks.Material.PATH);
        }
        helper.assertTrue(smoothed.stream().filter(r -> r.material() == MountainWorks.Material.INFILL).count() == 9,
                "The nine-column gap should be filled without widening its outside edges");
        for (int dx = -4; dx <= 4; dx++)
            assertMaterial(helper, smoothed, gap.offset(dx, 0, 0), MountainWorks.Material.INFILL);
        helper.assertTrue(smoothed.stream().noneMatch(r -> r.contains(gap.north(3)) || r.contains(gap.south(3))), "Infill widened the outside edges");
        long baseVolume = unfilled.stream().mapToLong(MountainWorks.Run::volume).sum();
        helper.assertTrue(MountainRoadworks.paving(view, parallel, palette, LongSet.of(), baseVolume).equals(unfilled),
                "Infill was emitted without budget");
        List<MountainWorks.Run> blocked = MountainRoadworks.paving(view, parallel, palette, LongSet.of(ChunkPos.pack(gap.getX(), gap.getZ())), Long.MAX_VALUE);
        helper.assertTrue(blocked.stream().noneMatch(r -> r.contains(gap)), "Infill covered a reserved site");
        MountainRoutes.Route elevated = route(List.of(gap.north().above(4), gap.above(4), gap.south().above(4)), grade, MountainRoutes.Layer.BRIDGE);
        List<MountainWorks.Run> separated = MountainRoadworks.paving(view, List.of(parallel.getFirst(), parallel.getLast(), elevated), palette, LongSet.of(), Long.MAX_VALUE);
        assertMaterial(helper, separated, gap.above(4), MountainWorks.Material.DECK);
        helper.assertTrue(separated.stream().noneMatch(r -> r.material() == MountainWorks.Material.INFILL && r.contains(gap)),
                "Infill extended a ground road beneath a layer transition");
        MountainRoutes.Route mismatched = route(parallel.getLast().path().stream().map(p -> p.pos().above(2)).toList(), grade, ground);
        helper.assertTrue(MountainRoadworks.paving(view, List.of(parallel.getFirst(), mismatched), palette, LongSet.of(), Long.MAX_VALUE)
                .stream().noneMatch(r -> r.material() == MountainWorks.Material.INFILL), "Infill joined mismatched elevations");

        // A two-wide side road one block lower must meet the whole five-wide apron on slabs.
        MountainRoutes.Route main = route(IntStream.rangeClosed(-5, 5).mapToObj(i -> gap.offset(i, 1, 0)).toList(), MountainTopology.Grade.MAIN, ground);
        MountainRoutes.Route spur = route(IntStream.rangeClosed(-6, 0).mapToObj(i -> gap.offset(0, 0, i)).toList(), grade, ground);
        List<MountainWorks.Run> junction = MountainRoadworks.paving(view, List.of(spur, main), palette, LongSet.of(), 0);
        for (int dx : new int[]{-1, 0}) {
            BlockPos lip = gap.offset(dx, 1, -2);
            assertMaterial(helper, junction, lip.north().below(), MountainWorks.Material.PATH);
            assertMaterial(helper, junction, lip, MountainWorks.Material.PAVING);
            helper.assertTrue(junction.stream().anyMatch(r -> r.contains(lip) && r.state().is(Blocks.PRISMARINE_BRICK_SLAB)
                    && r.state().getValue(BlockStateProperties.SLAB_TYPE) == SlabType.BOTTOM), "Missing half step at " + lip);
            helper.assertTrue(junction.stream().anyMatch(r -> r.contains(lip.south()) && r.state().is(Blocks.PRISMARINE_BRICKS)),
                    "Spur cut a trench across the main road");
        }

        // Two nearby T-junctions should have one continuous floor, not two ramps or an overpass.
        MountainRoutes.Route trunk = route(IntStream.rangeClosed(-8, 8).mapToObj(i -> gap.offset(i, 0, 0)).toList(), MountainTopology.Grade.MAIN, ground);
        MountainRoutes.Route left = route(IntStream.rangeClosed(0, 7).mapToObj(i -> gap.offset(-2, 0, -i)).toList(), grade, ground);
        MountainRoutes.Route right = route(IntStream.rangeClosed(0, 7).mapToObj(i -> gap.offset(2, 0, i)).toList(), grade, ground);
        List<MountainRoutes.Route> forks = List.of(trunk, left, right);
        List<MountainWorks.Run> square = MountainRoadworks.paving(view, forks, palette, LongSet.of(), Long.MAX_VALUE);
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -3; dz <= 3; dz++)
                assertMaterial(helper, square, gap.offset(dx, 0, dz), MountainWorks.Material.PAVING);
        BlockPos reserved = gap.north(3);
        List<MountainWorks.Run> clipped = MountainRoadworks.paving(view, forks, palette, LongSet.of(ChunkPos.pack(reserved.getX(), reserved.getZ())), Long.MAX_VALUE);
        helper.assertTrue(clipped.stream().noneMatch(r -> r.contains(reserved)), "Plaza encroached on a protected column");
        List<MountainWorks.Run> base = MountainRoadworks.paving(view, forks, palette, LongSet.of(), 0);
        helper.assertTrue(MountainRoadworks.paving(view, forks, palette, LongSet.of(), base.stream().mapToLong(MountainWorks.Run::volume).sum()).equals(base),
                "Plaza exceeded the paving budget");

        // An isolated rise gets a half slab; only the middle of a two-block climb needs stairs.
        int[] heights = {0, 0, 1, 1, 1, 2, 3, 3};
        List<BlockPos> points = IntStream.range(0, heights.length).mapToObj(i -> gap.offset(i, heights[i], 10)).toList();
        MountainRoutes.Route ramp = route(points, grade, ground);
        int deckY = Math.max(gap.getY(), view.sample(gap.getX() + 3, gap.getZ() + 15)) + 5;
        MountainRoutes.Route span = section(gap.getX() + 3, gap.getZ() + 15, deckY, true, MountainTopology.Grade.BRANCH, MountainRoutes.Layer.BRIDGE);
        List<MountainWorks.Run> works = MountainRoadworks.paving(view, List.of(ramp, span), palette, LongSet.of(), Long.MAX_VALUE);
        helper.assertTrue(works.stream().filter(r -> r.state().getBlock() instanceof StairBlock).count() == 2,
                "A stair was used where a slab could have met both ends");
        ServerLevel level = helper.getLevel();
        StructurePieceSerializationContext context = StructurePieceSerializationContext.fromLevel(level);
        BlockPos anchor = helper.absolutePos(new BlockPos(1, 2, 3));
        List<MountainWorks.Run> translated = works.stream().map(r -> new MountainWorks.Run(anchor.getX() + r.x() - gap.getX(),
                anchor.getZ() + r.z() - gap.getZ() - 10, anchor.getY() + r.low() - gap.getY(),
                anchor.getY() + r.high() - gap.getY(), r.material(), r.state())).toList();
        MountainWorksPiece piece = new MountainWorksPiece(translated);
        CompoundTag saved = piece.createTag(context);
        MountainWorksPiece restored = new MountainWorksPiece(saved);
        helper.assertTrue(restored.runs().equals(translated), "Custom materials or slab/stair properties lost in NBT");
        restored.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), level.getRandom(),
                restored.getBoundingBox(), ChunkPos.containing(anchor), anchor);
        helper.assertTrue(level.getBlockState(anchor).is(Blocks.PRISMARINE_BRICKS), "Custom path paving not placed");
        BlockState slab = level.getBlockState(anchor.offset(2, 1, 0));
        helper.assertTrue(slab.is(Blocks.PRISMARINE_BRICK_SLAB) && slab.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.BOTTOM,
                "First ascent is not a half step of the tagged material");
        BlockState stair = level.getBlockState(anchor.offset(5, 2, 0));
        helper.assertTrue(stair.is(Blocks.PRISMARINE_BRICK_STAIRS) && stair.getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.EAST,
                "Fallback stair is not aligned with the ascent");
        BlockPos deck = anchor.offset(3, deckY - gap.getY(), 5);
        BlockState actualDeck = level.getBlockState(deck);
        BlockState actualRail = level.getBlockState(deck.north().above());
        BlockState actualPier = level.getBlockState(deck.below());
        helper.assertTrue(actualDeck.is(Blocks.ACACIA_PLANKS) && actualRail.is(Blocks.ACACIA_FENCE) && actualPier.is(Blocks.ACACIA_LOG),
                "Unexpected bridge deck/rail/pier: " + actualDeck + "/" + actualRail + "/" + actualPier);
        helper.assertTrue(actualRail.getValue(BlockStateProperties.EAST) && actualRail.getValue(BlockStateProperties.WEST)
                        && !actualRail.getValue(BlockStateProperties.NORTH) && !actualRail.getValue(BlockStateProperties.SOUTH),
                "The bridge fence did not connect along the span after NBT round trip");
        double previous = Double.NaN;
        for (int i = 0; i < heights.length; i++) {
            BlockPos pos = anchor.offset(i, heights[i], 0);
            VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
            double west = heights[i] + treadHeight(shape, .25), east = heights[i] + treadHeight(shape, .75);
            helper.assertTrue((i == 0 || Math.abs(west - previous) <= .5) && Math.abs(west - east) <= .5,
                    "A tread edge is not walkable in both directions at index " + i);
            for (int dy = 1; dy <= 3; dy++)
                helper.assertTrue(level.isEmptyBlock(pos.above(dy)), "Road headroom blocked");
            previous = east;
        }
        // A manually encoded v1 ordinal must not be re-themed when loaded by the new piece reader.
        saved.putInt("works_version", 1);
        saved.remove("palette");
        saved.putIntArray("columns", new int[]{anchor.getX(), anchor.getZ(), anchor.getY(), anchor.getY(), 12});
        BlockState legacy = new MountainWorksPiece(saved).runs().getFirst().state();
        helper.assertTrue(legacy.is(Blocks.STONE_BRICK_STAIRS) && legacy.getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.EAST,
                "Legacy stair ordinal did not decode to its original block state");
        helper.succeed();
    }

    private static MountainRoadMaterials overridePalette(GameTestHelper helper) {
        RegistryAccess loaded = helper.getLevel().registryAccess();
        Codec<LargeSectStructure> codec = LargeSectStructure.CODEC.codec();
        RegistryOps<JsonElement> baseOps = loaded.createSerializationContext(JsonOps.INSTANCE);
        LargeSectStructure primary = campusStructure(loaded);
        JsonObject definition = codec.encodeStart(baseOps, primary).getOrThrow().getAsJsonObject();
        helper.assertTrue(JsonParser.parseString("""
                {"road":"sect:weathered_stone","bridge":"sect:spruce"}
                """).equals(definition.remove("road_materials")), "Built-in palette should encode as registry IDs");
        helper.assertTrue(codec.parse(baseOps, definition).getOrThrow().roadMaterials(loaded).equals(primary.roadMaterials(loaded)),
                "Old structures without road_materials should resolve the default holders");

        MappedRegistry<MaterialSet> registry = new MappedRegistry<>(SectResourceKeys.MATERIAL_SET, Lifecycle.stable());
        MaterialSet road = new MaterialSet(Blocks.PRISMARINE, Blocks.PRISMARINE_BRICKS, Blocks.PRISMARINE_BRICK_SLAB,
                Blocks.PRISMARINE_BRICK_STAIRS, Blocks.DARK_OAK_FENCE, List.of());
        MaterialSet bridge = new MaterialSet(Blocks.ACACIA_LOG, Blocks.ACACIA_PLANKS, Blocks.ACACIA_SLAB,
                Blocks.ACACIA_STAIRS, Blocks.ACACIA_FENCE, List.of());
        Holder.Reference<MaterialSet> r = registry.register(ResourceKey.create(SectResourceKeys.MATERIAL_SET, Identifier.fromNamespaceAndPath("probe", "road")), road, RegistrationInfo.BUILT_IN);
        Holder.Reference<MaterialSet> b = registry.register(ResourceKey.create(SectResourceKeys.MATERIAL_SET, Identifier.fromNamespaceAndPath("probe", "bridge")), bridge, RegistrationInfo.BUILT_IN);
        RegistryAccess.RegistryEntry<MaterialSet> entry = new RegistryAccess.RegistryEntry<>(SectResourceKeys.MATERIAL_SET, registry.freeze());
        RegistryAccess.ImmutableRegistryAccess access = new RegistryAccess.ImmutableRegistryAccess(loaded.registries()
                .map(other -> other.key().equals(SectResourceKeys.MATERIAL_SET) ? entry : other));
        RegistryOps<JsonElement> ops = access.createSerializationContext(JsonOps.INSTANCE);
        JsonObject references = JsonParser.parseString("""
                {"road":"probe:road","bridge":"probe:bridge"}
                """).getAsJsonObject();
        definition.add("road_materials", references);
        LargeSectStructure configured = codec.parse(ops, definition).getOrThrow();
        MountainRoadMaterials materials = configured.roadMaterials(access);
        helper.assertTrue(materials.road() == r && materials.bridge() == b, "Road materials should retain the original registry holders");
        helper.assertTrue(definition.equals(codec.encodeStart(ops, configured).getOrThrow()),
                "The structure should round-trip its material IDs");

        references.addProperty("road", "probe:missing");
        helper.assertTrue(codec.parse(ops, definition).error().isPresent(), "An unknown explicit material ID should fail to decode");
        references.add("road", MaterialSet.CODEC.encodeStart(JsonOps.INSTANCE, road).getOrThrow());
        helper.assertTrue(codec.parse(ops, definition).error().isPresent(), "Inline material sets should not be accepted");
        return materials;
    }

    private static double treadHeight(VoxelShape shape, double x) {
        return shape.toAabbs().stream().filter(box -> box.minX < x && box.maxX > x && box.minZ < .5 && box.maxZ > .5)
                .mapToDouble(box -> box.maxY).max().orElseThrow();
    }

    public static void campusStart(GameTestHelper helper) {
        verifyCampus(helper, SEED, new ChunkPos(7, 21), "enormous", "mountain");
    }

    public static void plainsDistricts(GameTestHelper helper) {
        verifyCampus(helper, 41777L, new ChunkPos(405, -177), "large", "plains");
    }

    public static void campusLargeStart(GameTestHelper helper) {
        verifyCampus(helper, 41777L, new ChunkPos(-365, 392), "large", "mountain");
    }

    private static void verifyCampus(GameTestHelper helper, long seed, ChunkPos root, String id, String mode) {
        String output = id + "-" + mode;
        ServerLevel level = helper.getLevel();
        RegistryAccess access = level.registryAccess();
        CultivationRealmChunkGenerator generator = CultivationRealmGameTests.defaultGenerator(helper);
        NoiseGeneratorSettings settings = generator.generatorSettings().value();
        RandomState random = RandomState.create(settings, access.lookupOrThrow(Registries.NOISE), seed);
        ChunkGeneratorStructureState state = generator.createState(access.lookupOrThrow(Registries.STRUCTURE_SET), random, seed);
        CultivationSettlements settlements = generator.settlements(access, state);
        LevelHeightAccessor height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
        Registry<Structure> structures = access.lookupOrThrow(Registries.STRUCTURE);
        Structure primary = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id(id))).value();
        Structure district = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id(id + "_district"))).value();
        StructurePieceSerializationContext serialization = StructurePieceSerializationContext.fromLevel(level);
        ArrayList<StructureStart> starts = new ArrayList<>();
        int loaded = level.getChunkSource().getLoadedChunksCount();
        int reach = ((LargeSectStructure) primary).campusReach();
        int step = MountainSect.SECTOR_CHUNKS;
        int anchorReach = Math.floorDiv(reach, step * 16) * step;
        // Even an indirect survey of the actual winning root must stop before the campus supplier.
        StructureTemplateManager templates = level.getStructureManager();
        CultivationSettlements survey = generator.forRoadPlanning().settlements(access, state);
        ExecutorService worker = generator.priority().atlasWorker("Atlas campus test");
        try {
            Future<Boolean> deferred = worker.submit(() -> {
                try {
                    survey.sect(primary, root, height, templates);
                    return false;
                } catch (WorldgenPriority.Deferred ignored) {
                    return true;
                }
            });
            helper.assertTrue(deferred.get(15, TimeUnit.SECONDS), "Atlas resolved a mountain construction plan");
        } catch (Exception e) {
            throw new AssertionError(e);
        } finally {
            worker.shutdownNow();
        }
        long began = System.nanoTime();
        List<MountainProfile.Split> splits = MountainProfile.capture(() -> {
            for (int dz = -anchorReach; dz <= anchorReach; dz += step)
                for (int dx = -anchorReach; dx <= anchorReach; dx += step) {
                    ChunkPos chunk = new ChunkPos(root.x() + dx, root.z() + dz);
                    Optional<CultivationSettlements.Choice> choice = settlements.sect(chunk.equals(root) ? primary : district, chunk, height, level.getStructureManager());
                    if (choice.isEmpty()) continue;
                    CultivationSettlements.Choice chosen = choice.orElseThrow();
                    StructureStart start = new StructureStart(chosen.structure(), chunk, 0, chosen.pieces());
                    StructureStart restored = StructureStart.loadStaticStart(serialization, start.createTag(serialization, chunk), seed);
                    helper.assertTrue(restored != null && restored.isValid() && restored.getPieces().getFirst() instanceof MountainWorksPiece,
                            "Expected a persisted construction plan in " + chunk);
                    MountainWorksPiece land = (MountainWorksPiece) restored.getPieces().getFirst();
                    HashSet<Long> floors = new HashSet<>();
                    for (StructurePiece piece : restored.getPieces()) {
                        if (piece instanceof MountainWorksPiece works) for (MountainWorks.Run run : works.runs()) {
                            if (run.material() == MountainWorks.Material.PLINTH)
                                floors.add(BlockPos.asLong(run.x(), run.low(), run.z()));
                        }
                        if (piece instanceof MountainHall hall) {
                            BoundingBox box = hall.getBoundingBox();
                            for (int x = box.minX(); x <= box.maxX(); x++)
                                for (int z = box.minZ(); z <= box.maxZ(); z++)
                                    if (!floors.contains(BlockPos.asLong(x, box.minY() + 2, z)))
                                        helper.fail("Missing pregraded hall floor in " + chunk + " at " + x + "," + (box.minY() + 2) + "," + z + " for " + box);
                        }
                    }
                    helper.assertTrue(land.campusRoot().orElseThrow() == root.pack() && chunk.equals(restored.getChunkPos()), "Saved district lost its root");
                    helper.assertTrue(restored.getPieces().size() == start.getPieces().size(), "Saved district lost pieces");
                    GameTestSupport.checkReferences(helper, chunk, restored.getBoundingBox());
                    starts.add(restored);
                }
        });
        long elapsed = System.nanoTime() - began;
        helper.assertTrue(loaded == level.getChunkSource().getLoadedChunksCount(), "Production mountain planning loaded level chunks");
        Sect.LOGGER.info("Mountain campus {} {}: {} starts surveyed in {} ms, 0 chunks loaded", id, root, starts.size(),
                elapsed / 1_000_000);
        StringBuilder timing = new StringBuilder("root_x,root_z,attempt,phase,part,nanos\n");
        for (MountainProfile.Split part : splits)
            timing.append("%d,%d,%d,%d,%s,%d%n".formatted(part.root().x(), part.root().z(),
                    part.attempt(), part.phase(), part.part(), part.nanos()));
        long measured = splits.stream().mapToLong(MountainProfile.Split::nanos).sum();
        timing.append("%d,%d,-1,-1,survey_overhead,%d%n".formatted(root.x(), root.z(), elapsed - measured));
        for (int i = 0; i <= 6; i++) {
            int phase = i;
            long nanos = splits.stream().filter(p -> p.phase() == phase && p.root().equals(root)).mapToLong(MountainProfile.Split::nanos).sum();
            helper.assertTrue(nanos > 0, "Missing production timing for Phase " + i);
            Sect.LOGGER.info("Mountain {} Phase {}: {} ms (including retries)", id, i, nanos / 1_000_000.0);
        }
        try {
            Files.createDirectories(DEBUG);
            Files.writeString(DEBUG.resolve("campus-" + output + "-timings.csv"), timing);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        helper.assertTrue(starts.stream().anyMatch(start -> start.getChunkPos().equals(root)) && starts.size() >= 2,
                "A primary and at least one district must generate at " + root + "; got " + starts.stream().map(StructureStart::getChunkPos).toList());
        StructureManager manager = new StructureManager(level, new WorldOptions(seed, true, false), null);
        PalettedContainerFactory containers = PalettedContainerFactory.create(access);
        for (StructureStart expected : List.of(starts.stream().filter(s -> s.getChunkPos().equals(root)).findFirst().orElseThrow(),
                starts.stream().filter(s -> !s.getChunkPos().equals(root)).findFirst().orElseThrow())) {
            ProtoChunk chunk = new ProtoChunk(expected.getChunkPos(), UpgradeData.EMPTY, height, containers, null);
            generator.createStructures(access, state, manager, chunk, level.getStructureManager(), SectResourceKeys.CULTIVATION_DIMENSION);
            StructureStart generated = chunk.getStartForStructure(expected.getStructure());
            helper.assertTrue(generated != null && generated.isValid() && generated.getPieces().size() == expected.getPieces().size(),
                    "The real generator did not register the loaded structure plan at " + expected.getChunkPos());
        }
        List<StructurePiece> pieces = starts.stream().flatMap(start -> start.getPieces().stream()).toList();
        var probeManager = new StructureManager(level, new WorldOptions(seed, true, false), null) {
            @Override
            public @NonNull List<StructureStart> startsForStructure(@NonNull ChunkPos pos, @NonNull Predicate<Structure> filter) {
                return List.of();
            }

            @Override
            public void fillStartsForStructure(@NonNull Structure structure, @NonNull LongSet refs,
                                               @NonNull Consumer<StructureStart> visitor) {
                for (StructureStart start : starts)
                    if (start.getStructure() == structure && refs.contains(start.getChunkPos().pack()))
                        visitor.accept(start);
            }
        };
        for (MountainWorks.Material role : List.of(MountainWorks.Material.PLINTH, MountainWorks.Material.PAVING)) {
            MountainWorks.Run run = pieces.stream().filter(MountainWorksPiece.class::isInstance).map(MountainWorksPiece.class::cast)
                    .filter(w -> w.road() == (role == MountainWorks.Material.PAVING)).flatMap(w -> w.runs().stream())
                    .filter(r -> r.material() == role).findFirst().orElseThrow();
            BlockPos point = new BlockPos(run.x(), run.high(), run.z());
            ChunkPos pos = ChunkPos.containing(point);
            ProtoChunk chunk = new ProtoChunk(pos, UpgradeData.EMPTY, height, containers, null);
            helper.assertTrue(SectHeightMap.collect(chunk, probeManager) == null,
                    "An unreferenced candidate altered terrain");
            for (StructureStart start : starts)
                if (start.getBoundingBox().intersects(pos.getMinBlockX(), pos.getMinBlockZ(), pos.getMaxBlockX(), pos.getMaxBlockZ()))
                    chunk.addReferenceForStructure(start.getStructure(), start.getChunkPos().pack());
            generator.fillFromNoise(Blender.empty(), random, probeManager, chunk).join();
            helper.assertTrue(chunk.getBlockState(point).isSolid() && chunk.getBlockState(point.above()).isAir(),
                    "Noise did not meet " + role + " at " + point + ": " + chunk.getBlockState(point) + "/" + chunk.getBlockState(point.above()));
        }
        MountainWorksPiece rootWorks = (MountainWorksPiece) starts.stream().filter(s -> s.getChunkPos().equals(root)).findFirst().orElseThrow().getPieces().getFirst();
        helper.assertTrue(rootWorks.hasCampusGate() && pieces.stream().anyMatch(piece -> piece instanceof MountainHall hall
                && hall.isGate() && hall.getBoundingBox().isInside(rootWorks.getLocatorPosition())), "Root must locate the gate after NBT round-trip");
        long roads = pieces.stream().filter(piece -> piece instanceof MountainWorksPiece works && works.road()).count();
        List<String> labels = pieces.stream().filter(MountainHall.class::isInstance).map(MountainHall.class::cast)
                .filter(MountainHall::hasPeakName).map(h -> h.createTag(serialization).getStringOr("peak_name", "")).toList();
        boolean plains = mode.equals("plains");
        // This plains start reaches three highland groups as well as two lowland groups.
        long peaks = labels.stream().filter(label -> label.endsWith("峰")).count();
        long departments = labels.stream().filter(label -> label.endsWith("部")).count();
        helper.assertTrue(plains ? peaks == 3 && departments == 2 && labels.size() == 5
                        : !labels.isEmpty() && peaks == labels.size(), "Unexpected " + mode + " labels: " + labels);
        if (plains) {
            HashMap<Long, Integer> levels = new HashMap<>();
            for (StructurePiece piece : pieces)
                if (piece instanceof MountainWorksPiece works && works.road()) {
                    for (MountainWorks.Run run : works.runs()) {
                        if (run.material() != MountainWorks.Material.PATH && run.material() != MountainWorks.Material.PAVING
                                && run.material() != MountainWorks.Material.DECK && run.material() != MountainWorks.Material.INFILL)
                            continue;
                        Integer y = levels.putIfAbsent(ChunkPos.pack(run.x(), run.z()), run.high());
                        helper.assertTrue(y == null || y == run.high(), "Stacked road at " + run.x() + "," + run.z());
                    }
                }
            helper.assertTrue(!levels.isEmpty(), "No paved road in plains campus");
        }
        Sect.LOGGER.info("Campus labels {} {}: {}", id, root, labels);
        long buildings = pieces.stream().filter(MountainHall.class::isInstance).count();
        helper.assertTrue(roads >= 2 && buildings >= 3 && pieces.stream().anyMatch(p -> p instanceof MountainHall h && h.isGate()),
                "The production plan is missing roads or buildings: " + roads + "/" + buildings);
        BoundingBox bounds = BoundingBox.encapsulatingBoxes(starts.stream().map(StructureStart::getBoundingBox).toList()).orElseThrow();
        List<MountainWorksPiece> plants = pieces.stream().filter(MountainWorksPiece.class::isInstance).map(MountainWorksPiece.class::cast)
                .filter(p -> !p.runs().isEmpty() && p.runs().getFirst().material() == MountainWorks.Material.LANDSCAPE).toList();
        HashSet<Long> occupied = new HashSet<>();
        for (StructurePiece piece : pieces) {
            if (piece instanceof MountainWorksPiece w && !plants.contains(w)) for (MountainWorks.Run run : w.runs())
                occupied.add(ChunkPos.pack(run.x(), run.z()));
            if (piece instanceof MountainHall h) {
                BoundingBox box = h.getBoundingBox();
                for (int x = box.minX(); x <= box.maxX(); x++)
                    for (int z = box.minZ(); z <= box.maxZ(); z++) occupied.add(ChunkPos.pack(x, z));
            }
        }
        int spruce = 0, oak = 0, bamboo = 0;
        for (MountainWorksPiece plant : plants) {
            helper.assertTrue(plant.runs().stream().noneMatch(r -> occupied.contains(ChunkPos.pack(r.x(), r.z()))), "Planting overlaps construction");
            BlockState stem = plant.runs().getFirst().state();
            if (stem.is(Blocks.SPRUCE_LOG)) spruce++;
            if (stem.is(Blocks.OAK_LOG)) oak++;
            if (stem.is(Blocks.BAMBOO)) bamboo++;
        }
        int sets = plants.size() / 10;
        helper.assertTrue(sets > 0 && spruce >= 7 * sets && spruce <= 7 * (sets + 1)
                && oak >= 2 * sets && oak <= 2 * (sets + 1) && bamboo >= sets && bamboo <= sets + 1
                && spruce + oak + bamboo == plants.size(), "Planting plan did not preserve 7:2:1: " + List.of(spruce, oak, bamboo));
        String roster = pieces.stream().filter(MountainHall.class::isInstance).map(MountainHall.class::cast)
                .map(h -> h.createTag(serialization).getStringOr("Template", "?") + " " + h.getBoundingBox().getCenter().toShortString()
                        + " " + h.getBoundingBox().minY() + " " + h.hasPeakName() + " " + h.createTag(serialization).getStringOr("Rot", "?"))
                .collect(Collectors.joining("\n"));
        MountainDebugData.campus(DEBUG, output, seed, root, bounds, starts, serialization);
        helper.succeed();
    }

    private static MountainRoutes.Route section(int x, int z, int y, boolean eastWest,
                                                MountainTopology.Grade grade, MountainRoutes.Layer layer) {
        return route(IntStream.rangeClosed(-6, 6).mapToObj(i -> new BlockPos(x + (eastWest ? i : 0), y, z + (eastWest ? 0 : i)))
                .toList(), grade, layer);
    }

    private static MountainRoutes.Route route(List<BlockPos> positions, MountainTopology.Grade grade, MountainRoutes.Layer layer) {
        List<MountainRoutes.Point> points = positions.stream().map(pos -> new MountainRoutes.Point(pos, layer, grade)).toList();
        MountainTopology.Node a = new MountainTopology.Node(100, MountainTopology.Type.JUNCTION, points.getFirst().pos(), 0);
        MountainTopology.Node b = new MountainTopology.Node(101, MountainTopology.Type.JUNCTION, points.getLast().pos(), 0);
        return new MountainRoutes.Route(new MountainTopology.Edge(a, b, grade,
                new MountainPeaks.Coarse(List.of(a.pos(), b.pos()), points.size() - 1)), points, points.size() - 1);
    }

    private static void assertMaterial(GameTestHelper helper, List<MountainWorks.Run> runs, BlockPos p, MountainWorks.Material material) {
        MountainWorks.Material actual = runs.stream().filter(r -> r.contains(p)).findFirst().map(MountainWorks.Run::material).orElse(null);
        helper.assertTrue(actual == material || material == MountainWorks.Material.AIR && actual == MountainWorks.Material.FIT_CUT,
                "Expected " + material + " at " + p + ", got " + actual);
    }

}
