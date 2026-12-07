package com.iafenvoy.mxt.sect.registry.world;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@SuppressWarnings("unused")
public final class SectDensityFunctions {
    public static final DeferredRegister<MapCodec<? extends DensityFunction>> REGISTRY = DeferredRegister.create(Registries.DENSITY_FUNCTION_TYPE, Sect.MOD_ID);

    public static final DeferredHolder<MapCodec<? extends DensityFunction>, MapCodec<CultivationRealmTerrain>> CULTIVATION_REALM_TERRAIN = REGISTRY.register("cultivation_realm_terrain", CultivationRealmTerrain.CODEC::codec);
}
