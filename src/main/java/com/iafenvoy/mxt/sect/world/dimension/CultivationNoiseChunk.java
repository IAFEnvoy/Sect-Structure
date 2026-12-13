package com.iafenvoy.mxt.sect.world.dimension;

import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.SectHeightMap;
import net.minecraft.SharedConstants;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.jspecify.annotations.Nullable;

public final class CultivationNoiseChunk extends NoiseChunk {
    private static final BlockState FALLING_WATER = Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 8);
    private final int minX, minZ, width;
    private final @Nullable CultivationRealmPlan plan;
    private int @Nullable [] columns;
    private final int @Nullable [] overrideFrom, targets;

    public CultivationNoiseChunk(int cells, RandomState random, int minX, int minZ, NoiseSettings noise, DensityFunctions.BeardifierOrMarker beardifier, NoiseGeneratorSettings settings, Aquifer.FluidPicker fluids, Blender blender) {
        this(cells, random, minX, minZ, noise, beardifier, settings, fluids, blender, null);
    }

    CultivationNoiseChunk(int cells, RandomState random, int minX, int minZ, NoiseSettings noise,
                          DensityFunctions.BeardifierOrMarker beardifier, NoiseGeneratorSettings settings,
                          Aquifer.FluidPicker fluids, Blender blender, @Nullable SectHeightMap field) {
        super(cells, random, minX, minZ, noise, beardifier, settings, fluids, blender);
        this.minX = minX;
        this.minZ = minZ;
        this.width = cells * noise.getCellWidth();
        this.plan = !SharedConstants.DEBUG_DISABLE_FLUID_GENERATION && random.sampler().continentalness() instanceof CultivationRealmTerrain ? CultivationRealmTerrain.plan(random.sampler()) : null;
        if (field != null && this.plan != null) {
            this.overrideFrom = new int[this.width * this.width];
            this.targets = new int[this.width * this.width];
            for (int dx = 0; dx < this.width; dx++)
                for (int dz = 0; dz < this.width; dz++) {
                    int x = minX + dx, z = minZ + dz, i = dx * this.width + dz;
                    CultivationRealmPlan.Column column = this.plan.sample(x, z);
                    int floor = (int) Math.round(column.floor());
                    int target = column.waterLevel() > 0 ? floor : field.height(x, z, floor);
                    this.targets[i] = target;
                    this.overrideFrom[i] = target != floor || column.waterLevel() == 0 && field.locked(x, z)
                            ? Math.min(floor, target) - 5 : Integer.MAX_VALUE;
                }
        } else this.overrideFrom = this.targets = null;
    }

    @Override
    public @Nullable BlockState getInterpolatedState() {
        BlockState original = super.getInterpolatedState();
        int y = this.blockY();
        if (this.targets != null) {
            int i = (this.blockX() - this.minX) * this.width + this.blockZ() - this.minZ;
            int target = this.targets[i];
            if (y >= this.overrideFrom[i]) {
                if (y > target) return Blocks.AIR.defaultBlockState();
                if (original != null && !original.isSolid()) return null;
            }
        }
        if (this.plan == null || y < CultivationRealmPlan.LOWEST_PLANNED_WATER - 1 || y >= CultivationRealmPlan.MAX_PLANNED_WATER_LEVEL + CultivationRealmPlan.WATER_AIR_CLEARANCE)
            return original;

        int x = this.blockX(), z = this.blockZ();
        int index = (x - this.minX) * this.width + z - this.minZ;
        if (this.columns == null) this.columns = new int[this.width * this.width];
        int bounds = this.columns[index];
        if (bounds == 0) {
            CultivationRealmPlan.WaterColumn water = this.plan.waterColumnAt(x, z);
            // Each field fits in one byte, including the bottom measured from the lowest sea bed.
            bounds = water == null ? -1 : water.wallFrom() << 24 | water.fallingFrom() << 16 | water.level() << 8 | (water.bottom() - CultivationRealmPlan.LOWEST_PLANNED_WATER);
            this.columns[index] = bounds;
        }
        if (bounds == -1) return original;
        int bottom = (bounds & 255) + CultivationRealmPlan.LOWEST_PLANNED_WATER;
        int level = (bounds >> 8) & 255;
        int fallingFrom = (bounds >>> 16) & 255;
        int wallFrom = bounds >>> 24;
        if (wallFrom != 0 && y >= wallFrom && y < bottom && (original == null || !original.isSolid()))
            return Blocks.STONE.defaultBlockState();
        if (bottom < level && y >= bottom) {
            if (y < level)
                return fallingFrom != 0 && y >= fallingFrom ? FALLING_WATER : Blocks.WATER.defaultBlockState();
            if (y < level + CultivationRealmPlan.WATER_AIR_CLEARANCE)
                return Blocks.AIR.defaultBlockState();
        }
        if (y == bottom - 1 && original != null && (original.isAir() || !original.getFluidState().isEmpty()))
            return Blocks.STONE.defaultBlockState();
        return original;
    }
}
