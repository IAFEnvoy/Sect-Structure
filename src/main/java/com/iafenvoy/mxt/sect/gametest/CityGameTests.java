package com.iafenvoy.mxt.sect.gametest;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.atlas.AtlasService;
import com.iafenvoy.mxt.sect.worldgen.dimension.CultivationRealm;
import com.iafenvoy.mxt.sect.worldgen.dimension.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.worldgen.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.worldgen.road.CountyRoadPalette;
import com.iafenvoy.mxt.sect.worldgen.road.SectStairway;
import com.iafenvoy.mxt.sect.worldgen.structure.CountyRoads;
import com.iafenvoy.mxt.sect.worldgen.structure.CultivationSettlements;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.commands.PlaceCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.iafenvoy.mxt.sect.gametest.GameTestSupport.checkReferences;
import static com.iafenvoy.mxt.sect.gametest.GameTestSupport.generate;

final class CityGameTests {
    private CityGameTests() {
    }

    static void countyNaturalGeneration(GameTestHelper helper) {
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
        ChunkPos root = new ChunkPos(312, -47);
        ChunkPos destination = new ChunkPos(270, -80);
        ChunkPos branch = new ChunkPos(369, -35);
        helper.assertTrue(placement.isStructureChunk(state, root.x(), root.z()), "Reference county is outside its placement grid");
        helper.assertFalse(placement.isStructureChunk(level.getChunkSource().getGeneratorState(), root.x(), root.z()),
                "County placement must be limited to cultivation terrain");
        LevelHeightAccessor height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
        PalettedContainerFactory containers = PalettedContainerFactory.create(registries);
        CultivationSettlements settlements = generator.settlements(registries, state);
        CultivationRealmPlan geography = CultivationRealmTerrain.plan(random.sampler());
        CultivationRealmPlan.Site site = geography.siteAt(root.getMiddleBlockX(), root.getMiddleBlockZ());
        CountyRoads.Preview preview = CountyRoads.preview(registries, state, generator.getBiomeSource(), geography.independentSurvey(), site);
        helper.assertTrue(registries.lookupOrThrow(CountyRoadPalette.REGISTRY).size() >= 3,
                "The three county road material templates must be loaded by the datapack registry");
        // The flat GameTest preset disables natural structure starts in its own level.
        StructureManager manager = new StructureManager(level, new WorldOptions(seed, true, false), null);
        for (ChunkPos endpoint : List.of(root, destination, branch)) {
            ProtoChunk chunk = new ProtoChunk(endpoint, UpgradeData.EMPTY, height, containers, null);
            generator.createStructures(registries, state, manager, chunk, level.getStructureManager(), AtlasService.DIMENSION);
            StructureStart start = chunk.getStartForStructure(county.value());
            helper.assertTrue(start != null && start.isValid() && templatePieces(start).size() == 27,
                    "Road endpoint must create a complete county at " + endpoint);
            helper.assertTrue(start.getPieces().stream().filter(SectStairway.class::isInstance).count() == 2,
                    "Both county gates must grade down to the surrounding terrain");
            PoolElementStructurePiece base = templatePieces(start).getFirst();
            SinglePoolElement element = (SinglePoolElement) base.getElement();
            BlockPos center = level.getStructureManager().getOrCreate(element.getTemplateLocation())
                    .getJigsaws(base.getPosition(), base.getRotation()).stream()
                    .filter(socket -> socket.name().equals(Sect.id("city_center")))
                    .findFirst().orElseThrow().info().pos();
            helper.assertTrue(center.equals(preview.counties().get(endpoint.pack()))
                            && settlements.countyPosition(endpoint, height, level.getStructureManager()).filter(center::equals).isPresent(),
                    "The atlas must predict the exact generated county center at " + endpoint);
        }
        CountyRoads.Link link = preview.roads().get(CountyRoads.Edge.between(root.pack(), destination.pack()));
        helper.assertTrue(link != null,
                "Road preview must connect the same two county roots, found " + link + " on continent " + site);
        helper.assertTrue(preview.roads().containsKey(CountyRoads.Edge.between(root.pack(), branch.pack())),
                "A county with multiple neighbors should preview both routes");
        helper.assertTrue(link.segments().size() >= 3 && link.segments().stream().anyMatch(segment ->
                        segment.fromX() != segment.toX() && segment.fromZ() != segment.toZ()),
                "The preview must join both endpoints with a bent, diagonal route");
        List<ChunkPos> countyRoots = preview.counties().keySet().stream().map(ChunkPos::unpack).toList();
        for (int i = 0; i < countyRoots.size(); i++)
            for (int j = i + 1; j < countyRoots.size(); j++) {
                ChunkPos a = countyRoots.get(i), b = countyRoots.get(j);
                int dx = a.x() - b.x(), dz = a.z() - b.z();
                helper.assertTrue(dx * dx + dz * dz >= 26 * 26, "County candidates violate the Poisson disk spacing");
            }
        Structure roadStructure = registries.lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("county_road"))).value();
        List<CountyRoads.Link> routes = CountyRoads.plannedRoutes(generator, registries, state, height, level.getStructureManager(), root);
        helper.assertTrue(routes.size() == 2 && routes.stream().anyMatch(route -> route.destination() == destination.pack())
                        && routes.stream().anyMatch(route -> route.destination() == branch.pack()),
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

    static void unifiedSettlements(GameTestHelper helper) {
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
        CountyRoads.Preview preview = CountyRoads.preview(registries, state, generator.getBiomeSource(), geography, geography.site(0, 0));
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

    static void county(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos origin = new ChunkPos(44, 44);
        Set<Rotation> rotations = EnumSet.noneOf(Rotation.class);
        Set<String> variants = new HashSet<>();
        for (long seed = 0; seed < 48 && (rotations.size() < 4 || variants.size() < 12); seed++) {
            StructureStart start = generate(level, "county", origin, seed);
            if (!start.isValid()) continue;
            checkReferences(helper, origin, start.getBoundingBox());
            List<PoolElementStructurePiece> pieces = templatePieces(start);
            helper.assertTrue(pieces.size() == 27, "County should have a base, two approaches and 24 lots");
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

        StructureStart example = StructureStart.INVALID_START;
        ChunkPos commandChunk = origin;
        for (int i = 0; i < 12 && !example.isValid(); i++) {
            commandChunk = new ChunkPos(origin.x() + i * 12, origin.z());
            example = generate(level, "county", commandChunk, level.getSeed());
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
        for (int z = 0; z <= 112; z++) {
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
        helper.assertTrue(level.getBlockState(at(base, 42, 6, 49)).is(Blocks.RED_WOOL), "Market canopy was lost");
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
