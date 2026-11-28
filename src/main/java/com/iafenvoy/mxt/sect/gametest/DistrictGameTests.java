package com.iafenvoy.mxt.sect.gametest;

import com.iafenvoy.mxt.sect.registry.SectWorldgen;
import com.iafenvoy.mxt.sect.worldgen.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.JigsawBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.WallSide;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.*;
import java.util.stream.IntStream;

import static com.iafenvoy.mxt.sect.gametest.GameTestSupport.*;

final class DistrictGameTests {
    private DistrictGameTests() {
    }

    static void flatDistricts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        long seed = level.getSeed();
        RandomSpreadStructurePlacement placement = primaryPlacement(level);
        SectTerrain.Plan plan = IntStream.rangeClosed(-4, 4)
                .mapToObj(row -> placement.getPotentialStructureChunk(seed, -80, row * placement.spacing()))
                .map(root -> LargeSectStructure.survey(context(level, root, seed), root))
                .flatMap(Optional::stream).findFirst().orElseThrow();
        helper.assertTrue(!plan.mountain(), "Expected flat terrain for the GameTest world");
        List<StructureStart> builds = new ArrayList<>();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        ChunkGeneratorStructureState generatorState = ChunkGeneratorStructureState.createForNormal(level.getChunkSource().randomState(), seed,
                generator.getBiomeSource(), level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET));
        for (int stage = plan.plazas().size() - 1; stage >= 0; stage--) {
            ChunkPos chunk = ChunkPos.containing(plan.plazas().get(stage));
            String id = stage == 0 ? "large" : "large_district";
            LevelChunk access = level.getChunk(chunk.x(), chunk.z());
            generator.createStructures(level.registryAccess(), generatorState,
                    level.structureManager(), access, level.getStructureManager(), level.dimension());
            Structure structure = level.registryAccess().lookupOrThrow(Registries.STRUCTURE)
                    .getOrThrow(ResourceKey.create(Registries.STRUCTURE, SectWorldgen.id(id))).value();
            StructureStart start = access.getStartForStructure(structure);
            helper.assertTrue(start != null, "ChunkGenerator did not create " + id + " at " + chunk);
            helper.assertTrue(start.isValid(), "District could not generate before the primary plaza: " + stage);
            checkReferences(helper, chunk, start.getBoundingBox());
            builds.add(start);
        }
        Set<String> names = new HashSet<>();
        builds.forEach(start -> names.addAll(templates(start.getPieces())));
        helper.assertTrue(names.containsAll(Set.of("arrival", "lecture_court", "archive_court", "ancestral_court",
                        "alchemy_court", "road", "campus_street", "campus_street_end", "frontage_house",
                        "steward_office", "dining_hall", "forge", "elder_residence", "spirit_pavilion", "sect_treasury",
                        "lodging", "training_yard", "herb_garden", "hall")),
                "Large structures are missing streets or facilities: " + names);
        for (int i = 1; i < SectPlacement.MAIN_DISTRICT_COUNT; i++) {
            BlockPos previous = plan.plazas().get(i - 1);
            BlockPos next = plan.plazas().get(i);
            helper.assertTrue(previous.distManhattan(next) <= 8 * 16, "The flat campus centers should be closer together");
        }
        BoundingBox combined = BoundingBox.encapsulatingBoxes(builds.stream().map(StructureStart::getBoundingBox).toList()).orElseThrow();
        helper.assertTrue(Math.max(combined.getXSpan(), combined.getZSpan()) > 30 * 16, "Large sect is too short");
        List<StructurePiece> pieces = builds.stream().flatMap(start -> start.getPieces().stream()).toList();
        long facilities = pieces.stream().filter(PoolElementStructurePiece.class::isInstance)
                .map(PoolElementStructurePiece.class::cast)
                .filter(piece -> ((SinglePoolElement) piece.getElement()).getTemplateLocation().getPath().startsWith("facilities/"))
                .count();
        helper.assertTrue(facilities >= 40, "A flat large sect needs several dense blocks of facilities, got " + facilities);
        checkRoad(helper, plan, pieces);
        checkFrontage(helper, plan, pieces);
        checkPlacedSeam(helper, plan, builds);
        helper.succeed();
    }

    private static void checkFrontage(GameTestHelper helper, SectTerrain.Plan plan, List<StructurePiece> pieces) {
        List<BlockPos> entrances = pieces.stream().filter(SectFrontage.Entrance.class::isInstance)
                .map(SectFrontage.Entrance.class::cast).map(SectFrontage.Entrance::curb).toList();
        helper.assertTrue(entrances.size() >= 20, "A flat campus should have continuous roadside buildings, got " + entrances.size());
        Set<BlockPos> mainEntrances = new HashSet<>();
        for (SectTerrain.Road road : plan.roads()) {
            Direction side = road.direction().getClockWise();
            int mid = road.tiles().size() / 2;
            for (List<BlockPos> half : List.of(road.tiles().subList(0, mid), road.tiles().subList(mid, road.tiles().size()))) {
                for (Direction facing : List.of(side, side.getOpposite())) {
                    List<BlockPos> openings = half.stream().map(tile -> tile.relative(facing, LargeSectStructure.ROAD_HALF_WIDTH))
                            .filter(entrances::contains).toList();
                    helper.assertTrue(!openings.isEmpty(), "Expected buildings on each side of the road at " + half.getFirst());
                    mainEntrances.addAll(openings);
                }
            }
        }
        helper.assertTrue(entrances.size() - mainEntrances.size() >= 4,
                "The campus should have multiple courtyards entered from a side street");
        List<PoolElementStructurePiece> templates = pieces.stream().filter(PoolElementStructurePiece.class::isInstance)
                .map(PoolElementStructurePiece.class::cast).toList();
        for (int i = 0; i < templates.size(); i++) {
            PoolElementStructurePiece piece = templates.get(i);
            BoundingBox bounds = piece.getBoundingBox();
            helper.assertTrue(templates.subList(i + 1, templates.size()).stream().noneMatch(other ->
                            bounds.intersects(other.getBoundingBox()) && !detailOnBase(piece, other)),
                    "Building or access lane overlaps another template at " + bounds);
        }
    }

    private static boolean detailOnBase(PoolElementStructurePiece base, PoolElementStructurePiece detail) {
        if (!(base.getElement() instanceof SinglePoolElement platform) || !(detail.getElement() instanceof SinglePoolElement overlay)
                || !platform.getTemplateLocation().getPath().startsWith("plazas/bases/")
                || !overlay.getTemplateLocation().getPath().startsWith("plazas/details/")) {
            return false;
        }
        BoundingBox outer = base.getBoundingBox();
        BoundingBox inner = detail.getBoundingBox();
        return outer.isInside(new BlockPos(inner.minX(), inner.minY(), inner.minZ()))
                && outer.isInside(new BlockPos(inner.maxX(), inner.maxY(), inner.maxZ()));
    }

    private static void checkPlacedSeam(GameTestHelper helper, SectTerrain.Plan plan, List<StructureStart> starts) {
        ServerLevel level = helper.getLevel();
        StructurePieceSerializationContext serialization = StructurePieceSerializationContext.fromLevel(level);
        SectTerrain.Road link = plan.roads().getLast();
        List<BlockPos> road = link.tiles();
        Set<ChunkPos> seamChunks = new HashSet<>();
        for (int i = road.size() / 2 - 1; i <= road.size() / 2; i++) {
            seamChunks.add(ChunkPos.containing(road.get(i)));
        }
        List<BlockPos> curbs = starts.stream().flatMap(start -> start.getPieces().stream())
                .filter(SectFrontage.Entrance.class::isInstance)
                .map(SectFrontage.Entrance.class::cast).map(SectFrontage.Entrance::curb)
                .toList();
        BlockPos curb = curbs.stream().filter(pos -> mainRoadEntrance(plan, pos)).findFirst().orElseThrow();
        Direction lane = Direction.Plane.HORIZONTAL.stream()
                .filter(direction -> plan.roads().stream().anyMatch(route ->
                        route.tiles().contains(curb.relative(direction.getOpposite(), LargeSectStructure.ROAD_HALF_WIDTH))))
                .findFirst().orElseThrow();
        BlockPos sideCurb = curbs.stream().filter(pos -> !mainRoadEntrance(plan, pos)).findFirst().orElseThrow();
        List<BlockPos> houseDoors = starts.stream().flatMap(start -> start.getPieces().stream())
                .filter(PoolElementStructurePiece.class::isInstance).map(PoolElementStructurePiece.class::cast)
                .filter(piece -> ((SinglePoolElement) piece.getElement()).getTemplateLocation().getPath().startsWith("facilities/"))
                .flatMap(piece -> level.getStructureManager().getOrCreate(((SinglePoolElement) piece.getElement()).getTemplateLocation())
                        .getJigsaws(piece.getPosition(), piece.getRotation()).stream()).map(socket -> socket.info().pos()).toList();
        Direction turn = Direction.Plane.HORIZONTAL.stream().filter(direction -> houseDoors.contains(sideCurb.relative(direction, 5)))
                .findFirst().orElseThrow();
        for (int i = 0; i <= 5; i++) {
            seamChunks.add(ChunkPos.containing(curb.relative(lane, i)));
            seamChunks.add(ChunkPos.containing(sideCurb.relative(turn, i)));
        }
        for (BlockPos opening : List.of(curb, sideCurb)) {
            for (int height = 1; height <= 3; height++) {
                helper.assertTrue(level.isEmptyBlock(opening.above(height)), "Road junction needs three blocks of headroom");
            }
        }
        for (ChunkPos chunk : seamChunks) {
            level.getChunk(chunk.x(), chunk.z());
            BoundingBox bounds = new BoundingBox(chunk.getMinBlockX(), level.getMinY(), chunk.getMinBlockZ(),
                    chunk.getMaxBlockX(), level.getMaxY(), chunk.getMaxBlockZ());
            for (StructureStart start : starts) {
                if (start.getBoundingBox().intersects(bounds)) {
                    StructureStart reloaded = StructureStart.loadStaticStart(serialization,
                            start.createTag(serialization, start.getChunkPos()), level.getSeed());
                    helper.assertTrue(reloaded != null && reloaded.isValid(), "Could not reload the district start");
                    reloaded.placeInChunk(level, level.structureManager(), level.getChunkSource().getGenerator(),
                            RandomSource.create(81), bounds, chunk);
                }
            }
        }
        for (int i = road.size() / 2 - 1; i <= road.size() / 2; i++) {
            BlockPos block = road.get(i);
            helper.assertTrue(level.getBlockState(block).is(Blocks.POLISHED_ANDESITE) && level.isEmptyBlock(block.above()),
                    "The district seam did not place a walkable deck at " + block);
            BlockState wall = level.getBlockState(block.relative(link.direction().getClockWise(), SectStairway.HALF_WIDTH).above());
            helper.assertTrue(wall.is(BlockTags.WALLS), "The district seam is missing a stone railing at " + block);
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                EnumProperty<WallSide> property = switch (direction) {
                    case NORTH -> BlockStateProperties.NORTH_WALL;
                    case EAST -> BlockStateProperties.EAST_WALL;
                    case SOUTH -> BlockStateProperties.SOUTH_WALL;
                    case WEST -> BlockStateProperties.WEST_WALL;
                    default -> throw new IllegalArgumentException("Expected a horizontal direction");
                };
                helper.assertTrue(wall.getValue(property) == (direction.getAxis() == link.direction().getAxis() ? WallSide.LOW : WallSide.NONE),
                        "The rotated stone railing must follow the road across the district seam");
            }
        }
        for (int i = 0; i <= 5; i++) {
            BlockPos pos = curb.relative(lane, i);
            helper.assertTrue(level.getBlockState(pos).is(Blocks.POLISHED_ANDESITE) && level.isEmptyBlock(pos.above()),
                    "The saved street must connect to the main road at " + pos);
            BlockPos side = sideCurb.relative(turn, i);
            helper.assertTrue(level.getBlockState(side).is(Blocks.POLISHED_ANDESITE) && level.isEmptyBlock(side.above()),
                    "The saved junction must connect the side street to its house at " + side);
        }
    }

    private static boolean mainRoadEntrance(SectTerrain.Plan plan, BlockPos curb) {
        return plan.roads().stream().anyMatch(road ->
                road.tiles().contains(curb.relative(road.direction().getClockWise(), LargeSectStructure.ROAD_HALF_WIDTH))
                        || road.tiles().contains(curb.relative(road.direction().getCounterClockWise(), LargeSectStructure.ROAD_HALF_WIDTH)));
    }

    static void mountainDistricts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos root = new ChunkPos(0, 0);
        // A diagonal ridge rises away from the entrance, so every axis needs a graded road.
        SectTerrain.Ground ridge = (x, z) -> 90 + Math.floorDiv(x + z, 12);
        SectTerrain.Plan plan = SectTerrain.survey(root, 14, ridge, -56, 280).orElseThrow();
        helper.assertTrue(plan.mountain(), "Mountain terrain must select the graded layout");
        helper.assertTrue(plan.plazas().get(SectPlacement.MAIN_DISTRICT_COUNT - 1).getY() > plan.plazas().getFirst().getY() + 12,
                "Mountain plazas must ascend");
        List<StructurePiece> pieces = new ArrayList<>();
        for (int stage = plan.plazas().size() - 1; stage >= 0; stage--) {
            ChunkPos chunk = ChunkPos.containing(plan.plazas().get(stage));
            List<StructurePiece> local = LargeSectStructure.district(context(level, chunk, 14), plan, stage, ridge).orElseThrow()
                    .getPiecesBuilder().build().pieces();
            checkReferences(helper, chunk, BoundingBox.encapsulatingBoxes(local.stream().map(StructurePiece::getBoundingBox).toList()).orElseThrow());
            pieces.addAll(local);
        }
        helper.assertTrue(templates(pieces).contains("ramp"), "Mountain roads did not use half-step templates");
        helper.assertTrue(pieces.stream().anyMatch(SectFrontage.Entrance.class::isInstance),
                "Mountain roads should support buildings where an approach has a dry landing");
        checkRoad(helper, plan, pieces);
        helper.succeed();
    }

    private static RandomSpreadStructurePlacement primaryPlacement(ServerLevel level) {
        return (RandomSpreadStructurePlacement) level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE_SET, SectWorldgen.id("large"))).value().placement();
    }

    static void checkRoad(GameTestHelper helper, SectTerrain.Plan plan,
                          List<StructurePiece> pieces) {
        helper.assertTrue(plan.roads().stream().anyMatch(road -> road.direction().getAxis() != plan.direction().getAxis()),
                "The large sect requires a lateral district");
        helper.assertTrue(plan.plazas().size() == plan.roads().size() + 1, "Each plaza must join the road network");
        List<StructurePiece> templates = pieces.stream().filter(PoolElementStructurePiece.class::isInstance).toList();
        long arrivalDetails = templates.stream().map(PoolElementStructurePiece.class::cast)
                .filter(piece -> piece.getElement() instanceof SinglePoolElement element
                        && element.getTemplateLocation().getPath().startsWith("plazas/details/"))
                .count();
        helper.assertTrue(arrivalDetails == 5, "The arrival plaza must retain all five details after fitting the district");
        for (BlockPos center : plan.plazas()) {
            PoolElementStructurePiece plaza = templates.stream().filter(piece -> piece.getBoundingBox().isInside(center))
                    .map(PoolElementStructurePiece.class::cast).findFirst().orElseThrow();
            List<StructureTemplate.JigsawBlockInfo> sockets = plaza.getElement().getShuffledJigsawBlocks(helper.getLevel().getStructureManager(),
                    plaza.getPosition(), plaza.getRotation(), RandomSource.create(0));
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos opening = center.relative(direction, SectTerrain.PLAZA_RADIUS);
                helper.assertTrue(sockets.stream().anyMatch(socket -> socket.info().pos().equals(opening)
                                && JigsawBlock.getFrontFacing(socket.info().state()) == direction),
                        "The district street must connect on the plaza axis at " + opening);
            }
        }
        PoolElementStructurePiece gate = templates.stream().map(PoolElementStructurePiece.class::cast)
                .filter(piece -> piece.getElement() instanceof SinglePoolElement element
                        && family(element.getTemplateLocation()).equals("gate"))
                .findFirst().orElseThrow();
        StructureTemplate.JigsawBlockInfo entry = gate.getElement().getShuffledJigsawBlocks(helper.getLevel().getStructureManager(),
                gate.getPosition(), gate.getRotation(), RandomSource.create(0)).getFirst();
        Direction outward = plan.approach().direction();
        BlockPos roadEnd = plan.approach().tiles().getLast();
        helper.assertTrue(gate.getRotation().rotate(Direction.SOUTH) == outward
                        && entry.info().pos().equals(roadEnd.relative(outward))
                        && JigsawBlock.getFrontFacing(entry.info().state()) == outward.getOpposite()
                        && templates.stream().anyMatch(piece -> piece != gate && piece.getBoundingBox().isInside(roadEnd)),
                "Gate must face outward with its back joined to the approach road");
        List<SectStairway> stairs = pieces.stream().filter(SectStairway.class::isInstance).map(SectStairway.class::cast).toList();
        for (SectTerrain.Road road : plan.roads()) {
            ArrayList<BlockPos> checks = new ArrayList<>(road.tiles());
            BlockPos start = plan.plazas().get(road.from()).relative(road.direction(), SectTerrain.PLAZA_RADIUS);
            BlockPos end = plan.plazas().get(road.to()).relative(road.direction().getOpposite(), SectTerrain.PLAZA_RADIUS);
            helper.assertTrue(road.tiles().getFirst().equals(start.relative(road.direction()))
                            && road.tiles().getLast().equals(end.relative(road.direction().getOpposite())),
                    "Road endpoints must line up with both plaza openings");
            for (BlockPos opening : List.of(start, end)) {
                helper.assertTrue(pieces.stream().filter(SectWallPiece.class::isInstance)
                                .noneMatch(wall -> wall.getBoundingBox().isInside(opening.above())),
                        "A connected road must keep its plaza opening at " + opening);
                checks.add(opening);
            }
            for (BlockPos tile : checks) {
                long matches = templates.stream().filter(piece -> piece.getBoundingBox().isInside(tile)).count()
                        + stairs.stream().filter(piece -> piece.covers(tile)).count();
                helper.assertTrue(matches == 1, "Expected one piece covering road surface at " + tile + ", got " + matches);
            }
        }
    }
}
