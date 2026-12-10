package com.iafenvoy.mxt.sect.mixin.feature;

import com.iafenvoy.mxt.sect.world.road.SectPaving;
import com.iafenvoy.mxt.sect.world.structure.StructureProtection;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.OreFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Protects Sect paving from ore veins, dirt patches, and other deposits placed by this feature.
 */
@Mixin(OreFeature.class)
public abstract class OreFeatureMixin {
    @ModifyExpressionValue(method = "doPlace", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/feature/OreFeature;canPlaceOre(Lnet/minecraft/world/level/block/state/BlockState;Ljava/util/function/Function;Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/level/levelgen/feature/configurations/OreConfiguration;Lnet/minecraft/world/level/levelgen/feature/configurations/OreConfiguration$TargetBlockState;Lnet/minecraft/core/BlockPos$MutableBlockPos;)Z"))
    private boolean sect$protectPaving(boolean original, @Local(argsOnly = true, name = "level") WorldGenLevel level, @Local(name = "orePos") BlockPos.MutableBlockPos orePos, @Local(name = "blockState") BlockState orePosState) {
        return original && !(level instanceof WorldGenRegion region && StructureProtection.applies(region)
                && SectPaving.contains(region, orePos, orePosState));
    }
}
