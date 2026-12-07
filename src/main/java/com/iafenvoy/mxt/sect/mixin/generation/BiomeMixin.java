package com.iafenvoy.mxt.sect.mixin.generation;

import com.iafenvoy.mxt.sect.world.road.SectPaving;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Prevents new snow layers from forming on Sect paving.
 */
@Mixin(Biome.class)
public abstract class BiomeMixin {
    @ModifyReturnValue(method = "shouldSnow", at = @At("RETURN"))
    private boolean sect$keepPavingClear(boolean shouldSnow, LevelReader level, BlockPos pos) {
        return shouldSnow && !SectPaving.contains(level, pos.below());
    }
}
