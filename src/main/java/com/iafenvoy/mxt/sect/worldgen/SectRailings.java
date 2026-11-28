package com.iafenvoy.mxt.sect.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Predicate;

final class SectRailings {
    static final int LAMP_SPACING = 10;
    private static final int EAST_WEST = connection(Direction.EAST) | connection(Direction.WEST);
    private static final int NORTH_SOUTH = connection(Direction.NORTH) | connection(Direction.SOUTH);

    private SectRailings() {
    }

    static int connection(Direction direction) {
        return 1 << direction.get2DDataValue();
    }

    static int connections(BlockPos column, Predicate<BlockPos> hasDeck, Predicate<BlockPos> hasRail) {
        int connections = 0;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos neighbor = column.relative(direction);
            if (hasRail.test(neighbor)
                    && (sameEdge(column, neighbor, direction.getClockWise(), hasDeck)
                    || sameEdge(column, neighbor, direction.getCounterClockWise(), hasDeck))) {
                connections |= connection(direction);
            }
        }
        return connections;
    }

    private static boolean sameEdge(BlockPos column, BlockPos neighbor, Direction side, Predicate<BlockPos> hasDeck) {
        // Both posts must border the same open side of the road.
        return !hasDeck.test(column.relative(side)) && !hasDeck.test(neighbor.relative(side));
    }

    static void placeFence(WorldGenLevel level, BlockPos position, int connections) {
        BlockState state = Blocks.DARK_OAK_FENCE.defaultBlockState();
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            if ((connections & connection(direction)) != 0) {
                state = state.setValue(CrossCollisionBlock.PROPERTY_BY_DIRECTION.get(direction), true);
            }
        }
        level.setBlock(position, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    static void placeLamp(WorldGenLevel level, BlockPos deck) {
        BlockPos post = deck.above();
        BlockPos lamp = post.above();
        BlockState rail = level.getBlockState(post);
        if (level.isOutsideBuildHeight(lamp) || !level.isEmptyBlock(lamp)
                || !(rail.isAir() || rail.is(BlockTags.FENCES) || rail.is(BlockTags.WALLS))
                || !level.getBlockState(deck).isFaceSturdy(level, deck, Direction.UP)) {
            return;
        }
        level.setBlock(post, Blocks.CHISELED_STONE_BRICKS.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(lamp, Blocks.LANTERN.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    static boolean isLampPosition(BlockPos pos, int connections) {
        return (connections == EAST_WEST && Math.floorMod(pos.getX(), LAMP_SPACING) == 4)
                || (connections == NORTH_SOUTH && Math.floorMod(pos.getZ(), LAMP_SPACING) == 4);
    }
}
