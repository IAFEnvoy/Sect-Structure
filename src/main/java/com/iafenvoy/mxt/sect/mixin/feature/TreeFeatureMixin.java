package com.iafenvoy.mxt.sect.mixin.feature;

import com.iafenvoy.mxt.sect.world.road.SectPaving;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.TreeFeature;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

import java.util.function.BiConsumer;

/**
 * Protects Sect road clearance from naturally generated tree origins, roots, trunks, and footing blocks.
 */
@Mixin(TreeFeature.class)
public abstract class TreeFeatureMixin {
    @Inject(method = "place", at = @At("HEAD"), cancellable = true)
    private void sect$rejectTreeOnPaving(FeaturePlaceContext<TreeConfiguration> context, CallbackInfoReturnable<Boolean> callback) {
        if (context.level() instanceof WorldGenRegion region && SectPaving.inClearance(region, context.origin()))
            callback.setReturnValue(false);
    }

    @ModifyArgs(method = "place", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/feature/TreeFeature;doPlace(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;Ljava/util/function/BiConsumer;Ljava/util/function/BiConsumer;Lnet/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer$FoliageSetter;Lnet/minecraft/world/level/levelgen/feature/configurations/TreeConfiguration;)Z"))
    private void sect$protectTreeWrites(Args args) {
        if (!(args.get(0) instanceof WorldGenRegion region)) return;
        // Trunk placers also write soil under their trunks, including beside the origin of a wide tree.
        args.set(3, sect$protectPaving(region, args.get(3)));
        args.set(4, sect$protectPaving(region, args.get(4)));
    }

    @Unique
    private static BiConsumer<BlockPos, BlockState> sect$protectPaving(WorldGenRegion region, BiConsumer<BlockPos, BlockState> setter) {
        return (pos, state) -> {
            if (!SectPaving.inClearance(region, pos)) setter.accept(pos, state);
        };
    }
}
