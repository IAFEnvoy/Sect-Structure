package com.iafenvoy.mxt.sect.registry;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.SectMapChart;
import com.iafenvoy.saturn.data.naming.LocalizedName;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class SectDataComponents {
    @SuppressWarnings("NullableProblems")
    public static final DeferredRegister.DataComponents REGISTRY = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, Sect.MOD_ID);

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<ContinentId>> CONTINENT = REGISTRY.registerComponentType("continent", b -> b.persistent(ContinentId.CODEC).networkSynchronized(ContinentId.STREAM_CODEC));
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<LocalizedName>> ATLAS_NAME = REGISTRY.registerComponentType("atlas_name", b -> b.persistent(LocalizedName.CODEC).networkSynchronized(LocalizedName.STREAM_CODEC));
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<SectMapChart>> SECT_MAP_CHART = REGISTRY.registerComponentType("sect_map_chart", b -> b.persistent(SectMapChart.CODEC));
}
