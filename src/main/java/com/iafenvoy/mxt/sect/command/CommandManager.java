package com.iafenvoy.mxt.sect.command;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber
public final class CommandManager {
    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        SectSearchCommand.register(event);
        SectTeleportCommand.register(event);
        SectTestCommand.register(event);
    }
}
