package com.iafenvoy.mxt.sect;

import com.iafenvoy.mxt.sect.gametest.SectGameTests;
import com.iafenvoy.mxt.sect.registry.SectWorldgen;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

@Mod(Sect.MOD_ID)
public class Sect {
    public static final String MOD_ID = "sect";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Sect(IEventBus bus) {
        SectWorldgen.register(bus);
        SectGameTests.register(bus);
    }
}
