package com.iafenvoy.mxt.sect.world.structure;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowyBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.BitSet;

public final class StructureSnow {
    // WorldGenRegion belongs to one decoration pass. Values do not retain the region.
    private static final Cache<WorldGenRegion, Placement> REGIONS = CacheBuilder.newBuilder().weakKeys().build();

    private StructureSnow() {
    }

    public static void place(WorldGenRegion region, Runnable generate) {
        Placement placement = REGIONS.asMap().computeIfAbsent(region, ignored -> new Placement());
        boolean wasRecording = placement.recording;
        placement.recording = true;
        try {
            generate.run();
        } finally {
            placement.recording = wasRecording;
        }
        if (!wasRecording) placement.clearSnow(region);
    }

    public static void gradeNaturalTerrain(WorldGenLevel level, Runnable grade) {
        allowSnow(level, grade);
    }

    /**
     * Temporarily allows snow on authored surfaces such as courtyards.
     */
    public static void allowSnow(WorldGenLevel level, Runnable generate) {
        Placement placement = level instanceof WorldGenRegion region ? REGIONS.getIfPresent(region) : null;
        if (placement == null || !placement.recording) {
            generate.run();
            return;
        }
        placement.recording = false;
        try {
            generate.run();
        } finally {
            placement.recording = true;
        }
    }

    public static void blockPlaced(WorldGenRegion region, ChunkPos chunk, BlockPos pos, BlockState state, @Nullable BlockState previous) {
        Placement placement = REGIONS.getIfPresent(region);
        if (placement == null || !region.getCenter().equals(chunk) || region.isOutsideBuildHeight(pos)) return;
        int index = blockIndex(region, pos);
        if (placement.recording && !state.isAir()) placement.blocks.set(index);
        else if (state.isAir() || previous != null && !state.is(previous.getBlock())) placement.blocks.clear(index);
    }

    public static void keepClear(WorldGenLevel level, BlockPos floor) {
        if (level instanceof WorldGenRegion region && region.getCenter().equals(ChunkPos.containing(floor))
                && !region.isOutsideBuildHeight(floor)) {
            Placement placement = REGIONS.getIfPresent(region);
            if (placement != null && placement.recording && !region.isEmptyBlock(floor))
                placement.blocks.set(blockIndex(region, floor));
        }
    }

    public static boolean preventsSnow(WorldGenRegion region, BlockPos snow) {
        Placement placement = REGIONS.getIfPresent(region);
        if (placement == null || !region.getCenter().equals(ChunkPos.containing(snow)) || region.isOutsideBuildHeight(snow))
            return false;
        int index = blockIndex(region, snow);
        return placement.blocks.get(index) || snow.getY() > region.getMinY() && placement.blocks.get(index - 1);
    }

    private static int blockIndex(WorldGenRegion region, BlockPos pos) {
        return ((pos.getZ() & 15) * 16 + (pos.getX() & 15)) * region.getHeight() + pos.getY() - region.getMinY();
    }

    private static final class Placement {
        private final BitSet blocks = new BitSet();
        private boolean recording;

        private void clearSnow(WorldGenRegion region) {
            int height = region.getHeight();
            ChunkPos chunk = region.getCenter();
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int index = this.blocks.nextSetBit(0); index >= 0; ) {
                int column = index / height;
                int columnEnd = (column + 1) * height;
                int above = Math.min(this.blocks.nextClearBit(index), columnEnd);
                if (above < columnEnd) {
                    pos.set(chunk.getMinBlockX() + (column & 15), region.getMinY() + above % height, chunk.getMinBlockZ() + (column >> 4));
                    // Authored snow is itself recorded, so it is skipped with the structure blocks.
                    if (region.getBlockState(pos).is(Blocks.SNOW) && region.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS)) {
                        pos.move(Direction.DOWN);
                        BlockState support = region.getBlockState(pos);
                        if (support.hasProperty(SnowyBlock.SNOWY) && support.getValue(SnowyBlock.SNOWY))
                            region.setBlock(pos, support.setValue(SnowyBlock.SNOWY, false), Block.UPDATE_CLIENTS);
                    }
                }
                index = this.blocks.nextSetBit(above);
            }
        }
    }
}
