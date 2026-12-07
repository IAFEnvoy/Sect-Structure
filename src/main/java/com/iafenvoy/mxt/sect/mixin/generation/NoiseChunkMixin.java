package com.iafenvoy.mxt.sect.mixin.generation;

import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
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
    private @Nullable CultivationRealmPlan sect$lakePlan;
    @Unique
    private byte[] sect$lakeWaterStarts;
    @Unique
    private int sect$sampleMinX, sect$sampleMinZ, sect$sampleWidth;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void sect$initLakeColumns(int horizontalCells, RandomState randomState, int minX, int minZ,
                                      NoiseSettings noise, DensityFunctions.BeardifierOrMarker beardifier,
                                      NoiseGeneratorSettings settings, Aquifer.FluidPicker fluids, Blender blender,
                                      CallbackInfo callback) {
        if (!(randomState.sampler().continentalness() instanceof CultivationRealmTerrain)) return;
        this.sect$lakePlan = CultivationRealmTerrain.plan(randomState.sampler());
        this.sect$sampleMinX = minX;
        this.sect$sampleMinZ = minZ;
        this.sect$sampleWidth = horizontalCells * noise.getCellWidth();
    }

    // Chunk filling, height queries and Sect's foundation survey all consume this same material state.
    @ModifyReturnValue(method = "getInterpolatedState", at = @At("RETURN"))
    private @Nullable BlockState sect$fillRaisedLake(@Nullable BlockState original) {
        if (this.sect$lakePlan == null) return original;
        int y = this.blockY();
        if (y < CultivationRealmPlan.LOWEST_LAKE_WATER || y >= CultivationRealmPlan.INLAND_LAKE_LEVEL) return original;
        int x = this.blockX(), z = this.blockZ();
        int index = (x - this.sect$sampleMinX) * this.sect$sampleWidth + z - this.sect$sampleMinZ;
        if (this.sect$lakeWaterStarts == null)
            this.sect$lakeWaterStarts = new byte[this.sect$sampleWidth * this.sect$sampleWidth];
        int bottom = this.sect$lakeWaterStarts[index];
        if (bottom == 0) {
            bottom = this.sect$lakePlan.inlandLakeWaterStart(x, z);
            this.sect$lakeWaterStarts[index] = (byte) bottom;
        }
        return y >= bottom ? Blocks.WATER.defaultBlockState() : original;
    }
}
