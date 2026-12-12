package com.iafenvoy.mxt.sect.gametest.cultivation;

import com.iafenvoy.mxt.sect.world.dimension.WorldgenPriority;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.material.MaterialSet;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import net.minecraft.core.Direction;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import java.util.stream.IntStream;
import com.iafenvoy.mxt.sect.gametest.GameTestSupport;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainEarthworks;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainHall;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainProfile;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.WorldOptions;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainSect;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorksPiece;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainRoadworks;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainRoadMaterials;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import java.util.Set;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainRetainingWalls;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorks;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.SectHeightMap;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.NoiseSnapshot;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainPeaks;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainTopology;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainFacilities;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainRoutes;
import java.awt.BasicStroke;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.TerrainView;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class MountainPhaseGameTests {
    private static final long SEED = 5199145417872916283L;
    private static final int X = 7 * 16 + 8, Z = 21 * 16 + 8, REACH = 384;
    private static final Path DEBUG = Path.of("mountain-views");

    private MountainPhaseGameTests() {}

    private static NoiseSnapshot snapshot(GameTestHelper helper) {
        var generator = CultivationRealmGameTests.defaultGenerator(helper);
        var random = RandomState.create(generator.generatorSettings().value(),
                helper.getLevel().registryAccess().lookupOrThrow(Registries.NOISE), SEED);
        return new NoiseSnapshot(generator, random);
    }

    public static TerrainView districtTerrain(GameTestHelper helper, ChunkPos root) {
        var generator = CultivationRealmGameTests.defaultGenerator(helper);
        var random = RandomState.create(generator.generatorSettings().value(),
                helper.getLevel().registryAccess().lookupOrThrow(Registries.NOISE), 41777L);
        int x = root.getMiddleBlockX(), z = root.getMiddleBlockZ();
        return new TerrainView(new NoiseSnapshot(generator, random), x - 736, z - 736, x + 736, z + 736);
    }

    private static TerrainView terrain(NoiseSnapshot noise, int reach) {
        return new TerrainView(noise, X - reach - 32, Z - reach - 32, X + reach + 32, Z + reach + 32);
    }

    public static void phase0(GameTestHelper helper) {
        var noise = snapshot(helper);
        var level = helper.getLevel();
        long started = System.nanoTime();
        int loaded = level.getChunkSource().getLoadedChunksCount();
        var view = terrain(noise, 1024);
        long elapsed = (System.nanoTime() - started) / 1_000_000;
        helper.assertTrue(level.getChunkSource().getLoadedChunksCount() == loaded, "The Phase 0 survey loaded a chunk");
        MountainDebugData.terrain(DEBUG, "phase-0-grid", SEED, view);
        var height = LevelHeightAccessor.create(noise.minY(), noise.maxY() - noise.minY() + 1);
        var error = new int[48];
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
        BufferedImage image = base(view);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.drawOval(px(view, X) - 5, pz(view, Z) - 5, 10, 10);
        g.dispose();
        Arrays.sort(error);
        Sect.LOGGER.info("Mountain planning survey {} x {} in {} ms; terrain error median {} blocks, max {}", view.sizeX(), view.sizeZ(),
                elapsed, error[error.length / 2], error[error.length - 1]);
        helper.assertTrue(error[error.length / 2] <= 8, "Planning height no longer follows the generated terrain on the reference seed");
        save(image, "phase-0-terrain", "Seed %d, center (%d,%d), %d × %d 2D noise columns (%d ms); median/max error %d/%d blocks; 0 additionally loaded chunks"
                .formatted(SEED, X, Z, view.sizeX(), view.sizeZ(), elapsed, error[error.length / 2], error[error.length - 1]));
        helper.succeed();
    }

    public static void phase1(GameTestHelper helper) {
        var view = terrain(snapshot(helper), REACH);
        var chosen = peaks(view);
        var image = base(view);
        Graphics2D g = image.createGraphics();
        drawPeaks(view, g, chosen);
        g.dispose();
        var report = new StringBuilder("Candidates: %d; selected: %d; initial objective: %.3f; joint objective: %.3f\n"
                .formatted(chosen.candidates().size(), chosen.peaks().size(), chosen.initialScore(), chosen.objective()));
        report.append("role x y z ground radius mountain relief shapeCost connectCost\n");
        for (var p : chosen.peaks()) report.append("%s %d %d %d %d %d %b %d %d %.1f\n".formatted(
                p.equals(chosen.main()) ? "MAIN_HALL" : "PEAK", p.pos().getX(), p.pos().getY(), p.pos().getZ(), p.ground(), p.radius(),
                p.mountain(), p.relief(), p.shapeCost(), chosen.connectionCost().get(p)));
        report.append("Budget (peaks / facilities / roads): %d / %d / %d".formatted(chosen.peakBudget(), chosen.facilityBudget(), chosen.roadBudget()));
        save(image, "phase-1-peaks", report.toString());
        helper.assertTrue(chosen.peaks().size() == 5, "The fixture should support five peaks: " + report);
        helper.assertTrue(chosen.objective() >= chosen.initialScore(), "The joint optimizer must not worsen the seed selection");
        for (var p : chosen.peaks()) {
            helper.assertTrue(view.mountainSite(p.pos().getX(), p.pos().getZ()) == p.mountain(), "Cluster biome mismatch");
            helper.assertTrue(p.mountain() || p.pos().getY() == p.ground(), "Raised a plains cluster");
            if (p.mountain()) helper.assertTrue(p.pos().getY() >= Math.min(view.maxY() - 40, p.ground() + 25),
                    "Summit too low relative to its original ground: " + p);
            for (var other : chosen.peaks()) if (other != p)
                helper.assertTrue(p.pos().atY(0).distSqr(other.pos().atY(0)) >= 100 * 100, "Overlapping clusters");
        }
        helper.assertTrue(chosen.equals(peaks(view)), "Peak selection must be deterministic");
        helper.succeed();
    }

    private static MountainPeaks.Selection peaks(TerrainView view) {
        return MountainPeaks.select(view, new BlockPos(X, 0, Z), REACH, 1.4, 5, SEED).orElseThrow();
    }

    private static void drawPeaks(TerrainView view, Graphics2D g, MountainPeaks.Selection chosen) {
        g.setColor(Color.LIGHT_GRAY);
        for (var p : chosen.candidates()) g.fillOval(px(view, p.pos().getX()) - 1, pz(view, p.pos().getZ()) - 1, 3, 3);
        for (var p : chosen.peaks()) {
            int x = px(view, p.pos().getX()), z = pz(view, p.pos().getZ());
            int radius = (p.equals(chosen.main()) ? chosen.mainRadius() : p.radius()) / 2;
            g.setColor(new Color(240, 59, 73));
            g.drawOval(x - radius, z - radius, 2 * radius, 2 * radius);
            g.fillOval(x - 3, z - 3, 7, 7);
            if (p.equals(chosen.main())) {
                g.setColor(Color.WHITE);
                g.drawString("HALL", x + 4, z - 4);
            }
        }
    }

    public static void phase2(GameTestHelper helper) {
        var view = terrain(snapshot(helper), REACH);
        var chosen = peaks(view);
        var network = network(view, chosen);
        var image = base(view);
        Graphics2D g = image.createGraphics();
        drawNetwork(view, g, network.edges());
        drawPeaks(view, g, chosen);
        label(view, g, network.gate().pos(), Color.WHITE, "GATE");
        g.dispose();
        save(image, "phase-2-topology", network.edges().stream().map(e -> "%s %d->%d / %d samples / %.1f"
                .formatted(e.grade(), e.a().id(), e.b().id(), e.guide().points().size(), e.guide().cost())).collect(java.util.stream.Collectors.joining("\n")));
        var main = network.edges().stream().filter(e -> e.grade() == MountainTopology.Grade.MAIN).toList();
        var reached = new HashSet<MountainTopology.Node>();
        reached.add(network.hall());
        int previous;
        do {
            previous = reached.size();
            for (var e : main) if (reached.contains(e.a()) || reached.contains(e.b())) { reached.add(e.a()); reached.add(e.b()); }
        } while (previous < reached.size());
        helper.assertTrue(reached.containsAll(network.nodes()) && main.size() == reached.size() - 1, "MAIN must be a spanning tree");
        helper.assertTrue(network.edges().size() - main.size() >= 2, "The terrain fixture should offer at least two bypass loops");
        var gate = network.gate().pos();
        helper.assertTrue(Direction.Plane.HORIZONTAL.stream().anyMatch(side -> network.nodes().stream()
                .filter(n -> n.type() == MountainTopology.Type.PEAK || n.equals(network.hall()))
                .allMatch(n -> (n.pos().getX() - gate.getX()) * side.getStepX()
                        + (n.pos().getZ() - gate.getZ()) * side.getStepZ() >= n.radius() + 40)),
                "Gate is inside the cluster of peak terraces");
        helper.assertTrue(network.edges().stream().filter(e -> e.a().equals(network.gate()) || e.b().equals(network.gate())).count() == 1,
                "The entrance cannot be a through junction");
        var nearest = network.nodes().stream().filter(n -> n.type() == MountainTopology.Type.PEAK || n.equals(network.hall()))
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
        return MountainTopology.build(view, new BlockPos(X, 0, Z), chosen, p -> true).orElseThrow();
    }

    private static void drawNetwork(TerrainView view, Graphics2D g, List<MountainTopology.Edge> edges) {
        for (var edge : edges) {
            g.setColor(gradeColor(edge.grade()));
            g.setStroke(new BasicStroke(edge.grade() == MountainTopology.Grade.MAIN ? 3 : 2));
            var points = edge.guide().points();
            for (int i = 1; i < points.size(); i++) line(view, g, points.get(i - 1), points.get(i));
        }
        g.setStroke(new BasicStroke(1));
    }

    private static Color gradeColor(MountainTopology.Grade grade) {
        return switch (grade) {
            case MAIN -> new Color(58, 157, 255);
            case BRANCH -> new Color(130, 230, 96);
            case TRAIL -> new Color(255, 219, 87);
        };
    }

    private static void label(TerrainView view, Graphics2D g, BlockPos p, Color color, String label) {
        int x = px(view, p.getX()), z = pz(view, p.getZ());
        g.setColor(color);
        g.fillOval(x - 3, z - 3, 7, 7);
        g.drawString(label, x + 5, z - 4);
    }

    private static void line(TerrainView view, Graphics2D g, BlockPos a, BlockPos b) {
        g.drawLine(px(view, a.getX()), pz(view, a.getZ()), px(view, b.getX()), pz(view, b.getZ()));
    }

    public static void phase3(GameTestHelper helper) {
        var view = terrain(snapshot(helper), REACH);
        var chosen = peaks(view);
        var network = network(view, chosen);
        var plan = MountainFacilities.place(view, network, chosen.facilityBudget());
        var image = base(view);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(255, 220, 73, 140));
        for (var p : plan.eligibleShelves()) g.fillRect(px(view, p.getX()) - 1, pz(view, p.getZ()) - 1, 3, 3);
        drawNetwork(view, g, plan.edges());
        drawPeaks(view, g, chosen);
        var report = new StringBuilder("Eligible large-area samples: " + plan.eligibleShelves().size() + "\nkind site x y z host/grade anchor_manhattan shapeCost\n");
        report.append("Poisson infill: " + plan.infill().size() + "\n");
        var types = new HashSet<MountainFacilities.Kind>();
        for (var f : plan.facilities()) {
            BlockPos p = f.node().pos();
            types.add(f.kind());
            boolean district = plan.satellites().stream().anyMatch(satellite -> satellite.facility() == f);
            label(view, g, p, plan.infill().contains(f.node()) ? new Color(255, 140, 255) : district ? new Color(255, 226, 78) : f.hilltop() ? new Color(255, 216, 160) : new Color(255, 153, 51),
                    (f.hilltop() ? "^" : "") + f.kind().name().substring(0, 2));
            if (district) {
                int r = f.node().radius() / 2;
                g.drawOval(px(view, p.getX()) - r, pz(view, p.getZ()) - r, 2 * r, 2 * r);
            }
            int distance = p.distManhattan(f.junction().pos());
            report.append("%s %s %d %d %d %d-%d/%s %d %d\n".formatted(f.kind(), district ? "district" : f.hilltop() ? "hilltop" : "shelf", p.getX(), p.getY(), p.getZ(),
                    f.host().a().id(), f.host().b().id(), f.kind().grade, distance, f.shapeCost()));
            helper.assertTrue(distance <= 2 * MountainFacilities.SEARCH_RADIUS && (district || f.host().guide().points().contains(f.junction().pos())),
                    "POI slipped off its Phase 2 spine");
        }
        g.dispose();
        save(image, "phase-3-facilities", report.toString());
        helper.assertTrue(plan.satellites().stream().anyMatch(s -> {
            var p = s.feeder().b().pos().atY(0);
            var host = s.facility().host();
            return Math.abs(Math.sqrt(p.distSqr(host.a().pos().atY(0))) - Math.sqrt(p.distSqr(host.b().pos().atY(0)))) < 2;
        }) && types.contains(MountainFacilities.Kind.HERB_GARDEN), "No Voronoi foot road or herb garden");
        helper.assertTrue(types.containsAll(List.of(MountainFacilities.Kind.ARENA, MountainFacilities.Kind.RESIDENCE)) && plan.satellites().size() >= 2, "Expected an arena and housing beyond the roadside bands");
        helper.assertTrue(plan.facilities().stream().anyMatch(MountainFacilities.Facility::hilltop), "A small summit should host a POI");
        helper.assertTrue(types.containsAll(List.of(MountainFacilities.Kind.COURT, MountainFacilities.Kind.GROTTO, MountainFacilities.Kind.LOOKOUT)),
                "The fixture needs courts, grottoes and overlooks: " + types);
        helper.assertTrue(plan.facilities().stream().mapToLong(MountainFacilities.Facility::shapeCost).sum() <= chosen.facilityBudget(), "POI budget overflow");
        helper.assertTrue(plan.edges().containsAll(network.edges()), "Placing facilities cannot move the spine");
        helper.assertTrue(plan.infill().size() >= 8, "Too few infill POIs");
        for (var infill : plan.infill()) for (var other : plan.facilities()) {
            if (other.node().equals(infill)) continue;
            double distance = Math.hypot(infill.pos().getX() - other.node().pos().getX(), infill.pos().getZ() - other.node().pos().getZ());
            helper.assertTrue(distance >= infill.radius() + other.node().radius() + 3, "Poisson hard-core radius was violated");
        }
        helper.succeed();
    }

    public static void phase4(GameTestHelper helper) {
        var view = terrain(snapshot(helper), REACH);
        var chosen = peaks(view);
        var facilities = MountainFacilities.place(view, network(view, chosen), chosen.facilityBudget());
        int loaded = helper.getLevel().getChunkSource().getLoadedChunksCount();
        var plan = MountainRoutes.route(view, facilities);
        drawRoutes(view, chosen, plan, "phase-4-routes");
        helper.assertTrue(plan.routes().stream().flatMap(r -> r.path().stream()).noneMatch(p -> p.layer() == MountainRoutes.Layer.TUNNEL),
                "Open-air routing produced a tunnel");
        profile(view, plan);
        helper.assertTrue(helper.getLevel().getChunkSource().getLoadedChunksCount() == loaded, "Routing loaded chunks");
        helper.assertTrue(plan.completeSpine(), "A MAIN edge failed: " + plan.unbuilt().stream().map(e -> e.a().id() + "->" + e.b().id()).toList());
        helper.assertTrue(!plan.crossings().isEmpty(), "Expected a grade-separated crossing on the real terrain fixture");
        helper.assertTrue(plan.crossings().stream().allMatch(c -> c.upper().getY() - c.lower().getY() >= 4 && c.upperLayer() != c.lowerLayer()), "Invalid separation");
        var bridge = MountainRoutes.Layer.BRIDGE;
        var grade = MountainTopology.Grade.TRAIL;
        var diagonal = List.of(new BlockPos(0, 0, 0), new BlockPos(1, 0, 0), new BlockPos(1, 0, 1), new BlockPos(2, 0, 1), new BlockPos(2, 0, 2));
        var shallow = List.of(new BlockPos(0, 0, 0), new BlockPos(1, 0, 0), new BlockPos(2, 0, 0), new BlockPos(2, 0, 1),
                new BlockPos(3, 0, 1), new BlockPos(4, 0, 1), new BlockPos(4, 0, 2));
        var elbow = List.of(new BlockPos(0, 0, 0), new BlockPos(1, 0, 0), new BlockPos(2, 0, 0), new BlockPos(2, 0, 1), new BlockPos(2, 0, 2));
        helper.assertTrue(MountainRoutes.straightBridges(route(diagonal, grade, bridge).path())
                        && MountainRoutes.straightBridges(route(diagonal.reversed(), grade, bridge).path())
                        && MountainRoutes.straightBridges(route(shallow, grade, bridge).path())
                        && !MountainRoutes.straightBridges(route(elbow, grade, bridge).path()),
                "Bridge alignment should accept a rasterized diagonal, but not a right-angle elbow");
        int connectedFacilities = 0;
        for (var route : plan.routes()) {
            helper.assertTrue(MountainRoutes.straightBridges(route.path()), "A generated bridge changed heading between landings");
            for (int i = 1; i < route.path().size(); i++) {
                var a = route.path().get(i - 1);
                var b = route.path().get(i);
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
        var connectedKinds = java.util.EnumSet.noneOf(MountainFacilities.Kind.class);
        for (var satellite : facilities.satellites()) {
            var feeder = plan.routes().stream().filter(r -> r.edge().equals(satellite.feeder())).findFirst();
            var terminal = plan.routes().stream().filter(r -> r.edge().equals(satellite.terminal())).findFirst();
            boolean shared = facilities.satellites().stream().anyMatch(s -> s != satellite && s.feeder().equals(satellite.feeder())
                    && plan.routes().stream().anyMatch(r -> r.edge().equals(s.terminal())));
            helper.assertTrue(feeder.isPresent() == (terminal.isPresent() || shared), "An incomplete district link was kept");
            var arrival = plan.routes().stream().filter(r -> r.edge().b().equals(satellite.facility().node())
                    && r.edge().a().type() != MountainTopology.Type.POI).findFirst();
            if (arrival.isEmpty()) continue;
            var first = feeder.orElseGet(arrival::orElseThrow).path();
            if (feeder.isPresent()) helper.assertTrue(first.getLast().pos().equals(terminal.orElseThrow().path().getFirst().pos()),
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
        var view = terrain(snapshot(helper), REACH);
        var chosen = peaks(view);
        var facilities = MountainFacilities.place(view, network(view, chosen), chosen.facilityBudget());
        var network = MountainRoutes.route(view, facilities);
        var level = helper.getLevel();
        var plan = MountainEarthworks.prepare(view, chosen, network, level.getStructureManager(), List.of(MountainSect.Peak.values()), SEED, 8, phaseMaterials(helper));
        var image = base(view);
        Graphics2D g = image.createGraphics();
        drawPeaks(view, g, chosen);
        var report = new StringBuilder("Peak writes %d/%d; facility writes %d/%d; hump cuts %d/%d of total road budget\n".formatted(
                plan.peaksUsed(), chosen.peakBudget(), plan.facilitiesUsed(), chosen.facilityBudget(), plan.roadsReserved(), chosen.roadBudget()));
        var kinds = java.util.EnumSet.noneOf(MountainFacilities.Kind.class);
        for (var run : plan.humps()) {
            g.setColor(Color.MAGENTA);
            g.fillRect(px(view, run.x()), pz(view, run.z()), 1, 1);
        }
        for (var site : plan.sites()) {
            if (site.kind() != null) kinds.add(site.kind());
            for (var run : site.runs()) {
                g.setColor(switch (run.material()) {
                    case AIR, FIT_CUT -> new Color(177, 112, 72);
                    case TERRACE -> new Color(117, 135, 112);
                    case COURTYARD -> new Color(173, 179, 192);
                    case COURTYARD_CAP -> Color.CYAN;
                    case COURTYARD_RAIL -> new Color(132, 54, 51);
                    case LINING -> Color.CYAN;
                    default -> new Color(165, 177, 152);
                });
                g.fillRect(px(view, run.x()), pz(view, run.z()), 1, 1);
            }
            var building = site.building();
            report.append("%d %s %s %s: %d writes\n".formatted(site.node().id(), site.kind(), site.node().pos(),
                    building == null ? "landform" : building.id(), site.volume()));
            if (building == null) continue;
            var b = building.bounds();
            g.setColor(Color.ORANGE);
            g.drawRect(px(view, b.minX()), pz(view, b.minZ()), px(view, b.maxX()) - px(view, b.minX()), pz(view, b.maxZ()) - pz(view, b.minZ()));
            g.setColor(Color.WHITE);
            line(view, g, building.door(), building.landing());
            helper.assertTrue(b.isInside(building.door()) && building.door().getY() == building.landing().getY(), "Template entrance is not aligned with approach");
        }
        for (var run : plan.retaining()) {
            g.setColor(run.material() == MountainWorks.Material.RETAINING_JOINT ? Color.YELLOW : Color.LIGHT_GRAY);
            g.fillRect(px(view, run.x()), pz(view, run.z()), 1, 1);
        }
        report.append("Retaining joints and slope facing: %d block writes in %d columns\n".formatted(
                plan.retaining().stream().mapToInt(MountainWorks.Run::volume).sum(), plan.retaining().size()));
        var caps = plan.sites().stream().flatMap(site -> site.runs().stream())
                .filter(run -> run.material() == MountainWorks.Material.COURTYARD_CAP).toList();
        g.setColor(Color.CYAN);
        for (var cap : caps) g.fillRect(px(view, cap.x()), pz(view, cap.z()), 1, 1);
        report.append("Offset railing coping: %d block writes\n".formatted(caps.size()));
        for (var node : plan.omitted()) report.append("Omitted: %s\n".formatted(node));
        g.dispose();
        save(image, "phase-5-earthworks", report.toString());
        helper.assertTrue(plan.complete(), "A required pad failed: " + plan.omitted());
        var hall = plan.sites().stream().filter(site -> site.node().type() == MountainTopology.Type.MAIN_HALL).findFirst().orElseThrow();
        helper.assertTrue(hall.building().id().equals(Sect.id("mountain/great_hall_1")), "Fixture should use the original two-tier main hall");
        var groups = new java.util.LinkedHashMap<MountainTopology.Node, List<MountainEarthworks.Site>>();
        for (var site : plan.sites()) if (site.building() != null) groups.computeIfAbsent(site.node(), ignored -> new java.util.ArrayList<>()).add(site);
        for (var node : network.facilities().topology().nodes()) {
            if (node.type() != MountainTopology.Type.PEAK && node.type() != MountainTopology.Type.MAIN_HALL) continue;
            var courts = groups.getOrDefault(node, List.of());
            helper.assertTrue(courts.size() >= (node.type() == MountainTopology.Type.MAIN_HALL ? 3 : 2), "Isolated building on peak " + node);
            if (node.type() == MountainTopology.Type.MAIN_HALL) {
                for (String family : List.of("rear_garden", "ancestral_hall"))
                    helper.assertTrue(courts.stream().anyMatch(site -> site.building().id().getPath().startsWith("mountain/" + family + "_")),
                            "Main summit is missing " + family);
            }
        }
        var apron = new HashSet<BlockPos>();
        var boxes = new java.util.ArrayList<net.minecraft.world.level.levelgen.structure.BoundingBox>();
        for (var site : plan.sites()) {
            if (site.building() == null) continue;
            var box = site.building().bounds();
            helper.assertTrue(boxes.stream().noneMatch(box::intersects), "Building envelopes overlap at " + box);
            boxes.add(box);
            var walk = site.localApproach();
            if (!walk.isEmpty()) {
                helper.assertTrue(apron.contains(walk.getFirst()) && walk.getLast().equals(site.building().landing()),
                        "Local trail misses the old apron or new landing: " + site.building().id());
                for (int i = 1; i < walk.size(); i++) {
                    var a = walk.get(i - 1);
                    var b = walk.get(i);
                    helper.assertTrue(Math.abs(a.getX() - b.getX()) + Math.abs(a.getZ() - b.getZ()) == 1 && Math.abs(a.getY() - b.getY()) <= 1,
                            "A peak-court trail has an unwalkable step");
                }
            }
            for (var run : site.runs()) if (run.material() == MountainWorks.Material.PAVING)
                apron.add(new BlockPos(run.x(), run.high(), run.z()));
        }
        var boundary = hall.building().bounds();
        var paving = new HashSet<Long>();
        for (var run : hall.runs()) {
            if (run.material() != MountainWorks.Material.COURTYARD) continue;
            helper.assertTrue(run.low() == hall.building().door().getY(), "Summit courtyard is not flat");
            paving.add(ChunkPos.pack(run.x(), run.z()));
        }
        for (int x : new int[]{boundary.minX() - 3, boundary.maxX() + 3})
            for (int z : new int[]{boundary.minZ() - 3, boundary.maxZ() + 3})
                helper.assertTrue(paving.contains(ChunkPos.pack(x, z)), "Main hall platform lost a rectangular corner");
        var rails = hall.runs().stream().filter(r -> r.material() == MountainWorks.Material.COURTYARD_RAIL).toList();
        var marbleId = net.minecraft.resources.Identifier.fromNamespaceAndPath("ultramarine", "white_marble_railing");
        helper.assertTrue(!rails.isEmpty() && rails.stream().allMatch(r ->
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(r.state().getBlock()).equals(marbleId)),
                "Main courtyard did not use white marble railings");
        var up = net.minecraft.world.level.block.state.properties.BlockStateProperties.UP;
        helper.assertTrue(rails.stream().anyMatch(r -> r.state().getValue(up)) && rails.stream().anyMatch(r -> !r.state().getValue(up)),
                "The courtyard needs both posts and uninterrupted railing panels");
        var ctx = net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext.fromLevel(level);
        var terrace = new MountainWorksPiece(hall.runs());
        helper.assertTrue(new MountainWorksPiece(terrace.createTag(ctx)).runs().equals(terrace.runs()),
                "Marble railing post/connection states did not survive serialization");
        for (var site : plan.sites()) for (var pos : site.localApproach())
            helper.assertTrue(plan.sites().stream().noneMatch(t -> t.runs().stream().anyMatch(r ->
                    r.material() == MountainWorks.Material.COURTYARD_RAIL && r.contains(pos.above()))), "Fence blocks a peak path");
        var templateBoxes = plan.sites().stream().filter(s -> s.building() != null).map(s -> s.building().bounds()).toList();
        for (var site : plan.sites()) for (var run : site.runs()) if (run.material() == MountainWorks.Material.COURTYARD_RAIL) {
            var p = new BlockPos(run.x(), run.low(), run.z());
            helper.assertTrue(templateBoxes.stream().noneMatch(box -> box.isInside(p)
                            || Direction.Plane.HORIZONTAL.stream().anyMatch(side -> box.isInside(p.relative(side)))),
                    "Terrace railing touches a planned building envelope: " + p);
        }
        helper.assertTrue(kinds.containsAll(List.of(MountainFacilities.Kind.ARENA, MountainFacilities.Kind.RESIDENCE, MountainFacilities.Kind.HERB_GARDEN, MountainFacilities.Kind.GROTTO)),
                "Missing built districts or grotto: " + kinds);
        helper.assertTrue(!plan.retaining().isEmpty(), "Missing retaining faces from real terrain bench cuts");
        helper.assertTrue(!caps.isEmpty(), "The courtyard fixture did not move any supported railing outward");
        for (var site : plan.sites()) for (var cap : site.runs()) if (cap.material() == MountainWorks.Material.COURTYARD_CAP) {
            var p = new BlockPos(cap.x(), cap.high(), cap.z());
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
        var piece = new MountainWorksPiece(plan.sites().getFirst().runs());
        var restored = new MountainWorksPiece(piece.createTag(ctx));
        helper.assertTrue(restored.runs().equals(piece.runs()) && restored.getBoundingBox().equals(piece.getBoundingBox()), "Earthwork instructions did not round trip");
        helper.succeed();
    }

    public static void terraceRailings(GameTestHelper helper) {
        var level = helper.getLevel();
        var anchor = helper.absolutePos(new BlockPos(2, 4, 2));
        var marble = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getOptional(
                Identifier.fromNamespaceAndPath("ultramarine", "white_marble_railing")).orElseThrow();
        var east = BlockStateProperties.EAST;
        var west = BlockStateProperties.WEST;
        var south = BlockStateProperties.SOUTH;
        var north = BlockStateProperties.NORTH;
        var up = BlockStateProperties.UP;
        var runs = new java.util.ArrayList<MountainWorks.Run>();
        for (int x = 0; x <= 8; x++) {
            var p = anchor.east(x);
            level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(p.north(), Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(p.south(), Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(p.below(), Blocks.AIR.defaultBlockState(), 2);
            if (x != 5) runs.add(new MountainWorks.Run(p.getX(), p.getZ(), p.getY() - 1, p.getY() - 1,
                    MountainWorks.Material.COURTYARD, Blocks.STONE_BRICKS.defaultBlockState()));
            if (x != 7) runs.add(new MountainWorks.Run(p.getX(), p.getZ(), p.getY(), p.getY(), MountainWorks.Material.COURTYARD_RAIL,
                    marble.defaultBlockState().setValue(north, false).setValue(south, x == 0).setValue(west, x > 0 && x < 7)
                            .setValue(east, x < 6).setValue(up, false)));
        }
        var corner = anchor.south();
        level.setBlock(corner.south(), Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(corner.west(), Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(anchor.west(), Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(corner.below(), Blocks.STONE_BRICKS.defaultBlockState(), 2);
        runs.add(new MountainWorks.Run(corner.getX(), corner.getZ(), corner.getY(), corner.getY(), MountainWorks.Material.COURTYARD_RAIL,
                marble.defaultBlockState().setValue(north, true).setValue(south, false).setValue(west, false).setValue(east, false)));
        var context = StructurePieceSerializationContext.fromLevel(level);
        var piece = new MountainWorksPiece(new MountainWorksPiece(runs).createTag(context));
        var bounds = BoundingBox.fromCorners(anchor.offset(-1, -1, -1), anchor.offset(9, 1, 2));
        var generator = level.getChunkSource().getGenerator();
        var chunk = ChunkPos.containing(anchor);
        piece.postProcess(level, level.structureManager(), generator, level.getRandom(), bounds, chunk, anchor);
        helper.assertTrue(level.getBlockState(anchor).isAir() && level.getBlockState(anchor.below()).is(Blocks.STONE_BRICKS),
                "Groundwork placed railings before the building pass");

        // These walls appear after groundwork, as they do when the templates are placed.
        level.setBlock(anchor.east(3).north(), Blocks.CALCITE.defaultBlockState(), 2);
        level.setBlock(anchor.east(4), Blocks.STONE_BRICK_WALL.defaultBlockState(), 2);
        var structure = level.registryAccess().lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("large_district"))).value();
        structure.afterPlace(level, level.structureManager(), generator, level.getRandom(), bounds, chunk, new PiecesContainer(List.of(piece)));
        var cornerRail = level.getBlockState(anchor);
        helper.assertTrue(cornerRail.is(marble) && cornerRail.getValue(up) && cornerRail.getValue(south) && cornerRail.getValue(east),
                "Exposed corner lost its post or connections: " + cornerRail);
        var panel = level.getBlockState(anchor.east());
        helper.assertTrue(panel.is(marble) && !panel.getValue(up) && panel.getValue(west) && panel.getValue(east),
                "Exposed straight rail lost its continuous panel: " + panel);
        var endpoint = level.getBlockState(anchor.east(2));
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
        var view = terrain(snapshot(helper), 32);
        int x = X, z = Z, low = view.sample(x + 1, z + 6) - 3;
        int footing = view.sample(x + 1, z + 12) - 4;
        var floor = MountainWorks.Material.COURTYARD;
        var paving = List.of(new MountainWorks.Run(x, z, low, low, floor),
                new MountainWorks.Run(x + 1, z, low + 3, low + 3, floor),
                new MountainWorks.Run(x, z + 6, low, low, floor),
                new MountainWorks.Run(x + 2, z + 6, low + 4, low + 4, floor),
                new MountainWorks.Run(x, z + 12, footing, footing, floor));
        var node = new MountainTopology.Node(0, MountainTopology.Type.PEAK, new BlockPos(x, low, z), 8);
        var sites = List.of(new MountainEarthworks.Site(node, null, null, paving, List.of()));
        var sealed = new HashSet<Long>();
        for (var run : paving) for (var dir : Direction.Plane.HORIZONTAL)
            sealed.add(ChunkPos.pack(run.x() + dir.getStepX(), run.z() + dir.getStepZ()));
        for (var run : paving) sealed.remove(ChunkPos.pack(run.x(), run.z()));
        for (int dz : new int[]{6, 12}) sealed.remove(ChunkPos.pack(x + 1, z + dz));
        var works = MountainRetainingWalls.plan(view, sites, sealed, 12);
        var joint = MountainWorks.Material.RETAINING_JOINT;
        var facing = MountainWorks.Material.RETAINING_FACING;
        helper.assertTrue(works.contains(new MountainWorks.Run(x + 1, z, low, low + 2, joint)),
                "Direct joint did not tie the lower floor to the underside of the upper shelf");
        helper.assertTrue(works.contains(new MountainWorks.Run(x + 1, z + 6, low, low + 3, joint)),
                "One-block seam was not keyed into the raised shelf");
        helper.assertTrue(works.contains(new MountainWorks.Run(x + 1, z + 12, footing, footing + 4, facing))
                        && works.stream().noneMatch(r -> sealed.contains(ChunkPos.pack(r.x(), r.z()))),
                "Cut face was missing or wall intruded on reserved approaches");
        helper.assertTrue(MountainRetainingWalls.plan(view, sites, sealed, 6).stream().mapToInt(MountainWorks.Run::volume).sum() <= 6,
                "Wall construction exceeded the hard budget");

        var level = helper.getLevel();
        var anchor = helper.absolutePos(new BlockPos(3, 3, 2));
        var heightFor = Map.of(z, low, z + 6, low, z + 12, footing);
        var placed = works.stream().map(r -> {
            int y = heightFor.get(r.z());
            return new MountainWorks.Run(anchor.getX(), anchor.getZ() + r.z() - z, anchor.getY() + r.low() - y,
                    anchor.getY() + r.high() - y, r.material());
        }).toList();
        var context = StructurePieceSerializationContext.fromLevel(level);
        var piece = new MountainWorksPiece(new MountainWorksPiece(placed).createTag(context));
        var bank = anchor.south(12);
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
        var access = helper.getLevel().registryAccess();
        return campusStructure(access).roadMaterials(access);
    }

    public static void phase6(GameTestHelper helper) {
        var noise = snapshot(helper);
        var view = terrain(noise, REACH);
        var chosen = peaks(view);
        var facilities = MountainFacilities.place(view, network(view, chosen), chosen.facilityBudget());
        var network = MountainRoutes.route(view, facilities);
        var palette = phaseMaterials(helper);
        var earth = MountainEarthworks.prepare(view, chosen, network, helper.getLevel().getStructureManager(), List.of(MountainSect.Peak.values()), SEED, 8, palette);
        var compiled = MountainRoadworks.compile(view, earth, chosen.roadBudget(), palette).orElseThrow();
        var lip = new MountainWorks.Run(-1, 0, 102, 102, MountainWorks.Material.PLINTH);
        var testDeck = new MountainWorks.Run(3, 0, 92, 92, MountainWorks.Material.DECK);
        var west = new SectHeightMap(new ChunkPos(-1, 0));
        var east = new SectHeightMap(new ChunkPos(0, 0));
        west.include(List.of(lip, testDeck));
        east.include(List.of(testDeck, lip));
        helper.assertTrue(west.height(-1, 0, 70) == 102 && east.height(0, 0, 70) >= 101
                && east.height(10, 0, 70) > 70 && east.height(15, 0, 70) == 70, "Broken district shoulder");
        helper.assertTrue(east.height(3, 0, 70) <= 88, "Filled under a bridge deck");
        east.include(List.of(new MountainWorks.Run(3, 0, 77, 77, MountainWorks.Material.PATH)));
        helper.assertTrue(east.height(3, 0, 70) == 77, "Lost the lower road at a crossing");
        MountainDebugData.phases(DEBUG, SEED, view, chosen, earth, compiled);
        var image = base(view);
        Graphics2D g = image.createGraphics();
        for (var run : compiled.runs()) {
            Color material = switch (run.material()) {
                case DECK, RAIL, PIER -> Color.CYAN;
                case LINING -> Color.MAGENTA;
                case PATH -> Color.YELLOW;
                case INFILL -> new Color(122, 236, 159);
                case PAVING, STAIRS_EAST, STAIRS_NORTH, STAIRS_SOUTH, STAIRS_WEST -> new Color(82, 157, 255);
                default -> null;
            };
            if (material == null) continue;
            g.setColor(material);
            g.fillRect(px(view, run.x()), pz(view, run.z()), 1, 1);
        }
        drawPeaks(view, g, chosen);
        for (var site : earth.sites()) if (site.kind() != null && !compiled.unserved().contains(site.node())) {
            g.setColor(Color.ORANGE);
            g.fillOval(px(view, site.node().pos().getX()) - 2, pz(view, site.node().pos().getZ()) - 2, 5, 5);
        }
        g.dispose();
        var report = new StringBuilder("Paving writes %d/%d; routes %d; unserved %d\n".formatted(
                compiled.volume(), chosen.roadBudget(), compiled.routes().size(), compiled.unserved().size()));
        for (var material : MountainWorks.Material.values()) report.append(material).append(": ")
                .append(compiled.runs().stream().filter(r -> r.material() == material).mapToInt(MountainWorks.Run::volume).sum()).append('\n');
        long slabs = compiled.runs().stream().filter(r -> r.state().getBlock() instanceof SlabBlock).count();
        long stairs = compiled.runs().stream().filter(r -> r.state().getBlock() instanceof StairBlock).count();
        long links = compiled.routes().stream().filter(r -> r.edge().grade() == MountainTopology.Grade.TRAIL
                && r.edge().a().type() == MountainTopology.Type.POI && r.edge().b().type() == MountainTopology.Type.POI).count();
        var crossings = MountainRoutes.crossings(compiled.routes());
        var crossingSites = new java.util.ArrayList<BlockPos>();
        for (var crossing : crossings) if (crossingSites.stream().noneMatch(p -> p.atY(0).distManhattan(crossing.upper().atY(0)) < 24))
            crossingSites.add(crossing.upper());
        report.append("Half steps: ").append(slabs).append("; stair fallbacks: ").append(stairs).append('\n');
        report.append("Built shortcuts: ").append(links).append("; separated crossing sites: ").append(crossingSites).append('\n');
        save(image, "phase-6-construction", report.toString());
        helper.assertTrue(slabs > stairs, "Expected half steps to replace the majority of stairs");
        long lamps = compiled.runs().stream().filter(r -> r.material() == MountainWorks.Material.LANTERN).count();
        helper.assertTrue(lamps > 0, "Missing roadside lamps");
        var supports = new java.util.HashSet<Long>();
        for (var r : compiled.runs()) if (r.material() == MountainWorks.Material.LAMP_BASE || r.material() == MountainWorks.Material.RAIL)
            supports.add(BlockPos.asLong(r.x(), r.high() + 1, r.z()));
        for (var r : compiled.runs()) if (r.material() == MountainWorks.Material.LANTERN)
            helper.assertTrue(supports.contains(BlockPos.asLong(r.x(), r.low(), r.z())), "Unsupported road lamp");
        helper.assertTrue(compiled.volume() + earth.roadsReserved() <= chosen.roadBudget(), "Roads exceeded their hard budget");
        helper.assertTrue(links >= 2, "Expected two completed path shortcuts, got " + links);
        helper.assertTrue(crossingSites.size() >= 2, "Expected two separate crossings to survive construction: " + crossingSites);
        for (var crossing : crossings) {
            int ground = crossing.lower().getY(), deck = crossing.upper().getY();
            switch (crossing.upperLayer()) {
                case BRIDGE -> assertMaterial(helper, compiled.runs(), crossing.upper(), MountainWorks.Material.DECK);
                case TUNNEL -> assertMaterial(helper, compiled.runs(), crossing.upper(), MountainWorks.Material.LINING);
                case GROUND -> {
                    // When two grades share a junction tread, the wider road owns its surface.
                    var role = compiled.runs().stream().filter(r -> r.contains(crossing.upper())).findFirst().orElseThrow().material();
                    helper.assertTrue(role == MountainWorks.Material.PAVING || role == MountainWorks.Material.PATH,
                            "Ground crossing lost its tread at " + crossing.upper());
                }
            }
            for (int y = ground + 1; y < Math.min(deck, ground + 4); y++)
                assertMaterial(helper, compiled.runs(), crossing.lower().atY(y), MountainWorks.Material.AIR);
        }
        // Independent section with a bridge over a buried path. Check actual written blocks after round trip.
        int x = X, z = Z, floor = view.sample(x, z) - 8;
        var tunnel = section(x, z, floor, false, MountainTopology.Grade.TRAIL, MountainRoutes.Layer.TUNNEL);
        var bridge = section(x, z, floor + 4, true, MountainTopology.Grade.BRANCH, MountainRoutes.Layer.BRIDGE);
        var work = MountainRoadworks.paving(view, List.of(tunnel, bridge), palette, Set.of(), Long.MAX_VALUE);
        var center = new BlockPos(x, floor, z);
        assertMaterial(helper, work, center, MountainWorks.Material.LINING);
        for (int i = 1; i <= 3; i++) assertMaterial(helper, work, center.above(i), MountainWorks.Material.AIR);
        assertMaterial(helper, work, center.above(4), MountainWorks.Material.DECK);
        var actual = helper.absolutePos(new BlockPos(1, 3, 1));
        var local = work.stream().filter(r -> r.x() == x && r.z() == z)
                .map(r -> new MountainWorks.Run(actual.getX(), actual.getZ(), actual.getY() + r.low() - floor,
                        actual.getY() + r.high() - floor, r.material(), r.state())).toList();
        var level = helper.getLevel();
        var ctx = net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext.fromLevel(level);
        var restored = new MountainWorksPiece(new MountainWorksPiece(local).createTag(ctx));
        for (int i = 0; i <= 4; i++) level.setBlock(actual.above(i), net.minecraft.world.level.block.Blocks.COBBLESTONE.defaultBlockState(), 2);
        restored.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), level.getRandom(),
                restored.getBoundingBox(), net.minecraft.world.level.ChunkPos.containing(actual), actual);
        helper.assertTrue(level.getBlockState(actual).is(palette.road().value().block()), "Tunnel floor not placed");
        for (int i = 1; i <= 3; i++) helper.assertTrue(level.isEmptyBlock(actual.above(i)), "Tunnel headroom blocked");
        helper.assertTrue(level.getBlockState(actual.above(4)).is(palette.bridge().value().block()), "Bridge deck not placed");
        var sectionImage = new BufferedImage(13 * 20, 11 * 20, BufferedImage.TYPE_INT_RGB);
        Graphics2D sectionView = sectionImage.createGraphics();
        for (int dx = -6; dx <= 6; dx++) for (int dy = -3; dy <= 7; dy++) {
            BlockPos cell = center.offset(dx, dy, 0);
            var material = work.stream().filter(r -> r.contains(cell)).findFirst().map(MountainWorks.Run::material).orElse(null);
            sectionView.setColor(material == null ? new Color(61, 60, 67) : switch (material) {
                case AIR, FIT_CUT -> new Color(30, 34, 43);
                case LINING -> new Color(149, 111, 185);
                case DECK, PIER -> new Color(99, 182, 225);
                default -> Color.GRAY;
            });
            sectionView.fillRect((dx + 6) * 20, (7 - dy) * 20, 19, 19);
        }
        sectionView.dispose();
        save(sectionImage, "phase-6-layer-fixture", "Synthetic orthogonal bridge and tunnel: floor gap 4; 3 empty blocks; lower floor and bridge deck verified in WorldGenLevel after NBT round trip.");
        helper.succeed();
    }

    public static void surfaceFit(GameTestHelper helper) {
        var level = helper.getLevel();
        var floor = helper.absolutePos(new BlockPos(2, 17, 2));
        var cut = floor.east();
        var protectedBlock = cut.above(4);
        var shelf = cut.east();
        var deep = floor.south();
        var road = deep.east();
        var stone = Blocks.STONE.defaultBlockState();
        var air = Blocks.AIR.defaultBlockState();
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
        var piece = new MountainWorksPiece(List.of(
                new MountainWorks.Run(floor.getX(), floor.getZ(), floor.getY() - 1, floor.getY() - 1, MountainWorks.Material.FIT_FOUNDATION),
                new MountainWorks.Run(shelf.getX(), shelf.getZ(), shelf.getY() - 6, shelf.getY() - 1, MountainWorks.Material.FIT_FOUNDATION),
                new MountainWorks.Run(deep.getX(), deep.getZ(), deep.getY() - 1, deep.getY() - 1, MountainWorks.Material.FIT_FOUNDATION),
                new MountainWorks.Run(road.getX(), road.getZ(), road.getY() - 1, road.getY() - 1, MountainWorks.Material.ROAD_FOOTING),
                new MountainWorks.Run(cut.getX(), cut.getZ(), cut.getY() + 1, cut.getY() + 1, MountainWorks.Material.FIT_CUT)));
        var codec = StructurePieceSerializationContext.fromLevel(level);
        var restored = new MountainWorksPiece(piece.createTag(codec));
        var box = restored.getBoundingBox();
        for (var chunk : ChunkPos.rangeClosed(ChunkPos.containing(new BlockPos(box.minX(), box.minY(), box.minZ())),
                ChunkPos.containing(new BlockPos(box.maxX(), box.maxY(), box.maxZ()))).toList()) {
            var local = new BoundingBox(chunk.getMinBlockX(), box.minY(), chunk.getMinBlockZ(),
                    chunk.getMaxBlockX(), box.maxY(), chunk.getMaxBlockZ());
            restored.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), level.getRandom(), local, chunk, floor);
        }
        for (int i = 1; i <= 4; i++) helper.assertTrue(level.getBlockState(floor.below(i)).is(Blocks.STONE), "Missing fitted footing");
        for (int i = 1; i <= 3; i++) helper.assertTrue(level.isEmptyBlock(cut.above(i)), "Terrain blocks the fitted clearance");
        helper.assertTrue(level.getBlockState(protectedBlock).is(Blocks.STONE_BRICKS), "Optional terrain fitting cut masonry");
        for (int i = 1; i <= 2; i++) helper.assertTrue(level.getBlockState(shelf.below(i)).is(Blocks.STONE), "Fitted footing did not reach the actual support");
        helper.assertTrue(level.getBlockState(shelf.below(3)).is(Blocks.STONE_BRICKS) && level.isEmptyBlock(shelf.below(4)),
                "Fitting must stop at the existing support instead of filling below it");
        for (int i = 2; i <= 11; i++) helper.assertTrue(level.isEmptyBlock(deep.below(i)), "Fitting went into a deep cave");
        for (int i = 1; i <= 12; i++) helper.assertTrue(level.getBlockState(road.below(i)).is(Blocks.STONE), "Ground road left floating above its support");
        helper.assertTrue(level.getBlockState(road.below(13)).is(Blocks.STONE_BRICKS), "Road fitting replaced its own support");
        var limited = new MountainWorksPiece(List.of(new MountainWorks.Run(cut.getX(), cut.getZ(), cut.getY() + 1, cut.getY() + 1, MountainWorks.Material.FIT_CUT))).createTag(codec);
        limited.putLong("fit_budget", 1);
        for (int i = 1; i <= 3; i++) level.setBlock(cut.above(i), Blocks.SNOW_BLOCK.defaultBlockState(), 2);
        var capped = new MountainWorksPiece(limited);
        capped.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), level.getRandom(), capped.getBoundingBox(), ChunkPos.containing(cut), cut);
        helper.assertTrue(level.isEmptyBlock(cut.above(2)) && level.getBlockState(cut.above(3)).is(Blocks.SNOW_BLOCK), "Extra cutting exceeded saved allowance");
        // Clip the real hall to individual columns so the test does not touch adjacent fixtures.
        var rotation = Rotation.CLOCKWISE_90;
        var samples = List.of(new BlockPos(17, 2, 24), new BlockPos(10, 2, 16), new BlockPos(9, 2, 16));
        var expected = List.of(Blocks.PRISMARINE_BRICKS, Blocks.SEA_LANTERN, Blocks.WATER);
        for (int i = 0; i < samples.size(); i++) {
            var point = floor.above(4).east(i);
            var origin = point.subtract(samples.get(i).rotate(rotation));
            var hall = MountainHall.onPlatform(level.getStructureManager(), Sect.id("mountain/great_hall_1"), origin, rotation, null, null);
            var shell = new MountainHall(level.getStructureManager(), hall.createTag(codec));
            for (int dy = 0; dy <= 2; dy++) level.setBlock(point.below(dy), Blocks.PRISMARINE_BRICKS.defaultBlockState(), 2);
            shell.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), level.getRandom(),
                    BoundingBox.fromCorners(point.below(2), point), ChunkPos.containing(point), point);
            helper.assertTrue(level.getBlockState(point).is(expected.get(i)), "Incorrect hall overlay at " + samples.get(i));
            helper.assertTrue(level.getBlockState(point.below()).is(Blocks.PRISMARINE_BRICKS)
                    && level.getBlockState(point.below(2)).is(Blocks.PRISMARINE_BRICKS), "Template overwrote prepared footing");
        }
        helper.succeed();
    }

    public static void roadFinish(GameTestHelper helper) {
        var noise = snapshot(helper);
        var view = terrain(noise, 64);
        var palette = overridePalette(helper);
        var grade = MountainTopology.Grade.TRAIL;
        var ground = MountainRoutes.Layer.GROUND;
        // Find a dry, nearly level strip in the pure noise survey for the side-by-side road fixture.
        BlockPos slot = null;
        for (int z = Z - 54; z <= Z + 54 && slot == null; z++) for (int x = X - 54; x <= X + 54; x++) {
            int floor = view.sample(x, z);
            boolean flat = true;
            for (int dx = -4; dx <= 4; dx++) for (int dz = -2; dz <= 2; dz++) {
                int natural = view.sample(x + dx, z + dz);
                flat &= Math.abs(floor - natural) <= 2 && view.fluid(x + dx, z + dz) <= natural;
            }
            if (flat) { slot = new BlockPos(x, floor, z); break; }
        }
        if (slot == null) throw new AssertionError("No dry strip in the gap fixture");
        BlockPos gap = slot;
        var parallel = List.of(-2, 1).stream().map(dz -> route(IntStream.rangeClosed(-4, 4)
                .mapToObj(dx -> gap.offset(dx, 0, dz)).toList(), grade, ground)).toList();
        var unfilled = MountainRoadworks.paving(view, parallel, palette, Set.of(), 0);
        var smoothed = MountainRoadworks.paving(view, parallel, palette, Set.of(), Long.MAX_VALUE);
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz : new int[]{-2, -1, 1, 2}) assertMaterial(helper, unfilled, gap.offset(dx, 0, dz), MountainWorks.Material.PATH);
        }
        helper.assertTrue(smoothed.stream().filter(r -> r.material() == MountainWorks.Material.INFILL).count() == 9,
                "The nine-column gap should be filled without widening its outside edges");
        for (int dx = -4; dx <= 4; dx++) assertMaterial(helper, smoothed, gap.offset(dx, 0, 0), MountainWorks.Material.INFILL);
        helper.assertTrue(smoothed.stream().noneMatch(r -> r.contains(gap.north(3)) || r.contains(gap.south(3))), "Infill widened the outside edges");
        long baseVolume = unfilled.stream().mapToLong(MountainWorks.Run::volume).sum();
        helper.assertTrue(MountainRoadworks.paving(view, parallel, palette, Set.of(), baseVolume).equals(unfilled),
                "Infill was emitted without budget");
        var blocked = MountainRoadworks.paving(view, parallel, palette, Set.of(ChunkPos.pack(gap.getX(), gap.getZ())), Long.MAX_VALUE);
        helper.assertTrue(blocked.stream().noneMatch(r -> r.contains(gap)), "Infill covered a reserved site");
        var elevated = route(List.of(gap.north().above(4), gap.above(4), gap.south().above(4)), grade, MountainRoutes.Layer.BRIDGE);
        var separated = MountainRoadworks.paving(view, List.of(parallel.getFirst(), parallel.getLast(), elevated), palette, Set.of(), Long.MAX_VALUE);
        assertMaterial(helper, separated, gap.above(4), MountainWorks.Material.DECK);
        helper.assertTrue(separated.stream().noneMatch(r -> r.material() == MountainWorks.Material.INFILL && r.contains(gap)),
                "Infill extended a ground road beneath a layer transition");
        var mismatched = route(parallel.getLast().path().stream().map(p -> p.pos().above(2)).toList(), grade, ground);
        helper.assertTrue(MountainRoadworks.paving(view, List.of(parallel.getFirst(), mismatched), palette, Set.of(), Long.MAX_VALUE)
                .stream().noneMatch(r -> r.material() == MountainWorks.Material.INFILL), "Infill joined mismatched elevations");

        // An isolated rise gets a half slab; only the middle of a two-block climb needs stairs.
        int[] heights = {0, 0, 1, 1, 1, 2, 3, 3};
        var points = IntStream.range(0, heights.length).mapToObj(i -> gap.offset(i, heights[i], 10)).toList();
        var ramp = route(points, grade, ground);
        int deckY = Math.max(gap.getY(), view.sample(gap.getX() + 3, gap.getZ() + 15)) + 5;
        var span = section(gap.getX() + 3, gap.getZ() + 15, deckY, true, MountainTopology.Grade.BRANCH, MountainRoutes.Layer.BRIDGE);
        var works = MountainRoadworks.paving(view, List.of(ramp, span), palette, Set.of(), Long.MAX_VALUE);
        helper.assertTrue(works.stream().filter(r -> r.state().getBlock() instanceof StairBlock).count() == 2,
                "A stair was used where a slab could have met both ends");
        var level = helper.getLevel();
        var context = StructurePieceSerializationContext.fromLevel(level);
        var anchor = helper.absolutePos(new BlockPos(1, 2, 3));
        var translated = works.stream().map(r -> new MountainWorks.Run(anchor.getX() + r.x() - gap.getX(),
                anchor.getZ() + r.z() - gap.getZ() - 10, anchor.getY() + r.low() - gap.getY(),
                anchor.getY() + r.high() - gap.getY(), r.material(), r.state())).toList();
        var piece = new MountainWorksPiece(translated);
        var saved = piece.createTag(context);
        var restored = new MountainWorksPiece(saved);
        helper.assertTrue(restored.runs().equals(translated), "Custom materials or slab/stair properties lost in NBT");
        restored.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), level.getRandom(),
                restored.getBoundingBox(), ChunkPos.containing(anchor), anchor);
        helper.assertTrue(level.getBlockState(anchor).is(Blocks.PRISMARINE_BRICKS), "Custom path paving not placed");
        var slab = level.getBlockState(anchor.offset(2, 1, 0));
        helper.assertTrue(slab.is(Blocks.PRISMARINE_BRICK_SLAB) && slab.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.BOTTOM,
                "First ascent is not a half step of the tagged material");
        var stair = level.getBlockState(anchor.offset(5, 2, 0));
        helper.assertTrue(stair.is(Blocks.PRISMARINE_BRICK_STAIRS) && stair.getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.EAST,
                "Fallback stair is not aligned with the ascent");
        var deck = anchor.offset(3, deckY - gap.getY(), 5);
        var actualDeck = level.getBlockState(deck);
        var actualRail = level.getBlockState(deck.north().above());
        var actualPier = level.getBlockState(deck.below());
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
            for (int dy = 1; dy <= 3; dy++) helper.assertTrue(level.isEmptyBlock(pos.above(dy)), "Road headroom blocked");
            previous = east;
        }
        // A manually encoded v1 ordinal must not be re-themed when loaded by the new piece reader.
        saved.putInt("works_version", 1);
        saved.remove("palette");
        saved.putIntArray("columns", new int[]{anchor.getX(), anchor.getZ(), anchor.getY(), anchor.getY(), 12});
        var legacy = new MountainWorksPiece(saved).runs().getFirst().state();
        helper.assertTrue(legacy.is(Blocks.STONE_BRICK_STAIRS) && legacy.getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.EAST,
                "Legacy stair ordinal did not decode to its original block state");
        drawRoadFinish(gap, unfilled, smoothed, heights, anchor, helper);
        helper.succeed();
    }

    private static MountainRoadMaterials overridePalette(GameTestHelper helper) {
        var loaded = helper.getLevel().registryAccess();
        var codec = LargeSectStructure.CODEC.codec();
        var baseOps = loaded.createSerializationContext(JsonOps.INSTANCE);
        var primary = campusStructure(loaded);
        var definition = codec.encodeStart(baseOps, primary).getOrThrow().getAsJsonObject();
        helper.assertTrue(JsonParser.parseString("""
                {"road":"sect:weathered_stone","bridge":"sect:spruce"}
                """).equals(definition.remove("road_materials")), "Built-in palette should encode as registry IDs");
        helper.assertTrue(codec.parse(baseOps, definition).getOrThrow().roadMaterials(loaded).equals(primary.roadMaterials(loaded)),
                "Old structures without road_materials should resolve the default holders");

        var registry = new MappedRegistry<MaterialSet>(MaterialSet.REGISTRY, Lifecycle.stable());
        var road = new MaterialSet(Blocks.PRISMARINE, Blocks.PRISMARINE_BRICKS, Blocks.PRISMARINE_BRICK_SLAB,
                Blocks.PRISMARINE_BRICK_STAIRS, Blocks.DARK_OAK_FENCE, List.of());
        var bridge = new MaterialSet(Blocks.ACACIA_LOG, Blocks.ACACIA_PLANKS, Blocks.ACACIA_SLAB,
                Blocks.ACACIA_STAIRS, Blocks.ACACIA_FENCE, List.of());
        var r = registry.register(ResourceKey.create(MaterialSet.REGISTRY, Identifier.fromNamespaceAndPath("probe", "road")), road, RegistrationInfo.BUILT_IN);
        var b = registry.register(ResourceKey.create(MaterialSet.REGISTRY, Identifier.fromNamespaceAndPath("probe", "bridge")), bridge, RegistrationInfo.BUILT_IN);
        var entry = new RegistryAccess.RegistryEntry<>(MaterialSet.REGISTRY, registry.freeze());
        var access = new RegistryAccess.ImmutableRegistryAccess(loaded.registries()
                .map(other -> other.key().equals(MaterialSet.REGISTRY) ? entry : other));
        var ops = access.createSerializationContext(JsonOps.INSTANCE);
        var references = JsonParser.parseString("""
                {"road":"probe:road","bridge":"probe:bridge"}
                """).getAsJsonObject();
        definition.add("road_materials", references);
        var configured = codec.parse(ops, definition).getOrThrow();
        var materials = configured.roadMaterials(access);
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

    private static void drawRoadFinish(BlockPos gap, List<MountainWorks.Run> before, List<MountainWorks.Run> after,
                                       int[] heights, BlockPos anchor, GameTestHelper helper) {
        var image = new BufferedImage(252, 355, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        g.setColor(new Color(32, 40, 46));
        g.fillRect(0, 0, image.getWidth(), image.getHeight());
        int row = 0;
        for (var batch : List.of(before, after)) {
            g.setColor(Color.WHITE);
            g.drawString(row == 0 ? "Original road footprint" : "Local infill (green)", 18, row + 19);
            for (int dz = -2; dz <= 2; dz++) for (int dx = -4; dx <= 4; dx++) {
                BlockPos p = gap.offset(dx, 0, dz);
                var material = batch.stream().filter(r -> r.contains(p)).findFirst().map(MountainWorks.Run::material).orElse(null);
                g.setColor(material == MountainWorks.Material.INFILL ? new Color(122, 236, 159)
                        : material == MountainWorks.Material.PATH ? new Color(126, 160, 175) : new Color(64, 80, 66));
                g.fillRect(18 + (dx + 4) * 24, row + 26 + (dz + 2) * 16, 23, 15);
            }
            row += 108;
        }
        g.setColor(Color.WHITE);
        g.drawString("Placed tread collision profile", 18, 245);
        for (int i = 0; i < heights.length; i++) {
            var pos = anchor.offset(i, heights[i], 0);
            var state = helper.getLevel().getBlockState(pos);
            g.setColor(state.getBlock() instanceof SlabBlock ? new Color(122, 236, 159)
                    : state.getBlock() instanceof StairBlock ? Color.ORANGE : new Color(126, 160, 175));
            for (var box : state.getCollisionShape(helper.getLevel(), pos).toAabbs()) {
                if (box.minZ >= .5 || box.maxZ <= .5) continue;
                g.fillRect(18 + i * 24 + (int) (box.minX * 24), 350 - (heights[i] * 24 + (int) (box.maxY * 24)),
                        (int) ((box.maxX - box.minX) * 24), (int) ((box.maxY - box.minY) * 24));
            }
        }
        g.dispose();
        save(image, "phase-6-road-finish", "Nine-column dry gap, registry-referenced paving, slab-first stepping, and collision proof after NBT.");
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
        var level = helper.getLevel();
        var access = level.registryAccess();
        var generator = CultivationRealmGameTests.defaultGenerator(helper);
        var settings = generator.generatorSettings().value();
        var random = RandomState.create(settings, access.lookupOrThrow(Registries.NOISE), seed);
        var state = generator.createState(access.lookupOrThrow(Registries.STRUCTURE_SET), random, seed);
        var settlements = generator.settlements(access, state);
        var height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
        var structures = access.lookupOrThrow(Registries.STRUCTURE);
        Structure primary = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id(id))).value();
        Structure district = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id(id + "_district"))).value();
        var serialization = StructurePieceSerializationContext.fromLevel(level);
        var starts = new java.util.ArrayList<StructureStart>();
        int loaded = level.getChunkSource().getLoadedChunksCount();
        int reach = ((com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure) primary).campusReach();
        int step = MountainSect.SECTOR_CHUNKS;
        int anchorReach = Math.floorDiv(reach, step * 16) * step;
        // Even an indirect survey of the actual winning root must stop before the campus supplier.
        var templates = level.getStructureManager();
        var survey = generator.forRoadPlanning().settlements(access, state);
        var worker = generator.priority().atlasWorker("Atlas campus test");
        try {
            var deferred = worker.submit(() -> {
                try {
                    survey.sect(primary, root, height, templates);
                    return false;
                } catch (WorldgenPriority.Deferred ignored) {
                    return true;
                }
            });
            helper.assertTrue(deferred.get(15, java.util.concurrent.TimeUnit.SECONDS), "Atlas resolved a mountain construction plan");
        } catch (Exception e) {
            throw new AssertionError(e);
        } finally {
            worker.shutdownNow();
        }
        long began = System.nanoTime();
        var splits = MountainProfile.capture(() -> {
            for (int dz = -anchorReach; dz <= anchorReach; dz += step) for (int dx = -anchorReach; dx <= anchorReach; dx += step) {
                var chunk = new ChunkPos(root.x() + dx, root.z() + dz);
                var choice = settlements.sect(chunk.equals(root) ? primary : district, chunk, height, level.getStructureManager());
                if (choice.isEmpty()) continue;
                var chosen = choice.orElseThrow();
                var start = new StructureStart(chosen.structure(), chunk, 0, chosen.pieces());
                var restored = StructureStart.loadStaticStart(serialization, start.createTag(serialization, chunk), seed);
                helper.assertTrue(restored != null && restored.isValid() && restored.getPieces().getFirst() instanceof MountainWorksPiece,
                        "Expected a persisted construction plan in " + chunk);
                var land = (MountainWorksPiece) restored.getPieces().getFirst();
                var floors = new java.util.HashSet<Long>();
                for (var piece : restored.getPieces()) {
                    if (piece instanceof MountainWorksPiece works) for (var run : works.runs()) {
                        if (run.material() == MountainWorks.Material.PLINTH) floors.add(BlockPos.asLong(run.x(), run.low(), run.z()));
                    }
                    if (piece instanceof MountainHall hall) {
                        var box = hall.getBoundingBox();
                        for (int x = box.minX(); x <= box.maxX(); x++) for (int z = box.minZ(); z <= box.maxZ(); z++)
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
        var timing = new StringBuilder("root_x,root_z,attempt,phase,part,nanos\n");
        for (var part : splits) timing.append("%d,%d,%d,%d,%s,%d%n".formatted(part.root().x(), part.root().z(),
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
        var manager = new StructureManager(level, new WorldOptions(seed, true, false), null);
        var containers = PalettedContainerFactory.create(access);
        for (var expected : List.of(starts.stream().filter(s -> s.getChunkPos().equals(root)).findFirst().orElseThrow(),
                starts.stream().filter(s -> !s.getChunkPos().equals(root)).findFirst().orElseThrow())) {
            var chunk = new ProtoChunk(expected.getChunkPos(), UpgradeData.EMPTY, height, containers, null);
            generator.createStructures(access, state, manager, chunk, level.getStructureManager(), ContinentId.DEFAULT_DIMENSION);
            var generated = chunk.getStartForStructure(expected.getStructure());
            helper.assertTrue(generated != null && generated.isValid() && generated.getPieces().size() == expected.getPieces().size(),
                    "The real generator did not register the loaded structure plan at " + expected.getChunkPos());
        }
        var pieces = starts.stream().flatMap(start -> start.getPieces().stream()).toList();
        var probeManager = new StructureManager(level, new WorldOptions(seed, true, false), null) {
            @Override
            public List<StructureStart> startsForStructure(ChunkPos pos, java.util.function.Predicate<Structure> filter) {
                return List.of();
            }

            @Override
            public void fillStartsForStructure(Structure structure, it.unimi.dsi.fastutil.longs.LongSet refs,
                                               java.util.function.Consumer<StructureStart> visitor) {
                for (var start : starts) if (start.getStructure() == structure && refs.contains(start.getChunkPos().pack()))
                    visitor.accept(start);
            }
        };
        for (var role : List.of(MountainWorks.Material.PLINTH, MountainWorks.Material.PAVING)) {
            var run = pieces.stream().filter(MountainWorksPiece.class::isInstance).map(MountainWorksPiece.class::cast)
                    .filter(w -> w.road() == (role == MountainWorks.Material.PAVING)).flatMap(w -> w.runs().stream())
                    .filter(r -> r.material() == role).findFirst().orElseThrow();
            var point = new BlockPos(run.x(), run.high(), run.z());
            var pos = ChunkPos.containing(point);
            var chunk = new ProtoChunk(pos, UpgradeData.EMPTY, height, containers, null);
            helper.assertTrue(SectHeightMap.collect(chunk, probeManager) == null,
                    "An unreferenced candidate altered terrain");
            for (var start : starts) if (start.getBoundingBox().intersects(pos.getMinBlockX(), pos.getMinBlockZ(), pos.getMaxBlockX(), pos.getMaxBlockZ()))
                chunk.addReferenceForStructure(start.getStructure(), start.getChunkPos().pack());
            generator.fillFromNoise(net.minecraft.world.level.levelgen.blending.Blender.empty(), random, probeManager, chunk).join();
            helper.assertTrue(chunk.getBlockState(point).isSolid() && chunk.getBlockState(point.above()).isAir(),
                    "Noise did not meet " + role + " at " + point + ": " + chunk.getBlockState(point) + "/" + chunk.getBlockState(point.above()));
        }
        var rootWorks = (MountainWorksPiece) starts.stream().filter(s -> s.getChunkPos().equals(root)).findFirst().orElseThrow().getPieces().getFirst();
        helper.assertTrue(rootWorks.hasCampusGate() && pieces.stream().anyMatch(piece -> piece instanceof MountainHall hall
                && hall.isGate() && hall.getBoundingBox().isInside(rootWorks.getLocatorPosition())), "Root must locate the gate after NBT round-trip");
        long roads = pieces.stream().filter(piece -> piece instanceof MountainWorksPiece works && works.road()).count();
        var labels = pieces.stream().filter(MountainHall.class::isInstance).map(MountainHall.class::cast)
                .filter(MountainHall::hasPeakName).map(h -> h.createTag(serialization).getStringOr("peak_name", "")).toList();
        boolean plains = mode.equals("plains");
        helper.assertTrue(!labels.isEmpty() && labels.stream().allMatch(label -> label.endsWith(plains ? "部" : "峰")),
                "Unexpected " + mode + " labels: " + labels);
        if (plains) {
            var levels = new java.util.HashMap<Long, Integer>();
            for (var piece : pieces) if (piece instanceof MountainWorksPiece works && works.road()) {
                for (var run : works.runs()) {
                    if (run.material() != MountainWorks.Material.PATH && run.material() != MountainWorks.Material.PAVING
                            && run.material() != MountainWorks.Material.DECK && run.material() != MountainWorks.Material.INFILL) continue;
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
        var bounds = net.minecraft.world.level.levelgen.structure.BoundingBox.encapsulatingBoxes(starts.stream().map(StructureStart::getBoundingBox).toList()).orElseThrow();
        var image = new BufferedImage(1 + bounds.getXSpan() / 2, 1 + bounds.getZSpan() / 2, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(32, 42, 47));
        g.fillRect(0, 0, image.getWidth(), image.getHeight());
        for (var start : starts) {
            var box = start.getBoundingBox();
            g.setColor(Color.GRAY);
            g.drawRect((box.minX() - bounds.minX()) / 2, (box.minZ() - bounds.minZ()) / 2, box.getXSpan() / 2, box.getZSpan() / 2);
        }
        for (var piece : pieces) {
            if (piece instanceof MountainWorksPiece works) for (var run : works.runs()) {
                Color material = switch (run.material()) {
                    case DECK -> Color.CYAN;
                    case PATH -> Color.YELLOW;
                    case INFILL -> new Color(122, 236, 159);
                    case LINING -> Color.MAGENTA;
                    case PAVING, STAIRS_NORTH, STAIRS_SOUTH, STAIRS_WEST, STAIRS_EAST -> new Color(92, 144, 238);
                    case LANDSCAPE -> new Color(74, 170, 102);
                    case COURTYARD -> new Color(173, 179, 192);
                    case COURTYARD_RAIL -> new Color(132, 54, 51);
                    default -> null;
                };
                if (material == null) continue;
                g.setColor(material);
                g.fillRect((run.x() - bounds.minX()) / 2, (run.z() - bounds.minZ()) / 2, 1, 1);
            }
            if (piece instanceof MountainHall hall) {
                var box = hall.getBoundingBox();
                g.setColor(hall.isGate() ? Color.RED : Color.ORANGE);
                g.drawRect((box.minX() - bounds.minX()) / 2, (box.minZ() - bounds.minZ()) / 2, box.getXSpan() / 2, box.getZSpan() / 2);
            }
        }
        g.dispose();
        var plants = pieces.stream().filter(MountainWorksPiece.class::isInstance).map(MountainWorksPiece.class::cast)
                .filter(p -> !p.runs().isEmpty() && p.runs().getFirst().material() == MountainWorks.Material.LANDSCAPE).toList();
        var occupied = new HashSet<Long>();
        for (var piece : pieces) {
            if (piece instanceof MountainWorksPiece w && !plants.contains(w)) for (var run : w.runs())
                occupied.add(ChunkPos.pack(run.x(), run.z()));
            if (piece instanceof MountainHall h) {
                var box = h.getBoundingBox();
                for (int x = box.minX(); x <= box.maxX(); x++) for (int z = box.minZ(); z <= box.maxZ(); z++) occupied.add(ChunkPos.pack(x, z));
            }
        }
        int spruce = 0, oak = 0, bamboo = 0;
        for (var plant : plants) {
            helper.assertTrue(plant.runs().stream().noneMatch(r -> occupied.contains(ChunkPos.pack(r.x(), r.z()))), "Planting overlaps construction");
            var stem = plant.runs().getFirst().state();
            if (stem.is(net.minecraft.world.level.block.Blocks.SPRUCE_LOG)) spruce++;
            if (stem.is(net.minecraft.world.level.block.Blocks.OAK_LOG)) oak++;
            if (stem.is(net.minecraft.world.level.block.Blocks.BAMBOO)) bamboo++;
        }
        int sets = plants.size() / 10;
        helper.assertTrue(sets > 0 && spruce >= 7 * sets && spruce <= 7 * (sets + 1)
                && oak >= 2 * sets && oak <= 2 * (sets + 1) && bamboo >= sets && bamboo <= sets + 1
                && spruce + oak + bamboo == plants.size(), "Planting plan did not preserve 7:2:1: " + List.of(spruce, oak, bamboo));
        String roster = pieces.stream().filter(MountainHall.class::isInstance).map(MountainHall.class::cast)
                .map(h -> h.createTag(serialization).getStringOr("Template", "?") + " " + h.getBoundingBox().getCenter().toShortString()
                        + " " + h.getBoundingBox().minY() + " " + h.hasPeakName() + " " + h.createTag(serialization).getStringOr("Rot", "?"))
                .collect(java.util.stream.Collectors.joining("\n"));
        MountainDebugData.campus(DEBUG, output, seed, root, bounds, starts, serialization);
        save(image, "campus-" + output, "Root %s; %d starts; %d road pieces; %d buildings; footprint %d × %d; planting %d spruce / %d oak / %d bamboo\n%s"
                .formatted(root, starts.size(), roads, buildings, bounds.getXSpan(), bounds.getZSpan(), spruce, oak, bamboo, roster));
        helper.succeed();
    }

    private static MountainRoutes.Route section(int x, int z, int y, boolean eastWest,
                                                MountainTopology.Grade grade, MountainRoutes.Layer layer) {
        return route(IntStream.rangeClosed(-6, 6).mapToObj(i -> new BlockPos(x + (eastWest ? i : 0), y, z + (eastWest ? 0 : i)))
                .toList(), grade, layer);
    }

    private static MountainRoutes.Route route(List<BlockPos> positions, MountainTopology.Grade grade, MountainRoutes.Layer layer) {
        var points = positions.stream().map(pos -> new MountainRoutes.Point(pos, layer, grade)).toList();
        var a = new MountainTopology.Node(100, MountainTopology.Type.JUNCTION, points.getFirst().pos(), 0);
        var b = new MountainTopology.Node(101, MountainTopology.Type.JUNCTION, points.getLast().pos(), 0);
        return new MountainRoutes.Route(new MountainTopology.Edge(a, b, grade,
                new MountainPeaks.Coarse(List.of(a.pos(), b.pos()), points.size() - 1)), points, points.size() - 1);
    }

    private static void assertMaterial(GameTestHelper helper, List<MountainWorks.Run> runs, BlockPos p, MountainWorks.Material material) {
        var actual = runs.stream().filter(r -> r.contains(p)).findFirst().map(MountainWorks.Run::material).orElse(null);
        helper.assertTrue(actual == material || material == MountainWorks.Material.AIR && actual == MountainWorks.Material.FIT_CUT,
                "Expected " + material + " at " + p + ", got " + actual);
    }

    private static void drawRoutes(TerrainView view, MountainPeaks.Selection chosen, MountainRoutes.Plan plan, String filename) {
        var image = base(view);
        Graphics2D g = image.createGraphics();
        drawPeaks(view, g, chosen);
        var report = new StringBuilder("grade edge length / ground bridge tunnel / cost\n");
        for (var route : plan.routes()) {
            var points = route.path();
            for (int i = 1; i < points.size(); i++) {
                var point = points.get(i);
                g.setColor(layerColor(point));
                g.setStroke(new BasicStroke(point.grade() == MountainTopology.Grade.MAIN ? 3 : 2));
                line(view, g, points.get(i - 1).pos(), point.pos());
            }
            report.append("%s %d->%d %d / %d %d %d / %.1f\n".formatted(route.edge().grade(), route.edge().a().id(), route.edge().b().id(), points.size(),
                    points.stream().filter(p -> p.layer() == MountainRoutes.Layer.GROUND).count(), points.stream().filter(p -> p.layer() == MountainRoutes.Layer.BRIDGE).count(),
                    points.stream().filter(p -> p.layer() == MountainRoutes.Layer.TUNNEL).count(), route.cost()));
        }
        for (var c : plan.crossings()) {
            label(view, g, c.upper(), Color.MAGENTA, "X" + (c.upper().getY() - c.lower().getY()));
            report.append("Crossing: %s/%s @ %s over %s/%s @ %s\n".formatted(c.upperGrade(), c.upperLayer(), c.upper(), c.lowerGrade(), c.lowerLayer(), c.lower()));
        }
        for (var node : plan.facilities().infill()) {
            if (plan.routes().stream().anyMatch(r -> r.edge().b().equals(node))) label(view, g, node.pos(), new Color(255, 140, 255), "");
        }
        for (var satellite : plan.facilities().satellites()) {
            boolean connected = plan.routes().stream().anyMatch(r -> r.edge().a().type() == MountainTopology.Type.JUNCTION
                    && r.edge().b().equals(satellite.facility().node()));
            label(view, g, satellite.facility().node().pos(), connected ? Color.ORANGE : Color.LIGHT_GRAY,
                    (connected ? "" : "-") + satellite.facility().kind().name().substring(0, 2));
            report.append("District: %s %s connected=%s\n".formatted(satellite.facility().kind(), satellite.facility().node().pos(), connected));
        }
        for (var e : plan.unbuilt()) report.append("Unbuilt: %s %d->%d %s\n".formatted(e.grade(), e.a().id(), e.b().id(), e.b().pos()));
        g.dispose();
        save(image, filename, report.toString());
    }

    private static Color layerColor(MountainRoutes.Point p) {
        return switch (p.layer()) {
            case GROUND -> gradeColor(p.grade());
            case BRIDGE -> Color.CYAN;
            case TUNNEL -> new Color(226, 82, 252);
        };
    }

    private static void profile(TerrainView view, MountainRoutes.Plan plan) {
        var routes = plan.routes().stream().filter(r -> r.edge().grade() == MountainTopology.Grade.MAIN || r.path().stream()
                .anyMatch(p -> p.layer() != MountainRoutes.Layer.GROUND)).toList();
        var report = new StringBuilder("Point layers: blue/green/yellow = ground; cyan = bridge; pink = tunnel\n");
        int width = routes.stream().mapToInt(r -> r.path().size() * 3 + 52).max().orElse(160);
        var image = new BufferedImage(width, Math.max(1, routes.size()) * 120, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(28, 31, 37));
        g.fillRect(0, 0, image.getWidth(), image.getHeight());
        int row = 0;
        for (var route : routes) {
            var points = route.path();
            int low = points.stream().mapToInt(p -> Math.min(view.sample(p.pos().getX(), p.pos().getZ()), p.pos().getY())).min().orElseThrow();
            int high = points.stream().mapToInt(p -> Math.max(view.sample(p.pos().getX(), p.pos().getZ()), p.pos().getY())).max().orElseThrow();
            float scale = 82f / Math.max(12, high - low);
            int bottom = (++row) * 120 - 10;
            g.setColor(Color.WHITE);
            g.drawString("%s %d -> %d, Y=%d..%d".formatted(route.edge().grade(), route.edge().a().id(), route.edge().b().id(), low, high), 10, bottom - 92);
            for (int i = 0; i < points.size(); i++) {
                var p = points.get(i);
                int px = 16 + i * 3, y = view.sample(p.pos().getX(), p.pos().getZ());
                g.setColor(new Color(75, 80, 87));
                int ground = Math.round((y - low) * scale);
                g.fillRect(px, bottom - ground, 3, ground + 1);
                g.setColor(layerColor(p));
                g.fillRect(px, bottom - Math.round((p.pos().getY() - low) * scale), 3, 2);
                if (i > 0 && p.layer() != points.get(i - 1).layer()) report.append("%d-%d %d %s @ %s\n".formatted(
                        route.edge().a().id(), route.edge().b().id(), i, p.layer(), p.pos()));
            }
        }
        g.dispose();
        save(image, "phase-4-profile", report.toString());
    }

    private static int px(TerrainView view, int x) { return (x - view.originX()) / 2; }
    private static int pz(TerrainView view, int z) { return (z - view.originZ()) / 2; }

    private static BufferedImage base(TerrainView view) {
        var image = new BufferedImage(view.sizeX() * 2, view.sizeZ() * 2, BufferedImage.TYPE_INT_RGB);
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        for (int z = 0; z < view.sizeZ(); z++) for (int x = 0; x < view.sizeX(); x++) {
            min = Math.min(min, view.height(x, z));
            max = Math.max(max, view.height(x, z));
        }
        for (int z = 0; z < view.sizeZ(); z++) for (int x = 0; x < view.sizeX(); x++) {
            int y = view.height(x, z);
            float altitude = (float) (y - min) / Math.max(1, max - min);
            float relief = Math.clamp((y - view.height(Math.max(0, x - 1), Math.max(0, z - 1))) / 30f, -.22f, .22f);
            int gray = (int) (Math.clamp(.15f + .67f * altitude + relief, .09f, .94f) * 255);
            int rgb = view.water(x, z) > y ? new Color(32, 72, 108).getRGB()
                    : view.clearable(x, z) ? new Color(112 + gray / 3, 46 + gray / 4, 139 + gray / 4).getRGB()
                    : new Color(gray, gray, gray).getRGB();
            for (int dz = 0; dz < 2; dz++) for (int dx = 0; dx < 2; dx++) image.setRGB(x * 2 + dx, z * 2 + dz, rgb);
        }
        return image;
    }

    private static void save(BufferedImage image, String name, String report) {
        try {
            Files.createDirectories(DEBUG);
            ImageIO.write(image, "png", DEBUG.resolve(name + ".png").toFile());
            Files.writeString(DEBUG.resolve(name + ".txt"), report + "\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
