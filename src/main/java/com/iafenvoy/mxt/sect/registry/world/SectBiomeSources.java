package com.iafenvoy.mxt.sect.registry.world;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmBiomeSource;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.BiomeSource;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@SuppressWarnings("unused")
public final class SectBiomeSources {
    public static final DeferredRegister<MapCodec<? extends BiomeSource>> REGISTRY = DeferredRegister.create(Registries.BIOME_SOURCE, Sect.MOD_ID);

    public static final DeferredHolder<MapCodec<? extends BiomeSource>, MapCodec<CultivationRealmBiomeSource>> CULTIVATION_REALM = REGISTRY.register("cultivation_realm", () -> CultivationRealmBiomeSource.CODEC);
}
