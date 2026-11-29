package com.iafenvoy.mxt.sect.worldgen.road;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ProtoChunk;

public final class SectRailingConnections {
    // Vanilla packs X, Y and Z into the low twelve bits and saves the complete short.
    private static final int RAILING = 1 << 12;

    private SectRailingConnections() {
    }

    static void mark(WorldGenRegion region, BlockPos post) {
        ChunkPos center = region.getCenter();
        if (!center.contains(post) || region.isOutsideBuildHeight(post)) return;
        ChunkAccess chunk = region.getChunk(center.x(), center.z());
        ChunkAccess.getOrCreateOffsetList(chunk.getPostProcessing(), chunk.getSectionIndex(post.getY()))
                .add((short) (RAILING | ProtoChunk.packOffsetCoordinates(post)));
    }

    public static boolean isRailing(short offset) {
        return (offset & RAILING) != 0;
    }

    public static BlockState update(BlockState state, BlockGetter level, BlockPos post) {
        if (!(state.getBlock() instanceof FenceBlock fence)) return state;
        BlockState updated = state;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BooleanProperty property = CrossCollisionBlock.PROPERTY_BY_DIRECTION.get(direction);
            BlockPos neighbor = post.relative(direction);
            BlockState neighborState = level.getBlockState(neighbor);
            Direction face = direction.getOpposite();
            boolean connected = fence.connectsTo(neighborState, false, face) || isLampPost(level, neighbor, neighborState);
            // At a one-block rise, only the lower arm meets the solid base of the upper railing.
            if (!connected && state.getValue(property) && neighborState.isFaceSturdy(level, neighbor, face)) {
                BlockPos upper = neighbor.above();
                BlockState upperState = level.getBlockState(upper);
                connected = upperState.getBlock() instanceof FenceBlock || isLampPost(level, upper, upperState);
            }
            updated = updated.setValue(property, connected);
        }
        return updated;
    }

    private static boolean isLampPost(BlockGetter level, BlockPos pos, BlockState state) {
        return state.is(Blocks.CHISELED_STONE_BRICKS) && level.getBlockState(pos.above()).is(Blocks.LANTERN);
    }
}
