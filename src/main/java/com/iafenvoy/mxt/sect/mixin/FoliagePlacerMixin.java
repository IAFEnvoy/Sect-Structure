package com.iafenvoy.mxt.sect.mixin;

import com.iafenvoy.mxt.sect.worldgen.road.SectPaving;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import net.minecraft.world.level.levelgen.feature.foliageplacers.FoliagePlacer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FoliagePlacer.class)
public abstract class FoliagePlacerMixin {
    @Inject(method = "tryPlaceLeaf", at = @At("HEAD"), cancellable = true)
    private static void sect$keepRoadHeadroom(WorldGenLevel level, FoliagePlacer.FoliageSetter foliage, RandomSource random,
                                              TreeConfiguration config, BlockPos pos, CallbackInfoReturnable<Boolean> callback) {
        if (level instanceof WorldGenRegion region && SectPaving.inClearance(region, pos)) {
            callback.setReturnValue(false);
        }
    }
}
