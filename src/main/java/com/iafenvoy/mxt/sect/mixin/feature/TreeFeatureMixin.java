package com.iafenvoy.mxt.sect.mixin.feature;

import com.iafenvoy.mxt.sect.world.road.SectPaving;
import com.iafenvoy.mxt.sect.world.structure.StructureProtection;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.TreeFeature;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import net.minecraft.world.level.levelgen.feature.foliageplacers.FoliagePlacer;
import org.jspecify.annotations.NonNull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Protects Sect road clearance from naturally generated tree origins, roots, trunks, and footing blocks.
 */
@Mixin(TreeFeature.class)
public abstract class TreeFeatureMixin {
    @Inject(method = "place", at = @At("HEAD"), cancellable = true)
    private void sect$rejectTreeOnPaving(FeaturePlaceContext<TreeConfiguration> context, CallbackInfoReturnable<Boolean> callback) {
        if (context.level() instanceof WorldGenRegion region && StructureProtection.applies(region)
                && SectPaving.blocksVegetation(region, context.origin(), true))
            callback.setReturnValue(false);
    }

    @WrapOperation(method = "place", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/feature/TreeFeature;doPlace(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;Ljava/util/function/BiConsumer;Ljava/util/function/BiConsumer;Lnet/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer$FoliageSetter;Lnet/minecraft/world/level/levelgen/feature/configurations/TreeConfiguration;)Z"))
    private boolean sect$protectTreeWrites(TreeFeature feature, WorldGenLevel level, RandomSource random, BlockPos origin, BiConsumer<BlockPos, BlockState> rootSetter, BiConsumer<BlockPos, BlockState> trunkSetter, FoliagePlacer.FoliageSetter foliageSetter, TreeConfiguration config, Operation<Boolean> original) {
        if (!(level instanceof WorldGenRegion region) || !StructureProtection.applies(region) || !SectPaving.hasProtectedPaving(region))
            return original.call(feature, level, random, origin, rootSetter, trunkSetter, foliageSetter, config);
        LinkedHashMap<BlockPos, BlockState> previous = new LinkedHashMap<>();
        boolean[] blocked = {false};
        FoliagePlacer.FoliageSetter leaves = new FoliagePlacer.FoliageSetter() {
            @Override
            public void set(@NonNull BlockPos pos, @NonNull BlockState state) {
                if (!blocked[0] && !SectPaving.blocksVegetation(region, pos, false)) foliageSetter.set(pos, state);
            }

            @Override
            public boolean isSet(@NonNull BlockPos pos) {
                return foliageSetter.isSet(pos);
            }
        };
        boolean placed = original.call(feature, level, random, origin, sect$protectStem(region, rootSetter, previous, blocked), sect$protectStem(region, trunkSetter, previous, blocked), leaves, config);
        if (!blocked[0]) return placed;
        // Roots and trunks are placed before foliage. Undo the entire stem if any part hits paving.
        previous.sequencedEntrySet().reversed().forEach(entry -> level.setBlock(entry.getKey(), entry.getValue(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE));
        return false;
    }

    @Unique
    private static BiConsumer<BlockPos, BlockState> sect$protectStem(WorldGenRegion region, BiConsumer<BlockPos, BlockState> setter, Map<BlockPos, BlockState> previous, boolean[] blocked) {
        return (pos, state) -> {
            if (blocked[0]) return;
            if (SectPaving.blocksVegetation(region, pos, true)) {
                blocked[0] = true;
                return;
            }
            previous.putIfAbsent(pos.immutable(), region.getBlockState(pos));
            setter.accept(pos, state);
        };
    }
}
