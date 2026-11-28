package com.iafenvoy.mxt.sect.gametest;

import com.iafenvoy.mxt.sect.registry.SectWorldgen;
import com.iafenvoy.mxt.sect.worldgen.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.List;

import static com.iafenvoy.mxt.sect.gametest.GameTestSupport.*;

final class TerrainGameTests {
    private TerrainGameTests() {
    }

    static void terraceElevations(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).above(24);
        Structure.GenerationContext context = context(level, ChunkPos.containing(origin), level.getSeed());
        int lower = origin.getY() + LargeSectStructure.DECK_HEIGHT;
        BoundingBox site = BoundingBox.fromCorners(origin, origin.offset(42, 0, 42));
        helper.assertTrue(SectTerraces.range(site, lower, shore(origin, lower, 2, 4)).contains(1),
                "A narrow, shallow bank can support a terrace raised above the water");
        helper.assertFalse(SectTerraces.range(site, lower, shore(origin, lower, 3, 4)).fits(),
                "A deep strip must not pass the terrace check");
        helper.assertFalse(SectTerraces.range(site, lower, shore(origin, lower, 2, 9)).fits(),
                "A broad shallow flooded area must not pass the terrace check");
        SectTerrain.Ground hill = (x, z) -> lower + Math.clamp(Math.floorDiv(origin.getZ() - z, 3), 0, 10);
        PoolElementStructurePiece plaza = piece(level, "medium_plaza", origin);
        PoolElementStructurePiece avenue = piece(level, "avenue", origin.offset(15, 0, -31));
        BlockPos hallOrigin = origin.north(68);
        PoolElementStructurePiece hall = piece(level, "inner_hall", hallOrigin);
        List<PoolElementStructurePiece> fitted = SectStreetLayout.fit(context, List.of(plaza, avenue, hall), false, hill).orElseThrow()
                .build().pieces().stream().filter(PoolElementStructurePiece.class::isInstance)
                .map(PoolElementStructurePiece.class::cast).toList();
        helper.assertTrue(fitted.size() == 3 && hall.getPosition().getY() - plaza.getPosition().getY() == 10,
                "Courtyards on different shelves must use different elevations");
        PoolElementStructurePiece street = fitted.get(1);
        List<StructureTemplate.JigsawBlockInfo> sockets = street.getElement().getShuffledJigsawBlocks(level.getStructureManager(), street.getPosition(),
                Rotation.NONE, RandomSource.create(0));
        helper.assertTrue(sockets.stream().anyMatch(socket -> socket.info().pos().equals(origin.offset(21, 12, -31)))
                        && sockets.stream().anyMatch(socket -> socket.info().pos().equals(origin.offset(21, 2, -1))),
                "Both street entrances must match their courtyard decks");

        // The block ridge crosses half of the upper building footprint.
        SectTerrain.Ground ridge = (x, z) -> hill.at(x, z) + (x >= origin.getX() + 20 && z < origin.getZ() - 40 ? 16 : 0);
        helper.assertTrue(SectStreetLayout.fit(context, List.of(piece(level, "medium_plaza", origin),
                        piece(level, "avenue", origin.offset(15, 0, -31)), piece(level, "inner_hall", hallOrigin)),
                false, ridge).isEmpty(), "A building footprint that intersects a rock face must be rejected");

