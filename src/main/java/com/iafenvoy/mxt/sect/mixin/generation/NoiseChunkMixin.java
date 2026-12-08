package com.iafenvoy.mxt.sect.mixin.generation;

import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.SharedConstants;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(NoiseChunk.class)
public abstract class NoiseChunkMixin {
    @Shadow
    public abstract int blockX();

    @Shadow
    public abstract int blockY();

    @Shadow
    public abstract int blockZ();

    @Unique
    private @Nullable CultivationRealmPlan sect$waterPlan;
    @Unique
    private int[] sect$waterColumns;
    @Unique
    private int sect$sampleMinX, sect$sampleMinZ, sect$sampleWidth;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void sect$initWaterColumns(int horizontalCells, RandomState randomState, int minX, int minZ,
                                       NoiseSettings noise, DensityFunctions.BeardifierOrMarker beardifier,
                                       NoiseGeneratorSettings settings, Aquifer.FluidPicker fluids, Blender blender,
                                       CallbackInfo callback) {
        if (SharedConstants.DEBUG_DISABLE_FLUID_GENERATION
                || !(randomState.sampler().continentalness() instanceof CultivationRealmTerrain)) return;
        this.sect$waterPlan = CultivationRealmTerrain.plan(randomState.sampler());
        this.sect$sampleMinX = minX;
        this.sect$sampleMinZ = minZ;
        this.sect$sampleWidth = horizontalCells * noise.getCellWidth();
    }

    // Chunk filling, height queries and Sect's foundation survey all consume this same material state.
    @ModifyReturnValue(method = "getInterpolatedState", at = @At("RETURN"))
    private @Nullable BlockState sect$fillSurfaceWater(@Nullable BlockState original) {
        if (this.sect$waterPlan == null) return original;
        int y = this.blockY();
        if (y < CultivationRealmPlan.LOWEST_PLANNED_WATER - 1
                || y >= CultivationRealmPlan.MAX_LAKE_LEVEL + CultivationRealmPlan.WATER_AIR_CLEARANCE) return original;
        int x = this.blockX(), z = this.blockZ();
        int index = (x - this.sect$sampleMinX) * this.sect$sampleWidth + z - this.sect$sampleMinZ;
        if (this.sect$waterColumns == null)
            this.sect$waterColumns = new int[this.sect$sampleWidth * this.sect$sampleWidth];
        int bounds = this.sect$waterColumns[index];
        if (bounds == 0) {
            CultivationRealmPlan.WaterColumn water = this.sect$waterPlan.waterColumnAt(x, z);
            bounds = water == null ? -1 : water.level() << 8 | (water.bottom() - CultivationRealmPlan.LOWEST_PLANNED_WATER);
            this.sect$waterColumns[index] = bounds;
        }
        if (bounds < 0) return original;
        int bottom = (bounds & 255) + CultivationRealmPlan.LOWEST_PLANNED_WATER, level = bounds >> 8;
        if (bottom < level && y >= bottom) {
            if (y < level) return Blocks.WATER.defaultBlockState();
            // Remove interpolation spill from the adjoining dry banks and raised seabed.
            if (y < level + CultivationRealmPlan.WATER_AIR_CLEARANCE) return Blocks.AIR.defaultBlockState();
        }
        if (y == bottom - 1 && original != null && (original.isAir() || !original.getFluidState().isEmpty()))
            return Blocks.STONE.defaultBlockState();
        return original;
    }
}
