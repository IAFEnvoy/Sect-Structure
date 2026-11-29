package com.iafenvoy.mxt.sect.mixin;

import com.iafenvoy.mxt.sect.worldgen.road.SectPaving;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.TreeFeature;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import net.minecraft.world.level.levelgen.feature.foliageplacers.FoliagePlacer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.BiConsumer;

@Mixin(TreeFeature.class)
public abstract class TreeFeatureMixin {
    @WrapOperation(method = "place", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/levelgen/feature/TreeFeature;doPlace(Lnet/minecraft/world/level/WorldGenLevel;"
                    + "Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;Ljava/util/function/BiConsumer;"
                    + "Ljava/util/function/BiConsumer;Lnet/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer$FoliageSetter;"
                    + "Lnet/minecraft/world/level/levelgen/feature/configurations/TreeConfiguration;)Z"))
    private boolean sect$keepTreesOffPaving(TreeFeature tree, WorldGenLevel level, RandomSource random, BlockPos origin,
                                            BiConsumer<BlockPos, BlockState> roots, BiConsumer<BlockPos, BlockState> trunk,
                                            FoliagePlacer.FoliageSetter foliage, TreeConfiguration config, Operation<Boolean> place) {
        if (!(level instanceof WorldGenRegion region)) {
            return place.call(tree, level, random, origin, roots, trunk, foliage, config);
        }
        if (SectPaving.inClearance(region, origin)) {
            return false;
        }
        // Trunk placers also write soil under their trunks, including beside the origin of a wide tree.
        return place.call(tree, level, random, origin, sect$protectPaving(region, roots), sect$protectPaving(region, trunk), foliage, config);
    }

    @Unique
    private static BiConsumer<BlockPos, BlockState> sect$protectPaving(WorldGenRegion region, BiConsumer<BlockPos, BlockState> setter) {
        return (pos, state) -> {
            if (!SectPaving.inClearance(region, pos)) {
                setter.accept(pos, state);
            }
        };
    }
}
