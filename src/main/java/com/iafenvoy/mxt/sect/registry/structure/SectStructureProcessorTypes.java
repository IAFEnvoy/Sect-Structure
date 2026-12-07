package com.iafenvoy.mxt.sect.registry.structure;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.processor.SectLanternSupportProcessor;
import com.iafenvoy.mxt.sect.world.processor.SectWallConnectionsProcessor;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class SectStructureProcessorTypes {
    public static final DeferredRegister<StructureProcessorType<?>> REGISTRY = DeferredRegister.create(Registries.STRUCTURE_PROCESSOR, Sect.MOD_ID);

    public static final DeferredHolder<StructureProcessorType<?>, StructureProcessorType<SectLanternSupportProcessor>> LANTERN_SUPPORT = REGISTRY.register("lantern_support", () -> () -> SectLanternSupportProcessor.CODEC);
    public static final DeferredHolder<StructureProcessorType<?>, StructureProcessorType<SectWallConnectionsProcessor>> WALL_CONNECTIONS = REGISTRY.register("wall_connections", () -> () -> SectWallConnectionsProcessor.CODEC);
}
