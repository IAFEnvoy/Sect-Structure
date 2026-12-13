package com.iafenvoy.mxt.sect.gametest.structure;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.registry.tag.SectStructureTags;
import com.iafenvoy.mxt.sect.world.road.SectGroundPiece;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.road.SectStreetLayout;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraceEdge;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraces;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.SnowyBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkPyramid;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jspecify.annotations.NonNull;

import java.util.List;

import static com.iafenvoy.mxt.sect.gametest.GameTestSupport.*;

public final class TerrainGameTests {
    private TerrainGameTests() {
    }

    public static void terraceElevations(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).above(24);
        Structure.GenerationContext context = context(level, ChunkPos.containing(origin), level.getSeed());
        int lower = origin.getY() + LargeSectStructure.DECK_HEIGHT;
        BoundingBox site = BoundingBox.fromCorners(origin, origin.offset(42, 0, 42));
        helper.assertTrue(SectTerraces.range(site, lower, shore(origin, lower, 2, 4)).contains(1),
                "A narrow, shallow bank can support a terrace raised above the water");
        helper.assertTrue(SectTerraces.range(site, lower, shore(origin, lower, 3, 8)).contains(1),
                "A narrow shelf of up to three blocks of water can support a raised terrace");
        helper.assertFalse(SectTerraces.range(site, lower, shore(origin, lower, 4, 4)).fits(),
                "A deep strip must not pass the terrace check");
        helper.assertFalse(SectTerraces.range(site, lower, shore(origin, lower, 2, 9)).fits(),
                "A broad shallow flooded area must not pass the terrace check");
        BoundingBox lot = BoundingBox.fromCorners(origin, origin.offset(12, 0, 15));
        helper.assertTrue(SectTerraces.lotRange(lot, lower, shore(origin, lower, 3, 4)).contains(1),
                "A small waterfront lot may reserve up to one quarter of its sampled footprint over shallow water");
        helper.assertFalse(SectTerraces.lotRange(lot, lower, shore(origin, lower, 3, 8)).fits(),
                "A waterfront lot still has a limit on its share of flooded land");
        SectTerraces.Range plazaPuddle = SectTerraces.range(site, lower, puddle(site.getCenter(), lower, 3));
        SectTerraces.Range lotPuddle = SectTerraces.lotRange(lot, lower, puddle(lot.getCenter(), lower, 3));
        helper.assertTrue(plazaPuddle.contains(1) && !plazaPuddle.contains(0) && lotPuddle.contains(1) && !lotPuddle.contains(0),
                "A shallow puddle at the center may sit under the plaza or lot, with the deck raised above the water");
        helper.assertFalse(SectTerraces.range(site, lower, puddle(site.getCenter(), lower, 4)).fits(),
                "A deep pool at the center still exceeds the water depth limit");
        SectTerrain.Ground steppedLot = (x, z) -> x <= lot.getCenter().getX() ? lower - 6 : lower + 7;
        helper.assertTrue(SectTerraces.lotRange(lot, lower, steppedLot).contains(0),
                "Large frontage can accept two extra blocks of terrain relief at its entrance height");
        helper.assertFalse(SectTerraces.range(lot, lower, steppedLot).fits(),
                "The same terrain stays beyond the fill and cut budget of ordinary courtyards");
        PoolElementStructurePiece plaza = piece(level, "sect/medium_plaza", origin);
        SectTerrain.Ground hollow = (x, z) -> x > site.minX() && x < site.maxX() && z > site.minZ() && z < site.maxZ()
                ? lower - 12 : lower;
        helper.assertTrue(SectStreetLayout.terraceShift(context, List.of(plaza), hollow).orElseThrow() == 0,
                "A sunken interior must keep the plaza flush with its four edges");
        helper.assertTrue(SectStreetLayout.terraceShift(context, List.of(plaza), puddle(site.getCenter(), lower, 3)).orElseThrow() == 1,
                "A center puddle can still raise the deck above the water");
        helper.assertFalse(SectTerraces.range(site, lower, (x, z) -> hollow.at(x, z) == lower ? lower : lower - 64).fits(),
                "A hollow beyond the reach of the foundation must not pass the terrace check");
        SectTerrain.Ground shallowEdge = (x, z) -> x == site.minX() && Math.abs(z - site.getCenter().getZ()) <= 5
                ? lower - 10 : lower;
        helper.assertTrue(SectStreetLayout.terraceShift(context, List.of(plaza), shallowEdge).orElseThrow() == 0,
                "A short low section of the edge should use deeper foundations without lowering the plaza");
        SectTerrain.Ground lowSide = (x, z) -> x == site.minX() ? lower - 10 : lower;
        helper.assertTrue(SectStreetLayout.terraceShift(context, List.of(plaza), lowSide).orElseThrow() == -5,
                "A broad low edge must still respect the regular fill budget");

