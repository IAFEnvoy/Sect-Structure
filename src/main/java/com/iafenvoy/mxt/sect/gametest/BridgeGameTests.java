package com.iafenvoy.mxt.sect.gametest;

import com.iafenvoy.mxt.sect.worldgen.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;

import java.util.List;
import java.util.Set;

import static com.iafenvoy.mxt.sect.gametest.GameTestSupport.*;

final class BridgeGameTests {
    private BridgeGameTests() {
    }

    static void bridgeAndFoundations(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunk = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO).offset(144, 0, 160));
        BlockPos origin = new BlockPos(chunk.getBlockX(3), level.getMinY() + 38, chunk.getBlockZ(3));
        int deck = origin.getY() + LargeSectStructure.DECK_HEIGHT;
        SectTerrain.Ground brook = new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                return z >= origin.getZ() + 3 && z <= origin.getZ() + 9 ? deck - 1 : deck;
            }

            @Override
            public int solidAt(int x, int z) {
                int surface = this.at(x, z);
                return surface == deck - 1 ? deck - 7 : surface;
            }
        };
        helper.assertFalse(SectTerraces.range(BoundingBox.fromCorners(origin.south(4), origin.offset(6, 0, 8)),
                deck, brook).fits(), "A flooded building lot must be rejected");
        helper.assertTrue(SectTerraces.range(BoundingBox.fromCorners(origin.south(10), origin.offset(6, 0, 15)),
                deck, brook).contains(0), "A dry lot on the far bank must remain available");

        BlockPos north = origin.offset(4, LargeSectStructure.DECK_HEIGHT, 0);
        BlockPos south = north.south(12);
        Structure.GenerationContext context = context(level, chunk, level.getSeed());
        PoolElementStructurePiece street = piece(level, "garden_walk", origin);
        PoolElementStructurePiece loose = SectStreetLayout.grade(context, List.of(street), street, (SectStreetElement) street.getElement(), brook,
                List.of(new SectStreetLayout.End(north, Direction.NORTH, true),
                        new SectStreetLayout.End(south, Direction.SOUTH, true)), 0).orElseThrow();
        StructurePieceSerializationContext serialization = StructurePieceSerializationContext.fromLevel(level);
        PoolElementStructurePiece graded = new PoolElementStructurePiece(serialization, loose.createTag(serialization));
        prepareTestStream(level, origin);
        placeTestPieces(level, List.of(graded), north);
        BlockPos bridge = north.south(6).above(2);
        helper.assertTrue(level.getBlockState(bridge).is(Blocks.DARK_OAK_PLANKS) || level.getBlockState(bridge).is(Blocks.STONE_BRICKS),
                "The garden bridge needs its timber or stone deck");
        checkBoatClearance(helper, bridge);
        BlockState railing = level.getBlockState(bridge.east(3).above());
        helper.assertTrue(railing.is(Blocks.DARK_OAK_FENCE)
                        && !railing.getValue(CrossCollisionBlock.PROPERTY_BY_DIRECTION.get(Direction.WEST)),
                "A wet road edge needs a fence running alongside the deck");

        BlockPos districtRoad = north.east(27);
        prepareTestStream(level, origin.east(27));
        level.setBlock(districtRoad.south(6).above(12), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        List<BlockPos> tiles = SectTerrain.gradeRoad(districtRoad, deck, 13, Direction.SOUTH, brook,
                level.getMinY() + 3, level.getMaxY(), 8);
        helper.assertTrue(tiles.size() == 13, "The route between districts must be able to cross the stream");
        StructurePiecesBuilder pieces = new StructurePiecesBuilder();
        int middle = tiles.size() / 2;
        LargeSectStructure.placeRoad(context, pieces, tiles, Direction.SOUTH, brook, false, 0, middle);
        Structure.GenerationContext otherDistrict = context(level, ChunkPos.containing(tiles.getLast().south(24)), level.getSeed());
        LargeSectStructure.placeRoad(otherDistrict, pieces, tiles, Direction.SOUTH, brook, false, middle, tiles.size());
        List<StructurePiece> crossing = pieces.build().pieces();
        long jointStyles = crossing.stream().filter(PoolElementStructurePiece.class::isInstance)
                .map(PoolElementStructurePiece.class::cast)
                .map(piece -> ((SinglePoolElement) piece.getElement()).getTemplateLocation())
                .filter(id -> id.getPath().startsWith("bridges/bridge_joint_")).distinct().count();
        helper.assertTrue(jointStyles == 1, "Both districts need the same bridge style");
        placeTestPieces(level, crossing, districtRoad);
        checkBoatClearance(helper, tiles.get(6));
        helper.assertTrue(level.isEmptyBlock(districtRoad.south(6).above(12)),
                "The cross-district bridge should clear overhead obstructions");
        int pierOffset = Math.floorMod(-(districtRoad.getZ() + 3), SectGroundPiece.PIER_SPACING);
        BlockPos pierRow = tiles.get(3 + pierOffset);
        int streambed = origin.getY() - 5;
        // A pier can land under the stone ramp at either end of a timber crossing.
        Block districtShaft = level.getBlockState(pierRow).is(Blocks.SPRUCE_PLANKS)
                ? Blocks.SPRUCE_LOG : Blocks.STONE_BRICKS;
        checkPiers(helper, pierRow, streambed, districtShaft);
        checkBoatClearance(helper, pierRow);
        int gardenPier = 3 + Math.floorMod(-(north.getZ() + 3), SectGroundPiece.PIER_SPACING);
        Block gardenShaft = level.getBlockState(bridge).is(Blocks.DARK_OAK_PLANKS) ? Blocks.DARK_OAK_LOG : Blocks.STONE_BRICKS;
        checkPiers(helper, north.south(gardenPier).above(2), streambed, gardenShaft);

        BlockPos base = origin.east(42);
        SectGroundPiece foundation = new SectGroundPiece(BoundingBox.fromCorners(base, base.above(6)), false, Direction.Axis.Z);
        level.setBlock(base.below(3), Blocks.ACACIA_LOG.defaultBlockState(), Block.UPDATE_CLIENTS);
        placeTestPieces(level, List.of(new SectGroundPiece(foundation.createTag(serialization))), base);
        helper.assertTrue(level.getBlockState(base.below(3)).is(Blocks.STONE_BRICKS)
                        && level.getBlockState(base.below(25)).is(Blocks.STONE_BRICKS),
                "The foundation must reach solid ground through the canopy and the drop below it");
        helper.succeed();
    }

    private static void checkBoatClearance(GameTestHelper helper, BlockPos bridge) {
        ServerLevel level = helper.getLevel();
        for (int across = -2; across <= 2; across++) {
            BlockPos deck = bridge.east(across);
            helper.assertTrue(level.isEmptyBlock(deck.below()) && level.isEmptyBlock(deck.below(2))
                            && level.getFluidState(deck.below(3)).is(FluidTags.WATER),
                    "Two open blocks are required between the deck and water at " + deck);
        }
    }

    private static void checkPiers(GameTestHelper helper, BlockPos row, int streambed, Block material) {
        ServerLevel level = helper.getLevel();
        Block capMaterial = material == Blocks.STONE_BRICKS ? Blocks.CHISELED_STONE_BRICKS : material;
        for (Direction side : List.of(Direction.WEST, Direction.EAST)) {
            BlockPos cap = row.relative(side, 3).below();
            helper.assertTrue(level.getBlockState(cap).is(capMaterial), "The pier must meet the deck at " + cap);
            for (int y = cap.getY() - 1; y > streambed; y--) {
                BlockPos shaft = cap.atY(y);
                BlockState state = level.getBlockState(shaft);
                helper.assertTrue(state.is(material)
                                && state.getOptionalValue(BlockStateProperties.AXIS).orElse(Direction.Axis.Y) == Direction.Axis.Y,
                        "The pier should have a continuous shaft down to the riverbed at " + shaft);
            }
            helper.assertTrue(level.getBlockState(cap.atY(streambed)).is(Blocks.STONE), "The pier should meet the riverbed");
        }
        helper.assertTrue(level.getFluidState(row.atY(streambed + 1)).is(FluidTags.WATER)
                        && level.getBlockState(row.atY(streambed)).is(Blocks.STONE),
                "Paired piers should leave the middle channel open down to the riverbed");
    }

    static void bridgesBeforeJunctions(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).offset(240, 32, 240);
        PoolElementStructurePiece plaza = piece(level, "small_plaza", origin, Rotation.CLOCKWISE_90, 0);
        BlockPos spanOrigin = origin.offset(-19, 0, -19);
        PoolElementStructurePiece street = piece(level, "streets", spanOrigin, Rotation.NONE, 0);
        PoolElementStructurePiece bank = piece(level, "streets", spanOrigin.north(19), Rotation.NONE, 0);
        PoolElementStructurePiece wetExit = piece(level, "wing", origin.offset(12, 0, -24), Rotation.CLOCKWISE_90, 0);
        PoolElementStructurePiece dryExit = piece(level, "wing", origin.offset(-42, 0, -21), Rotation.COUNTERCLOCKWISE_90, 0);
        int deck = origin.getY() + LargeSectStructure.DECK_HEIGHT;
        SectTerrain.Ground brook = new SectTerrain.Ground() {
            private boolean wet(int x, int z) {
                return x >= spanOrigin.getX() + 1 && x <= spanOrigin.getX() + 7
                        && z >= spanOrigin.getZ() + 4 && z <= spanOrigin.getZ() + 10;
            }

            @Override
            public int at(int x, int z) {
                return this.wet(x, z) ? deck - 1 : deck;
            }

            @Override
            public int solidAt(int x, int z) {
                return this.wet(x, z) ? deck - 5 : deck;
            }
        };
        Structure.GenerationContext context = context(level, ChunkPos.containing(origin), level.getSeed());
        List<StructurePiece> pieces = SectStreetLayout.fit(context, List.of(plaza, street, bank, wetExit, dryExit), false, brook)
                .orElseThrow().build().pieces();
        helper.assertTrue(!pieces.contains(wetExit) && pieces.contains(dryExit),
                "Reserve the crossing first and place a branch at the dry landing");
        PoolElementStructurePiece bridge = pieces.stream().filter(PoolElementStructurePiece.class::isInstance)
                .map(PoolElementStructurePiece.class::cast)
                .filter(piece -> piece.getPosition().atY(0).equals(spanOrigin.atY(0))).findFirst().orElseThrow();
        SectStreetElement element = (SectStreetElement) bridge.getElement();
        helper.assertTrue(element.deckAt(bridge.getPosition(), spanOrigin.offset(4, 0, 6)).orElseThrow().getY() == deck + 2
                        && element.deckAt(bridge.getPosition(), spanOrigin.offset(8, 0, 6)).isEmpty(),
                "The bridge must retain its raised through lane and close the flooded side throat");
        helper.succeed();
    }

    static void coastalBridgeSeam(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        NoiseBasedChunkGenerator generator = (NoiseBasedChunkGenerator) registries.lookupOrThrow(Registries.WORLD_PRESET)
                .getOrThrow(WorldPresets.NORMAL).value().createWorldDimensions().overworld();
        long seed = 2057680977902453974L;
        RandomState random = RandomState.create(generator.generatorSettings().value(), registries.lookupOrThrow(Registries.NOISE), seed);
        ChunkPos source = new ChunkPos(-241, -236);
        Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(),
                random, level.getStructureManager(), seed, source, level, biome -> true);
        // Fit the original coastal alignment even when the plaza draws a different street layout.
        List<StructurePiece> raw = List.of(
                piece(level, "streets", new BlockPos(-3852, 66, -3715), Rotation.CLOCKWISE_180, 2),
                piece(level, "streets", new BlockPos(-3852, 66, -3696), Rotation.CLOCKWISE_180, 0),
                piece(level, "streets", new BlockPos(-3852, 66, -3677), Rotation.CLOCKWISE_180, 2));
        List<StructurePiece> fitted = SectStreetLayout.fit(context, raw, true, SectTerrain.ground(context))
                .orElseThrow().build().pieces();
        StructurePieceSerializationContext serialization = StructurePieceSerializationContext.fromLevel(level);

        BlockPos near = new BlockPos(-3856, 65, -3696);
        BlockPos far = near.south();
        BlockPos tip = new BlockPos(-3856, 65, -3677);
        BoundingBox bridge = BoundingBox.fromCorners(near.west(3), tip.east(3).above(3));
        List<StructurePiece> pieces = fitted.stream().filter(piece -> piece.getBoundingBox().intersects(bridge))
                .map(piece -> (StructurePiece) new PoolElementStructurePiece(serialization, piece.createTag(serialization))).toList();
        placeTestPieces(level, pieces, near);

        boolean wood = level.getBlockState(near).is(Blocks.DARK_OAK_PLANKS);
        helper.assertTrue(wood, "The reported crossing should use a dark oak deck");
        for (BlockPos seam : List.of(near, far)) {
            for (int across = -2; across <= 2; across++) {
                BlockPos deck = seam.east(across);
                BlockState floor = level.getBlockState(deck);
                helper.assertTrue((wood ? floor.is(Blocks.DARK_OAK_PLANKS)
                                : floor.is(Blocks.STONE_BRICKS) || floor.is(Blocks.MOSSY_STONE_BRICKS))
                                && level.isEmptyBlock(deck.above()),
                        "The level bridge deck should continue across the seam at " + deck);
            }
            checkRailing(helper, seam.west(3).above(), Set.of(Direction.NORTH, Direction.SOUTH));
            checkRailing(helper, seam.east(3).above(), Set.of(Direction.NORTH, Direction.SOUTH));
        }
        for (int across : new int[]{-3, 3}) {
            BlockPos cap = near.east(across).below();
            for (int depth = 0; depth <= 2; depth++) {
                BlockState shaft = level.getBlockState(cap.below(depth));
                helper.assertTrue(shaft.is(Blocks.DARK_OAK_LOG) && shaft.getValue(BlockStateProperties.AXIS) == Direction.Axis.Y,
                        "The wooden bridge needs vertical dark oak logs at " + cap.below(depth));
            }
        }
        for (int across = -3; across <= 3; across++) {
            Set<Direction> expected = switch (across) {
                case -3 -> Set.of(Direction.NORTH, Direction.EAST);
                case 3 -> Set.of(Direction.NORTH, Direction.WEST);
                default -> Set.of(Direction.EAST, Direction.WEST);
            };
            BlockPos post = tip.east(across).above();
            checkRailing(helper, post, expected);
            helper.assertTrue(level.isEmptyBlock(post.above()), "Clear the former masonry cap at " + post);
        }
        helper.succeed();
    }

    private static void checkRailing(GameTestHelper helper, BlockPos post, Set<Direction> connections) {
        BlockState state = helper.getLevel().getBlockState(post);
        helper.assertTrue(state.is(Blocks.DARK_OAK_FENCE), "Missing bridge fence at " + post);
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            helper.assertTrue(state.getValue(CrossCollisionBlock.PROPERTY_BY_DIRECTION.get(direction)) == connections.contains(direction),
                    "Incorrect bridge fence link " + direction + " at " + post);
        }
    }

    private static void prepareTestStream(ServerLevel level, BlockPos origin) {
        for (int x = -1; x <= 9; x++) {
            for (int z = 3; z <= 9; z++) {
                level.setBlock(origin.offset(x, -5, z), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                for (int y = -4; y <= 1; y++) {
                    level.setBlock(origin.offset(x, y, z), Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }
    }
}
