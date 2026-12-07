package com.iafenvoy.mxt.sect.gametest.cultivation;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.AtlasService;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealm;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.Theme;
import com.iafenvoy.mxt.sect.world.road.CountyRoadPalette;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoads;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraceEdge;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.commands.PlaceCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.*;

import static com.iafenvoy.mxt.sect.gametest.GameTestSupport.*;

public final class CityGameTests {
    private CityGameTests() {
    }

    public static void countyNaturalGeneration(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        Holder.Reference<Structure> county = registries.lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("county")));
        CultivationRealm generator = CultivationRealmGameTests.defaultGenerator(helper);
        NoiseGeneratorSettings settings = generator.generatorSettings().value();
        long seed = 6937823846792037109L;
        RandomState random = RandomState.create(settings, registries.lookupOrThrow(Registries.NOISE), seed);
        ChunkGeneratorStructureState state = generator.createState(registries.lookupOrThrow(Registries.STRUCTURE_SET), random, seed);
        List<StructurePlacement> placements = state.getPlacementsForStructure(county);
        helper.assertTrue(placements.size() == 1, "County must have one natural placement in the default datapack");
        StructurePlacement placement = placements.getFirst();
        helper.assertTrue(placement instanceof RandomSpreadStructurePlacement spread && spread.spacing() == 33,
                "The 2.5 county ratio must reduce the reference placement grid to 33 chunks");
        LevelHeightAccessor height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
        PalettedContainerFactory containers = PalettedContainerFactory.create(registries);
        CultivationSettlements settlements = generator.settlements(registries, state);
        CultivationRealmPlan geography = CultivationRealmTerrain.plan(random.sampler());
        CultivationRealmPlan.Site site = geography.site(0, 0);
        CountyRoads.Preview preview = CountyRoads.preview(generator, registries, state, height, level.getStructureManager(), geography.independentSurvey(), site);
        checkRoadRange(helper, registries, state, height, geography, site, generator, preview);
        ChunkPos root = new ChunkPos(-555, -679);
        ChunkPos destination = new ChunkPos(-538, -617);
        ChunkPos branch = new ChunkPos(-521, -764);
        helper.assertTrue(placement.isStructureChunk(state, root.x(), root.z()), "Reference county is outside its placement grid");
        helper.assertFalse(placement.isStructureChunk(level.getChunkSource().getGeneratorState(), root.x(), root.z()),
                "County placement must be limited to cultivation terrain");
        helper.assertTrue(registries.lookupOrThrow(CountyRoadPalette.REGISTRY).size() >= 3,
                "The three county road material templates must be loaded by the datapack registry");
        // The flat GameTest preset disables natural structure starts in its own level.
        StructureManager manager = new StructureManager(level, new WorldOptions(seed, true, false), null);
        Map<Long, List<StructureTemplate.JigsawBlockInfo>> gatesByRoot = new HashMap<>();
        for (ChunkPos endpoint : List.of(root, destination, branch)) {
            ProtoChunk chunk = new ProtoChunk(endpoint, UpgradeData.EMPTY, height, containers, null);
            generator.createStructures(registries, state, manager, chunk, level.getStructureManager(), AtlasService.DIMENSION);
            StructureStart start = chunk.getStartForStructure(county.value());
            helper.assertTrue(start != null && start.isValid() && templatePieces(start).size() >= 27,
                    "Road endpoint must create a complete county at " + endpoint);
            helper.assertTrue(start.getPieces().stream().filter(SectStairway.class::isInstance).count() == templatePieces(start).size() - 25,
                    "Every county gate must grade down to the surrounding terrain");
            PoolElementStructurePiece base = templatePieces(start).getFirst();
            SinglePoolElement element = (SinglePoolElement) base.getElement();
            List<StructureTemplate.JigsawBlockInfo> sockets = level.getStructureManager().getOrCreate(element.getTemplateLocation())
                    .getJigsaws(base.getPosition(), base.getRotation());
            BlockPos center = sockets.stream()
                    .filter(socket -> socket.name().equals(Sect.id("city_center")))
                    .findFirst().orElseThrow().info().pos();
            helper.assertTrue(center.equals(preview.counties().get(endpoint.pack()))
                            && settlements.countyPosition(endpoint, height, level.getStructureManager()).filter(center::equals).isPresent(),
                    "The atlas must predict the exact generated county center at " + endpoint);
            gatesByRoot.put(endpoint.pack(), sockets.stream().filter(socket -> socket.name().equals(Sect.id("city_gate_exit"))).toList());
        }
        CountyRoads.Link link = preview.roads().get(CountyRoads.Edge.between(root.pack(), destination.pack()));
        helper.assertTrue(link != null,
                "Road preview must connect the same two county roots, found " + link + " on continent " + site);
        helper.assertTrue(preview.roads().containsKey(CountyRoads.Edge.between(root.pack(), branch.pack())),
                "A county with multiple neighbors should preview both routes");
        for (CountyRoads.Link road : List.of(link, preview.roads().get(CountyRoads.Edge.between(root.pack(), branch.pack())))) {
            AtlasRoadSegment first = road.segments().getFirst(), last = road.segments().getLast();
            checkGateTrace(helper, gatesByRoot.get(road.county()), first.fromX(), first.fromZ(), first.toX(), first.toZ());
            checkGateTrace(helper, gatesByRoot.get(road.destination()), last.toX(), last.toZ(), last.fromX(), last.fromZ());
        }
        helper.assertTrue(link.segments().size() >= 3 && link.segments().stream().anyMatch(segment ->
                        segment.fromX() != segment.toX() && segment.fromZ() != segment.toZ()),
                "The preview must join both endpoints with a bent, diagonal route");
        List<ChunkPos> countyRoots = preview.counties().keySet().stream().map(ChunkPos::unpack).toList();
        for (int i = 0; i < countyRoots.size(); i++)
            for (int j = i + 1; j < countyRoots.size(); j++) {
                ChunkPos a = countyRoots.get(i), b = countyRoots.get(j);
                int dx = a.x() - b.x(), dz = a.z() - b.z();
                helper.assertTrue(dx * dx + dz * dz >= 22 * 22, "County candidates violate the Poisson disk spacing");
            }
        Structure roadStructure = registries.lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("county_road"))).value();
        List<CountyRoads.Link> routes = CountyRoads.plannedRoutes(generator, registries, state, height, level.getStructureManager(), root)
                .stream().filter(route -> route.destination() == destination.pack() || route.destination() == branch.pack()).toList();
        helper.assertTrue(routes.size() == 2,
                "Both destinations must have buildable roads");
        helper.assertTrue(routes.stream().flatMap(route -> route.segments().stream()).anyMatch(segment ->
                        (long) (segment.toX() - segment.fromX()) * (segment.toZ() - segment.fromZ()) < 0),
                "At least one placed road must preserve a negative-slope section");
        for (CountyRoads.Link route : routes) {
            AtlasRoadSegment middle = route.segments().get(route.segments().size() / 2);
            ChunkPos roadChunk = ChunkPos.containing(new BlockPos((middle.fromX() + middle.toX()) / 2, 0, (middle.fromZ() + middle.toZ()) / 2));
            ProtoChunk road = new ProtoChunk(roadChunk, UpgradeData.EMPTY, height, containers, null);
            generator.createStructures(registries, state, manager, road, level.getStructureManager(), AtlasService.DIMENSION);
            StructureStart roadStart = road.getStartForStructure(roadStructure);
            helper.assertTrue(roadStart != null && roadStart.isValid(), "County road must generate in its own chunk");
            SectStairway stairs = roadStart.getPieces().stream().filter(SectStairway.class::isInstance).map(SectStairway.class::cast)
                    .filter(piece -> piece.countyRoute() != null && piece.countyRoute().county() == root.pack()
                            && piece.countyRoute().destination() == route.destination())
                    .findFirst().orElseThrow();
            helper.assertTrue(stairs.countyRoute().segments().equals(route.segments()) && route.segments().size() > 1,
                    "Road chunk must retain both county endpoints and the complete route");
            helper.assertTrue(route.segments().stream().anyMatch(segment ->
                            segment.toX() != segment.fromX() && segment.toZ() != segment.fromZ()),
                    "Both placed roads must contain a diagonal section");
            SectStairway restored = new SectStairway(stairs.createTag(StructurePieceSerializationContext.fromLevel(level)));
            helper.assertTrue(stairs.countyRoute().equals(restored.countyRoute()), "County route changed on save and reload");
            stairs.forEachTread(pos ->
                    helper.assertTrue(ChunkPos.containing(pos).equals(roadChunk), "Road tread belongs to a different chunk: " + pos));
        }
        helper.succeed();
    }

    private static void checkGateTrace(GameTestHelper helper, List<StructureTemplate.JigsawBlockInfo> gates, int x, int z, int toX, int toZ) {
        helper.assertTrue(gates.stream().anyMatch(gate -> {
            BlockPos door = gate.info().pos();
            Direction outward = JigsawBlock.getFrontFacing(gate.info().state());
            int distance = Math.abs(toX - x) + Math.abs(toZ - z);
            return door.getX() == x && door.getZ() == z &&
                    x + distance * outward.getStepX() == toX && z + distance * outward.getStepZ() == toZ;
        }), "A county preview must approach a real gate from its outward side at " + x + ", " + z);
    }

    private static void checkRoadRange(GameTestHelper helper, RegistryAccess registries, ChunkGeneratorStructureState state,
                                       LevelHeightAccessor height, CultivationRealmPlan geography, CultivationRealmPlan.Site site,
                                       CultivationRealm generator, CountyRoads.Preview defaults) {
        JsonObject options = new JsonObject();
        options.addProperty("settings", "sect:cultivation_realm");
        Codec<CultivationRealm> codec = CultivationRealm.CODEC.codec();
        RegistryOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
        StructureTemplateManager templates = helper.getLevel().getStructureManager();
        CultivationRealm decoded = codec.parse(ops, options).getOrThrow();
        helper.assertTrue(decoded.countyRoadMaxDistance() == 2048 && decoded.countyRoadConnectionChance() == 0.8
                        && decoded.countyRoadCandidateLimit() == 3,
                "Omitted road options must use the default range, chance, and candidate limit");
        helper.assertTrue(defaults.roads().keySet().stream().anyMatch(edge -> defaults.counties().get(edge.first()).atY(0)
                        .distSqr(defaults.counties().get(edge.second()).atY(0)) > 1280 * 1280),
                "The new default range must admit roads above the old 1280-block limit");
        helper.assertTrue(defaults.roads().keySet().stream().allMatch(edge -> defaults.counties().get(edge.first()).atY(0)
                        .distSqr(defaults.counties().get(edge.second()).atY(0)) <= 2048 * 2048),
                "No default road may exceed the configured center distance");
        options = codec.encodeStart(ops, generator).getOrThrow().getAsJsonObject();
        CultivationRealmPlan survey = geography.independentSurvey();
        options.addProperty("county_road_candidate_limit", 2);
        CultivationRealm fewer = codec.parse(ops, options).getOrThrow();
        CountyRoads.Preview shorterList = CountyRoads.preview(fewer, registries, state, height, templates, survey, site);
        helper.assertTrue(defaults.roads().entrySet().containsAll(shorterList.roads().entrySet())
                        && shorterList.roads().size() < defaults.roads().size(),
                "Trying more neighbors must add roads and keep the original connections");
        Sect.LOGGER.info("County road previews increased from {} to {} with a candidate limit of {}",
                shorterList.roads().size(), defaults.roads().size(), generator.countyRoadCandidateLimit());
        options.addProperty("county_road_candidate_limit", generator.countyRoadCandidateLimit());
        options.addProperty("county_road_connection_chance", 1.0);
        CultivationRealm full = codec.parse(ops, options).getOrThrow();
        CountyRoads.Preview all = CountyRoads.preview(full, registries, state, height, templates, survey, site);
        helper.assertTrue(all.roads().entrySet().containsAll(defaults.roads().entrySet()),
                "The default chance must preserve the routes of retained roads");
        helper.assertTrue(defaults.roads().size() < all.roads().size(), "The default chance must drop candidate roads");
        helper.assertTrue(defaults.counties().equals(all.counties()), "The default chance must preserve county sites ("
                + defaults.counties().size() + " at default chance, " + all.counties().size() + " at full chance)");
        options.addProperty("county_road_connection_chance", 0.0);
        CultivationRealm disabled = codec.parse(ops, options).getOrThrow();
        CountyRoads.Preview quiet = CountyRoads.preview(disabled, registries, state, height, templates, survey, site);
        helper.assertTrue(quiet.roads().isEmpty() && !quiet.counties().isEmpty()
                        && defaults.counties().equals(quiet.counties()),
                "Disabling roads must preserve the county sites");
    }

    public static void unifiedSettlements(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        CultivationRealm generator = CultivationRealmGameTests.defaultGenerator(helper);
        NoiseGeneratorSettings settings = generator.generatorSettings().value();
        long seed = 6388536573563243916L;
        RandomState random = RandomState.create(settings, registries.lookupOrThrow(Registries.NOISE), seed);
        Registry<StructureSet> sets = registries.lookupOrThrow(Registries.STRUCTURE_SET);
        ChunkGeneratorStructureState state = generator.createState(sets, random, seed);
        LevelHeightAccessor height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
        PalettedContainerFactory containers = PalettedContainerFactory.create(registries);
        StructureManager manager = new StructureManager(level, new WorldOptions(seed, true, false), null);
        StructureTemplateManager templates = level.getStructureManager();
        Structure county = registries.lookupOrThrow(Registries.STRUCTURE).getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("county"))).value();
        ChunkPos rejected = new ChunkPos(-56, -1);
        CultivationRealmPlan geography = CultivationRealmTerrain.plan(random.sampler());
        CountyRoads.Preview preview = CountyRoads.preview(generator, registries, state, height, templates, geography, geography.site(0, 0));
        helper.assertFalse(preview.counties().containsKey(rejected.pack()), "The atlas must omit the former false county");
        helper.assertTrue(preview.roads().keySet().stream().noneMatch(edge -> edge.first() == rejected.pack() || edge.second() == rejected.pack()),
                "The atlas must not draw a road to the rejected county");
        helper.assertTrue(generator.settlements(registries, state).countyPosition(rejected, height, templates).isEmpty(),
                "The settlement plan must reject the false county report");
        ProtoChunk rejectedChunk = new ProtoChunk(rejected, UpgradeData.EMPTY, height, containers, null);
        generator.createStructures(registries, state, manager, rejectedChunk, templates, AtlasService.DIMENSION);
        helper.assertTrue(rejectedChunk.getStartForStructure(county) == null, "A rejected atlas county must also be absent from world generation");

        ChunkPos villageRoot = new ChunkPos(-538, -623);
        Structure village = registries.lookupOrThrow(Registries.STRUCTURE).getOrThrow(
                ResourceKey.create(Registries.STRUCTURE, Identifier.withDefaultNamespace("village_desert"))).value();
        helper.assertTrue(sets.getOrThrow(BuiltinStructureSets.VILLAGES).value().placement().isStructureChunk(state, villageRoot.x(), villageRoot.z()),
                "Expected the reference village placement");
        ProtoChunk villageChunk = new ProtoChunk(villageRoot, UpgradeData.EMPTY, height, containers, null);
        generator.createStructures(registries, state, manager, villageChunk, templates, AtlasService.DIMENSION);
        StructureStart start = villageChunk.getStartForStructure(village);
        helper.assertTrue(start != null && start.isValid() && start.getPieces().size() >= 100,
                "The unified planner must generate the complete vanilla desert village");
        helper.assertTrue(villageChunk.getStartForStructure(county) == null, "A village must keep its own role");
        helper.succeed();
    }

    public static void sparseDomains(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        CultivationRealm generator = CultivationRealmGameTests.defaultGenerator(helper);
        NoiseGeneratorSettings settings = generator.generatorSettings().value();
        long seed = 41777;
        RandomState random = RandomState.create(settings, registries.lookupOrThrow(Registries.NOISE), seed);
        Registry<StructureSet> sets = registries.lookupOrThrow(Registries.STRUCTURE_SET);
        ChunkGeneratorStructureState state = generator.createState(sets, random, seed);
        LevelHeightAccessor height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
        PalettedContainerFactory containers = PalettedContainerFactory.create(registries);
        StructureManager manager = new StructureManager(level, new WorldOptions(seed, true, false), null);
        StructureTemplateManager templates = level.getStructureManager();
        CultivationRealmPlan geography = CultivationRealmTerrain.plan(random.sampler());
        CultivationRealmPlan.Site site = geography.site(0, 0);

        Map<Theme, Integer> sampled = new EnumMap<>(Theme.class), retained = new EnumMap<>(Theme.class);
        int radius = Math.ceilDiv(site.reach(), 16);
        for (int x = -radius; x <= radius; x += 17) {
            for (int z = -radius; z <= radius; z += 17) {
                ChunkPos root = new ChunkPos(x, z);
                int blockX = root.getMiddleBlockX(), blockZ = root.getMiddleBlockZ();
                Theme theme = geography.sample(blockX, blockZ).theme();
                helper.assertTrue(theme == geography.themeAt(blockX, blockZ), "The fast theme lookup disagrees with terrain at " + root);
                if (theme == null) continue;
                sampled.merge(theme, 1, Integer::sum);
                if (CultivationSiting.permitsNaturalStructure(seed, root, geography))
                    retained.merge(theme, 1, Integer::sum);
            }
        }
        for (Theme theme : List.of(Theme.DESERT, Theme.FROZEN, Theme.TEMPERATE)) {
            int total = sampled.getOrDefault(theme, 0), allowed = retained.getOrDefault(theme, 0);
            helper.assertTrue(total >= 100 && (theme == Theme.TEMPERATE ? allowed == total
                            : allowed >= 0.45 * total && allowed <= 0.55 * total),
                    "Unexpected structure density for " + theme + ": " + allowed + "/" + total);
        }

        StructureSet portals = sets.getOrThrow(BuiltinStructureSets.RUINED_PORTALS).value();
        RandomSpreadStructurePlacement placement = (RandomSpreadStructurePlacement) portals.placement();
        Set<Theme> kept = EnumSet.noneOf(Theme.class), skipped = EnumSet.noneOf(Theme.class);
        int spacing = placement.spacing();
        for (int x = -radius; x <= radius && (kept.size() < 2 || skipped.size() < 2); x += spacing) {
            for (int z = -radius; z <= radius; z += spacing) {
                ChunkPos root = placement.getPotentialStructureChunk(seed, x, z);
                Theme theme = geography.themeAt(root.getMiddleBlockX(), root.getMiddleBlockZ());
                if (theme != Theme.DESERT && theme != Theme.FROZEN || !placement.isStructureChunk(state, root.x(), root.z()))
                    continue;
                boolean allowed = CultivationSiting.permitsNaturalStructure(seed, root, geography);
                Set<Theme> tested = allowed ? kept : skipped;
                if (tested.contains(theme) || portals.structures().stream().noneMatch(entry -> {
                    Structure structure = entry.structure().value();
                    Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(),
                            random, templates, seed, root, height, structure.biomes()::contains);
                    return structure.findValidGenerationPoint(context).filter(stub -> !stub.getPiecesBuilder().isEmpty()).isPresent();
                })) continue;
                ProtoChunk chunk = new ProtoChunk(root, UpgradeData.EMPTY, height, containers, null);
                generator.createStructures(registries, state, manager, chunk, templates, AtlasService.DIMENSION);
                boolean generated = portals.structures().stream().map(entry -> chunk.getStartForStructure(entry.structure().value()))
                        .anyMatch(start -> start != null && start.isValid());
                helper.assertTrue(generated == allowed, "Vanilla portal disagrees with the domain roll at " + root);
                tested.add(theme);
            }
        }
        helper.assertTrue(kept.size() == 2 && skipped.size() == 2, "Both sparse themes must exercise kept and skipped vanilla structures");
        helper.succeed();
    }

    public static void county(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos origin = new ChunkPos(44, 44);
        Set<Rotation> rotations = EnumSet.noneOf(Rotation.class);
        Set<String> variants = new HashSet<>();
        Set<String> countyStyles = new HashSet<>();
        for (long seed = 0; seed < 72 && (rotations.size() < 4 || variants.size() < 12 || countyStyles.size() < 4); seed++) {
            StructureStart start = generate(level, "county", origin, seed);
            if (!start.isValid()) continue;
            checkReferences(helper, origin, start.getBoundingBox());
            List<PoolElementStructurePiece> pieces = templatePieces(start);
            String style = path(pieces.getFirst());
            countyStyles.add(style);
            int gates = style.endsWith("crossroads") || style.endsWith("watermarket") ? 4 : 2;
            helper.assertTrue(pieces.size() == 25 + gates, "County should have a base, matching gate approaches and 24 lots");
            rotations.add(pieces.getFirst().getRotation());
            int deck = pieces.getFirst().getPosition().getY();
            for (PoolElementStructurePiece piece : pieces.subList(1, pieces.size())) {
                String template = path(piece);
                if (!template.equals("city/approach")) variants.add(template);
                helper.assertTrue(piece.getPosition().getY() == deck, "A county template lost the shared deck: " + template);
            }
        }
        helper.assertTrue(rotations.size() == 4, "Missing county rotations: " + rotations);
        helper.assertTrue(variants.size() == 12, "Missing weighted county lot variants: " + variants);
        helper.assertTrue(countyStyles.size() == 4, "Missing county styles: " + countyStyles);

        StructureStart example = StructureStart.INVALID_START;
        ChunkPos commandChunk = origin;
        for (int i = 0; i < 24 && !example.isValid(); i++) {
            commandChunk = new ChunkPos(origin.x() + i * 12, origin.z());
            StructureStart candidate = generate(level, "county", commandChunk, level.getSeed());
            if (candidate.isValid() && templatePieces(candidate).size() == 29) example = candidate;
        }
        helper.assertTrue(example.isValid(), "No suitable county site for the game test world seed");
        List<PoolElementStructurePiece> pieces = templatePieces(example);
        PoolElementStructurePiece base = pieces.getFirst();
        BoundingBox bounds = example.getBoundingBox();
        ChunkPos.rangeClosed(ChunkPos.containing(new BlockPos(bounds.minX(), 0, bounds.minZ())),
                ChunkPos.containing(new BlockPos(bounds.maxX(), 0, bounds.maxZ()))).forEach(chunk -> level.getChunk(chunk.x(), chunk.z()));
        try {
            PlaceCommand.placeStructure(level.getServer().createCommandSourceStack().withLevel(level),
                    level.registryAccess().lookupOrThrow(Registries.STRUCTURE)
                            .getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("county"))),
                    commandChunk.getMiddleBlockPosition(base.getPosition().getY()));
        } catch (CommandSyntaxException failure) {
            throw new IllegalStateException("The county could not be placed through the vanilla command", failure);
        }
        for (int z = -12; z <= 124; z++) {
            for (int x = 45; x <= 51; x++) {
                BlockPos floor = at(base, x, 2, z);
                helper.assertTrue(level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP),
                        "County main street has no walking surface at " + floor);
                requireClearance(helper, floor, 4);
            }
        }
        boolean fourGates = pieces.size() == 29;
        if (fourGates) for (int x = -12; x <= 108; x++) {
            for (int z = 54; z <= 58; z++) {
                BlockPos floor = at(base, x, 2, z);
                helper.assertTrue(level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP),
                        "County side gate has no walking surface at " + floor);
                requireClearance(helper, floor, 4);
            }
        }
        for (int z = 0; z <= 112; z++) {
            if (fourGates && Math.abs(z - 56) <= 3) continue;
            for (int x : new int[]{2, 94}) {
                BlockPos wall = at(base, x, 5, z);
                helper.assertFalse(level.isEmptyBlock(wall), "County side wall is broken at " + wall);
            }
        }
        for (int x = 0; x <= 96; x++) {
            if (x >= 45 && x <= 51) continue;
            for (int z : new int[]{2, 110}) {
                BlockPos wall = at(base, x, 5, z);
                helper.assertFalse(level.isEmptyBlock(wall), "County gate wall is broken at " + wall);
            }
        }
        for (PoolElementStructurePiece lot : pieces.subList(1, pieces.size())) {
            if (path(lot).equals("city/approach")) continue;
            for (int z = 8; z <= 13; z++) {
                BlockPos floor = at(lot, 6, 2, z);
                helper.assertFalse(level.isEmptyBlock(floor), "County lot path is missing at " + floor);
                requireClearance(helper, floor, 3);
            }
        }
        helper.succeed();
    }

    public static void countyRoadGrading(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).offset(45, 16, 65);
        int y = origin.getY();
        SectTerrain.Ground brook = new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                return this.wet(x) ? y - 1 : y;
            }

            @Override
            public int solidAt(int x, int z) {
                return this.wet(x) ? y - 6 : y;
            }

            private boolean wet(int x) {
                int offset = x - origin.getX();
                return offset >= 20 && offset <= 31;
            }
        };
        for (int x = 0; x <= 52; x++) {
            for (int z = -2; z <= 2; z++) {
                BlockPos column = origin.offset(x, 0, z);
                if (x >= 20 && x <= 31) {
                    level.setBlock(column.below(6), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                    for (int depth = 1; depth <= 5; depth++)
                        level.setBlock(column.below(depth), Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
                } else level.setBlock(column, Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        SectStairway.Route crossing = SectStairway.connectCountyRoad(List.of(origin, origin.east(52)), brook, _ -> true).orElseThrow();
        List<SectStairway.Tread> deck = crossing.surface().stream().filter(SectStairway.Tread::bridge).toList();
        helper.assertTrue(deck.size() == 36 && deck.stream().mapToInt(tread -> tread.position().getY()).distinct().count() == 1,
                "The twelve wet rows must form one level bridge with a three-block deck");
        SectStairway piece = new SectStairway(crossing.surface());
        StructurePieceSerializationContext serializer = StructurePieceSerializationContext.fromLevel(level);
        placeTestPieces(level, List.of(new SectStairway(piece.createTag(serializer))), origin);
        for (SectStairway.Tread tread : deck) {
            BlockPos pos = tread.position();
            helper.assertTrue(level.getBlockState(pos).is(Blocks.SPRUCE_PLANKS), "Missing bridge deck at " + pos);
            if (tread.pier())
                helper.assertTrue(level.getBlockState(pos.below(3)).is(Blocks.SPRUCE_LOG), "Missing timber pier");
            else
                helper.assertTrue(level.isEmptyBlock(pos.below()) && level.isEmptyBlock(pos.below(2)), "Bridge obstructs the boat channel");
            if (tread.rail())
                helper.assertTrue(level.getBlockState(pos.above()).is(Blocks.DARK_OAK_FENCE), "Missing bridge railing");
        }
        SectTerrain.Ground hollow = (x, z) -> y - Math.max(0, 9 - Math.abs(x - origin.getX() - 26) / 2);
        SectStairway.Route dry = SectStairway.connectCountyRoad(List.of(origin, origin.east(52)), hollow, _ -> true).orElseThrow();
        helper.assertTrue(dry.surface().stream().allMatch(tread -> tread.position().getY() <=
                        hollow.at(tread.position().getX(), tread.position().getZ()) + 2),
                "Dry county road must follow the hollow within the two-block fill allowance");

        BlockPos slope = origin.south(30), bank = slope.south(2), flooded = bank.east(2);
        level.setBlock(bank.below(6), Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(flooded.below(6), Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(flooded.below(5), Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
        SectTerraceEdge edge = SectTerraceEdge.county(BoundingBox.fromCorners(slope.west(2), slope.east(2)), y);
        placeTestPieces(level, List.of(new SectTerraceEdge(edge.createTag(serializer))), slope);
        helper.assertTrue(level.getBlockState(bank).is(Blocks.GRASS_BLOCK) && level.getBlockState(flooded.below(5)).is(Blocks.WATER),
                "The county shoulder must blend the dry low ground and preserve water");
        helper.succeed();
    }

    public static void countyGateStairs(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        StructurePieceSerializationContext serializer = StructurePieceSerializationContext.fromLevel(level);
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).offset(48, 32, 48);
        for (Direction outward : Direction.Plane.HORIZONTAL) {
            BlockPos start = origin.relative(outward, 28).above(12);
            BlockPos end = start.relative(outward, 19).below(12);
            SectStairway.Route approach = SectStairway.countyApproach(start, end, (x, z) -> end.getY());
            SectStairway piece = SectStairway.countyApproachPiece(approach, 24);
            placeTestPieces(level, List.of(new SectStairway(piece.createTag(serializer))), start);

            Direction across = outward.getClockWise();
            for (int lane = -2; lane <= 2; lane++) {
                double previous = start.getY() + 1;
                boolean stairs = false, slabs = false;
                for (BlockPos row : approach.line()) {
                    BlockPos floor = row.relative(across, lane);
                    BlockState state = level.getBlockState(floor);
                    VoxelShape shape = state.getCollisionShape(level, floor);
                    double entry = floor.getY() + shape.max(Direction.Axis.Y,
                            0.5 - outward.getStepZ() * 0.25, 0.5 - outward.getStepX() * 0.25);
                    double exit = floor.getY() + shape.max(Direction.Axis.Y,
                            0.5 + outward.getStepZ() * 0.25, 0.5 + outward.getStepX() * 0.25);
                    helper.assertTrue(Math.abs(entry - previous) <= 0.5 && Math.abs(exit - entry) <= 0.5,
                            "County approach has a jump-height step at " + floor + " facing " + outward);
                    previous = exit;
                    if (state.is(Blocks.POLISHED_ANDESITE_STAIRS)) {
                        helper.assertTrue(state.getValue(StairBlock.FACING) == outward.getOpposite(),
                                "County stairs must face uphill at " + floor);
                        stairs = true;
                    }
                    slabs |= state.is(Blocks.POLISHED_ANDESITE_SLAB);
                    requireClearance(helper, floor, 3);
                }
                helper.assertTrue(Math.abs(end.getY() + 1 - previous) <= 0.5 && stairs && slabs,
                        "County approach must meet the road and keep both steep stairs and shallow slabs");
            }
        }
        helper.succeed();
    }

    private static void requireClearance(GameTestHelper helper, BlockPos floor, int height) {
        for (int y = 1; y <= height; y++) {
            BlockPos pos = floor.above(y);
            helper.assertTrue(helper.getLevel().getBlockState(pos).getCollisionShape(helper.getLevel(), pos).isEmpty(),
                    "County pedestrian route is blocked at " + pos);
        }
    }

    private static BlockPos at(PoolElementStructurePiece piece, int x, int y, int z) {
        return StructureTemplate.transform(new BlockPos(x, y, z), Mirror.NONE, piece.getRotation(), BlockPos.ZERO)
                .offset(piece.getPosition());
    }

    private static List<PoolElementStructurePiece> templatePieces(StructureStart start) {
        return start.getPieces().stream().filter(PoolElementStructurePiece.class::isInstance)
                .map(PoolElementStructurePiece.class::cast).toList();
    }

    private static String path(PoolElementStructurePiece piece) {
        return ((SinglePoolElement) piece.getElement()).getTemplateLocation().getPath();
    }
}
