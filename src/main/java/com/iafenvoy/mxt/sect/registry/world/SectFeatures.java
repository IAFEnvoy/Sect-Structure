package com.iafenvoy.mxt.sect.registry.world;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.feature.BlessedGrottoFeature;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@SuppressWarnings("unused")
public final class SectFeatures {
    public static final DeferredRegister<Feature<?>> REGISTRY = DeferredRegister.create(Registries.FEATURE, Sect.MOD_ID);

    public static final DeferredHolder<Feature<?>, BlessedGrottoFeature> BLESSED_GROTTO = REGISTRY.register("blessed_grotto", BlessedGrottoFeature::new);
}
