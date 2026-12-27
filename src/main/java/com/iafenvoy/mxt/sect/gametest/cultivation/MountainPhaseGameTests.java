package com.iafenvoy.mxt.sect.gametest.cultivation;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.SectMapDrawing;
import com.iafenvoy.mxt.sect.atlas.model.SectMapChart;
import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker;
import com.iafenvoy.mxt.sect.gametest.GameTestSupport;
import com.iafenvoy.mxt.sect.naming.SectNameRules;
import com.iafenvoy.mxt.sect.network.payload.SectMapS2CPayload;
import com.iafenvoy.mxt.sect.registry.SectResourceKeys;
import com.iafenvoy.mxt.sect.registry.tag.SectBlockTags;
import com.iafenvoy.mxt.sect.world.MaterialSet;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.WorldgenPriority;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.data.SectPeak;
import com.iafenvoy.mxt.sect.world.structure.sect.data.SectTemplates;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.*;
import com.iafenvoy.saturn.data.naming.CompiledNamePool;
import com.iafenvoy.saturn.data.naming.NamePool;
import com.iafenvoy.saturn.data.naming.Naming.Name;
import com.iafenvoy.saturn.registry.SaturnResourceKeys;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.longs.Long2IntFunction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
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
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.NonNull;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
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
        Registry<StructureTemplatePool> templatePools = helper.getLevel().registryAccess().lookupOrThrow(Registries.TEMPLATE_POOL);
        Identifier alchemyId = Sect.id("alchemy");
        SectPeak alchemy = peaks.get(SectPeak.key(alchemyId)).orElseThrow().value();
        helper.assertTrue(SectTemplates.resolve(templatePools, alchemy.primaryTemplate()).contains(Sect.id("sect/peaks/alchemy_1"))
                        && SectTemplates.resolve(templatePools, alchemy.auxiliaryTemplate()).contains(Sect.id("sect/cultivation/herb_garden_1")),
                "Peak template paths must come from sect_peak data");
        Map<String, Integer> expectedWeights = Map.ofEntries(
                Map.entry("sword", 5), Map.entry("blade", 5), Map.entry("spear", 5),
                Map.entry("artifact", 3), Map.entry("formation", 3), Map.entry("talisman", 3), Map.entry("alchemy", 3),
                Map.entry("scripture", 1), Map.entry("body", 1), Map.entry("music", 1));
        helper.assertTrue(MountainSect.allSchools(peaks).size() == expectedWeights.size(), "Unexpected peak registry size");
        expectedWeights.forEach((id, weight) -> helper.assertTrue(
                peaks.get(SectPeak.key(Sect.id(id))).map(holder -> holder.value().weight() == weight).orElse(false),
                "Missing peak or incorrect weight for " + id));
        Name special = SectNameRules.standard(Sect.id("torch"), Sect.id("cinnabar_dan"), Sect.id("sect"), "");
        Name prefixOnly = SectNameRules.standard(Sect.id("torch"), Sect.id("cloud"), Sect.id("sect"), "");
        Name rootOnly = SectNameRules.standard(Sect.id("azure_qing"), Sect.id("cinnabar_dan"), Sect.id("sect"), "");
        Name ordinary = SectNameRules.standard(Sect.id("azure_qing"), Sect.id("cloud"), Sect.id("sect"), "");
        helper.assertTrue(alchemy.effectiveWeight(special) > alchemy.effectiveWeight(ordinary),
                "A matched sect name must raise the configured peak weight");
        helper.assertTrue(alchemy.effectiveWeight(prefixOnly) > alchemy.effectiveWeight(ordinary),
                "A matching prefix alone must raise the configured peak weight");
        helper.assertTrue(alchemy.effectiveWeight(rootOnly) > alchemy.effectiveWeight(ordinary),
                "A matching root alone must raise the configured peak weight");

        List<Identifier> drawn = MountainSect.drawSchools(11, MountainSect.allSchools(peaks), peaks,
                special, RandomSource.create(17L));
        helper.assertTrue(drawn.size() == expectedWeights.size() && new HashSet<>(drawn).size() == drawn.size(),
                "Peak draw must be capped to the available unique types");

        Registry<NamePool> vocabulary = helper.getLevel().registryAccess().lookupOrThrow(SaturnResourceKeys.NAME_POOL);
        CompiledNamePool pool = alchemy.mergedNamePool(vocabulary.get(Sect.id("peaks")).orElseThrow().value()).compile(Sect.id("alchemy")).getOrThrow();
        Name prefixFirst = SectNameRules.peak(pool.draw(23L), false);
        Name rootFirst = SectNameRules.peak(pool.draw(23L), true);
        helper.assertTrue(prefixFirst.term("prefix").equals(rootFirst.term("root")) && prefixFirst.term("root").equals(rootFirst.term("prefix")),
                "A campus-wide peak name order must swap the two terms as one unit");
        helper.succeed();
    }

    public static void peakMapMarker(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        StructureTemplateManager templates = level.getStructureManager();
        StructurePieceSerializationContext context = StructurePieceSerializationContext.fromLevel(level);
        Identifier custom = Identifier.fromNamespaceAndPath("probe", "formation");
        MountainHall peak = MountainHall.onPlatform(templates, Sect.id("sect/cultivation/alchemy_1"),
                new BlockPos(32, 80, 0), Rotation.NONE, null, custom);
        CompoundTag peakTag = peak.createTag(context);
        peakTag.putString("peak_name", "Formation Peak");
        MountainHall gate = MountainHall.onPlatform(templates, Sect.id("sect/gates/campus_gate_1"),
                new BlockPos(0, 80, 0), Rotation.NONE, null, null);
        MountainHall arena = MountainHall.onPlatform(templates, Sect.id("sect/training/training_yard_1"),
                new BlockPos(80, 80, 0), Rotation.NONE, null, null);
        SectMapChart yard = SectMapDrawing.draw(level, List.of(arena));
        helper.assertTrue(yard.markers().size() == 1 && yard.markers().getFirst().kind() == SectMapMarker.Kind.ARENA
                        && yard.pixels()[64 * SectMapChart.SIDE + 64] == MapColor.COLOR_ORANGE.getPackedId(MapColor.Brightness.NORMAL),
                "The sparring ring must have its own map color and marker");
        SectMapChart chart = SectMapDrawing.draw(level, List.of(new MountainHall(templates, peakTag), gate));
        List<SectMapMarker> markers = chart.markers();
        helper.assertTrue(markers.size() == 2
                        && markers.stream().anyMatch(m -> m.kind() == SectMapMarker.Kind.PEAK
                        && m.peak().equals(Optional.of(SectPeak.key(custom))) && m.name().equals("Formation Peak"))
                        && markers.stream().anyMatch(m -> m.kind() == SectMapMarker.Kind.GATE && m.peak().isEmpty()),
                "The chart must include a custom peak and an ordinary gate: " + markers);

        byte[] elevations = new byte[SectMapChart.ELEVATION_BYTES];
        ByteBuffer.wrap(elevations).putShort(0, (short) -64).putShort(elevations.length - Short.BYTES, (short) 320);
        byte[] pixels = chart.pixels();
        SectMapChart chartWithElevations = new SectMapChart(chart.dimension(), chart.centerX(), chart.centerZ(),
                chart.unitsPerPixel(), pixels, markers, elevations);
        CompoundTag savedChart = new CompoundTag();
        savedChart.store("chart", SectMapChart.CODEC, chartWithElevations);
        SectMapChart restored = savedChart.read("chart", SectMapChart.CODEC).orElseThrow();
        helper.assertTrue(restored.equals(chartWithElevations) && restored.hashCode() == chartWithElevations.hashCode(),
                "Saving the chart must preserve its markers, pixels, and signed elevations");
        ByteBuf buffer = Unpooled.buffer();
        try {
            SectMapS2CPayload.STREAM_CODEC.encode(buffer, new SectMapS2CPayload(chartWithElevations, Optional.empty()));
            SectMapS2CPayload payload = SectMapS2CPayload.STREAM_CODEC.decode(buffer);
            helper.assertTrue(payload.chart().markers().equals(markers) && Arrays.equals(payload.chart().pixels(), pixels)
                            && Arrays.equals(payload.chart().elevations(), elevations),
                    "Sending the chart must preserve its markers, pixels, and signed elevations");
        } finally {
            buffer.release();
        }

        JsonElement peakWithoutKey = JsonParser.parseString("""
                [{"pos":[32,80,0],"kind":"peak"}]
                """);
        JsonElement gateWithKey = JsonParser.parseString("""
                [{"pos":[0,80,0],"kind":"gate","peak_id":"probe:formation"}]
                """);
        helper.assertTrue(SectMapMarker.LIST_CODEC.parse(JsonOps.INSTANCE, peakWithoutKey).error().isPresent(),
                "A peak marker must declare its peak key");
        helper.assertTrue(SectMapMarker.LIST_CODEC.parse(JsonOps.INSTANCE, gateWithKey).error().isPresent(),
                "An ordinary marker must not declare a peak key");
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
        Registry<StructureTemplatePool> templatePools = level.registryAccess().lookupOrThrow(Registries.TEMPLATE_POOL);
        MountainEarthworks.Plan plan = MountainEarthworks.prepare(view, chosen, network, level.getStructureManager(), templatePools, MountainSect.allSchools(peakDefinitions),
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
            for (Direction side : List.of(Direction.NORTH, Direction.SOUTH))
                for (int depth = 1; depth <= 3; depth++)
                    level.setBlock(p.relative(side).below(depth), Blocks.AIR.defaultBlockState(), 2);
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
        for (Direction side : List.of(Direction.SOUTH, Direction.WEST))
            for (int depth = 1; depth <= 3; depth++)
                level.setBlock(corner.relative(side).below(depth), Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(corner.below(), Blocks.STONE_BRICKS.defaultBlockState(), 2);
        runs.add(new MountainWorks.Run(corner.getX(), corner.getZ(), corner.getY(), corner.getY(), MountainWorks.Material.COURTYARD_RAIL,
                marble.defaultBlockState().setValue(north, true).setValue(south, false).setValue(west, false).setValue(east, false)));
        BlockPos flat = anchor.north(4);
        level.setBlock(flat.below(), Blocks.STONE_BRICKS.defaultBlockState(), 2);
        for (Direction side : Direction.Plane.HORIZONTAL) {
            level.setBlock(flat.relative(side), Blocks.AIR.defaultBlockState(), 2);
            for (int depth = 1; depth <= 3; depth++)
                level.setBlock(flat.relative(side).below(depth), Blocks.STONE_BRICKS.defaultBlockState(), 2);
        }
        runs.add(new MountainWorks.Run(flat.getX(), flat.getZ(), flat.getY(), flat.getY(), MountainWorks.Material.COURTYARD_RAIL,
                marble.defaultBlockState().setValue(north, false).setValue(south, false).setValue(west, false).setValue(east, false)));
        StructurePieceSerializationContext context = StructurePieceSerializationContext.fromLevel(level);
        MountainWorksPiece piece = new MountainWorksPiece(new MountainWorksPiece(runs).createTag(context));
        BoundingBox bounds = BoundingBox.fromCorners(anchor.offset(-1, -4, -6), anchor.offset(9, 1, 2));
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
        helper.assertTrue(level.isEmptyBlock(flat), "A railing was placed along flat ground without a drop");

        BlockPos clippedFlat = anchor.east(5).south(5);
        level.setBlock(clippedFlat, Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(clippedFlat.below(), Blocks.STONE_BRICKS.defaultBlockState(), 2);
        for (Direction side : Direction.Plane.HORIZONTAL) {
            level.setBlock(clippedFlat.relative(side), Blocks.AIR.defaultBlockState(), 2);
            for (int depth = 1; depth <= 3; depth++)
                level.setBlock(clippedFlat.relative(side).below(depth), Blocks.STONE_BRICKS.defaultBlockState(), 2);
        }
        BlockState isolatedRail = marble.defaultBlockState().setValue(north, false).setValue(south, false)
                .setValue(west, false).setValue(east, false).setValue(up, false);
        BoundingBox clippedBounds = BoundingBox.fromCorners(clippedFlat.below(), clippedFlat);
        MountainTerraceRailings.finish(level, clippedBounds, new PiecesContainer(List.of(new MountainWorksPiece(List.of(
                new MountainWorks.Run(clippedFlat.getX(), clippedFlat.getZ(), clippedFlat.getY(), clippedFlat.getY(),
                        MountainWorks.Material.COURTYARD_RAIL, isolatedRail))))));
        helper.assertTrue(level.isEmptyBlock(clippedFlat), "The generation clip edge was mistaken for a cliff");

        BlockPos clippedCliff = clippedFlat.east(5);
        level.setBlock(clippedCliff, Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(clippedCliff.below(), Blocks.STONE_BRICKS.defaultBlockState(), 2);
        for (Direction side : Direction.Plane.HORIZONTAL) {
            level.setBlock(clippedCliff.relative(side), Blocks.AIR.defaultBlockState(), 2);
            for (int depth = 1; depth <= 3; depth++)
                level.setBlock(clippedCliff.relative(side).below(depth), Blocks.STONE_BRICKS.defaultBlockState(), 2);
        }
        for (int depth = 1; depth <= 3; depth++)
            level.setBlock(clippedCliff.north().below(depth), Blocks.AIR.defaultBlockState(), 2);
        BoundingBox cliffBounds = BoundingBox.fromCorners(clippedCliff.below(), clippedCliff);
        MountainTerraceRailings.finish(level, cliffBounds, new PiecesContainer(List.of(new MountainWorksPiece(List.of(
                new MountainWorks.Run(clippedCliff.getX(), clippedCliff.getZ(), clippedCliff.getY(), clippedCliff.getY(),
                        MountainWorks.Material.COURTYARD_RAIL, isolatedRail))))));
        helper.assertTrue(level.getBlockState(clippedCliff).is(marble), "A real cliff at the generation clip edge lost its railing");

        // A one-block shoulder above a deep drop still needs protection.
        level.setBlock(clippedCliff, Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(clippedCliff.north().below(2), Blocks.DIRT.defaultBlockState(), 2);
        for (int depth = 1; depth <= 4; depth++)
            level.setBlock(clippedCliff.north(2).below(depth), Blocks.AIR.defaultBlockState(), 2);
        MountainTerraceRailings.finish(level, cliffBounds, new PiecesContainer(List.of(new MountainWorksPiece(List.of(
                new MountainWorks.Run(clippedCliff.getX(), clippedCliff.getZ(), clippedCliff.getY(), clippedCliff.getY(),
                        MountainWorks.Material.COURTYARD_RAIL, isolatedRail))))));
        helper.assertTrue(level.getBlockState(clippedCliff).is(marble), "A narrow shoulder hid a cliff");

        List<MountainWorks.Run> road = new ArrayList<>();
        for (BlockPos post : List.of(clippedFlat, clippedCliff)) {
            level.setBlock(post, Blocks.SPRUCE_FENCE.defaultBlockState(), 2);
            level.setBlock(post.above(), Blocks.LANTERN.defaultBlockState(), 2);
            road.add(new MountainWorks.Run(post.getX(), post.getZ(), post.getY(), post.getY(),
                    MountainWorks.Material.RAIL, Blocks.SPRUCE_FENCE.defaultBlockState()));
            road.add(new MountainWorks.Run(post.getX(), post.getZ(), post.getY() + 1, post.getY() + 1,
                    MountainWorks.Material.LIGHT, Blocks.LANTERN.defaultBlockState()));
        }
        CompoundTag savedRoad = new MountainWorksPiece(road).createTag(context);
        savedRoad.putBoolean("road", true);
        MountainTerraceRailings.finish(level, BoundingBox.fromCorners(clippedFlat, clippedCliff.above()),
                new PiecesContainer(List.of(new MountainWorksPiece(savedRoad))));
        helper.assertTrue(level.isEmptyBlock(clippedFlat) && level.isEmptyBlock(clippedFlat.above()),
                "Flat road kept an unnecessary fence or floating lantern");
        helper.assertTrue(level.getBlockState(clippedCliff).is(Blocks.SPRUCE_FENCE)
                        && level.getBlockState(clippedCliff.above()).is(Blocks.LANTERN),
                "Cliff lost its fence or lantern");
        level.setBlock(clippedFlat, Blocks.SPRUCE_FENCE.defaultBlockState(), 2);
        level.setBlock(clippedFlat.north().below(), Blocks.WATER.defaultBlockState(), 2);
        MountainTerraceRailings.finish(level, clippedBounds, new PiecesContainer(List.of(new MountainWorksPiece(savedRoad))));
        helper.assertTrue(level.getBlockState(clippedFlat).is(Blocks.SPRUCE_FENCE), "Low water crossing lost its rail");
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
        BlockState badlands = Blocks.ORANGE_TERRACOTTA.defaultBlockState();
        helper.assertTrue(badlands.is(SectBlockTags.NATURAL_TERRAIN)
                        && badlands.is(SectBlockTags.RETAINING_FACING_REPLACEABLE),
                "Badlands terracotta must count as natural, replaceable terrain at retaining faces");
        helper.assertTrue(works.contains(new MountainWorks.Run(x + 1, z, low, low + 2, joint)),
                "Direct joint did not tie the lower floor to the underside of the upper shelf");
        helper.assertTrue(works.contains(new MountainWorks.Run(x + 1, z + 6, low, low + 3, joint)),
                "One-block seam was not keyed into the raised shelf");
        helper.assertTrue(works.contains(new MountainWorks.Run(x + 1, z + 12, footing, footing + 4, facing))
                        && works.stream().noneMatch(r -> sealed.contains(ChunkPos.pack(r.x(), r.z()))),
                "Cut face was missing or wall intruded on reserved approaches");
        helper.assertTrue(MountainRetainingWalls.plan(view, sites, sealed, 6).stream().mapToInt(MountainWorks.Run::volume).sum() <= 6,
                "Wall construction exceeded the hard budget");

        BlockPos seam = null, seamNeighbor = null;
        for (int sx = view.originX() + 8; sx <= view.maxX() - 8 && seam == null; sx += 4)
            for (int sz = view.originZ() + 8; sz <= view.maxZ() - 8 && seam == null; sz += 4)
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    int neighborX = sx + side.getStepX(), neighborZ = sz + side.getStepZ();
                    if (view.sample(neighborX, neighborZ) == view.sample(sx, sz) + 1) {
                        seam = new BlockPos(sx, view.sample(sx, sz), sz);
                        seamNeighbor = new BlockPos(neighborX, seam.getY(), neighborZ);
                        break;
                    }
                }
        if (seam == null) throw new AssertionError("No one-block natural shelf seam in the deterministic terrain view");
        MountainTopology.Node seamNode = new MountainTopology.Node(1, MountainTopology.Type.PEAK, seam, 1);
        MountainEarthworks.Site seamSite = new MountainEarthworks.Site(seamNode, null, null,
                List.of(new MountainWorks.Run(seam.getX(), seam.getZ(), seam.getY(), seam.getY(), floor)), List.of());
        HashSet<Long> seamReserved = new HashSet<>();
        for (Direction side : Direction.Plane.HORIZONTAL)
            if (seam.relative(side).getX() != seamNeighbor.getX() || seam.relative(side).getZ() != seamNeighbor.getZ())
                seamReserved.add(ChunkPos.pack(seam.getX() + side.getStepX(), seam.getZ() + side.getStepZ()));
        List<MountainWorks.Run> seamWorks = MountainRetainingWalls.plan(view, List.of(seamSite), seamReserved, 2);
        helper.assertTrue(seamWorks.contains(new MountainWorks.Run(seamNeighbor.getX(), seamNeighbor.getZ(), seam.getY(), seam.getY() + 1, facing)),
                "One-block uphill shelf seam was left open");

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
            helper.assertTrue(y == 82,
                    "Unexpected road shoulder at (" + x + ", " + z + "): " + y);
        }
        SectHeightMap valley = new SectHeightMap(new ChunkPos(0, 0));
        valley.include(List.of(new MountainWorks.Run(8, 8, 92, 92, MountainWorks.Material.PAVING),
                new MountainWorks.Run(8, 10, 89, 89, MountainWorks.Material.COURTYARD)));
        helper.assertTrue(valley.height(8, 9, 70) == 90, "Road shoulder should not lift deep natural ground");
        List<MountainWorks.Run> raisedShoulder = List.of(
                new MountainWorks.Run(15, 7, 191, 191, MountainWorks.Material.PAVING),
                new MountainWorks.Run(16, 9, 191, 191, MountainWorks.Material.COURTYARD));
        for (int cx = 0; cx <= 1; cx++) {
            SectHeightMap shoulder = new SectHeightMap(new ChunkPos(cx, 0));
            SectHeightMap crossing = new SectHeightMap(new ChunkPos(cx, 0));
            shoulder.include(raisedShoulder);
            crossing.include(raisedShoulder);
            crossing.include(List.of(
                    new MountainWorks.Run(15, 8, 157, 157, MountainWorks.Material.DECK),
                    new MountainWorks.Run(16, 8, 157, 157, MountainWorks.Material.WALKWAY)));
            int x = 15 + cx;
            int expected = shoulder.height(x, 8, 154);
            helper.assertTrue(expected >= 185 && crossing.height(x, 8, 154) == expected,
                    "A low bridge or walkway carved a trench through the raised shoulder at x=" + x);
        }

    }

    public static void stairFlights(GameTestHelper helper) {
        BlockPos start = new BlockPos(12, 95, -3);
        List<BlockPos> fold = List.of(start, start.east(12), start.east(12).south(7), start.south(7).below(12));
        for (MountainTopology.Grade grade : MountainTopology.Grade.values())
            for (List<BlockPos> corners : List.of(fold, fold.reversed())) {
                List<MountainRoutes.Point> path = MountainRoadLayout.flights(corners, grade);
                helper.assertTrue(path != null && path.size() == 32 && path.getFirst().pos().equals(corners.getFirst())
                        && path.getLast().pos().equals(corners.getLast()), "Flight lost an endpoint");
                int direction = Integer.signum(corners.getLast().getY() - corners.getFirst().getY());
                for (int i = 1; i < path.size(); i++) {
                    BlockPos a = path.get(i - 1).pos(), b = path.get(i).pos();
                    int rise = (b.getY() - a.getY()) * direction;
                    helper.assertTrue(rise >= 0 && rise <= 1 && Math.abs(a.getX() - b.getX()) + Math.abs(a.getZ() - b.getZ()) == 1,
                            "Broken or reversed stair flight at " + b);
                    int radius = grade.width / 2;
                    for (int turn : new int[]{12, 19})
                        if (i > turn - radius && i <= turn + radius)
                            helper.assertTrue(rise == 0, "Sloping return at " + b);
                }
            }
        helper.assertTrue(MountainRoadLayout.flights(List.of(start, start.east(6).below(5)), MountainTopology.Grade.MAIN) == null,
                "An impossible flight consumed the landing");
        helper.succeed();
    }

    public static void surfaceSwitchback(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos west = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO));
        ChunkPos east = new ChunkPos(west.x() + 1, west.z());
        int x0 = west.getMinBlockX(), z0 = west.getMinBlockZ(), y0 = level.getMaxY() - 40;
        Map<BlockPos, Integer> original = new HashMap<>();
        for (int z = 0; z < 16; z++)
            for (int x = 0; x < 24; x++) {
                int hill = z <= 4 || z < 10 && x < 8 ? 9 : z >= 10 ? 0 : Math.max(0, 17 - (z - 4) - x);
                int height = y0 + hill;
                BlockPos surface = new BlockPos(x0 + x, height, z0 + z);
                original.put(surface.atY(0), height);
                for (int y = y0 - 2; y <= y0 + 13; y++)
                    level.setBlock(surface.atY(y), (y <= height ? Blocks.ORANGE_TERRACOTTA : Blocks.AIR).defaultBlockState(), 2);
            }
        BlockPos top = new BlockPos(x0 + 2, y0 + 9, z0 + 3);
        BlockPos foot = new BlockPos(x0 + 2, y0, z0 + 12);
        BlockPos last = new BlockPos(x0 + 22, y0, z0 + 12);
        MountainTopology.Grade grade = MountainTopology.Grade.TRAIL;
        MountainSurfaceRoad.Guide slope = new MountainSurfaceRoad.Guide(IntStream.rangeClosed(0, 9)
                .mapToObj(i -> top.south(i).below(i)).toList(), grade, true, true);
        MountainSurfaceRoad.Guide westFlat = new MountainSurfaceRoad.Guide(IntStream.rangeClosed(0, 14)
                .mapToObj(foot::east).toList(), grade, true, false);
        MountainSurfaceRoad.Guide eastFlat = new MountainSurfaceRoad.Guide(IntStream.rangeClosed(0, 7)
                .mapToObj(foot.east(13)::east).toList(), grade, false, true);
        BoundingBox westBox = new BoundingBox(x0, y0 - 2, z0, x0 + 15, y0 + 13, z0 + 15);
        BoundingBox eastBox = new BoundingBox(x0 + 16, y0 - 2, z0, x0 + 31, y0 + 13, z0 + 15);
        MountainRoadMaterials materials = MountainRoadMaterials.defaults(level.registryAccess());
        StructurePieceSerializationContext codec = StructurePieceSerializationContext.fromLevel(level);
        MountainSurfaceRoad westPiece = new MountainSurfaceRoad(new MountainSurfaceRoad(west, westBox, List.of(slope, westFlat), 512, materials).createTag(codec));
        MountainSurfaceRoad eastPiece = new MountainSurfaceRoad(east, eastBox, List.of(eastFlat), 256, materials);
        PiecesContainer pieces = new PiecesContainer(List.of(westPiece, eastPiece));
        MountainSurfaceRoad.finish(level, eastBox, east, pieces);
        MountainSurfaceRoad.finish(level, westBox, west, pieces);

        Set<BlockPos> road = new HashSet<>();
        original.forEach((column, y) -> {
            for (int test = y; test <= y0 + 9; test++) {
                BlockPos pos = column.atY(test);
                BlockState state = level.getBlockState(pos);
                if ((state.is(materials.bridge().value().block()) || state.is(materials.bridge().value().slab())
                        || state.is(materials.road().value().slab()) || state.is(materials.road().value().block())
                        || state.is(Blocks.COBBLESTONE)) && level.isEmptyBlock(pos.above())) road.add(pos);
            }
            for (int by = y0 - 2; by < y; by++)
                helper.assertTrue(level.getBlockState(column.atY(by)).is(Blocks.ORANGE_TERRACOTTA), "Road cut into the hillside");
            helper.assertTrue(!level.isEmptyBlock(column.atY(y)), "Road removed the original hillside surface");
        });
        MountainDebugData.surfaceRoad(DEBUG, "surface-switchback", level.getSeed(), original,
                Stream.of(slope, westFlat, eastFlat).flatMap(guide -> guide.points().stream()).distinct().toList(), road);
        Set<BlockPos> connected = reachableTreads(road, top);
        helper.assertTrue(connected.contains(foot) && connected.contains(last) && connected.stream().anyMatch(p -> p.getX() >= x0 + 8 && p.getY() > y0),
                "The road must bend around the cliff and reach the flat path across the chunk boundary. Paved " + road.size()
                        + ", connected " + connected.size() + ", foot=" + connected.contains(foot) + ", east=" + connected.contains(last));
        helper.succeed();
    }

    public static void surfaceBoardwalk(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos west = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO));
        ChunkPos east = new ChunkPos(west.x() + 1, west.z());
        int x0 = west.getMinBlockX(), z0 = west.getMinBlockZ(), y0 = level.getMaxY() - 40;
        Map<BlockPos, Integer> original = new LinkedHashMap<>();
        for (int z = 0; z < 16; z++)
            for (int x = 0; x < 32; x++)
                original.put(new BlockPos(x0 + x, 0, z0 + z), y0 + (x < 2 ? 8 : x < 16 ? 0 : -6));
        BlockPos start = new BlockPos(x0 + 1, y0 + 8, z0 + 8);
        BlockPos foot = new BlockPos(x0 + 3, y0, z0 + 10);
        BlockPos end = new BlockPos(x0 + 26, y0 - 6, z0 + 10);
        MountainTopology.Grade grade = MountainTopology.Grade.TRAIL;
        MountainSurfaceRoad.Guide descent = new MountainSurfaceRoad.Guide(List.of(start, start.east(), foot), grade, true, true);
        MountainSurfaceRoad.Guide westFlat = new MountainSurfaceRoad.Guide(IntStream.rangeClosed(0, 13)
                .mapToObj(foot::east).toList(), grade, true, false);
        MountainSurfaceRoad.Guide eastDescent = new MountainSurfaceRoad.Guide(IntStream.rangeClosed(0, 11)
                .mapToObj(i -> foot.east(12 + i).below(i == 0 ? 0 : 6)).toList(), grade, false, true);
        BoundingBox westBox = new BoundingBox(x0, y0 - 10, z0, x0 + 15, y0 + 13, z0 + 15);
        BoundingBox eastBox = new BoundingBox(x0 + 16, y0 - 10, z0, x0 + 31, y0 + 13, z0 + 15);
        MountainRoadMaterials materials = MountainRoadMaterials.defaults(level.registryAccess());
        MountainSurfaceRoad westPiece = new MountainSurfaceRoad(west, westBox, List.of(descent, westFlat), 450, materials);
        MountainSurfaceRoad eastPiece = new MountainSurfaceRoad(east, eastBox, List.of(eastDescent), 300, materials);
        PiecesContainer pieces = new PiecesContainer(List.of(westPiece, eastPiece));
        for (boolean eastFirst : List.of(true, false)) {
            original.forEach((column, height) -> {
                for (int y = y0 - 10; y <= y0 + 13; y++)
                    level.setBlock(column.atY(y), (y <= height ? Blocks.ORANGE_TERRACOTTA : Blocks.AIR).defaultBlockState(), 2);
            });
            if (eastFirst) MountainSurfaceRoad.finish(level, eastBox, east, pieces);
            MountainSurfaceRoad.finish(level, westBox, west, pieces);
            if (!eastFirst) MountainSurfaceRoad.finish(level, eastBox, east, pieces);
            Set<BlockPos> roads = new HashSet<>(), suspended = new HashSet<>();
            original.forEach((column, height) -> {
                for (int y = height - 1; y <= y0 + 10; y++) {
                    BlockPos pos = column.atY(y);
                    BlockState state = level.getBlockState(pos);
                    MaterialSet bridge = materials.bridge().value();
                    boolean wood = state.is(bridge.block()) || state.is(bridge.slab()) || state.is(bridge.stairs());
                    if ((wood || state.is(materials.road().value().block()) || state.is(materials.road().value().slab())
                            || state.is(materials.road().value().stairs()) || state.is(Blocks.MOSSY_STONE_BRICKS)
                            || state.is(Blocks.CRACKED_STONE_BRICKS) || state.is(Blocks.COBBLESTONE))
                            && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()) {
                        roads.add(pos);
                        if (wood && y >= height + 3 && level.isEmptyBlock(pos.below()) && level.isEmptyBlock(pos.below(2)))
                            suspended.add(pos);
                    }
                }
            });
            MountainDebugData.surfaceRoad(DEBUG, "surface-boardwalk", level.getSeed(), original,
                    Stream.of(descent, westFlat, eastDescent).flatMap(guide -> guide.points().stream()).distinct().toList(), roads);
            Set<BlockPos> connected = reachableTreads(roads, start);
            helper.assertTrue(connected.contains(foot) && connected.contains(end),
                    "Boardwalk disconnected. eastFirst=" + eastFirst + ", paved=" + roads.size() + ", connected=" + connected.size()
                            + ", start=" + roads.contains(start) + ", foot=" + connected.contains(foot) + ", end=" + connected.contains(end));
            helper.assertTrue(suspended.stream().anyMatch(p -> connected.contains(p) && p.getX() < x0 + 10)
                            && suspended.stream().anyMatch(p -> connected.contains(p) && p.getX() == x0 + 16),
                    "The cliff and the chunk seam both need an open wooden deck");
            helper.assertTrue(suspended.stream().anyMatch(p -> p.getX() < x0 + 12 && connected.contains(p)
                            && connected.contains(p.east()) && connected.contains(p.south()) && connected.contains(p.east().south())),
                    "The outer bend needs a level platform with room to turn");
        }
        helper.succeed();
    }

    public static void surfaceCorner(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos northwest = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO));
        int x = northwest.getMaxBlockX(), z = northwest.getMaxBlockZ(), y = level.getMaxY() - 40;
        BlockPos corner = new BlockPos(x, y, z);
        MountainRoadMaterials materials = MountainRoadMaterials.defaults(level.registryAccess());
        MountainTopology.Grade grade = MountainTopology.Grade.TRAIL;
        BlockPos east = corner.east(), south = corner.south(), start = east.east(5), end = south.south(5);
        List<BlockPos> sockets = List.of(start, corner, end);
        List<MountainSurfaceRoad.Guide> guides = List.of(
                new MountainSurfaceRoad.Guide(IntStream.rangeClosed(0, 6).mapToObj(start::west).toList(), grade, true, false),
                new MountainSurfaceRoad.Guide(List.of(east, corner, south), grade, false, false),
                new MountainSurfaceRoad.Guide(IntStream.rangeClosed(0, 6).mapToObj(corner::south).toList(), grade, false, true));
        List<MountainSurfaceRoad> roads = new ArrayList<>();
        for (int i = 0; i < sockets.size(); i++) {
            ChunkPos chunk = ChunkPos.containing(sockets.get(i));
            BoundingBox bounds = new BoundingBox(chunk.getMinBlockX(), y - 8, chunk.getMinBlockZ(), chunk.getMaxBlockX(), y + 5, chunk.getMaxBlockZ());
            roads.add(new MountainSurfaceRoad(chunk, bounds, List.of(guides.get(i)), 192, materials));
        }
        PiecesContainer pieces = new PiecesContainer(new ArrayList<>(roads));
        for (List<MountainSurfaceRoad> order : List.of(roads, roads.reversed())) {
            for (int dx = -15; dx <= 16; dx++)
                for (int dz = -15; dz <= 16; dz++) {
                    int height = dx <= 0 && dz <= 0 ? y - 4 : y;
                    for (int by = y - 8; by <= y + 5; by++)
                        level.setBlock(corner.offset(dx, by - y, dz), (by <= height ? Blocks.ORANGE_TERRACOTTA : Blocks.AIR).defaultBlockState(), 2);
                }
            for (MountainSurfaceRoad road : order)
                MountainSurfaceRoad.finish(level, road.getBoundingBox(), ChunkPos.containing(road.getBoundingBox().getCenter()), pieces);
            helper.assertTrue(level.getBlockState(corner).is(materials.bridge().value().block())
                            && Stream.of(corner, corner.west(), corner.north(), corner.west().north()).anyMatch(p -> level.isEmptyBlock(p.below(2))),
                    "A one-cell corner guide must pave its suspended tread and leave open space under it: "
                            + level.getBlockState(corner));
            Set<BlockPos> treads = new HashSet<>();
            for (int n = 0; n <= 6; n++)
                for (BlockPos pos : List.of(corner.east(n), corner.south(n)))
                    if (!level.isEmptyBlock(pos) && !level.getBlockState(pos).is(Blocks.ORANGE_TERRACOTTA))
                        treads.add(pos);
            helper.assertTrue(reachableTreads(treads, start).contains(end), "Perpendicular seams must reach the same corner tread");
        }
        helper.succeed();
    }

    public static void valleyBridge(GameTestHelper helper) {
        // A valley across two chunk seams. All grades keep their direct bridge over the dip.
        for (MountainTopology.Grade grade : MountainTopology.Grade.values()) {
            List<MountainRoutes.Point> path = new ArrayList<>();
            for (int x = 0; x <= 40; x++) {
                int y = 100 - Math.min(10, Math.min(x, 40 - x));
                path.add(new MountainRoutes.Point(new BlockPos(x, y + 1, 0), MountainRoutes.Layer.GROUND, grade));
            }
            MountainTopology.Edge edge = new MountainTopology.Edge(null, null, grade, null);
            MountainRoutes.Route route = new MountainRoutes.Route(edge, path, 0);
            Long2IntFunction ground = column -> {
                int x = ChunkPos.unpack(column).x();
                return 100 - Math.max(0, Math.min(10, Math.min(x, 40 - x)));
            };
            LongOpenHashSet empty = new LongOpenHashSet();
            MountainRoutes.Route bridged = MountainValleyBridges.promote(List.of(route), empty, ground).getFirst();
            helper.assertTrue(bridged.path().getFirst().equals(path.getFirst()) && bridged.path().getLast().equals(path.getLast())
                    && MountainRoutes.straightBridges(bridged.path()), "A valley bridge must stay straight and keep both approaches");
            helper.assertTrue(bridged.path().stream().anyMatch(p -> p.pos().getX() == 20 && p.pos().getY() >= 99
                    && p.layer() == MountainRoutes.Layer.BRIDGE), "A " + grade + " route must bridge the valley, not descend and climb back");
            MountainRoutes.Route levelGuide = new MountainRoutes.Route(edge, path.stream().map(p -> new MountainRoutes.Point(
                    p.pos().atY(101), MountainRoutes.Layer.GROUND, grade)).toList(), 0);
            MountainRoutes.Route crossing = MountainValleyBridges.promote(List.of(levelGuide), empty, ground).getFirst();
            helper.assertTrue(crossing.path().get(20).layer() == MountainRoutes.Layer.BRIDGE,
                    "A level " + grade + " guide must still span the valley in the underlying terrain");
            helper.assertTrue(MountainValleyBridges.promote(List.of(levelGuide), empty, _ -> 100).getFirst() == levelGuide,
                    "A level guide over solid ground must remain on the ground");
            empty.add(ChunkPos.pack(20, 0));
            helper.assertTrue(MountainValleyBridges.promote(List.of(route), empty, ground).getFirst() == route,
                    "A bridge must not be compiled across a reserved building footprint");
        }
        diagonalValleyCrossing(helper);
        deepValleyCrossing(helper);
        helper.succeed();
    }

    private static void diagonalValleyCrossing(GameTestHelper helper) {
        MountainTopology.Grade grade = MountainTopology.Grade.MAIN;
        MountainTopology.Edge edge = new MountainTopology.Edge(null, null, grade, null);
        List<MountainRoutes.Point> path = new ArrayList<>();
        for (int i = 0; i <= 120; i++) {
            BlockPos pos = new BlockPos(Math.min(i, 80), 181, Math.max(0, i - 80));
            MountainRoutes.Layer layer = i >= 45 && i <= 55 ? MountainRoutes.Layer.BRIDGE : MountainRoutes.Layer.GROUND;
            path.add(new MountainRoutes.Point(pos, layer, grade));
        }
        MountainRoutes.Route route = new MountainRoutes.Route(edge, path, 0);
        Long2IntFunction terrain = key -> {
            int x = ChunkPos.unpack(key).x();
            return x <= 0 || x >= 80 ? 180 : 84;
        };
        MountainRoutes.Route result = MountainValleyBridges.promote(List.of(route), new LongOpenHashSet(), terrain).getFirst();
        helper.assertTrue(result.path().size() == 121 && result.path().getFirst().equals(path.getFirst())
                        && result.path().getLast().equals(path.getLast()) && MountainRoutes.straightBridges(result.path())
                        && result.path().subList(1, 120).stream().allMatch(p -> p.layer() == MountainRoutes.Layer.BRIDGE)
                        && result.path().get(60).pos().equals(new BlockPos(40, 181, 20)),
                "A deep diagonal crossing must replace the jog and short deck with one bank-to-bank span");
        ArrayList<MountainRoutes.Point> sloping = new ArrayList<>();
        for (int i = 0; i <= 120; i++) {
            MountainRoutes.Point p = path.get(i);
            sloping.add(new MountainRoutes.Point(p.pos().atY(181 - i / 4), p.layer(), grade));
        }
        MountainRoutes.Route bent = new MountainRoutes.Route(edge, sloping, 0);
        List<MountainRoutes.Point> straight = MountainValleyBridges.promote(List.of(bent), new LongOpenHashSet(), key -> {
            int x = ChunkPos.unpack(key).x();
            if (x <= 0) return 180;
            if (x >= 80) return 150;
            return x < 7 ? 179 - x / 2 : 84;
        }).getFirst().path();
        for (int i = 1; i < 120; i++) {
            MountainRoutes.Point p = straight.get(i);
            helper.assertTrue(p.layer() == MountainRoutes.Layer.BRIDGE && Math.abs(p.pos().getX() - 2 * p.pos().getZ()) <= 1
                            && p.pos().getY() == 181 - (i + 1) / 4,
                    "Bridge changed axis or grade between banks at " + p.pos());
        }
    }

    private static void deepValleyCrossing(GameTestHelper helper) {
        helper.assertTrue(deepValleyCrossing(helper, true).equals(deepValleyCrossing(helper, false)),
                "Bridge deck, supports or rails depend on chunk order");
        diagonalSpanRails(helper, 5, 1);
        diagonalSpanRails(helper, 29, 2);
    }

    public static void surfaceDeepGap(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos middle = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO));
        int y = level.getMaxY() - 25;
        BlockPos west = new BlockPos(middle.getMinBlockX(), y, middle.getMinBlockZ() + 4);
        BlockPos east = west.offset(15, 4, 7);
        MountainTopology.Grade grade = MountainTopology.Grade.BRANCH;
        MountainSurfaceRoad.Span span = new MountainSurfaceRoad.Span(west, east);
        List<BlockPos> line = span.points();
        List<BlockPos> through = new ArrayList<>(line);
        through.addFirst(west.west());
        through.addLast(east.east());
        List<MountainSurfaceRoad.Guide> guides = List.of(
                new MountainSurfaceRoad.Guide(List.of(west.west(4), west.west(3), west.west(2), west.west(), west), grade, true, false),
                new MountainSurfaceRoad.Guide(through, grade, false, false),
                new MountainSurfaceRoad.Guide(List.of(east, east.east(), east.east(2), east.east(3), east.east(4)), grade, false, true));
        MountainRoadMaterials materials = MountainRoadMaterials.defaults(level.registryAccess());
        List<MountainSurfaceRoad> roads = new ArrayList<>();
        for (int i = 0; i < guides.size(); i++) {
            ChunkPos chunk = new ChunkPos(middle.x() + i - 1, middle.z());
            BoundingBox bounds = new BoundingBox(chunk.getMinBlockX(), y - 49, chunk.getMinBlockZ(),
                    chunk.getMaxBlockX(), y + 9, chunk.getMaxBlockZ());
            roads.add(new MountainSurfaceRoad(chunk, bounds, List.of(guides.get(i)), 300, materials));
        }
        PiecesContainer pieces = new PiecesContainer(new ArrayList<>(roads));
        for (List<MountainSurfaceRoad> order : List.of(roads, roads.reversed())) {
            for (int dx = -16; dx < 32; dx++)
                for (int dz = -4; dz < 12; dz++) {
                    int floor = dx <= 0 ? y : dx >= 15 ? y + 4 : y - 43;
                    for (int by = y - 44; by <= y + 8; by++)
                        level.setBlock(west.offset(dx, by - y, dz), (by <= floor ? Blocks.ORANGE_TERRACOTTA : Blocks.AIR).defaultBlockState(), 2);
                }
            for (MountainSurfaceRoad road : order)
                MountainSurfaceRoad.finish(level, road.getBoundingBox(), ChunkPos.containing(road.getBoundingBox().getCenter()), pieces);
            int openBelow = 0;
            for (BlockPos tread : line.subList(1, line.size() - 1)) {
                BlockState state = level.getBlockState(tread);
                helper.assertTrue(state.is(materials.bridge().value().block()) || state.is(materials.bridge().value().slab()),
                        "Deep valley is missing its straight bridge tread at " + tread + ": " + state);
                for (int dy = 1; dy <= 3; dy++)
                    helper.assertTrue(level.isEmptyBlock(tread.above(dy)), "Bridge clearance at " + tread);
                if (level.isEmptyBlock(tread.below(3))) openBelow++;
            }
            helper.assertTrue(openBelow > 3 * line.size() / 4, "Only the bridge piers should occupy the valley beneath the deck");
            for (BlockPos bank : List.of(west.west(), west, east, east.east())) {
                helper.assertTrue(level.getBlockState(bank).is(materials.road().value().block())
                        || level.getBlockState(bank).is(materials.bridge().value().block()), "Disconnected seam at " + bank);
                helper.assertTrue(level.isEmptyBlock(bank.above()), "Blocked seam at " + bank);
            }
        }
        helper.succeed();
    }

    public static void surfaceBridgeJunction(GameTestHelper helper) {
        for (boolean obstructed : List.of(false, true))
            helper.assertTrue(bridgeJunction(helper, false, obstructed).equals(bridgeJunction(helper, true, obstructed)),
                    "The bridge junction changed with chunk order");
        helper.succeed();
    }

    private static List<BlockState> bridgeJunction(GameTestHelper helper, boolean reverse, boolean obstructed) {
        ServerLevel level = helper.getLevel();
        ChunkPos west = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO));
        ChunkPos east = new ChunkPos(west.x() + 1, west.z());
        int x = west.getMinBlockX(), z = west.getMinBlockZ(), y = level.getMaxY() - 16;
        for (int dx = 1; dx < 25; dx++)
            for (int dz = 0; dz < 14; dz++)
                for (int dy = -8; dy <= 5; dy++)
                    level.setBlock(new BlockPos(x + dx, y + dy, z + dz),
                            (dy == -8 ? Blocks.ORANGE_TERRACOTTA : Blocks.AIR).defaultBlockState(), 2);

        MountainRoadMaterials materials = MountainRoadMaterials.defaults(level.registryAccess());
        MaterialSet bridge = materials.bridge().value();
        MountainTopology.Grade grade = MountainTopology.Grade.BRANCH;
        BlockPos westBank = new BlockPos(x + 15, y, z + 8), turn = westBank.east();
        MountainSurfaceRoad.Span straight = new MountainSurfaceRoad.Span(westBank.west(11), westBank);
        MountainSurfaceRoad.Span north = new MountainSurfaceRoad.Span(turn, turn.north(6));
        MountainSurfaceRoad.Guide spur = new MountainSurfaceRoad.Guide(IntStream.rangeClosed(0, 5).mapToObj(turn::east).toList(),
                MountainTopology.Grade.TRAIL, true, true);
        BlockPos far = turn.east(5), corner = turn.south(), lower = corner.below(4);
        BlockState stone = materials.road().value().block().defaultBlockState();
        level.setBlock(far, stone, 2);
        level.setBlock(westBank, stone, 2);
        level.setBlock(turn, stone, 2);
        if (obstructed) level.setBlock(corner.above(2), Blocks.ORANGE_TERRACOTTA.defaultBlockState(), 2);
        level.setBlock(lower, stone, 2);
        StructurePieceSerializationContext codec = StructurePieceSerializationContext.fromLevel(level);
        List<MountainWorks.Run> fixedRuns = Stream.of(westBank, turn, lower).map(p -> new MountainWorks.Run(p.getX(), p.getZ(),
                p.getY(), p.getY(), MountainWorks.Material.PAVING, stone)).toList();
        CompoundTag fixedRoad = new MountainWorksPiece(fixedRuns).createTag(codec);
        fixedRoad.putBoolean("road", true);
        List<StructurePiece> pieces = new ArrayList<>();
        pieces.add(new MountainWorksPiece(fixedRoad));
        List<MountainSurfaceRoad> roads = new ArrayList<>();
        for (ChunkPos chunk : List.of(west, east)) {
            List<MountainSurfaceRoad.Guide> guides = new ArrayList<>();
            for (MountainSurfaceRoad.Span span : List.of(straight, north)) {
                MountainSurfaceRoad.Guide slice = span.slices(grade).get(chunk);
                if (slice != null) guides.add(slice);
            }
            if (chunk.equals(east)) guides.add(spur);
            BoundingBox bounds = new BoundingBox(chunk.getMinBlockX(), y - 8, z, chunk.getMaxBlockX(), y + 5, z + 15);
            roads.add(new MountainSurfaceRoad(new MountainSurfaceRoad(chunk, bounds, guides, 256, materials).createTag(codec)));
        }
        pieces.addAll(roads);
        PiecesContainer container = new PiecesContainer(pieces);
        for (MountainSurfaceRoad road : reverse ? roads.reversed() : roads)
            MountainSurfaceRoad.finish(level, road.getBoundingBox(), ChunkPos.containing(road.getBoundingBox().getCenter()), container);

        List<BlockPos> landing = new ArrayList<>(List.of(westBank, westBank.south(), turn, corner.east(), turn.north(), turn.north().east()));
        if (!obstructed) landing.add(corner);
        for (BlockPos p : landing)
            helper.assertTrue(level.getBlockState(p).is(bridge.block())
                            && IntStream.rangeClosed(1, 3).allMatch(dy -> level.isEmptyBlock(p.above(dy))),
                    "Missing flat, open bridge junction tread at " + p + ": " + level.getBlockState(p));
        if (obstructed)
            helper.assertTrue(level.getBlockState(corner.above(2)).is(Blocks.ORANGE_TERRACOTTA) && level.isEmptyBlock(corner),
                    "The bridge apron must leave the obstructing rock intact");
        for (int i = 1; i < 5; i++) {
            BlockPos p = turn.east(i);
            helper.assertTrue(level.getBlockState(p).is(bridge.block()) && level.isEmptyBlock(p.above()),
                    "Side path could not start at the newly paved bridge socket at " + p);
        }
        if (!obstructed)
            for (BlockPos p : List.of(westBank.south(2), turn.south(2)))
                helper.assertTrue(level.getBlockState(p.above()).is(bridge.fence()), "Open cliff edge at the junction: " + p);
        helper.assertTrue(level.getBlockState(lower).equals(stone)
                        && IntStream.rangeClosed(1, 3).allMatch(dy -> level.isEmptyBlock(lower.above(dy))),
                "The bridge junction took clearance from the lower crossing");

        List<BlockState> snapshot = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(westBank.offset(-3, -7, -3), turn.offset(5, 3, 3)))
            snapshot.add(level.getBlockState(p));
        return snapshot;
    }

    private static void diagonalSpanRails(GameTestHelper helper, int dz, int radius) {
        ServerLevel level = helper.getLevel();
        ChunkPos corner = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO));
        int x = corner.getMinBlockX(), z = corner.getMinBlockZ(), y = level.getMaxY() - 24;
        MountainRoadMaterials materials = MountainRoadMaterials.defaults(level.registryAccess());
        MaterialSet bridge = materials.bridge().value();
        MountainSurfaceRoad.Span span = new MountainSurfaceRoad.Span(new BlockPos(x + 1, y, z + 16), new BlockPos(x + 30, y + 4, z + 16 + dz));
        Map<ChunkPos, MountainSurfaceRoad.Guide> slices = span.slices(MountainTopology.Grade.BRANCH);
        helper.assertTrue(span.halfWidth(MountainTopology.Grade.MAIN) == radius + 1,
                "A diagonal main span must widen its dominant-axis raster to preserve five-block clear width");
        helper.assertTrue(slices.containsKey(corner) && span.points().stream().noneMatch(p -> ChunkPos.containing(p).equals(corner)),
                "The north-west chunk should contain the edge but not the center of the bridge");
        helper.assertTrue(slices.values().stream().noneMatch(guide -> guide.points().isEmpty()),
                "Every chunk touched by the deck, rails, or bank landing must receive a non-empty slice");
        Map<ChunkPos, MountainSurfaceRoad.Guide> mainSlices = span.slices(MountainTopology.Grade.MAIN);
        int railOffset = span.halfWidth(MountainTopology.Grade.MAIN) + 1;
        helper.assertTrue(railOffset == radius + 2 && span.points().subList(1, span.points().size() - 1).stream()
                        .allMatch(center -> mainSlices.containsKey(ChunkPos.containing(center.relative(Direction.SOUTH, railOffset)))),
                "Diagonal main span slices must include chunks touched only by the corrected outer rail");
        List<MountainSurfaceRoad> pieces = new ArrayList<>();
        StructurePieceSerializationContext codec = StructurePieceSerializationContext.fromLevel(level);
        slices.forEach((chunk, guide) -> {
            BoundingBox bounds = new BoundingBox(chunk.getMinBlockX(), y - 10, chunk.getMinBlockZ(),
                    chunk.getMaxBlockX(), y + 10, chunk.getMaxBlockZ());
            for (BlockPos p : BlockPos.betweenClosed(bounds.minX(), y - 10, bounds.minZ(), bounds.maxX(), y + 10, bounds.maxZ()))
                level.setBlock(p, (p.getY() == y - 10 ? Blocks.ORANGE_TERRACOTTA : Blocks.AIR).defaultBlockState(), 2);
            pieces.add(new MountainSurfaceRoad(new MountainSurfaceRoad(chunk, bounds, List.of(guide), 384, materials).createTag(codec)));
        });
        PiecesContainer container = new PiecesContainer(new ArrayList<>(pieces));
        for (MountainSurfaceRoad piece : pieces.reversed())
            MountainSurfaceRoad.finish(level, piece.getBoundingBox(), ChunkPos.containing(piece.getBoundingBox().getCenter()), container);
        List<BlockPos> line = span.points();
        for (int i = 1; i + 1 < line.size(); i++) {
            BlockPos center = line.get(i);
            BlockState tread = level.getBlockState(center);
            helper.assertTrue((tread.is(bridge.block()) || tread.is(bridge.slab())) && level.isEmptyBlock(center.above()),
                    "Diagonal span lost its walking lane at " + center);
            for (int sign : new int[]{-1, 1}) {
                BlockPos edge = center.offset(0, 0, sign * radius);
                // A diagonal can visit the same x twice. The outermost tread owns the railing.
                for (BlockPos other : line)
                    if (other.getX() == center.getX() && (other.getZ() - center.getZ()) * sign > 0)
                        edge = other.offset(0, 0, sign * radius);
                BlockState shoulder = level.getBlockState(edge);
                helper.assertTrue((shoulder.is(bridge.block()) || shoulder.is(bridge.slab())) && level.isEmptyBlock(edge.above()),
                        "Diagonal span lost its outer walking lane at " + edge);
                BlockPos rail = edge.offset(0, 1, sign);
                if (edge.getX() == line.getFirst().getX() || edge.getX() == line.getLast().getX()) continue;
                BlockState state = level.getBlockState(rail);
                helper.assertTrue(state.is(bridge.fence()) && level.getBlockState(rail.below()).is(bridge.block()),
                        "Diagonal span lost its rail or footing at " + rail + ": " + state);
                for (Direction side : Direction.Plane.HORIZONTAL)
                    if (level.getBlockState(rail.relative(side)).is(bridge.fence()))
                        helper.assertTrue(state.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side)), "Disconnected rail at " + rail);
            }
        }
    }

    private static List<BlockState> deepValleyCrossing(GameTestHelper helper, boolean reverse) {
        ServerLevel level = helper.getLevel();
        ChunkPos west = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO));
        ChunkPos east = new ChunkPos(west.x() + 1, west.z());
        int x = west.getMinBlockX(), z = west.getMinBlockZ(), y = level.getMaxY() - 12;
        MountainRoadMaterials materials = MountainRoadMaterials.defaults(level.registryAccess());
        MaterialSet bridge = materials.bridge().value();
        for (int dx = 0; dx < 32; dx++)
            for (int dz = 0; dz < 16; dz++) {
                int ground = dx <= 1 ? y : dx >= 30 ? y - 4 : y - 54;
                // A shallow shelf beside the bridge should not make one chunk drop its rail.
                if (dx >= 8 && dx <= 24 && dz == 10) ground = y - 4;
                for (int by = y - 55; by <= y + 5; by++)
                    level.setBlock(new BlockPos(x + dx, by, z + dz), (by <= ground ? Blocks.ORANGE_TERRACOTTA : Blocks.AIR).defaultBlockState(), 2);
            }
        MountainSurfaceRoad.Span span = MountainSurfaceRoad.Span.plan(List.of(new BlockPos(x + 1, y, z + 8), new BlockPos(x + 30, y - 4, z + 8)), _ -> y - 54);
        helper.assertTrue(span != null, "Missing bank-to-bank plan");
        StructurePieceSerializationContext codec = StructurePieceSerializationContext.fromLevel(level);
        BlockPos landing = span.points().get(10), nose = landing.north(3).below(2);
        MountainSurfaceRoad.Guide approach = new MountainSurfaceRoad.Guide(List.of(nose, nose.south().above(), landing.north(), landing),
                MountainTopology.Grade.TRAIL, true, true);
        List<MountainSurfaceRoad> pieces = new ArrayList<>();
        for (ChunkPos chunk : List.of(west, east)) {
            BoundingBox bounds = new BoundingBox(chunk.getMinBlockX(), y - 55, z, chunk.getMaxBlockX(), y + 5, z + 15);
            List<BlockPos> points = span.points().subList(chunk.equals(west) ? 0 : 14, chunk.equals(west) ? 16 : 30);
            MountainSurfaceRoad.Guide guide = new MountainSurfaceRoad.Guide(points, MountainTopology.Grade.BRANCH, chunk.equals(west), chunk.equals(east), span);
            pieces.add(new MountainSurfaceRoad(new MountainSurfaceRoad(chunk, bounds,
                    chunk.equals(west) ? List.of(guide, approach) : List.of(guide), 256, materials).createTag(codec)));
        }
        // The bridge's south shoulder passes the top of a separate stone staircase.
        BlockPos stair = new BlockPos(x + 15, y - 3, z + 9);
        BlockState stairState = Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        level.setBlock(stair, stairState, 2);
        BlockState approachStair = stairState.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
        List<MountainWorks.Run> stairRuns = new ArrayList<>();
        stairRuns.add(new MountainWorks.Run(stair.getX(), stair.getZ(), stair.getY(), stair.getY(), MountainWorks.Material.PATH, stairState));
        for (BlockPos p : List.of(nose, nose.east())) {
            level.setBlock(p, approachStair, 2);
            stairRuns.add(new MountainWorks.Run(p.getX(), p.getZ(), p.getY(), p.getY(), MountainWorks.Material.PATH, approachStair));
        }
        CompoundTag stairs = new MountainWorksPiece(stairRuns).createTag(codec);
        stairs.putBoolean("road", true);
        List<StructurePiece> withStairs = new ArrayList<>(pieces);
        withStairs.add(new MountainWorksPiece(stairs));
        PiecesContainer container = new PiecesContainer(withStairs);
        for (MountainSurfaceRoad piece : reverse ? pieces.reversed() : pieces)
            MountainSurfaceRoad.finish(level, piece.getBoundingBox(), ChunkPos.containing(piece.getBoundingBox().getCenter()), container);
        helper.assertTrue(level.getBlockState(stair).equals(stairState)
                        && IntStream.rangeClosed(1, 3).allMatch(dy -> level.isEmptyBlock(stair.above(dy))),
                "Bridge shoulder or support blocked a fixed stair at " + stair);
        for (BlockPos p : List.of(nose.south().above(), landing.north()))
            for (BlockPos tread : List.of(p, p.east()))
                helper.assertTrue(level.getBlockState(tread).equals(approachStair)
                                && IntStream.rangeClosed(1, 3).allMatch(dy -> level.isEmptyBlock(tread.above(dy))),
                        "Fixed stair must meet the bridge with an open two-block-wide landing at " + tread);
        for (int seamX : new int[]{x + 15, x + 16}) {
            int deckY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, seamX, z + 8) - 1;
            Direction towardSeam = seamX == x + 15 ? Direction.EAST : Direction.WEST;
            for (int offset : new int[]{-2, 2}) {
                BlockPos rail = new BlockPos(seamX, deckY + 1, z + 8 + offset);
                BlockState state = level.getBlockState(rail);
                helper.assertTrue(state.is(bridge.fence())
                                && state.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(towardSeam)),
                        "A shared span rail must continue across the chunk seam at " + rail + ": " + state);
            }
        }
        int previous = 2 * (y + 1);
        int piers = 0;
        for (int i = 1; i <= 30; i++) {
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + i, z + 8) - 1;
            BlockPos pos = new BlockPos(x + i, top, z + 8);
            BlockState state = level.getBlockState(pos);
            int height = 2 * (top + 1) - (state.is(bridge.slab()) || state.is(materials.road().value().slab()) ? 1 : 0);
            helper.assertTrue(Math.abs(previous - height) <= 1 && level.isEmptyBlock(pos.above()) && level.isEmptyBlock(pos.above(2)),
                    "A deep crossing must stay walkable across the chunk boundary at " + pos + ": " + state);
            if (i > 1 && i < 30) {
                helper.assertTrue(state.is(bridge.block()) || state.is(bridge.slab()), "Missing deck at " + pos);
                for (BlockPos edge : List.of(pos.north(2), pos.south(2))) {
                    if (edge.getZ() == z + 6 && (i == 11 || i == 12)) continue; // Stair landing is open.
                    helper.assertTrue(level.getBlockState(edge).is(bridge.block()) && level.getBlockState(edge.above()).is(bridge.fence()),
                            "Missing outer rail or its footing at " + edge);
                }
                if (level.getBlockState(pos.below()).is(bridge.pillar())) {
                    piers++;
                    for (int by = top - 1; by > y - 54; by--)
                        helper.assertTrue(level.getBlockState(pos.atY(by)).is(bridge.pillar()), "Incomplete pier at " + pos.atY(by));
                } else helper.assertTrue(level.isEmptyBlock(pos.below(3)), "Filled embankment at " + pos);
            }
            previous = height;
        }
        helper.assertTrue(piers >= 2 && piers <= 6, "Expected spaced, grounded supports, got " + piers);
        return BlockPos.betweenClosedStream(new BlockPos(x + 1, y - 54, z + 6), new BlockPos(x + 30, y + 2, z + 10))
                .map(level::getBlockState).toList();
    }

    public static void surfaceHalfGrade(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunk = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO));
        int x = chunk.getMinBlockX(), z = chunk.getMinBlockZ(), y = level.getMaxY() - 40;
        BoundingBox bounds = new BoundingBox(x, y - 3, z, x + 15, y + 14, z + 15);
        for (int dx = 0; dx < 16; dx++)
            for (int dz = 0; dz < 16; dz++) {
                int height = y + (dx <= 3 ? 8 : 0);
                for (int by = y - 3; by <= y + 14; by++)
                    level.setBlock(new BlockPos(x + dx, by, z + dz), (by <= height ? Blocks.ORANGE_TERRACOTTA : Blocks.AIR).defaultBlockState(), 2);
            }
        BlockPos upper = new BlockPos(x + 3, y + 8, z + 7), lower = new BlockPos(x + 8, y, z + 7);
        MountainRoadMaterials materials = MountainRoadMaterials.defaults(level.registryAccess());
        MountainSurfaceRoad.Guide guide = new MountainSurfaceRoad.Guide(List.of(upper, upper.east(), lower), MountainTopology.Grade.TRAIL, true, true);
        MountainSurfaceRoad road = new MountainSurfaceRoad(chunk, bounds, List.of(guide), 420, materials);
        MountainSurfaceRoad.finish(level, bounds, chunk, new PiecesContainer(List.of(road)));
        Map<BlockPos, Integer> painted = new HashMap<>(), original = new HashMap<>();
        for (int dx = 0; dx < 16; dx++)
            for (int dz = 0; dz < 16; dz++) {
                original.put(new BlockPos(x + dx, 0, z + dz), y + (dx <= 3 ? 8 : 0));
                for (int by = y - 1; by <= y + 9; by++) {
                    BlockPos pos = new BlockPos(x + dx, by, z + dz);
                    BlockState state = level.getBlockState(pos);
                    if (!state.is(materials.road().value().block()) && !state.is(Blocks.COBBLESTONE)
                            && !state.is(materials.road().value().slab()) && !state.is(materials.bridge().value().block())
                            && !state.is(materials.bridge().value().slab())) continue;
                    if (!level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()) continue;
                    painted.put(pos, by * 2 + (state.hasProperty(BlockStateProperties.SLAB_TYPE) ? 1 : 2));
                }
            }
        MountainDebugData.surfaceRoad(DEBUG, "surface-half-grade", level.getSeed(), original, guide.points(), painted.keySet());
        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> open = new ArrayDeque<>();
        if (painted.containsKey(upper)) open.add(upper);
        while (!open.isEmpty()) {
            BlockPos pos = open.removeFirst();
            if (!visited.add(pos)) continue;
            for (Direction side : Direction.Plane.HORIZONTAL)
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos next = pos.relative(side).above(dy);
                    Integer nextHeight = painted.get(next);
                    if (nextHeight != null && Math.abs(nextHeight - painted.get(pos)) <= 1 && !visited.contains(next))
                        open.add(next);
                }
        }
        helper.assertTrue(visited.contains(lower), "The narrow cliff road must connect on real half steps (grade at most 1:2), paved="
                + painted.size() + ", connected=" + visited.size());
        helper.assertTrue(visited.stream().anyMatch(p -> Math.abs(p.getZ() - upper.getZ()) >= 4),
                "The narrow cliff road must traverse sideways rather than climb straight up the face");
        helper.succeed();
    }

    public static void surfaceFoldLandings(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunk = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO));
        int x = chunk.getMinBlockX(), z = chunk.getMinBlockZ(), y = level.getMaxY() - 40;
        BoundingBox bounds = new BoundingBox(x, y - 3, z, x + 15, y + 14, z + 15);
        BlockPos upper = new BlockPos(x + 7, y + 9, z + 4), lower = new BlockPos(x + 7, y, z + 12);
        for (int dx = 0; dx < 16; dx++)
            for (int dz = 0; dz < 16; dz++) {
                int height = y + (dz <= 3 || dx == 7 && dz == 4 ? 9 : 0);
                for (int by = y - 3; by <= y + 14; by++)
                    level.setBlock(new BlockPos(x + dx, by, z + dz), (by <= height ? Blocks.ORANGE_TERRACOTTA : Blocks.AIR).defaultBlockState(), 2);
            }
        MountainRoadMaterials materials = MountainRoadMaterials.defaults(level.registryAccess());
        MaterialSet bridge = materials.bridge().value();
        MountainSurfaceRoad.Guide guide = new MountainSurfaceRoad.Guide(List.of(upper, upper.south().atY(y), lower), MountainTopology.Grade.TRAIL, true, true);
        MountainSurfaceRoad road = new MountainSurfaceRoad(chunk, bounds, List.of(guide), 420, materials);
        MountainSurfaceRoad.finish(level, bounds, chunk, new PiecesContainer(List.of(road)));

        Map<BlockPos, Integer> deck = new HashMap<>();
        Map<BlockPos, Integer> deckColumns = new HashMap<>();
        for (BlockPos pos : BlockPos.betweenClosed(new BlockPos(x, y, z + 4), new BlockPos(x + 15, y + 9, z + 12))) {
            BlockState state = level.getBlockState(pos);
            helper.assertTrue(!state.is(bridge.stairs()) && !state.is(materials.road().value().stairs()), "Cliff walk uses stairs at " + pos);
            if (!(state.is(bridge.block()) || state.is(bridge.slab()))) continue;
            int height = 2 * pos.getY() + (state.is(bridge.slab()) ? 1 : 2);
            deckColumns.put(pos.atY(0), height);
            if (level.isEmptyBlock(pos.above())) deck.put(pos.immutable(), height);
        }
        boolean flatLanding = false;
        for (Map.Entry<BlockPos, Integer> cell : deckColumns.entrySet()) {
            BlockPos origin = cell.getKey();
            for (int backX = 0; backX < 3 && !flatLanding; backX++)
                for (int backZ = 0; backZ < 3 && !flatLanding; backZ++) {
                    int startX = origin.getX() - backX, startZ = origin.getZ() - backZ;
                    int height = cell.getValue();
                    flatLanding = true;
                    for (int dx = 0; dx < 3 && flatLanding; dx++)
                        for (int dz = 0; dz < 3; dz++)
                            if (!Objects.equals(deckColumns.get(new BlockPos(startX + dx, 0, startZ + dz)), height)) {
                                flatLanding = false;
                                break;
                            }
                }
            if (flatLanding) break;
        }
        helper.assertTrue(flatLanding, "Every switchback needs a 3x3 landing at one level");
        // Every traversable descent step must move along the face (X). Only level
        // steps may advance downhill (Z). Test the actual treads and rail clearance.
        Map<BlockPos, BlockPos> previous = new HashMap<>();
        List<BlockPos> open = new ArrayList<>();
        helper.assertTrue(deck.containsKey(upper) && deck.containsKey(lower), "The wooden deck must meet both sockets");
        open.add(upper);
        previous.put(upper, upper);
        for (int i = 0; i < open.size() && !previous.containsKey(lower); i++) {
            BlockPos pos = open.get(i);
            for (Direction side : Direction.Plane.HORIZONTAL)
                for (int dy = -1; dy <= 0; dy++) {
                    BlockPos next = pos.relative(side).above(dy);
                    Integer height = deck.get(next);
                    if (height == null || previous.containsKey(next)) continue;
                    int drop = deck.get(pos) - height;
                    if (drop < 0 || drop > 1 || side.getAxis() == Direction.Axis.Z && drop != 0) continue;
                    previous.put(next, pos);
                    open.add(next);
                }
        }
        helper.assertTrue(previous.containsKey(lower), "The upper road must reach the foot via half steps and level returns");
        boolean left = false, right = false, leftGuard = false, rightGuard = false;
        for (BlockPos at = lower; !at.equals(upper); at = previous.get(at)) {
            BlockPos from = previous.get(at);
            if (at.getZ() == from.getZ() || at.getX() == x + 7) continue;
            int outward = Integer.signum(at.getX() - upper.getX());
            if (Objects.equals(deck.get(at), deck.get(at.offset(outward, 0, 0)))) {
                left |= outward < 0;
                right |= outward > 0;
                for (int offset = 2; offset <= 4; offset++) {
                    BlockPos edge = at.offset(outward * offset, 0, 0);
                    if (level.getBlockState(edge).is(bridge.block()) && level.getBlockState(edge.above()).is(bridge.fence())) {
                        leftGuard |= outward < 0;
                        rightGuard |= outward > 0;
                    }
                }
            }
        }
        helper.assertTrue(left && right, "Both sides of the hill must have an outward, level turn platform");
        helper.assertTrue(leftGuard && rightGuard, "The outer edge of each return platform must have a fence on the deck");
        helper.assertTrue(level.isEmptyBlock(upper.above()) && level.isEmptyBlock(lower.above()),
                "The platforms must keep both road openings clear");
        helper.succeed();
    }

    public static void surfaceFallbackLanding(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunk = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO));
        int y = level.getMaxY() - 40;
        BlockPos origin = new BlockPos(chunk.getMinBlockX(), y, chunk.getMinBlockZ());
        BoundingBox bounds = BoundingBox.fromCorners(origin.below(4), origin.offset(15, 14, 15));
        BlockPos upper = origin.offset(3, 6, 6), lower = origin.offset(4, 0, 7);
        for (BlockPos block : BlockPos.betweenClosed(origin.below(4), origin.offset(15, 14, 15))) {
            int z = block.getZ() - origin.getZ();
            int x = block.getX() - origin.getX();
            int top = z < 6 || z > 7 && (z != 8 || x < 9) ? y + 8 : block.getX() == upper.getX() && z == 6 ? upper.getY() : y;
            level.setBlock(block, (block.getY() <= top ? Blocks.ORANGE_TERRACOTTA : Blocks.AIR).defaultBlockState(), 2);
        }
        MountainRoadMaterials materials = MountainRoadMaterials.defaults(level.registryAccess());
        MaterialSet bridge = materials.bridge().value();
        MountainSurfaceRoad.Guide guide = new MountainSurfaceRoad.Guide(List.of(upper, upper.south().atY(y), lower), MountainTopology.Grade.TRAIL, true, true);
        MountainSurfaceRoad road = new MountainSurfaceRoad(chunk, bounds, List.of(guide), 240, materials);
        MountainSurfaceRoad.finish(level, bounds, chunk, new PiecesContainer(List.of(road)));

        Map<BlockPos, Integer> treads = new HashMap<>();
        for (BlockPos block : BlockPos.betweenClosed(origin.offset(0, 0, 6), origin.offset(15, 6, 8))) {
            BlockState state = level.getBlockState(block);
            if (state.is(bridge.block()) || state.is(bridge.slab()) || state.is(Blocks.COBBLESTONE)
                    || state.is(materials.road().value().slab())) {
                if (IntStream.rangeClosed(1, 3).allMatch(dy -> level.isEmptyBlock(block.above(dy)))) {
                    boolean half = state.hasProperty(BlockStateProperties.SLAB_TYPE)
                            && state.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.BOTTOM;
                    treads.put(block.immutable(), 2 * block.getY() + (half ? 1 : 2));
                }
            }
        }
        // The two sockets are diagonally adjacent, so the analytic fold cannot fit.
        // Traverse one row, turn on four level treads behind the guard, and return on the other.
        boolean platform = false;
        for (Map.Entry<BlockPos, Integer> entry : treads.entrySet()) {
            BlockPos at = entry.getKey();
            int height = entry.getValue();
            if (!Objects.equals(treads.get(at.south()), height) || !Objects.equals(treads.get(at.east()), height)
                    || !Objects.equals(treads.get(at.east().south()), height)) continue;
            for (Direction outward : List.of(Direction.EAST, Direction.SOUTH)) {
                Direction across = outward == Direction.EAST ? Direction.SOUTH : Direction.EAST;
                BlockPos edge = at.relative(outward, 2);
                while (Objects.equals(treads.get(edge), height) && Objects.equals(treads.get(edge.relative(across)), height))
                    edge = edge.relative(outward);
                platform |= level.getBlockState(edge.above()).is(bridge.fence())
                        && level.getBlockState(edge.above().relative(across)).is(bridge.fence());
            }
        }
        helper.assertTrue(platform, "The fallback turn needs a two-by-two, level landing and a guard beyond its walking width");
        Set<BlockPos> reachable = new HashSet<>();
        ArrayDeque<BlockPos> open = new ArrayDeque<>();
        helper.assertTrue(treads.containsKey(upper), "The landing must connect to the upper socket");
        open.add(upper);
        while (!open.isEmpty()) {
            BlockPos at = open.removeFirst();
            if (!reachable.add(at)) continue;
            for (Direction side : Direction.Plane.HORIZONTAL)
                for (int dy = -1; dy <= 0; dy++) {
                    BlockPos next = at.relative(side).above(dy);
                    Integer height = treads.get(next);
                    if (height != null && treads.get(at) - height >= 0 && treads.get(at) - height <= 1) open.add(next);
                }
        }
        helper.assertTrue(reachable.contains(lower), "Both sockets must be connected by half-steps through the landing");
        helper.succeed();
    }

    public static void surfaceGradeDip(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunk = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO));
        BlockPos origin = new BlockPos(chunk.getMinBlockX(), level.getMaxY() - 40, chunk.getMinBlockZ());
        BoundingBox bounds = BoundingBox.fromCorners(origin.below(4), origin.offset(15, 14, 15));
        int[] height = {4, 3, 2, 0, 1, 1, 0};
        List<BlockPos> guide = new ArrayList<>();
        for (int i = 0; i < height.length; i++) guide.add(origin.offset(4 + i, height[i], 7));
        for (BlockPos block : BlockPos.betweenClosed(origin.below(4), origin.offset(15, 14, 15))) {
            int x = block.getX() - origin.getX() - 4, z = block.getZ() - origin.getZ();
            int top = x >= 0 && x < height.length && z >= 5 && z <= 9 ? height[x] : 10;
            level.setBlock(block, (block.getY() <= origin.getY() + top ? Blocks.ORANGE_TERRACOTTA : Blocks.AIR).defaultBlockState(), 2);
        }
        MountainRoadMaterials materials = MountainRoadMaterials.defaults(level.registryAccess());
        MountainSurfaceRoad.Guide route = new MountainSurfaceRoad.Guide(guide, MountainTopology.Grade.MAIN, true, true);
        MountainSurfaceRoad road = new MountainSurfaceRoad(chunk, bounds, List.of(route), 192, materials);
        MountainSurfaceRoad.finish(level, bounds, chunk, new PiecesContainer(List.of(road)));
        BlockPos dip = guide.get(3);
        helper.assertTrue(level.getBlockState(dip).is(Blocks.ORANGE_TERRACOTTA), "The bottom of the dip must stay natural");
        helper.assertTrue(level.getBlockState(dip.above()).is(materials.bridge().value().block())
                        && level.isEmptyBlock(dip.above(2)) && level.isEmptyBlock(dip.above(3)),
                "The lane must bridge the dip at the next tread's level and leave walking clearance");
        helper.succeed();
    }

    private static Set<BlockPos> reachableTreads(Set<BlockPos> road, BlockPos start) {
        Set<BlockPos> connected = new HashSet<>();
        ArrayDeque<BlockPos> open = new ArrayDeque<>();
        if (road.contains(start)) open.add(start);
        while (!open.isEmpty()) {
            BlockPos pos = open.removeFirst();
            if (!connected.add(pos)) continue;
            for (Direction side : Direction.Plane.HORIZONTAL)
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos next = pos.relative(side).above(dy);
                    if (road.contains(next) && !connected.contains(next)) open.add(next);
                }
        }
        return connected;
    }

    public static void phase6(GameTestHelper helper) {
        NoiseSnapshot noise = snapshot(helper);
        TerrainView view = terrain(noise, REACH);
        MountainPeaks.Selection chosen = peaks(view);
        MountainFacilities.Plan facilities = MountainFacilities.place(view, network(view, chosen), chosen.facilityBudget());
        MountainRoutes.Plan network = MountainRoutes.route(view, facilities);
        MountainRoadMaterials palette = phaseMaterials(helper);
        Registry<SectPeak> peakDefinitions = helper.getLevel().registryAccess().lookupOrThrow(SectResourceKeys.SECT_PEAK);
        Registry<StructureTemplatePool> templatePools = helper.getLevel().registryAccess().lookupOrThrow(Registries.TEMPLATE_POOL);
        MountainEarthworks.Plan earth = MountainEarthworks.prepare(view, chosen, network, helper.getLevel().getStructureManager(), templatePools, MountainSect.allSchools(peakDefinitions),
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
        SectHeightMap withoutDeck = new SectHeightMap(new ChunkPos(0, 0));
        withoutDeck.include(List.of(lip));
        helper.assertTrue(east.height(3, 0, 70) == withoutDeck.height(3, 0, 70), "Bridge interrupted the district shoulder");
        east.include(List.of(new MountainWorks.Run(3, 0, 77, 77, MountainWorks.Material.PATH)));
        helper.assertTrue(east.height(3, 0, 70) == 77, "Lost the lower road at a crossing");
        ArrayList<MountainWorks.Run> pad = new ArrayList<>();
        for (int x = -23; x <= -4; x++)
            for (int z = -12; z <= 12; z++)
                pad.add(new MountainWorks.Run(x, z, 102, 102, MountainWorks.Material.COURTYARD));
        int previous = 102;
        for (int cx = 0; cx < 4; cx++) {
            SectHeightMap shoulder = new SectHeightMap(new ChunkPos(cx, 0));
            shoulder.include(cx % 2 == 0 ? pad : pad.reversed());
            for (int x = cx * 16; x < cx * 16 + 16; x++) {
                int y = shoulder.height(x, 0, 70);
                helper.assertTrue(y <= previous && previous - y <= 3, "Abrupt shoulder at x=" + x + ": " + previous + " -> " + y);
                if (x == 32) helper.assertTrue(y > 70, "Broad pad must extend beyond the old shoulder");
                if (x >= 48)
                    helper.assertTrue(y == 70, "Broad shoulder did not return to natural terrain at x=" + x + ": " + y);
                previous = y;
            }
        }
        helper.assertTrue(previous == 70, "Shoulder did not return to natural terrain");
        roadShoulder(helper);
        cliffRoads(helper, view, palette);
        MountainDebugData.phases(DEBUG, SEED, view, chosen, earth, compiled);
        long slabs = compiled.runs().stream().filter(r -> r.state().getBlock() instanceof SlabBlock).count();
        long stairs = compiled.runs().stream().filter(r -> r.state().getBlock() instanceof StairBlock).count();
        long links = compiled.routes().stream().filter(r -> r.edge().grade() == MountainTopology.Grade.TRAIL
                && r.edge().a().type() == MountainTopology.Type.POI && r.edge().b().type() == MountainTopology.Type.POI).count();
        List<MountainRoutes.Crossing> crossings = MountainRoutes.crossings(compiled.routes());
        helper.assertTrue(slabs > stairs, "Expected half steps to replace the majority of stairs");
        long lamps = compiled.runs().stream().filter(r -> r.material() == MountainWorks.Material.LIGHT).count();
        helper.assertTrue(lamps > 0, "Missing roadside lamps");
        HashSet<Long> supports = new HashSet<>();
        for (MountainWorks.Run r : compiled.runs())
            if (r.material() == MountainWorks.Material.LAMP_BASE || r.material() == MountainWorks.Material.RAIL)
                supports.add(BlockPos.asLong(r.x(), r.high() + 1, r.z()));
        for (MountainWorks.Run r : compiled.runs())
            if (r.material() == MountainWorks.Material.LIGHT)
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
        List<BlockPos> courts = new ArrayList<>(compiled.plazas());
        for (MountainEarthworks.Site site : earth.sites())
            if (site.kind() == MountainFacilities.Kind.COURT) courts.add(site.node().pos());
        helper.assertTrue(compiled.plazas().size() >= 2 && courts.size() <= 3,
                "Expected two or three foothill courts including a road junction, found " + courts);
        for (int i = 0; i < courts.size(); i++) {
            BlockPos a = courts.get(i);
            for (BlockPos b : courts.subList(i + 1, courts.size()))
                helper.assertTrue(Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ()) >= 64,
                        "Crowded foothill courts at " + a + " and " + b);
        }
        for (MountainRoutes.Crossing crossing : crossings) {
            int ground = crossing.lower().getY(), deck = crossing.upper().getY();
            switch (crossing.upperLayer()) {
                case BRIDGE -> assertMaterial(helper, compiled.runs(), crossing.upper(), MountainWorks.Material.DECK);
                case TUNNEL -> assertMaterial(helper, compiled.runs(), crossing.upper(), MountainWorks.Material.LINING);
                case GROUND -> {
                    // When two grades share a junction tread, the wider road owns its surface.
                    MountainWorks.Material role = compiled.runs().stream().filter(r -> r.contains(crossing.upper())).findFirst().orElseThrow().material();
                    helper.assertTrue(role == MountainWorks.Material.PAVING || role == MountainWorks.Material.PATH
                                    || role == MountainWorks.Material.DECK && deck - view.sample(crossing.upper().getX(), crossing.upper().getZ()) > 5,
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
        List<MountainWorks.Run> bore = MountainRoadworks.paving(view, List.of(tunnel), palette, LongSet.of(), Long.MAX_VALUE);
        BlockPos portal = tunnel.path().getFirst().pos();
        assertMaterial(helper, bore, portal.above(6), MountainWorks.Material.LINING);
        assertMaterial(helper, bore, portal.above(5), MountainWorks.Material.LIGHT);
        for (int dy = 1; dy <= 4; dy++)
            assertMaterial(helper, bore, portal.above(dy), MountainWorks.Material.AIR);
        assertMaterial(helper, bore, tunnel.path().get(1).pos().above(5), MountainWorks.Material.AIR);
        helper.assertTrue(bore.stream().anyMatch(r -> r.contains(portal.above(5))
                        && r.state().is(Blocks.OCHRE_FROGLIGHT)),
                "Tunnel light must sit below the raised lining");
        MountainRoutes.Route longBore = route(IntStream.rangeClosed(0, 21).mapToObj(portal::south).toList(),
                MountainTopology.Grade.TRAIL, MountainRoutes.Layer.TUNNEL);
        List<MountainWorks.Run> lit = MountainRoadworks.paving(view, List.of(longBore), palette, LongSet.of(), Long.MAX_VALUE);
        for (int offset : new int[]{0, 8, 16, 21}) {
            BlockPos lamp = portal.south(offset).above(5);
            assertMaterial(helper, lit, lamp, MountainWorks.Material.LIGHT);
            assertMaterial(helper, lit, lamp.above(), MountainWorks.Material.LINING);
            assertMaterial(helper, lit, lamp.below(), MountainWorks.Material.AIR);
        }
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
        BlockPos blocked = floor.south(3);
        BlockPos clear = blocked.east();
        List<MountainWorks.Run> span = new ArrayList<>();
        for (BlockPos deck : List.of(blocked, clear)) {
            level.setBlock(deck.below(2), stone, 2);
            level.setBlock(deck.below(), air, 2);
            for (int dy = 0; dy <= 4; dy++) level.setBlock(deck.above(dy), air, 2);
            span.add(new MountainWorks.Run(deck.getX(), deck.getZ(), deck.getY() - 2, deck.getY() - 1, MountainWorks.Material.PIER));
            span.add(new MountainWorks.Run(deck.getX(), deck.getZ(), deck.getY(), deck.getY(), MountainWorks.Material.WALKWAY));
            span.add(new MountainWorks.Run(deck.getX(), deck.getZ(), deck.getY() + 1, deck.getY() + 3, MountainWorks.Material.FIT_CUT));
        }
        level.setBlock(blocked.above(2), stone, 2);
        level.setBlock(clear, Blocks.BAMBOO.defaultBlockState(), 2);
        level.setBlock(clear.above(), Blocks.BAMBOO.defaultBlockState(), 2);
        level.setBlock(clear.above(2), Blocks.SNOW.defaultBlockState(), 2);
        level.setBlock(clear.above(4), stone, 2);
        CompoundTag fixed = new MountainWorksPiece(span).createTag(codec);
        fixed.putBoolean("road", true);
        MountainWorksPiece walkway = new MountainWorksPiece(fixed);
        walkway.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), level.getRandom(),
                walkway.getBoundingBox(), ChunkPos.containing(blocked), blocked);
        helper.assertTrue(level.isEmptyBlock(blocked) && level.isEmptyBlock(blocked.below()) && level.getBlockState(blocked.above(2)).equals(stone),
                "Blocked walkway must preserve the rock and skip its footing");
        helper.assertTrue(level.getBlockState(clear).is(Blocks.SPRUCE_PLANKS) && level.isEmptyBlock(clear.above())
                        && level.isEmptyBlock(clear.above(2)) && level.getBlockState(clear.below(2)).equals(stone) && level.getBlockState(clear.above(4)).equals(stone),
                "A clear walkway must leave the solid support and rock above its clearance intact");
        // Clip the real hall to individual columns so the test does not touch adjacent fixtures.
        Rotation rotation = Rotation.CLOCKWISE_90;
        List<BlockPos> samples = List.of(new BlockPos(17, 2, 24), new BlockPos(10, 2, 16), new BlockPos(9, 2, 16));
        List<Block> expected = List.of(Blocks.PRISMARINE_BRICKS, Blocks.PEARLESCENT_FROGLIGHT, Blocks.WATER);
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
                for (int dx = -7; dx <= 7; dx++)
                    for (int dz = -7; dz <= 7; dz++) {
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
        List<BlockPos> diagonal = IntStream.rangeClosed(0, 20)
                .mapToObj(i -> gap.offset((i + 1) / 2, i / 4, i / 2)).toList();
        MountainRoutes.Route diagonalRoad = route(diagonal, MountainTopology.Grade.MAIN, ground);
        List<MountainWorks.Run> graded = MountainRoadworks.paving(view, List.of(diagonalRoad), palette, LongSet.of(), 0);
        for (int row = 2; row <= 8; row++) {
            int z = gap.getZ() + row;
            List<MountainWorks.Run> treads = graded.stream().filter(r -> r.z() == z && r.material() == MountainWorks.Material.PAVING).toList();
            helper.assertTrue(treads.size() == 6 && treads.stream().map(MountainWorks.Run::high).distinct().count() == 1,
                    "Uneven diagonal stair row at z=" + z);
        }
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
                assertMaterial(helper, square, gap.offset(dx, 0, dz), MountainWorks.Material.PLAZA);
        List<MountainWorks.Run> plazaRuns = square.stream().filter(r -> r.material() == MountainWorks.Material.PLAZA).toList();
        Set<Block> plazaPalette = plazaRuns.stream().map(r -> r.state().getBlock()).collect(Collectors.toSet());
        helper.assertTrue(plazaPalette.containsAll(Set.of(Blocks.POLISHED_ANDESITE, Blocks.POLISHED_DIORITE,
                        Blocks.POLISHED_GRANITE, Blocks.POLISHED_DEEPSLATE)),
                "Junction plaza should use a distinct polished-stone pattern: " + plazaPalette);
        int plazaMinX = plazaRuns.stream().mapToInt(MountainWorks.Run::x).min().orElseThrow();
        int plazaMaxX = plazaRuns.stream().mapToInt(MountainWorks.Run::x).max().orElseThrow();
        int plazaMinZ = plazaRuns.stream().mapToInt(MountainWorks.Run::z).min().orElseThrow();
        int plazaMaxZ = plazaRuns.stream().mapToInt(MountainWorks.Run::z).max().orElseThrow();
        int plazaRadius = Math.min(plazaMaxX - plazaMinX, plazaMaxZ - plazaMinZ) / 2;
        BlockPos plazaCenter = new BlockPos((plazaMinX + plazaMaxX) / 2, gap.getY(), (plazaMinZ + plazaMaxZ) / 2);
        helper.assertTrue(Math.abs(plazaCenter.getX() - gap.getX()) == 2 && plazaCenter.getZ() == gap.getZ()
                        && plazaRuns.stream().anyMatch(r -> r.x() == plazaCenter.getX() + plazaRadius && r.z() == plazaCenter.getZ() + plazaRadius / 2)
                        && plazaRuns.stream().noneMatch(r -> r.x() == plazaCenter.getX() + plazaRadius && r.z() == plazaCenter.getZ() + plazaRadius),
                "Junction plaza should be centered on the actual fork and have clipped corners: " + plazaCenter);
        helper.assertTrue(square.stream().noneMatch(r -> (r.material() == MountainWorks.Material.PATH || r.material() == MountainWorks.Material.PAVING)
                        && Math.max(Math.abs(r.x() - plazaCenter.getX()), Math.abs(r.z() - plazaCenter.getZ())) <= plazaRadius
                        && Math.abs(r.x() - plazaCenter.getX()) + Math.abs(r.z() - plazaCenter.getZ()) <= plazaRadius + plazaRadius / 2),
                "Road paving overlaid the plaza surface");
        assertMaterial(helper, square, gap.east(8), MountainWorks.Material.PAVING);
        assertMaterial(helper, square, gap.offset(-2, 0, -7), MountainWorks.Material.PATH);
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
        helper.assertTrue(level.isEmptyBlock(deck.north().above()) && level.isEmptyBlock(deck.south().above()), "Bridge rail narrowed the branch");
        BlockState actualRail = level.getBlockState(deck.north(2).above());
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

    public static void terrainGrading(GameTestHelper helper) {
        CultivationRealmChunkGenerator generator = CultivationRealmGameTests.defaultGenerator(helper);
        RegistryAccess registry = helper.getLevel().registryAccess();
        RandomState random = RandomState.create(generator.generatorSettings().value(), registry.lookupOrThrow(Registries.NOISE), 650688100888909516L);
        CultivationRealmPlan terrain = CultivationRealmTerrain.plan(random.sampler());
        LevelHeightAccessor height = LevelHeightAccessor.create(-64, 384);
        PalettedContainerFactory containers = PalettedContainerFactory.create(registry);
        int z = -3643, rawY = 213, courtY = 197;
        List<MountainWorks.Run> runs = List.of(
                new MountainWorks.Run(4633, z, courtY, courtY, MountainWorks.Material.COURTYARD),
                new MountainWorks.Run(4641, z + 1, 205, 205, MountainWorks.Material.DECK),
                new MountainWorks.Run(4643, z + 1, 214, 215, MountainWorks.Material.LINING));
        int previousY = courtY;
        BlockState stone = Blocks.STONE.defaultBlockState();
        for (int cx = 289; cx <= 291; cx++) {
            ChunkPos pos = new ChunkPos(cx, z >> 4);
            ProtoChunk chunk = new ProtoChunk(pos, UpgradeData.EMPTY, height, containers, null);
            SectHeightMap field = new SectHeightMap(pos);
            field.include(runs);
            // A density surface above the modeled floor must still blend when the template's
            // height equals the estimate. Put the transition on both sides of a chunk seam.
            for (int x = pos.getMinBlockX(); x <= pos.getMaxBlockX(); x++)
                for (int dz = 0; dz <= 1; dz++)
                    for (int y = courtY - 8; y <= rawY; y++)
                        chunk.setBlockState(new BlockPos(x, y, z + dz), stone, 0);
            field.grade(chunk, terrain, stone);
            for (int x = Math.max(4633, pos.getMinBlockX()); x <= pos.getMaxBlockX(); x++) {
                int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x & 15, z & 15);
                helper.assertTrue(y >= previousY && y - previousY <= 3, "Abrupt graded cliff at x=" + x + ": " + previousY + " -> " + y);
                if (x == 4633) helper.assertTrue(y == courtY, "Locked courtyard moved");
                if (x == 4641) helper.assertTrue(y < rawY, "Ungraded cliff across chunk seam");
                if (x == 4660) helper.assertTrue(y == rawY, "Grading reached unmodified terrain");
                previousY = y;
            }
            if (cx == 290) {
                SectHeightMap withoutDeck = new SectHeightMap(pos);
                withoutDeck.include(List.of(runs.getFirst(), runs.getLast()));
                helper.assertTrue(chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, 4641 & 15, (z + 1) & 15) == withoutDeck.height(4641, z + 1, rawY),
                        "A bridge must not change the normal grading of the slope");
                helper.assertTrue(chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, 4643 & 15, (z + 1) & 15) == 216,
                        "Grade lost tunnel cover");
            }
        }
        helper.succeed();
    }

    public static void campusStart(GameTestHelper helper) {
        verifyCampus(helper, SEED, new ChunkPos(7, 21), "enormous", "mountain");
    }

    public static void campusBridgeApproach(GameTestHelper helper) {
        verifyCampus(helper, 6565086568267419554L, new ChunkPos(31, -255), "enormous", "bridge");
    }

    private static void checkMarketOverpass(GameTestHelper helper, List<StructurePiece> pieces) {
        Set<BlockPos> decks = new HashSet<>(), posts = new HashSet<>(), courts = new HashSet<>();
        for (StructurePiece piece : pieces) {
            if (!(piece instanceof MountainWorksPiece works)) continue;
            for (MountainWorks.Run run : works.runs()) {
                if (run.x() < 4300 || run.x() > 4327 || run.z() < -3673 || run.z() > -3672) continue;
                for (int y = run.low(); y <= run.high(); y++) {
                    BlockPos pos = new BlockPos(run.x(), y, run.z());
                    switch (run.material()) {
                        case DECK -> decks.add(pos);
                        case RAIL -> posts.add(pos);
                        case COURTYARD -> courts.add(pos);
                    }
                }
            }
        }
        for (int x = 4300; x <= 4327; x++) {
            BlockPos court = new BlockPos(x, 78, -3672);
            helper.assertTrue(courts.contains(court), "Missing lower market at " + court);
            helper.assertTrue(decks.stream().anyMatch(edge -> edge.getX() == court.getX() && edge.getZ() == court.getZ()
                            && edge.getY() > court.getY() + 3 && decks.contains(edge.north()) && posts.contains(edge.above())),
                    "Missing elevated bridge shoulder or fence over " + court);
        }
    }

    private static void checkBambooFlight(GameTestHelper helper, List<StructurePiece> pieces) {
        Set<BlockPos> treads = new HashSet<>(), rails = new HashSet<>();
        for (StructurePiece piece : pieces) {
            if (!(piece instanceof MountainWorksPiece works) || !works.road()) continue;
            for (MountainWorks.Run run : works.runs()) {
                if (run.x() < 4433 || run.x() > 4481 || run.z() < -3622 || run.z() > -3604 || run.high() <= 77)
                    continue;
                BlockPos p = new BlockPos(run.x(), run.high(), run.z());
                switch (run.material()) {
                    case PAVING, DECK, WALKWAY -> treads.add(p);
                    case RAIL -> rails.add(p);
                }
            }
        }
        treads.removeIf(p -> rails.contains(p.above()));
        int last = 111;
        for (int x = 4433; x <= 4481; x++) {
            int row = x;
            List<BlockPos> steps = treads.stream().filter(p -> p.getX() == row).toList();
            helper.assertTrue(steps.size() >= 5, "Narrow bamboo flight at " + x);
            int y = steps.getFirst().getY();
            helper.assertTrue(last >= y && last - y <= 1 && steps.stream().allMatch(p -> p.getY() == y)
                            && steps.stream().mapToInt(BlockPos::getZ).max().orElseThrow()
                            - steps.stream().mapToInt(BlockPos::getZ).min().orElseThrow() == steps.size() - 1,
                    "Uneven bamboo flight at " + x + ": " + steps);
            last = y;
        }
    }

    private static void checkHillside(GameTestHelper helper, List<StructurePiece> pieces) {
        Map<BlockPos, BlockState> rails = new HashMap<>(), lamps = new HashMap<>();
        Set<BlockPos> road = new HashSet<>();
        for (StructurePiece piece : pieces) {
            if (!(piece instanceof MountainWorksPiece works)) continue;
            for (MountainWorks.Run run : works.runs()) {
                if (run.x() < 547 || run.x() > 608 || run.z() < -3848 || run.z() > -3805) continue;
                BlockPos p = new BlockPos(run.x(), run.high(), run.z());
                switch (run.material()) {
                    case PAVING, DECK, WALKWAY -> road.add(p);
                    case RAIL -> rails.put(p, run.state());
                    case LIGHT -> lamps.put(p, run.state());
                }
            }
        }
        int lit = 0;
        for (Map.Entry<BlockPos, BlockState> lamp : lamps.entrySet()) {
            if (!rails.containsKey(lamp.getKey().below())) continue;
            helper.assertTrue(lamp.getValue().is(Blocks.LANTERN) && !lamp.getValue().getValue(BlockStateProperties.HANGING),
                    "Expected standing lantern on fence at " + lamp.getKey());
            lit++;
        }
        helper.assertTrue(lit >= 2, "Missing lights on hillside railings");
        BlockPos[] landings = {new BlockPos(560, 144, -3846), new BlockPos(560, 143, -3841),
                new BlockPos(550, 139, -3841), new BlockPos(550, 131, -3822), new BlockPos(566, 124, -3822),
                new BlockPos(566, 119, -3834), new BlockPos(576, 115, -3834), new BlockPos(576, 113, -3807),
                new BlockPos(605, 110, -3807)};
        boolean descending = false;
        BlockPos current = landings[0];
        for (int i = 1; i < landings.length; i++) {
            BlockPos end = landings[i];
            int dx = Integer.signum(end.getX() - current.getX()), dz = Integer.signum(end.getZ() - current.getZ());
            while (current.getX() != end.getX() || current.getZ() != end.getZ()) {
                current = current.offset(dx, 0, dz);
                boolean step = !road.contains(current);
                helper.assertFalse(step && descending, "Consecutive full rises at " + current);
                if (step) current = current.below();
                descending = step;
                for (int k = -1; k <= 1; k++) {
                    BlockPos tread = current.offset(dz * k, 0, dx * k);
                    helper.assertTrue(road.contains(tread) && !rails.containsKey(tread.above()), "Broken hillside tread " + tread);
                }
            }
            helper.assertTrue(current.equals(end), "Uneven hillside landing at " + end);
        }
    }

    private static void checkCutBank(GameTestHelper helper, List<StructurePiece> pieces, Function<ChunkPos, ProtoChunk> terrain) {
        Set<BlockPos> paving = new HashSet<>(), rails = new HashSet<>();
        for (StructurePiece piece : pieces) {
            if (!(piece instanceof MountainWorksPiece works)) continue;
            for (MountainWorks.Run run : works.runs()) {
                if (run.x() < 556 || run.x() > 567 || run.z() < -3890 || run.z() > -3858) continue;
                BlockPos p = new BlockPos(run.x(), run.high(), run.z());
                if (run.material() == MountainWorks.Material.PAVING) {
                    helper.assertFalse(run.state().is(Blocks.SPRUCE_PLANKS) || run.state().is(Blocks.SPRUCE_SLAB)
                            || run.state().is(Blocks.SPRUCE_STAIRS), "Timber in stone cut " + p);
                    paving.add(p);
                }
                if (run.material() == MountainWorks.Material.RAIL) rails.add(p);
            }
        }
        Map<ChunkPos, ProtoChunk> chunks = new HashMap<>();
        // The higher court is west of the road. Check the graded terrain, not just the input survey.
        for (BlockPos center : List.of(new BlockPos(563, 141, -3886), new BlockPos(562, 142, -3875),
                new BlockPos(561, 143, -3866), new BlockPos(560, 144, -3860))) {
            for (int dx = -1; dx <= 1; dx++) {
                BlockPos p = center.east(dx);
                helper.assertTrue(paving.contains(p), "Missing stone shelf at " + p);
                ProtoChunk chunk = chunks.computeIfAbsent(ChunkPos.containing(p), terrain);
                for (int dy = 1; dy <= 3; dy++)
                    helper.assertTrue(chunk.getBlockState(p.above(dy)).isAir(), "Buried shelf at " + p);
            }
            helper.assertTrue(rails.contains(center.east(2).above()), "Missing outer guard at " + center);
            for (int dx = -3; dx <= 1; dx++)
                helper.assertFalse(rails.contains(center.east(dx).above()), "Fence inside bank at " + center);
        }
    }

    private static void checkBridgeApproach(GameTestHelper helper, List<StructurePiece> pieces, Function<ChunkPos, ProtoChunk> terrain) {
        checkHillside(helper, pieces);
        checkCutBank(helper, pieces, terrain);
        // From the rear of the body peak to the shared fork beside the herb garden.
        Set<BlockPos> surface = new HashSet<>(), barriers = new HashSet<>();
        for (StructurePiece piece : pieces) {
            if (!(piece instanceof MountainWorksPiece works)) continue;
            for (MountainWorks.Run run : works.runs()) {
                if (run.x() < 460 || run.x() > 572 || run.z() < -4057 || run.z() > -3850) continue;
                BlockPos pos = new BlockPos(run.x(), run.high(), run.z());
                switch (run.material()) {
                    case DECK, PAVING, COURTYARD -> surface.add(pos);
                    case RAIL, COURTYARD_RAIL -> barriers.add(pos);
                }
                helper.assertFalse(run.material() == MountainWorks.Material.DECK && run.x() == 471
                                && run.z() == -3930 && run.high() > 155,
                        "Bridge still wraps around to the front of the peak");
            }
        }
        Map<ChunkPos, ProtoChunk> chunks = new HashMap<>();
        BlockPos previous = new BlockPos(463, 162, -3918);
        helper.assertTrue(surface.contains(previous) && !barriers.contains(previous.above()), "Rear courtyard is closed");
        for (int i = 0; i <= 117; i++) {
            int dx = Math.round(54f * i / 117);
            BlockPos point = new BlockPos(464 + dx, 162 - Math.round(14f * i / 117), -3918 + i - dx);
            helper.assertTrue(surface.contains(point) && !barriers.contains(point.above())
                            && previous.distManhattan(point) <= 2,
                    "Broken or bent viaduct at " + point);
            ProtoChunk chunk = chunks.computeIfAbsent(ChunkPos.containing(point), terrain);
            for (int dy = 1; dy <= 3; dy++)
                helper.assertTrue(chunk.getBlockState(point.above(dy)).isAir(), "Terrain blocks the bridge at " + point);
            previous = point;
        }
        for (int x : new int[]{516, 518, 519, 520}) {
            BlockPos fork = new BlockPos(x, 148, -3854);
            helper.assertTrue(surface.contains(fork) && !barriers.contains(fork.above()), "Branch disconnected at " + fork);
        }

        // The northern road becomes a deck during construction. A single chord would cross a courtyard.
        int[][] bends = {{507, -4057}, {530, -4035}, {535, -4016}, {571, -3972}};
        previous = new BlockPos(507, 150, -4057);
        for (int segment = 1; segment < bends.length; segment++) {
            int[] a = bends[segment - 1], b = bends[segment];
            int steps = b[0] - a[0] + b[1] - a[1];
            for (int i = 0; i <= steps; i++) {
                int dx = Math.round((float) (b[0] - a[0]) * i / steps);
                BlockPos point = new BlockPos(a[0] + dx, previous.getY(), a[1] + i - dx);
                if (!surface.contains(point)) point = surface.contains(point.below()) ? point.below() : point.above();
                helper.assertTrue(surface.contains(point) && !barriers.contains(point.above()),
                        "Bent or disconnected northern road at " + point);
                ProtoChunk chunk = chunks.computeIfAbsent(ChunkPos.containing(point), terrain);
                for (int dy = 1; dy <= 3; dy++)
                    helper.assertTrue(chunk.getBlockState(point.above(dy)).isAir(), "Terrain blocks the road at " + point);
                previous = point;
            }
        }
    }

    public static void plateau(GameTestHelper helper) {
        verifyCampus(helper, 7626035539291324666L, new ChunkPos(-241, 20), "enormous", "plateau");
    }

    public static void bamboo(GameTestHelper helper) {
        verifyCampus(helper, 7626035539291324666L, new ChunkPos(276, -225), "enormous", "bamboo");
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
        // A highland biome can contain a flat plot. Peak names require ten blocks of relief, even on unraised plots.
        long peaks = labels.stream().filter(label -> label.endsWith("峰")).count();
        long halls = labels.stream().filter(label -> label.endsWith("堂")).count();
        boolean expected = switch (mode) {
            case "plains" -> peaks == 2 && halls == 3;
            case "plateau" -> peaks == 0 && halls == 8;
            case "bamboo" -> peaks == 5 && halls == 3;
            case "bridge" -> peaks == 8 && halls == 1;
            default -> !labels.isEmpty() && peaks == labels.size();
        };
        helper.assertTrue(expected && peaks + halls == labels.size(), "Unexpected " + mode + " labels: " + labels);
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
        if (mode.equals("bamboo")) {
            checkBambooFlight(helper, pieces);
            checkMarketOverpass(helper, pieces);
        }
        if (mode.equals("bridge")) checkBridgeApproach(helper, pieces, pos -> {
            ProtoChunk chunk = new ProtoChunk(pos, UpgradeData.EMPTY, height, containers, null);
            for (StructureStart start : starts)
                if (start.getBoundingBox().intersects(pos.getMinBlockX(), pos.getMinBlockZ(), pos.getMaxBlockX(), pos.getMaxBlockZ()))
                    chunk.addReferenceForStructure(start.getStructure(), start.getChunkPos().pack());
            return (ProtoChunk) generator.fillFromNoise(Blender.empty(), random, probeManager, chunk).join();
        });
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

    private static void checkPlacedOverpass(GameTestHelper helper, List<MountainWorks.Run> runs, BlockPos origin) {
        ServerLevel level = helper.getLevel();
        BlockPos anchor = helper.absolutePos(new BlockPos(4, 20, 4));
        List<MountainWorks.Run> local = runs.stream().filter(r -> Math.abs(r.x() - origin.getX()) <= 3 && Math.abs(r.z() - origin.getZ()) <= 3)
                .map(r -> new MountainWorks.Run(anchor.getX() + r.x() - origin.getX(), anchor.getZ() + r.z() - origin.getZ(), anchor.getY() + r.low() - origin.getY(), anchor.getY() + r.high() - origin.getY(), r.material(), r.state())).toList();
        CompoundTag tag = new MountainWorksPiece(local).createTag(StructurePieceSerializationContext.fromLevel(level));
        tag.putBoolean("road", true);
        MountainWorksPiece piece = new MountainWorksPiece(tag);
        BoundingBox bounds = BoundingBox.fromCorners(anchor.offset(-3, 0, -3), anchor.offset(3, 7, 3));
        piece.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), level.getRandom(), bounds, ChunkPos.containing(anchor), anchor);
        for (int x = -3; x <= 3; x++)
            for (int z = -3; z <= 3; z++) {
                BlockPos bottom = anchor.offset(x, 0, z);
                helper.assertTrue(!level.isEmptyBlock(bottom) && !level.isEmptyBlock(bottom.above(4)), "Clipped bridge at " + bottom);
                helper.assertTrue(level.isEmptyBlock(bottom.above()) == (Math.abs(z) < 3)
                                && level.isEmptyBlock(bottom.above(2)) && level.isEmptyBlock(bottom.above(3))
                                && level.isEmptyBlock(bottom.above(5)) == (Math.abs(x) < 3),
                        "Missing guard or blocked crossing at " + bottom);
            }
    }

    private static void cliffRoads(GameTestHelper helper, TerrainView view, MountainRoadMaterials palette) {
        LongSet reserved = new LongOpenHashSet();
        CliffFixture fixture = cliffWalkFixture(view);
        if (fixture == null)
            throw new AssertionError("No deterministic one-sided cliff sample in the mountain terrain view");
        MountainTopology.Grade grade = MountainTopology.Grade.MAIN;
        BlockPos center = fixture.center();
        Direction lowSide = fixture.lowSide();
        BlockPos outer = center.relative(lowSide, grade.width / 2);
        BlockPos inner = center.relative(lowSide.getOpposite(), grade.width / 2);
        boolean eastWest = lowSide.getAxis() == Direction.Axis.Z;
        MountainRoutes.Route walkway = section(center.getX(), center.getZ(), center.getY(), eastWest, grade, MountainRoutes.Layer.GROUND);
        List<MountainWorks.Run> cliffRoad = MountainRoadworks.paving(view, List.of(walkway), palette, reserved, 100_000);
        assertMaterial(helper, cliffRoad, outer, MountainWorks.Material.WALKWAY);
        assertMaterial(helper, cliffRoad, outer.above(), MountainWorks.Material.AIR);
        assertMaterial(helper, cliffRoad, outer.relative(lowSide).above(), MountainWorks.Material.RAIL);
        assertMaterial(helper, cliffRoad, outer.below(), MountainWorks.Material.PIER);
        assertMaterial(helper, cliffRoad, inner.above(), MountainWorks.Material.AIR);

        RidgeFixture ridgeFixture = narrowRidgeFixture(view, grade);
        if (ridgeFixture == null)
            throw new AssertionError("No deterministic narrow ridge with a delayed double-sided drop");
        BlockPos ridge = ridgeFixture.center();
        boolean ridgeEastWest = ridgeFixture.eastWest();
        MountainRoutes.Route ridgeRoad = section(ridge.getX(), ridge.getZ(), ridge.getY(), ridgeEastWest, grade, MountainRoutes.Layer.GROUND);
        List<MountainWorks.Run> ridgeBuild = MountainRoadworks.paving(view, List.of(ridgeRoad), palette, reserved, 100_000);
        assertMaterial(helper, ridgeBuild, ridge, MountainWorks.Material.DECK);
        helper.assertTrue(ridgeBuild.stream().noneMatch(run -> run.contains(ridge.below(2))
                        && (run.material() == MountainWorks.Material.PAVING || run.material() == MountainWorks.Material.ROAD_FOOTING
                        || run.material() == MountainWorks.Material.EARTH || run.material() == MountainWorks.Material.INFILL)),
                "A delayed double-sided ridge drop kept a solid road bed under the bridge");

        MountainRoutes.Route upperRoad = ridgeRoad;
        MountainRoutes.Route crossingBridge = section(ridge.getX(), ridge.getZ(), ridge.getY() - 8,
                !ridgeEastWest, MountainTopology.Grade.BRANCH, MountainRoutes.Layer.BRIDGE);
        List<MountainWorks.Run> layeredRidge = MountainRoadworks.paving(view, List.of(upperRoad, crossingBridge), palette, reserved, 100_000);
        assertMaterial(helper, layeredRidge, ridge, MountainWorks.Material.DECK);
        helper.assertTrue(layeredRidge.stream().noneMatch(run -> run.contains(ridge.below(2))
                        && (run.material() == MountainWorks.Material.PAVING || run.material() == MountainWorks.Material.ROAD_FOOTING
                        || run.material() == MountainWorks.Material.EARTH || run.material() == MountainWorks.Material.INFILL)),
                "A crossing lower layer disabled the upper ridge bridge and restored its solid road bed");

        int deck = center.getY();
        for (int dz = -6; dz <= 6; dz++)
            for (int dx = -6; dx <= 6; dx++)
                deck = Math.max(deck, view.sample(center.getX() + dx, center.getZ() + dz) + 7);
        MountainRoutes.Route bridge = section(center.getX(), center.getZ(), deck, eastWest, grade, MountainRoutes.Layer.GROUND);
        List<MountainWorks.Run> span = MountainRoadworks.paving(view, List.of(bridge), palette, reserved, 100_000);
        assertMaterial(helper, span, center.atY(deck), MountainWorks.Material.DECK);
        assertMaterial(helper, span, outer.atY(deck + 1), MountainWorks.Material.AIR);
        assertMaterial(helper, span, outer.relative(lowSide).atY(deck + 1), MountainWorks.Material.RAIL);
        assertMaterial(helper, span, inner.atY(deck + 1), MountainWorks.Material.AIR);
        assertMaterial(helper, span, inner.relative(lowSide.getOpposite()).atY(deck + 1), MountainWorks.Material.RAIL);

        // Independent roads can both become bridges after the terrain pass.
        // Cross at an off-centre pier station and check both construction orders.
        for (int gap : new int[]{4, 9}) {
            MountainRoutes.Route lower = section(center.getX(), center.getZ(), deck, true, grade, MountainRoutes.Layer.BRIDGE);
            MountainRoutes.Route upper = section(center.getX() + 1, center.getZ() + 3, deck + gap, false, grade, MountainRoutes.Layer.BRIDGE);
            for (List<MountainRoutes.Route> pair : List.of(List.of(lower, upper), List.of(upper, lower))) {
                List<MountainWorks.Run> crossing = MountainRoadworks.paving(view, pair, palette, reserved, 100_000);
                BlockPos origin = center.atY(deck).east();
                if (gap == 4 && pair.getFirst() == upper) checkPlacedOverpass(helper, crossing, origin);
                for (int x = -3; x <= 3; x++)
                    for (int z = -3; z <= 3; z++) {
                        BlockPos bottom = origin.offset(x, 0, z);
                        for (int layer = 0; layer <= 1; layer++) {
                            BlockPos tread = bottom.above(layer * gap);
                            assertMaterial(helper, crossing, tread, MountainWorks.Material.DECK);
                            if (Math.abs(layer == 0 ? z : x) == 3)
                                assertMaterial(helper, crossing, tread.above(), MountainWorks.Material.RAIL);
                            else for (int dy = 1; dy <= 3; dy++)
                                assertMaterial(helper, crossing, tread.above(dy), MountainWorks.Material.AIR);
                        }
                    }
            }
        }

        List<BlockPos> landing = IntStream.rangeClosed(-6, 6).mapToObj(i -> {
            BlockPos p = center.east(i);
            return p.atY(view.sample(p.getX(), p.getZ()) + (Math.abs(i) <= 2 ? 5 : 6));
        }).toList();
        List<MountainWorks.Run> linked = MountainRoadworks.paving(view,
                List.of(route(landing, grade, MountainRoutes.Layer.GROUND)), palette, reserved, 0);
        for (BlockPos p : landing.subList(2, 11)) {
            assertMaterial(helper, linked, p.north(grade.width / 2 + 1).above(), MountainWorks.Material.RAIL);
            assertMaterial(helper, linked, p.south(grade.width / 2 + 1).above(), MountainWorks.Material.RAIL);
        }
        assertMaterial(helper, linked, landing.get(6), MountainWorks.Material.PAVING);

        BlockPos corner = center.atY(deck + 5);
        List<BlockPos> turn = Stream.concat(IntStream.range(-5, 0).mapToObj(corner::east),
                IntStream.rangeClosed(0, 5).mapToObj(corner::south)).toList();
        MountainRoutes.Route bent = route(turn, grade, MountainRoutes.Layer.GROUND);
        List<MountainWorks.Run> bend = MountainRoadworks.paving(view, List.of(bent), palette, reserved, 100_000);
        assertMaterial(helper, bend, corner, MountainWorks.Material.DECK);
        for (int rise : new int[]{1, 2, 3, 4}) {
            BlockPos axis = center.atY(view.sample(center.getX(), center.getZ()) + rise);
            MountainRoutes.Route approach = section(axis.getX(), axis.getZ(), axis.getY(), true, grade, MountainRoutes.Layer.BRIDGE);
            List<MountainWorks.Run> built = MountainRoadworks.paving(view, List.of(approach), palette, reserved, 100_000);
            Block surface = rise < 4 ? palette.road().value().block() : palette.bridge().value().block();
            for (int dz = -grade.width / 2 - 1; dz <= grade.width / 2 + 1; dz++) {
                BlockPos tile = axis.south(dz);
                helper.assertTrue(built.stream().anyMatch(r -> r.contains(tile) && r.state().is(surface)),
                        "Inconsistent bridge approach at " + tile + " rise=" + rise);
            }
        }

        for (int fill : new int[]{5, 6}) {
            BlockPos tread = center.atY(view.sample(center.getX(), center.getZ()) + fill);
            MountainRoutes.Route shortRoad = route(List.of(tread.west(), tread, tread.east()), grade, MountainRoutes.Layer.GROUND);
            assertMaterial(helper, MountainRoadworks.paving(view, List.of(shortRoad), palette, reserved, 0),
                    tread, fill == 5 ? MountainWorks.Material.PAVING : MountainWorks.Material.DECK);
        }

        List<BlockPos> ascent = IntStream.rangeClosed(0, 10)
                .mapToObj(i -> corner.offset(i / 2 - 2, i / 3, (i + 1) / 2 - 2)).toList();
        MountainRoutes.Route raised = route(ascent, grade, MountainRoutes.Layer.GROUND);
        List<MountainWorks.Run> elevated = MountainRoadworks.paving(view, List.of(raised), palette, reserved, 0);
        helper.assertTrue(elevated.stream().noneMatch(run -> run.material() == MountainWorks.Material.ROAD_FOOTING
                        || run.material() == MountainWorks.Material.PAVING || run.material() == MountainWorks.Material.INFILL),
                "A raised diagonal fell back to terrain fill without optional finishes");
        for (BlockPos p : ascent)
            helper.assertTrue(elevated.stream().anyMatch(run -> run.material() == MountainWorks.Material.DECK
                    && run.x() == p.getX() && run.z() == p.getZ()), "Missing diagonal bridge tread");

        reserved.add(ChunkPos.pack(center.getX(), center.getZ()));
        List<MountainWorks.Run> atSite = MountainRoadworks.paving(view, List.of(walkway), palette, reserved, 100_000);
        assertMaterial(helper, atSite, center, MountainWorks.Material.PAVING);
    }

    private static CliffFixture cliffWalkFixture(TerrainView view) {
        for (boolean eastWest : new boolean[]{true, false})
            for (int z = view.originZ() + 64; z <= view.maxZ() - 64; z += TerrainView.CELL)
                for (int x = view.originX() + 64; x <= view.maxX() - 64; x += TerrainView.CELL) {
                    Direction heading = eastWest ? Direction.EAST : Direction.SOUTH;
                    Direction side = heading.getClockWise();
                    BlockPos center = new BlockPos(x, view.sample(x, z), z);
                    for (Direction drop : List.of(side, side.getOpposite())) {
                        int y = center.getY() + 1;
                        BlockPos outer = center.relative(drop, 2);
                        int support = y - view.sample(outer.getX(), outer.getZ());
                        if (support <= 0 || support > 24) continue;
                        int reach = MountainTopology.Grade.MAIN.width / 2 + 6;
                        boolean cliff = true;
                        for (int step = -1; step <= 1; step++) {
                            BlockPos at = center.relative(heading, step);
                            int low = sideHeight(view, at, drop, reach);
                            int high = sideHeight(view, at, drop.getOpposite(), reach);
                            cliff &= low <= y - 6 && high >= y - 2;
                        }
                        if (cliff) return new CliffFixture(center.atY(y), drop);
                    }
                }
        return null;
    }

    private static RidgeFixture narrowRidgeFixture(TerrainView view, MountainTopology.Grade grade) {
        int oldReach = grade.width / 2 + 2, newReach = grade.width / 2 + 6;
        for (boolean eastWest : new boolean[]{true, false})
            for (int z = view.originZ() + 64; z <= view.maxZ() - 64; z += TerrainView.CELL)
                for (int x = view.originX() + 64; x <= view.maxX() - 64; x += TerrainView.CELL) {
                    Direction heading = eastWest ? Direction.EAST : Direction.SOUTH;
                    Direction side = heading.getClockWise();
                    BlockPos center = new BlockPos(x, view.sample(x, z), z);
                    boolean ridge = true, hiddenByNearProbe = false;
                    for (int step = -1; step <= 1; step++) {
                        BlockPos at = center.relative(heading, step);
                        int leftNear = sideHeight(view, at, side, oldReach);
                        int rightNear = sideHeight(view, at, side.getOpposite(), oldReach);
                        int leftFar = sideHeight(view, at, side, newReach);
                        int rightFar = sideHeight(view, at, side.getOpposite(), newReach);
                        ridge &= leftFar <= center.getY() - 6 && rightFar <= center.getY() - 6;
                        hiddenByNearProbe |= leftNear > center.getY() - 6 || rightNear > center.getY() - 6;
                    }
                    if (ridge && hiddenByNearProbe) return new RidgeFixture(center, eastWest);
                }
        return null;
    }

    private static int sideHeight(TerrainView view, BlockPos center, Direction side, int reach) {
        BlockPos near = center.relative(side, reach), far = center.relative(side, reach + 2);
        return Math.max(view.sample(near.getX(), near.getZ()), view.sample(far.getX(), far.getZ()));
    }

    private static void assertMaterial(GameTestHelper helper, List<MountainWorks.Run> runs, BlockPos p, MountainWorks.Material material) {
        MountainWorks.Material actual = runs.stream().filter(r -> r.contains(p)).findFirst().map(MountainWorks.Run::material).orElse(null);
        helper.assertTrue(actual == material || material == MountainWorks.Material.AIR && actual == MountainWorks.Material.FIT_CUT,
                "Expected " + material + " at " + p + ", got " + actual);
    }

    private record CliffFixture(BlockPos center, Direction lowSide) {
    }

    private record RidgeFixture(BlockPos center, boolean eastWest) {
    }

}
