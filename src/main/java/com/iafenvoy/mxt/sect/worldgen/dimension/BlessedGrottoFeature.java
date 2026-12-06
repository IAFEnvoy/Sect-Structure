package com.iafenvoy.mxt.sect.worldgen.dimension;

import com.iafenvoy.mxt.sect.worldgen.structure.SectLakeProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * A walk-in moss grotto with a spring. Survey the whole excavation before touching the hillside.
 */
public final class BlessedGrottoFeature extends Feature<NoneFeatureConfiguration> {
    public BlessedGrottoFeature() {
        super(NoneFeatureConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        BlockPos entry = context.origin();
        if (!natural(level.getBlockState(entry.below())) || !level.getFluidState(entry).isEmpty()) return false;
        Direction facing = Direction.Plane.HORIZONTAL.getRandomDirection(context.random());
        int highest = Integer.MIN_VALUE;
        Direction candidate = facing;
        for (int i = 0; i < 4; i++, candidate = candidate.getClockWise()) {
            BlockPos back = entry.relative(candidate, 10);
            int height = level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, back.getX(), back.getZ());
            if (height > highest) {
                highest = height;
                facing = candidate;
            }
        }
        Direction side = facing.getClockWise();
        BoundingBox box = BoundingBox.fromCorners(entry.relative(side, -3).above(3),
                entry.relative(facing, 12).relative(side, 3).below(7));
        if (level.isOutsideBuildHeight(box.minY()) || level.isOutsideBuildHeight(box.maxY())) return false;
        if (level instanceof WorldGenRegion region && SectLakeProtection.intersectsLake(region, box)) return false;
        for (int depth = 0; depth <= 12; depth++) {
            int width = width(depth), headroom = depth >= 6 ? 4 : 3;
            for (int lateral = -width; lateral <= width; lateral++) {
                BlockPos floor = floor(entry, facing, side, depth, lateral);
                if (!natural(level.getBlockState(floor)) || !natural(level.getBlockState(floor.below()))) return false;
                if (depth >= 7 && !natural(level.getBlockState(floor.above(headroom + 1)))) return false;
                for (int h = 1; h <= headroom; h++) {
                    BlockState state = level.getBlockState(floor.above(h));
                    if (!state.getFluidState().isEmpty() || !(natural(state) || state.isAir() || state.is(BlockTags.REPLACEABLE_BY_TREES)))
                        return false;
                }
            }
        }
        for (int depth = 0; depth <= 12; depth++) {
            int width = width(depth), headroom = depth >= 6 ? 4 : 3;
            for (int lateral = -width; lateral <= width; lateral++) {
                BlockPos floor = floor(entry, facing, side, depth, lateral);
                boolean pool = depth >= 8 && depth <= 10 && Math.abs(lateral) <= 1;
                this.setBlock(level, floor, (pool ? Blocks.WATER : Blocks.MOSS_BLOCK).defaultBlockState());
                for (int h = 1; h <= headroom; h++)
                    this.setBlock(level, floor.above(h), Blocks.CAVE_AIR.defaultBlockState());
                if (depth == 9 && Math.abs(lateral) == width) {
                    this.setBlock(level, floor.above(), Blocks.CALCITE.defaultBlockState());
                    this.setBlock(level, floor.above(2), Blocks.OCHRE_FROGLIGHT.defaultBlockState());
                }
                if (depth == 11 && lateral == 0)
                    this.setBlock(level, floor.above(headroom), Blocks.SPORE_BLOSSOM.defaultBlockState());
            }
        }
        return true;
    }

    private static int width(int depth) {
        return depth < 5 || depth == 12 ? 1 : depth < 7 || depth == 11 ? 2 : 3;
    }

    private static BlockPos floor(BlockPos entry, Direction facing, Direction side, int depth, int lateral) {
        return entry.relative(facing, depth).relative(side, lateral).below(1 + Math.min(5, (depth + 1) * 2 / 3));
    }

    private static boolean natural(BlockState state) {
        return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.DIRT) || state.is(Blocks.GRASS_BLOCK)
                || state.is(Blocks.PODZOL) || state.is(Blocks.GRAVEL);
    }
}
