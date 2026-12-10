package com.iafenvoy.mxt.sect.mixin.feature;

import com.iafenvoy.mxt.sect.world.structure.SectLakeProtection;
import com.iafenvoy.mxt.sect.world.structure.StructureProtection;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.LakeFeature;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Skips lava lakes whose excavation or stone rim would intersect Sect structures.
 */
@SuppressWarnings("deprecation")
@Mixin(LakeFeature.class)
public abstract class LakeFeatureMixin {
    @Inject(method = "place", at = @At(value = "INVOKE_ASSIGN", ordinal = 0, target = "Lnet/minecraft/world/level/levelgen/feature/stateproviders/BlockStateProvider;getState(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"), cancellable = true)
    private void sect$protectStructures(FeaturePlaceContext<LakeFeature.Configuration> context, CallbackInfoReturnable<Boolean> callback, @Local(name = "fluid") BlockState fluid) {
        if (fluid.getFluidState().is(FluidTags.LAVA) && context.level() instanceof WorldGenRegion region && StructureProtection.applies(region)) {
            BlockPos origin = context.origin();
            // The lake's carving and stone rim can extend into the chunks next to its origin.
            BoundingBox lake = BoundingBox.fromCorners(origin.offset(-8, -4, -8), origin.offset(7, 3, 7));
            if (SectLakeProtection.intersectsLake(region, lake)) callback.setReturnValue(false);
        }
    }
}
