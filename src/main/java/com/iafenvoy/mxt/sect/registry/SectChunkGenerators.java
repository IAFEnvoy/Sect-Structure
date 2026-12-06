package com.iafenvoy.mxt.sect.registry;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.worldgen.dimension.CultivationRealm;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@SuppressWarnings("unused")
public final class SectChunkGenerators {
    public static final DeferredRegister<MapCodec<? extends ChunkGenerator>> REGISTRY = DeferredRegister.create(Registries.CHUNK_GENERATOR, Sect.MOD_ID);

    public static final DeferredHolder<MapCodec<? extends ChunkGenerator>, MapCodec<CultivationRealm>> CULTIVATION_REALM = REGISTRY.register("cultivation_realm", () -> CultivationRealm.CODEC);
}
