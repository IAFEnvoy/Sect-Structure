package com.iafenvoy.mxt.sect;

import com.iafenvoy.mxt.sect.gametest.SectGameTests;
import com.iafenvoy.mxt.sect.registry.*;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

@Mod(Sect.MOD_ID)
public class Sect {
    public static final String MOD_ID = "sect";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Sect(IEventBus bus) {
        SectStructurePieceTypes.REGISTRY.register(bus);
        SectStructurePlacementTypes.REGISTRY.register(bus);
        SectStructurePoolElementTypes.REGISTRY.register(bus);
        SectStructureProcessorTypes.REGISTRY.register(bus);
        SectStructureTypes.REGISTRY.register(bus);

        SectGameTests.register(bus);
    }

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }
}
