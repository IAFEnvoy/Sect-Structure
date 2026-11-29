package com.iafenvoy.mxt.sect.worldgen.road;

import com.iafenvoy.mxt.sect.worldgen.processor.SectLanternSupportProcessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.function.Predicate;

final class SectRailings {
    static final int DROP_FOR_FENCE = 3;
    static final int ALL_SIDES = 15;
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
                    || sameEdge(column, neighbor, direction.getCounterClockWise(), hasDeck)))
                connections |= connection(direction);
        }
        return connections;
    }

    private static boolean sameEdge(BlockPos column, BlockPos neighbor, Direction side, Predicate<BlockPos> hasDeck) {
        // Both posts must border the same open side of the road.
        return !hasDeck.test(column.relative(side)) && !hasDeck.test(neighbor.relative(side));
    }

    static boolean hasCliff(WorldGenLevel level, BlockPos deck, int sides) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            if ((sides & connection(direction)) == 0) continue;
            BlockPos.MutableBlockPos edge = deck.relative(direction).above().mutable();
            if (level instanceof WorldGenRegion region) {
                ChunkPos chunk = ChunkPos.containing(edge);
                if (!region.hasChunk(chunk.x(), chunk.z())) continue;
            }
            // A wall at railing height closes the edge. Starting at deck level, count three clear blocks below it.
            int depth = -1;
            for (; depth < DROP_FOR_FENCE; depth++, edge.move(Direction.DOWN)) {
                BlockState state = level.getBlockState(edge);
                if (!state.isAir() && (!state.getFluidState().isEmpty() || !state.getCollisionShape(level, edge).isEmpty())) break;
            }
            if (depth == DROP_FOR_FENCE) return true;
        }
        return false;
    }

    static void placeFence(WorldGenLevel level, BlockPos position, int connections) {
        BlockState state = Blocks.DARK_OAK_FENCE.defaultBlockState();
        for (Direction direction : Direction.Plane.HORIZONTAL)
            if ((connections & connection(direction)) != 0)
                state = state.setValue(CrossCollisionBlock.PROPERTY_BY_DIRECTION.get(direction), true);
        if (level.setBlock(position, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE)
                && level instanceof WorldGenRegion region)
            region.getChunk(position).markPosForPostprocessing(position);
    }

    static void placeLamp(WorldGenLevel level, BlockPos deck) {
        BlockPos post = deck.above();
        BlockPos lamp = post.above();
        BlockState rail = level.getBlockState(post);
        if (level.isOutsideBuildHeight(lamp) || !level.isEmptyBlock(lamp)
                || !(rail.isAir() || rail.is(BlockTags.FENCES) || rail.is(BlockTags.WALLS)))
            return;

        if (!prepareLampSupport(level, deck)) return;
        level.setBlock(post, Blocks.CHISELED_STONE_BRICKS.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(lamp, Blocks.LANTERN.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    static void placeBridgeLamp(WorldGenLevel level, BlockPos deck) {
        BlockPos post = deck.above();
        BlockState railing = level.getBlockState(post);
        if (railing.isAir() || railing.is(BlockTags.FENCES) || railing.is(BlockTags.WALLS)) {
            placeLamp(level, deck);
            return;
        }
        BlockPos cap = post.above();
        // The stone bridges have their own masonry posts and slab caps.
        BlockPos support = level.getBlockState(cap).hasProperty(BlockStateProperties.SLAB_TYPE) ? cap : post;
        BlockPos lamp = support.above();
        if (!level.isOutsideBuildHeight(lamp) && level.isEmptyBlock(lamp) && prepareLampSupport(level, support))
            level.setBlock(lamp, Blocks.LANTERN.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    private static boolean prepareLampSupport(WorldGenLevel level, BlockPos position) {
        BlockState existing = level.getBlockState(position);
        BlockState support = SectLanternSupportProcessor.fullSlab(existing);
        return support.isFaceSturdy(level, position, Direction.UP)
                && (support == existing || level.setBlock(position, support, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE));
    }

    static boolean isLampPosition(BlockPos pos, int connections) {
        return (connections == EAST_WEST && Math.floorMod(pos.getX(), SectRoadLamp.SPACING) == 4) ||
                (connections == NORTH_SOUTH && Math.floorMod(pos.getZ(), SectRoadLamp.SPACING) == 4);
    }
}
