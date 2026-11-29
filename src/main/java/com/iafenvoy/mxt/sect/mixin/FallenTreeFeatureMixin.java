package com.iafenvoy.mxt.sect.mixin;

import com.iafenvoy.mxt.sect.worldgen.road.SectPaving;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelSimulatedReader;
import net.minecraft.world.level.levelgen.feature.FallenTreeFeature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FallenTreeConfiguration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FallenTreeFeature.class)
public abstract class FallenTreeFeatureMixin {
    @Inject(method = "place", at = @At("HEAD"), cancellable = true)
    private void sect$keepStumpsOffPaving(FeaturePlaceContext<FallenTreeConfiguration> context, CallbackInfoReturnable<Boolean> callback) {
        if (context.level() instanceof WorldGenRegion region && SectPaving.inClearance(region, context.origin())) {
            callback.setReturnValue(false);
        }
    }

    @WrapOperation(method = "canPlaceEntireFallenLog", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/levelgen/feature/TreeFeature;validTreePos(Lnet/minecraft/world/level/LevelSimulatedReader;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean sect$keepFallenLogsOffPaving(LevelSimulatedReader level, BlockPos pos, Operation<Boolean> isValid) {
        return isValid.call(level, pos) && (!(level instanceof WorldGenRegion region) || !SectPaving.inClearance(region, pos));
    }
}
