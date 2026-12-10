package com.iafenvoy.mxt.sect.world.feature;

import com.iafenvoy.mxt.sect.registry.SectPlacementModifierTypes;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;
import org.jspecify.annotations.NonNull;

public final class CultivationRealmPlacementFilter extends PlacementFilter {
    public static final MapCodec<CultivationRealmPlacementFilter> CODEC = MapCodec.unit(new CultivationRealmPlacementFilter());

    private CultivationRealmPlacementFilter() {
    }

    @Override
    protected boolean shouldPlace(@NonNull PlacementContext context, @NonNull RandomSource random, @NonNull BlockPos origin) {
        return context.generator() instanceof CultivationRealmChunkGenerator;
    }

    @Override
    public @NonNull PlacementModifierType<?> type() {
        return SectPlacementModifierTypes.CULTIVATION_REALM.get();
    }
}
