package com.iafenvoy.mxt.sect.registry.structure;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSpreadPlacement;
import com.iafenvoy.mxt.sect.world.structure.sect.SectPlacement;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacementType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class SectStructurePlacementTypes {
    public static final DeferredRegister<StructurePlacementType<?>> REGISTRY = DeferredRegister.create(Registries.STRUCTURE_PLACEMENT, Sect.MOD_ID);

    public static final DeferredHolder<StructurePlacementType<?>, StructurePlacementType<SectPlacement>> SECT = REGISTRY.register("sect_placement", () -> () -> SectPlacement.CODEC);
    public static final DeferredHolder<StructurePlacementType<?>, StructurePlacementType<SectPlacement>> DISTINCT = REGISTRY.register("sect_distinct", () -> () -> SectPlacement.DISTINCT_CODEC);
    public static final DeferredHolder<StructurePlacementType<?>, StructurePlacementType<CultivationSpreadPlacement>> CULTIVATION_SPREAD = REGISTRY.register("cultivation_spread", () -> () -> CultivationSpreadPlacement.CODEC);
}
