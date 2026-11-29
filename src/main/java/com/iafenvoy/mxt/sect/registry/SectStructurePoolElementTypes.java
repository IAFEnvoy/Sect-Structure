package com.iafenvoy.mxt.sect.registry;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.worldgen.road.SectStreetElement;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElementType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class SectStructurePoolElementTypes {
    public static final DeferredRegister<StructurePoolElementType<?>> REGISTRY = DeferredRegister.create(Registries.STRUCTURE_POOL_ELEMENT, Sect.MOD_ID);

    public static final DeferredHolder<StructurePoolElementType<?>, StructurePoolElementType<SectStreetElement>> STREET = REGISTRY.register("street", () -> () -> SectStreetElement.CODEC);
}
