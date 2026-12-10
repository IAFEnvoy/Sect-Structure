package com.iafenvoy.mxt.sect.mixin.feature;

import com.iafenvoy.mxt.sect.world.road.SectPaving;
import com.iafenvoy.mxt.sect.world.structure.StructureProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.SpringFeature;
import net.minecraft.world.level.levelgen.feature.configurations.SpringConfiguration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Skips world-generated springs above Sect paving, checking both the source and open outlets.
 */
@Mixin(SpringFeature.class)
public abstract class SpringFeatureMixin {
    @Unique
    private static final int PAVING_PROTECTION_HEIGHT = 14;

    @Inject(method = "place", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/WorldGenLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"), cancellable = true)
    private void sect$keepSpringsOffPaving(FeaturePlaceContext<SpringConfiguration> context, CallbackInfoReturnable<Boolean> callback) {
        if (!(context.level() instanceof WorldGenRegion region) || !StructureProtection.applies(region)) return;
        BlockPos source = context.origin();
        if (SectPaving.inClearance(region, source, PAVING_PROTECTION_HEIGHT)) {
            callback.setReturnValue(false);
            return;
        }
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos outlet = source.relative(direction);
            if (SectPaving.inClearance(region, outlet, PAVING_PROTECTION_HEIGHT) && region.isEmptyBlock(outlet)) {
                callback.setReturnValue(false);
                return;
            }
        }
    }
}
