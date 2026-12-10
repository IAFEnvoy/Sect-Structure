package com.iafenvoy.mxt.sect.registry;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.feature.CultivationRealmPlacementFilter;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class SectPlacementModifierTypes {
    public static final DeferredRegister<PlacementModifierType<?>> REGISTRY = DeferredRegister.create(Registries.PLACEMENT_MODIFIER_TYPE, Sect.MOD_ID);

    public static final DeferredHolder<PlacementModifierType<?>, PlacementModifierType<CultivationRealmPlacementFilter>> CULTIVATION_REALM =
            REGISTRY.register("cultivation_realm", () -> () -> CultivationRealmPlacementFilter.CODEC);
}