        ChunkPos root = ChunkPos.containing(origin);
        BlockPos center = root.getMiddleBlockPosition(lower);
        SectTerrain.Ground districtHollow = (x, z) -> Math.max(Math.abs(x - center.getX()), Math.abs(z - center.getZ())) < SectTerrain.PLAZA_RADIUS
                ? lower - 12 : lower;
        SectTerrain.Plan plan = SectTerrain.survey(root, 41777, districtHollow, level.getMinY(), level.getMaxY()).orElseThrow();
        helper.assertTrue(plan.plazas().getFirst().equals(center),
                "The large campus must plan its first plaza and road connections at the height of the perimeter");

        SectTerrain.Ground hill = (x, z) -> lower + Math.clamp(Math.floorDiv(origin.getZ() - z, 3), 0, 10);
        PoolElementStructurePiece avenue = piece(level, "roads/avenue", origin.offset(15, 0, -31));
        BlockPos hallOrigin = origin.north(68);
        PoolElementStructurePiece hall = piece(level, "sect/inner_hall", hallOrigin);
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
        helper.assertTrue(SectStreetLayout.fit(context, List.of(piece(level, "sect/medium_plaza", origin),
                        piece(level, "roads/avenue", origin.offset(15, 0, -31)), piece(level, "sect/inner_hall", hallOrigin)),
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

    private static SectTerrain.Ground puddle(BlockPos center, int surface, int depth) {
        return new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                return surface;
            }

            @Override
            public int solidAt(int x, int z) {
                return x == center.getX() && z == center.getZ() ? surface - depth : surface;
            }
        };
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

    public static void districtTerraceEdges(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos site = helper.absolutePos(BlockPos.ZERO).offset(384, 80, 512);
        ChunkPos west = ChunkPos.containing(site);
        BlockPos facade = new BlockPos(west.getMaxBlockX() - 1, site.getY(), west.getMiddleBlockPosition(0).getZ());
        BlockPos first = facade.east();
        BlockPos second = facade.east(2);
        BlockPos third = facade.east(3);
        BlockPos slope = facade.east(4);
        BlockPos shoulder = facade.east(6);
        BlockPos forecourt = facade.west(5);
        BlockPos outside = facade.east(9);
        BlockPos road = second.south(2);
        BlockPos water = second.north(2);
        BlockPos cliff = first.south();
        BlockPos valley = facade.west(2).south(3);
        List<BlockPos> columns = List.of(facade, first, second, third, slope, shoulder, forecourt, outside, road, cliff);
        int[] heights = {7, 5, 5, 7, 7, 9, 5, 7, 7, 22};
        for (int i = 0; i < columns.size(); i++) {
            BlockPos column = columns.get(i);
            for (int y = -2; y < heights[i]; y++)
                level.setBlockAndUpdate(column.above(y), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(column.above(heights[i]), Blocks.GRASS_BLOCK.defaultBlockState());
        }
        level.setBlockAndUpdate(valley.below(5), Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(valley.below(4), Blocks.GRASS_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(second.above(8), Blocks.SHORT_GRASS.defaultBlockState());
        level.setBlockAndUpdate(forecourt.above(8), Blocks.POPPY.defaultBlockState());
        level.setBlockAndUpdate(water, Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(water.above(), Blocks.WATER.defaultBlockState());

        BoundingBox terrace = BoundingBox.fromCorners(facade.offset(-7, 0, -2), facade.south(2));
        SectTerraceEdge edge = new SectTerraceEdge(terrace, facade.getY());
        edge = new SectTerraceEdge(edge.createTag(StructurePieceSerializationContext.fromLevel(level)));
        SectTerraceEdge overlap = new SectTerraceEdge(terrace, facade.getY());
        Registry<Structure> structures = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        Structure large = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("large"))).value();
        Structure district = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("large_district"))).value();
        SectGroundPiece building = new SectGroundPiece(BoundingBox.fromCorners(facade.below(2), facade.above(8)), false, Direction.Axis.Z);
        SectGroundPiece roadway = new SectGroundPiece(BoundingBox.fromCorners(road.below(2), road.above(8)), true, Direction.Axis.Z);
        ChunkPos east = ChunkPos.containing(second);
        LevelChunk westChunk = level.getChunk(west.x(), west.z());
        LevelChunk eastChunk = level.getChunk(east.x(), east.z());
        westChunk.setStartForStructure(large, new StructureStart(large, west, 0, new PiecesContainer(List.of(building, edge, overlap))));
        eastChunk.setStartForStructure(district, new StructureStart(district, east, 0, new PiecesContainer(List.of(roadway))));
        westChunk.addReferenceForStructure(large, west.pack());
        eastChunk.addReferenceForStructure(large, west.pack());
        eastChunk.addReferenceForStructure(district, east.pack());

        placeTestPieces(level, List.of(overlap, edge), facade);
        for (BlockPos graded : List.of(first, second.above(), third.above(4), slope.above(4), shoulder.above(8), forecourt)) {
            helper.assertTrue(level.getBlockState(graded).is(Blocks.GRASS_BLOCK) && level.isEmptyBlock(graded.above()),
                    "The hillside should meet the terrace grade at " + graded);
        }
        for (int y = -1; y <= 3; y++)
            helper.assertTrue(level.getBlockState(slope.offset(0, y, 0)).is(Blocks.DIRT),
                    "The terrace should replace rock beneath the cut surface with soil");
        helper.assertTrue(level.isEmptyBlock(slope.east().above(3)) && level.getBlockState(slope.above(3)).is(Blocks.DIRT),
                "The exposed side of the cut tread should be soil");
        helper.assertTrue(level.getBlockState(slope.below(2)).is(Blocks.STONE), "The deep rock below the topsoil should stay in place");
        helper.assertTrue(level.getBlockState(valley.below(4)).is(Blocks.GRASS_BLOCK) && level.isEmptyBlock(valley.below(3)),
                "Terrace grading should preserve the height of the hollow");
        for (BlockPos untouched : List.of(facade, outside, road)) {
            helper.assertTrue(level.getBlockState(untouched.above(7)).is(Blocks.GRASS_BLOCK),
                    "Terrace grading must respect other pieces and the edge of the work area at " + untouched);
        }
        helper.assertTrue(level.getBlockState(cliff.above(22)).is(Blocks.GRASS_BLOCK), "The high natural cliff must stay intact");
        helper.assertTrue(level.getBlockState(water.above()).is(Blocks.WATER), "Terrace grading must leave the water channel intact");
        helper.succeed();
    }

    public static void buildingTerraceEdges(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // Keep the building's full grading area clear of the district test's registered terrace pieces.
        BlockPos area = helper.absolutePos(BlockPos.ZERO).offset(1024, 80, 1024);
        ChunkPos west = ChunkPos.containing(area);
        BlockPos edge = new BlockPos(west.getMaxBlockX(), area.getY(), west.getMiddleBlockZ());
        BlockPos mound = edge.east(), hollow = edge.west(4).south(2), water = edge.east(2).south(2);
        BlockPos far = edge.east(11), outside = edge.east(14);
        for (BlockPos column : List.of(mound, far, outside)) {
            for (int y = -2; y < 8; y++)
                level.setBlockAndUpdate(column.above(y), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(column.above(8), Blocks.SAND.defaultBlockState());
        }
        level.setBlockAndUpdate(hollow.below(6), Blocks.SANDSTONE.defaultBlockState());
        level.setBlockAndUpdate(hollow.below(5), Blocks.SAND.defaultBlockState());
        level.setBlockAndUpdate(water.below(), Blocks.SANDSTONE.defaultBlockState());
        level.setBlockAndUpdate(water, Blocks.WATER.defaultBlockState());
        SectTerraceEdge slope = SectTerraceEdge.building(BoundingBox.fromCorners(edge.west(8).north(), edge.south()), edge.getY());
        SectTerraceEdge restored = new SectTerraceEdge(slope.createTag(StructurePieceSerializationContext.fromLevel(level)));
        placeTestPieces(level, List.of(restored), edge);
        helper.assertTrue(level.getBlockState(mound).is(Blocks.SAND) && level.isEmptyBlock(mound.above()),
                "The high side must transition to the building and retain its sand surface across chunks");
        helper.assertTrue(level.getBlockState(hollow).is(Blocks.SAND) && level.getBlockState(hollow.below()).is(Blocks.SANDSTONE),
                "The low side must rise to the building and support its sand surface");
        helper.assertTrue(level.getBlockState(far.above(7)).is(Blocks.SAND) && level.getBlockState(outside.above(8)).is(Blocks.SAND)
                        && level.getBlockState(water).is(Blocks.WATER),
                "The grade must taper at its perimeter and preserve water");
        helper.succeed();
    }

    public static void snowOnPaving(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunkPos = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO).offset(384, 80, 448));
        BlockPos deck = chunkPos.getMiddleBlockPosition(helper.absolutePos(BlockPos.ZERO).getY() + 80);
        BlockPos garden = deck.south(2);
        BlockPos roof = deck.east(2).above(5);
        BlockPos outside = deck.west(4);
        BoundingBox footprint = BoundingBox.fromCorners(deck.offset(-1, -2, -3), deck.offset(3, 7, 3));
        SectGroundPiece foundation = new SectGroundPiece(footprint, false, Direction.Axis.Z);
        Structure structure = level.registryAccess().lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("large"))).value();
        LevelChunk chunk = level.getChunk(chunkPos.x(), chunkPos.z());
        chunk.setStartForStructure(structure, new StructureStart(structure, chunkPos, 0, new PiecesContainer(List.of(foundation))));
        chunk.addReferenceForStructure(structure, chunkPos.pack());
        level.setBlockAndUpdate(deck, Blocks.POLISHED_ANDESITE.defaultBlockState());
        level.setBlockAndUpdate(garden, Blocks.GRASS_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(roof, Blocks.STONE_BRICKS.defaultBlockState());
        level.setBlockAndUpdate(outside, Blocks.POLISHED_ANDESITE.defaultBlockState());
        Biome cold = level.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.SNOWY_PLAINS).value();

        for (BlockPos control : List.of(deck, garden, roof, outside)) {
            helper.assertTrue(cold.shouldSnow(level, control.above()), "Snow should still settle at " + control);
        }
        for (BlockPos surface : List.of(deck, garden, roof, outside)) {
            BlockPos snow = surface.above();
            BlockState state = Blocks.SNOW.defaultBlockState();
            level.setBlockAndUpdate(snow, state);
            state.randomTick(level, snow, RandomSource.create(0));
            helper.assertTrue(level.getBlockState(snow).is(Blocks.SNOW), "Snow should remain on an unlit surface at " + surface);
        }
        helper.succeed();
    }

    public static void structureGenerationSnow(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        Registry<Structure> structures = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        Structure temple = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("large"))).value();
        Structure countyRoad = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("county_road"))).value();
        Structure igloo = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, Identifier.withDefaultNamespace("igloo"))).value();
        for (String id : List.of("small", "medium", "large", "large_district", "enormous", "enormous_district", "county", "county_road"))
            helper.assertTrue(structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id(id))).is(SectStructureTags.PREVENT_SNOW),
                    id + " must be included in the default snow prevention tag");
        ChunkPos west = new ChunkPos(-1, 0);
        BlockPos westRoof = new BlockPos(-1, 90, 4);
        BlockPos eastRoof = westRoof.east();
        BlockPos grass = westRoof.south().below(4);
        BlockPos authoredSnow = grass.south();
        BlockPos natural = authoredSnow.south();
        BlockPos water = natural.south();
        BlockPos road = natural.west();
        BlockState roof = Blocks.SPRUCE_PLANKS.defaultBlockState();
        BlockState snowyGrass = Blocks.GRASS_BLOCK.defaultBlockState().setValue(SnowyBlock.SNOWY, true);
        BlockState snow = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 3);

        StructurePiece building = new StructurePiece(StructurePieceType.JIGSAW, 0, BoundingBox.fromCorners(natural, eastRoof)) {
            @Override
            protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, @NonNull CompoundTag tag) {
            }

            @Override
            public void postProcess(@NonNull WorldGenLevel region, @NonNull StructureManager manager, @NonNull ChunkGenerator generator, @NonNull RandomSource random,
                                    BoundingBox bounds, @NonNull ChunkPos chunk, @NonNull BlockPos pivot) {
                if (bounds.isInside(westRoof)) {
                    region.setBlock(westRoof, roof, 2);
                    region.setBlock(grass, snowyGrass, 2);
                    region.setBlock(authoredSnow.above(), snow, 2);
                }
                if (bounds.isInside(eastRoof)) region.setBlock(eastRoof, roof, 2);
            }
        };
        StructureStart buildingStart = new StructureStart(temple, west, 0, new PiecesContainer(List.of(building)));
        StructureStart roadStart = new StructureStart(countyRoad, west, 0, new PiecesContainer(List.of(
                new SectStairway(List.of(new SectStairway.Tread(road, null, -1))))));

        for (ChunkPos chunk : List.of(west, new ChunkPos(0, 0))) {
            WorldGenRegion region = snowTestRegion(level, chunk);
            StructureManager manager = level.structureManager().forWorldGenRegion(region);
            BoundingBox bounds = new BoundingBox(chunk.getMinBlockX(), level.getMinY(), chunk.getMinBlockZ(),
                    chunk.getMaxBlockX(), level.getMaxY(), chunk.getMaxBlockZ());
            boolean isWest = chunk.equals(west);
            if (isWest) {
                region.setBlock(grass, snowyGrass, 2);
                region.setBlock(grass.above(), snow, 2);
                region.setBlock(authoredSnow, Blocks.DIRT.defaultBlockState(), 2);
                region.setBlock(natural, Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                region.setBlock(water, Blocks.WATER.defaultBlockState(), 2);
                region.setBlock(road.above(), snow, 2);
                roadStart.placeInChunk(region, manager, generator, region.getRandom(), bounds, chunk);
            }
            buildingStart.placeInChunk(region, manager, generator, region.getRandom(), bounds, chunk);
            if (isWest) {
                helper.assertTrue(region.isEmptyBlock(grass.above()) && !region.getBlockState(grass).getValue(SnowyBlock.SNOWY),
                        "Structure placement must clear existing snow and reset snowy grass");
                helper.assertTrue(region.isEmptyBlock(road.above()), "County road construction must clear existing snow");
            }

            Feature.FREEZE_TOP_LAYER.place(NoneFeatureConfiguration.INSTANCE, region, generator, region.getRandom(), chunk.getWorldPosition());
            BlockPos localRoof = isWest ? westRoof : eastRoof;
            helper.assertTrue(region.getBlockState(localRoof) == roof && region.isEmptyBlock(localRoof.above()),
                    "World generation must skip a constructed roof in either chunk");
            if (isWest) {
                helper.assertTrue(region.getBlockState(road).is(Blocks.POLISHED_ANDESITE) && region.isEmptyBlock(road.above()),
                        "World generation must skip the finished county road");
                helper.assertTrue(region.isEmptyBlock(grass.above()), "World generation must skip the constructed grass surface");
                helper.assertTrue(region.getBlockState(authoredSnow.above()) == snow, "Authored snow layers must be preserved");
                helper.assertTrue(region.getBlockState(natural.above()).is(Blocks.SNOW)
                                && region.getBlockState(natural).getValue(SnowyBlock.SNOWY),
                        "Unbuilt ground inside the structure bounds must still get snow");
                helper.assertTrue(region.getBlockState(water).is(Blocks.ICE), "Natural water must still freeze");
            }
        }

        ChunkPos east = ChunkPos.containing(eastRoof);
        WorldGenRegion region = snowTestRegion(level, east);
        BoundingBox bounds = new BoundingBox(east.getMinBlockX(), level.getMinY(), east.getMinBlockZ(),
                east.getMaxBlockX(), level.getMaxY(), east.getMaxBlockZ());
        new StructureStart(igloo, west, 0, new PiecesContainer(List.of(building)))
                .placeInChunk(region, level.structureManager().forWorldGenRegion(region), generator, region.getRandom(), bounds, east);
        Feature.FREEZE_TOP_LAYER.place(NoneFeatureConfiguration.INSTANCE, region, generator, region.getRandom(), east.getWorldPosition());
        helper.assertTrue(region.getBlockState(eastRoof.above()).is(Blocks.SNOW),
                "The same building piece placed by an untagged structure must still get snow");
        helper.succeed();
    }

    private static WorldGenRegion snowTestRegion(ServerLevel level, ChunkPos pos) {
        ProtoChunk chunk = new ProtoChunk(pos, UpgradeData.EMPTY, level, PalettedContainerFactory.create(level.registryAccess()), null);
        chunk.setPersistedStatus(ChunkStatus.CARVERS);
        Holder<Biome> biome = level.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.SNOWY_PLAINS);
        return new WorldGenRegion(level, StaticCache2D.create(pos.x(), pos.z(), 0, (x, z) -> null),
                ChunkPyramid.GENERATION_PYRAMID.getStepTo(ChunkStatus.FEATURES), chunk) {
            @Override
            public ChunkAccess getChunk(int x, int z, @NonNull ChunkStatus status, boolean loadOrGenerate) {
                if (x != pos.x() || z != pos.z())
                    throw new IllegalArgumentException("Unexpected snow fixture chunk " + new ChunkPos(x, z));
                return chunk;
            }

            @Override
            public @NonNull Holder<Biome> getBiome(@NonNull BlockPos ignored) {
                return biome;
            }
        };
    }
}
