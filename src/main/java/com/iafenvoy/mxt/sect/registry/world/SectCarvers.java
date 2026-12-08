package com.iafenvoy.mxt.sect.registry.world;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.dimension.OceanWorldCarver;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.carver.WorldCarver;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@SuppressWarnings("unused")
public final class SectCarvers {
    public static final DeferredRegister<WorldCarver<?>> REGISTRY = DeferredRegister.create(Registries.CARVER, Sect.MOD_ID);

    public static final DeferredHolder<WorldCarver<?>, OceanWorldCarver> OCEAN_CHAMBER = REGISTRY.register("ocean_chamber", OceanWorldCarver::new);
}
