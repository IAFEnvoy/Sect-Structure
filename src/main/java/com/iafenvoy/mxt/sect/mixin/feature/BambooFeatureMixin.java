package com.iafenvoy.mxt.sect.mixin.feature;

import com.iafenvoy.mxt.sect.world.road.SectPaving;
import com.iafenvoy.mxt.sect.world.structure.StructureProtection;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.levelgen.feature.BambooFeature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.ProbabilityFeatureConfiguration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BambooFeature.class)
public abstract class BambooFeatureMixin {
    @Unique
    private static final int MAX_BAMBOO_GROWTH = 16;

    @Inject(method = "place", at = @At("HEAD"), cancellable = true)
    private void sect$rejectBambooOnPaving(FeaturePlaceContext<ProbabilityFeatureConfiguration> context, CallbackInfoReturnable<Boolean> callback) {
        if (context.level() instanceof WorldGenRegion region && StructureProtection.applies(region) && SectPaving.blocksVegetation(region, context.origin(), true, MAX_BAMBOO_GROWTH))
            callback.setReturnValue(false);
    }
}