        placeTestPieces(level, List.of(hall), hall.getPosition());
        BlockPos hallRoad = hall.getPosition().offset(21, LargeSectStructure.DECK_HEIGHT, 13);
        for (int across = -3; across <= 3; across++) {
            BlockPos paving = hallRoad.east(across);
            BlockState floor = level.getBlockState(paving);
            helper.assertTrue(Math.abs(across) == 3 ? floor.is(Blocks.GRASS_BLOCK)
                            : floor.is(Blocks.SMOOTH_STONE) || floor.is(Blocks.POLISHED_ANDESITE) || floor.is(Blocks.ANDESITE),
                    "The inner court needs five paved blocks and a verge on each side at " + paving);
            for (int y = paving.getY() + 1; y <= hall.getBoundingBox().maxY(); y++) {
                BlockPos above = paving.atY(y);
                helper.assertTrue(level.isEmptyBlock(above), "The hall platform and eaves must clear the avenue at " + above);
            }
        }
        BlockPos entrance = hall.getPosition().offset(9, LargeSectStructure.DECK_HEIGHT, 25);
        helper.assertTrue(level.getBlockState(entrance).is(Blocks.POLISHED_ANDESITE), "The side path should reach the hall stairs");
        helper.succeed();
    }

    private static SectTerrain.Ground shore(BlockPos origin, int surface, int depth, int width) {
        return new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                return surface;
            }

            @Override
            public int solidAt(int x, int z) {
                return x < origin.getX() + width ? surface - depth : surface;
            }
        };
    }

    static void districtTerraceEdges(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos site = helper.absolutePos(BlockPos.ZERO).offset(384, 80, 512);
        ChunkPos west = ChunkPos.containing(site);
        BlockPos facade = new BlockPos(west.getMaxBlockX() - 1, site.getY(), west.getMiddleBlockPosition(0).getZ());
        BlockPos first = facade.east();
        BlockPos second = facade.east(2);
        BlockPos slope = facade.east(4);
        BlockPos forecourt = facade.west(5);
        BlockPos outside = facade.east(9);
        BlockPos road = second.south(2);
        BlockPos water = second.north(2);
        for (BlockPos column : List.of(facade, first, second, slope, forecourt, outside, road)) {
            for (int y = 0; y < 7; y++) {
                level.setBlockAndUpdate(column.above(y), Blocks.DIRT.defaultBlockState());
            }
            level.setBlockAndUpdate(column.above(7), Blocks.GRASS_BLOCK.defaultBlockState());
        }
        level.setBlockAndUpdate(second.above(8), Blocks.SHORT_GRASS.defaultBlockState());
        level.setBlockAndUpdate(forecourt.above(8), Blocks.POPPY.defaultBlockState());
        level.setBlockAndUpdate(water, Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(water.above(), Blocks.WATER.defaultBlockState());

        BoundingBox terrace = BoundingBox.fromCorners(facade.offset(-7, 0, -2), facade.south(2));
        SectTerraceEdge edge = new SectTerraceEdge(terrace, facade.getY());
        edge = new SectTerraceEdge(edge.createTag(StructurePieceSerializationContext.fromLevel(level)));
        Registry<Structure> structures = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        Structure large = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, SectWorldgen.id("large"))).value();
        Structure district = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, SectWorldgen.id("large_district"))).value();
        SectGroundPiece building = new SectGroundPiece(BoundingBox.fromCorners(facade.below(2), facade.above(8)), false, Direction.Axis.Z);
        SectGroundPiece roadway = new SectGroundPiece(BoundingBox.fromCorners(road.below(2), road.above(8)), true, Direction.Axis.Z);
        ChunkPos east = ChunkPos.containing(second);
        LevelChunk westChunk = level.getChunk(west.x(), west.z());
        LevelChunk eastChunk = level.getChunk(east.x(), east.z());
        westChunk.setStartForStructure(large, new StructureStart(large, west, 0, new PiecesContainer(List.of(building, edge))));
        eastChunk.setStartForStructure(district, new StructureStart(district, east, 0, new PiecesContainer(List.of(roadway))));
        westChunk.addReferenceForStructure(large, west.pack());
        eastChunk.addReferenceForStructure(large, west.pack());
        eastChunk.addReferenceForStructure(district, east.pack());

        placeTestPieces(level, List.of(edge), facade);
        for (BlockPos graded : List.of(first, second, slope.above(2), forecourt)) {
            helper.assertTrue(level.getBlockState(graded).is(Blocks.GRASS_BLOCK) && level.isEmptyBlock(graded.above()),
                    "The hillside should meet the terrace grade at " + graded);
        }
        for (BlockPos untouched : List.of(facade, outside, road)) {
            helper.assertTrue(level.getBlockState(untouched.above(7)).is(Blocks.GRASS_BLOCK),
                    "Terrace grading must respect other pieces and the edge of the work area at " + untouched);
        }
        helper.assertTrue(level.getBlockState(water.above()).is(Blocks.WATER), "Terrace grading must leave the water channel intact");
        helper.succeed();
    }

    static void snowOnPaving(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunkPos = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO).offset(384, 80, 448));
        BlockPos deck = chunkPos.getMiddleBlockPosition(helper.absolutePos(BlockPos.ZERO).getY() + 80);
        BlockPos garden = deck.south(2);
        BlockPos roof = deck.east(2).above(5);
        BlockPos outside = deck.west(4);
        BoundingBox footprint = BoundingBox.fromCorners(deck.offset(-1, -2, -3), deck.offset(3, 7, 3));
        SectGroundPiece foundation = new SectGroundPiece(footprint, false, Direction.Axis.Z);
        Structure structure = level.registryAccess().lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, SectWorldgen.id("large"))).value();
        LevelChunk chunk = level.getChunk(chunkPos.x(), chunkPos.z());
        chunk.setStartForStructure(structure, new StructureStart(structure, chunkPos, 0, new PiecesContainer(List.of(foundation))));
        chunk.addReferenceForStructure(structure, chunkPos.pack());
        level.setBlockAndUpdate(deck, Blocks.POLISHED_ANDESITE.defaultBlockState());
        level.setBlockAndUpdate(garden, Blocks.GRASS_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(roof, Blocks.STONE_BRICKS.defaultBlockState());
        level.setBlockAndUpdate(outside, Blocks.POLISHED_ANDESITE.defaultBlockState());
        Biome cold = level.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.SNOWY_PLAINS).value();

        helper.assertFalse(cold.shouldSnow(level, deck.above()), "New snow must skip sect paving");
        for (BlockPos control : List.of(garden, roof, outside)) {
            helper.assertTrue(cold.shouldSnow(level, control.above()), "Snow should still settle at " + control);
        }
        for (BlockPos surface : List.of(deck, garden, roof, outside)) {
            BlockPos snow = surface.above();
            BlockState state = Blocks.SNOW.defaultBlockState();
            level.setBlockAndUpdate(snow, state);
            state.randomTick(level, snow, RandomSource.create(0));
            helper.assertTrue(surface.equals(deck) ? level.isEmptyBlock(snow) : level.getBlockState(snow).is(Blocks.SNOW),
                    "Existing snow was not handled according to its surface at " + surface);
        }
        helper.succeed();
    }
}
