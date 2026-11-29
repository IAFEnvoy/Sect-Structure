package com.iafenvoy.mxt.sect.mixin;

import com.iafenvoy.mxt.sect.worldgen.road.SectPaving;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.OreFeature;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Function;

@Mixin(OreFeature.class)
public abstract class OreFeatureMixin {
    @WrapOperation(method = "doPlace", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/levelgen/feature/OreFeature;canPlaceOre(Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Ljava/util/function/Function;Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/level/levelgen/feature/configurations/OreConfiguration;"
                    + "Lnet/minecraft/world/level/levelgen/feature/configurations/OreConfiguration$TargetBlockState;Lnet/minecraft/core/BlockPos$MutableBlockPos;)Z"))
    private boolean sect$protectPaving(BlockState state, Function<BlockPos, BlockState> blocks, RandomSource random,
                                       OreConfiguration config, OreConfiguration.TargetBlockState target, BlockPos.MutableBlockPos pos,
                                       Operation<Boolean> canPlace, @Local(argsOnly = true) WorldGenLevel level) {
        // Dirt and other deposits are placed after surface structures and can replace raw andesite.
        return canPlace.call(state, blocks, random, config, target, pos)
                && (!(level instanceof WorldGenRegion region) || !SectPaving.contains(region, pos, state));
    }
}
