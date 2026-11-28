package com.iafenvoy.mxt.sect.gametest;

import com.iafenvoy.mxt.sect.registry.SectWorldgen;
import com.iafenvoy.mxt.sect.worldgen.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static com.iafenvoy.mxt.sect.gametest.GameTestSupport.*;

final class RoadGameTests {
    private RoadGameTests() {
    }

    static void gradedRoad(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunk = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO).offset(96, 0, 96));
        BlockPos origin = new BlockPos(chunk.getBlockX(3), level.getMinY() + 20, chunk.getBlockZ(3));
        Structure.GenerationContext context = context(level, chunk, level.getSeed());
        StructureTemplatePool pool = level.registryAccess().lookupOrThrow(Registries.TEMPLATE_POOL)
                .getOrThrow(ResourceKey.create(Registries.TEMPLATE_POOL, SectWorldgen.id("streets"))).value();
        SectStreetElement element = (SectStreetElement) pool.getTemplates().stream().map(pair -> (SinglePoolElement) pair.getFirst())
                .filter(single -> single.getTemplateLocation().equals(SectWorldgen.id("roads/streets/street_straight_1")))
                .findFirst().orElseThrow();
        StructureTemplateManager manager = level.getStructureManager();
        BoundingBox bounds = element.getBoundingBox(manager, origin, Rotation.NONE);
        PoolElementStructurePiece piece = new PoolElementStructurePiece(manager, element, origin, element.getGroundLevelDelta(),
                Rotation.NONE, bounds, JigsawStructure.DEFAULT_LIQUID_SETTINGS);
        int deck = origin.getY() + LargeSectStructure.DECK_HEIGHT;
        SectTerrain.Ground terrain = (x, z) -> {
            int distance = z - origin.getZ();
            int street = deck - 4 + Math.floorDiv(distance, 4);
            return distance >= 8 && (x < origin.getX() + 1 || x > origin.getX() + 7) ? street - 5 : street;
        };
        SectStreetLayout.End north = new SectStreetLayout.End(origin.offset(4, -2, 0), Direction.NORTH, true);
        SectStreetLayout.End south = new SectStreetLayout.End(origin.offset(4, 2, 18), Direction.SOUTH, true);
        PoolElementStructurePiece graded = SectStreetLayout.grade(context, List.of(piece), piece, element, terrain, List.of(north, south), 0)
                .orElseThrow();
        StructurePieceSerializationContext serialization = StructurePieceSerializationContext.fromLevel(level);
        PoolElementStructurePiece restored = new PoolElementStructurePiece(serialization, graded.createTag(serialization));
        BlockPos center = origin.offset(4, 0, 9);
        BlockPos edge = center.west(3);
        level.setBlock(edge.above().west(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(center.east(4).above(10), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        for (int across = -3; across <= 3; across++) {
            level.setBlock(center.east(across).above(4), Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(center.east(across).above(12), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        for (int z = Math.floorDiv(bounds.minZ(), 16); z <= Math.floorDiv(bounds.maxZ(), 16); z++) {
            ChunkPos target = new ChunkPos(chunk.x(), z);
            level.getChunk(target.x(), target.z());
            BoundingBox clip = new BoundingBox(target.getMinBlockX(), level.getMinY(), target.getMinBlockZ(),
                    target.getMaxBlockX(), level.getMaxY(), target.getMaxBlockZ());
            restored.place(level, level.structureManager(), context.chunkGenerator(), RandomSource.create(8), clip, origin, false);
        }
        BlockPos entrance = origin.offset(4, LargeSectStructure.DECK_HEIGHT, 18);
        helper.assertTrue(level.getBlockState(center).isFaceSturdy(level, center, Direction.UP)
                        && level.isEmptyBlock(center.above()),
                "The road should descend through the dip and leave headroom");
        helper.assertTrue(level.getBlockState(edge.below(3)).is(Blocks.STONE_BRICKS), "The raised edge needs solid fill");
        helper.assertTrue(level.getBlockState(edge.above().west()).is(Blocks.STONE), "The cliffside block must remain beside the fence");
        helper.assertTrue(level.getBlockState(center.east(4).above(10)).is(Blocks.STONE),
                "Clearing overhead terrain should stop at the edge of the road");
        for (int across = -3; across <= 3; across++) {
            helper.assertTrue(level.isEmptyBlock(center.east(across).above(4))
                            && level.isEmptyBlock(center.east(across).above(12)),
                    "High terrain must clear across the full width of the road");
        }
        checkFence(helper, edge.above(), Set.of(Direction.NORTH, Direction.SOUTH));
        BlockPos lower = entrance.north().below();
        helper.assertTrue(level.getBlockState(lower).isFaceSturdy(level, lower, Direction.UP) && level.isEmptyBlock(lower.above()),
                "The lower row must keep its full pavement at the foot of the ramp");
        checkHalfStep(helper, entrance);
        helper.succeed();
    }

    private static void checkHalfStep(GameTestHelper helper, BlockPos upper) {
        BlockState state = helper.getLevel().getBlockState(upper);
        helper.assertTrue(state.is(Blocks.POLISHED_ANDESITE_SLAB) && state.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.BOTTOM
                && helper.getLevel().isEmptyBlock(upper.above()), "The upper row needs a clear polished andesite half-step at " + upper);
    }

    static void smoothDistrictRoad(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos start = helper.absolutePos(BlockPos.ZERO).above(32);
        int deck = start.getY();
        int length = 25;
        SectTerrain.Ground uneven = (x, z) -> deck + (Math.floorMod(x - start.getX(), 8) < 4 ? 2 : -2);
        for (int rise : new int[]{-4, 0, 4}) {
            List<BlockPos> road = SectTerrain.gradeRoad(start, deck + rise, length, Direction.EAST, uneven,
                    level.getMinY(), level.getMaxY(), 8);
            helper.assertTrue(road.size() == length && road.getFirst().equals(start)
                            && road.getLast().equals(start.east(length - 1).above(rise)),
                    "The route must join both platforms across short dips and humps");
            int previous = deck;
            int lastStep = 0;
            for (int row = 0; row < length; row++) {
                int height = road.get(row).getY();
                int step = height - previous;
                double ideal = deck + rise * (double) row / (length - 1);
                helper.assertTrue(step * Integer.signum(rise) == Math.abs(step) && Math.abs(step) <= 1
                                && (step == 0 || lastStep == 0) && Math.abs(height - ideal) <= 1,
                        "Short terrain fluctuations must not interrupt an even grade at " + road.get(row));
                previous = height;
                lastStep = step;
            }
        }

        SectTerrain.Ground floodedEdge = new SectTerrain.Ground() {
            private boolean flooded(int x, int z) {
                int row = x - start.getX();
                return row >= 10 && row <= 14 && z == start.getZ() + SectStairway.HALF_WIDTH;
            }

            @Override
            public int at(int x, int z) {
                return this.flooded(x, z) ? deck + 1 : uneven.at(x, z);
            }

            @Override
            public int solidAt(int x, int z) {
                return this.flooded(x, z) ? deck - 3 : uneven.at(x, z);
            }
        };
        List<BlockPos> bridge = SectTerrain.gradeRoad(start, deck, length, Direction.EAST, floodedEdge,
                level.getMinY(), level.getMaxY(), 8);
        helper.assertTrue(bridge.size() == length, "The flooded edge should allow a raised crossing");
        int travel = 0;
        for (int row = 1; row < bridge.size(); row++) {
            int height = bridge.get(row).getY();
            travel += Math.abs(height - bridge.get(row - 1).getY());
            if (row >= 10 && row <= 14) {
                helper.assertTrue(height == deck + 4, "A flooded edge needs two clear blocks beneath the deck");
            }
        }
        helper.assertTrue(travel == 8, "The crossing should only climb over the water once and descend once");
        helper.succeed();
    }

    static void sealedSideExits(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).offset(208, 32, 208);
        int height = LargeSectStructure.DECK_HEIGHT;
        int deck = origin.getY() + height;
        PoolElementStructurePiece plaza = piece(level, "small_plaza", origin, Rotation.CLOCKWISE_90, 0);
        PoolElementStructurePiece walk = piece(level, "garden_walk", origin.offset(-19, 0, -13), Rotation.NONE, 3);
        PoolElementStructurePiece lot = piece(level, "wing", origin.offset(-26, 0, -36));
        // The walk fits on the level ground, but the lot crosses a steep ridge.
        SectTerrain.Ground ground = (x, z) -> deck + (z <= origin.getZ() - 25 ? 20 : 0);
        List<StructurePiece> layout = SectStreetLayout.fit(context(level, ChunkPos.containing(origin), level.getSeed()),
                List.of(plaza, walk, lot), false, ground).orElseThrow().build().pieces();
        helper.assertTrue(!templates(layout).contains("library"), "The lot on the ridge should be omitted");
        StructurePieceSerializationContext serialization = StructurePieceSerializationContext.fromLevel(level);
        List<StructurePiece> reloaded = new ArrayList<>();
        for (StructurePiece piece : layout) {
            reloaded.add(piece instanceof SectWallPiece wall ? new SectWallPiece(wall.createTag(serialization)) : piece);
        }
        placeTestPieces(level, reloaded, origin);

        BlockPos unusedPlazaExit = origin.offset(-15, height, 30);
        BlockPos unusedWalkExit = origin.offset(-15, height, -13);
        for (BlockPos exit : List.of(unusedPlazaExit, unusedWalkExit)) {
            for (int across = -3; across <= 3; across++) {
                BlockPos column = exit.east(across);
                helper.assertTrue(level.getBlockState(column.above()).is(Blocks.STONE_BRICKS)
                                && level.getBlockState(column.above(2)).is(Blocks.CALCITE)
                                && level.getBlockState(column.above(3)).is(Blocks.POLISHED_DEEPSLATE_SLAB),
                        "The saved wall should span the complete opening at " + column);
            }
        }
        BlockPos connected = origin.offset(-15, height, 0);
        helper.assertTrue(level.isEmptyBlock(connected.above()) && level.isEmptyBlock(connected.north().above()),
                "The connection between the plaza and its walk must remain open");
        BlockPos post = origin.offset(-19, height + 1, -11);
        helper.assertTrue(level.getBlockState(post).is(Blocks.CHISELED_STONE_BRICKS)
                        && level.getBlockState(post.south().above()).is(Blocks.CALCITE),
                "The side wall should meet the lamp post without replacing it");
        helper.succeed();
    }

    private static void checkFence(GameTestHelper helper, BlockPos position, Set<Direction> connections) {
        BlockState state = helper.getLevel().getBlockState(position);
        helper.assertTrue(state.is(Blocks.DARK_OAK_FENCE), "Missing railing at " + position);
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            helper.assertTrue(state.getValue(CrossCollisionBlock.PROPERTY_BY_DIRECTION.get(direction)) == connections.contains(direction),
                    "Wrong railing connection at " + position + " toward " + direction);
        }
    }

    static void mountainSwitchback(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos start = helper.absolutePos(BlockPos.ZERO).offset(100, 24, 96);
        BlockPos end = start.east(80).above(12);
        SectTerrain.Ground terrain = (x, z) -> {
            int along = x - start.getX();
            int across = z - start.getZ();
            // The slope wraps around a rock rib in front of the upper terrace.
            int height = start.getY() + Math.clamp((along - 10) / 5, 0, 12);
            if (along == 44 && (across == 11 || across == 12)
                    || across == 13 && (along == 42 || along == 43)) {
                return start.getY() - 5;
            }
            return across < 5 && along >= 44 && along <= 46 ? height + 18 : height;
        };
        helper.assertTrue(SectTerrain.gradeRoad(start, end.getY(), 81, Direction.EAST, terrain,
                level.getMinY() + 3, level.getMaxY() - 8, 8).isEmpty(), "The direct route crosses the rock rib");
        SectStairway.Route route = SectStairway.plan(start, end, Direction.EAST, terrain, pos -> true)
                .orElseThrow(() -> new IllegalStateException("The switchback should skirt the rock rib"));
        helper.assertTrue(route.line().getFirst().equals(start) && route.line().getLast().equals(end), "Terrace heights must match");
        helper.assertTrue(route.line().size() > 81 && route.surface().stream().anyMatch(tread -> tread.rise() != null),
                "The slope should have stair treads and a return leg");
        for (int i = 1; i < route.line().size(); i++) {
            BlockPos last = route.line().get(i - 1);
            BlockPos next = route.line().get(i);
            helper.assertTrue(next.getY() >= last.getY() && next.getY() - last.getY() <= 1,
                    "The switchback must gain height without a drop");
        }
        BlockPos turn = route.line().stream().filter(pos -> pos.getX() == start.getX() + 40
                && pos.getZ() == start.getZ() + 9).findFirst().orElseThrow();
        SectStairway piece = new SectStairway(route.surface());
        StructurePieceSerializationContext serialization = StructurePieceSerializationContext.fromLevel(level);
        SectStairway loaded = new SectStairway(piece.createTag(serialization));
        BlockPos corner = turn.south(SectStairway.HALF_WIDTH).east(SectStairway.HALF_WIDTH);
        BlockPos step = route.surface().stream().filter(tread -> !tread.rail() && tread.rise() != null)
                .findFirst().orElseThrow().position();
        level.setBlock(turn.above(12), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        for (ChunkPos chunk : Set.copyOf(List.of(ChunkPos.containing(turn), ChunkPos.containing(corner), ChunkPos.containing(step)))) {
            level.getChunk(chunk.x(), chunk.z());
            BoundingBox clip = new BoundingBox(chunk.getMinBlockX(), level.getMinY(), chunk.getMinBlockZ(),
                    chunk.getMaxBlockX(), level.getMaxY(), chunk.getMaxBlockZ());
            loaded.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(),
                    RandomSource.create(1), clip, chunk, start);
        }
        helper.assertTrue(level.getBlockState(turn).is(Blocks.POLISHED_ANDESITE)
                        && level.isEmptyBlock(turn.above()) && level.isEmptyBlock(turn.above(12))
                        && level.getBlockState(turn.below(3)).is(Blocks.STONE_BRICKS),
                "The saved switchback should place a level, supported turning landing");
        checkFence(helper, corner.above(), Set.of(Direction.NORTH, Direction.WEST));
        checkHalfStep(helper, step);
        helper.succeed();
    }
}
