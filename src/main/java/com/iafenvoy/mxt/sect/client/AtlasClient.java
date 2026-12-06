package com.iafenvoy.mxt.sect.client;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.AtlasPackets;
import com.iafenvoy.mxt.sect.atlas.AtlasSheetStore;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;

import java.io.IOException;

@EventBusSubscriber(modid = Sect.MOD_ID, value = Dist.CLIENT)
public final class AtlasClient {
    @SubscribeEvent
    public static void register(RegisterClientPayloadHandlersEvent event) {
        event.register(
                AtlasPackets.Sheet.TYPE,
                (p, c) -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.screen instanceof ContinentMapScreen s && s.sheet.id().equals(p.id()))
                        return;
                    try {
                        mc.setScreen(new ContinentMapScreen(p, AtlasSheetStore.unpack(p.pixels())));
                    } catch (IOException e) {
                        Sect.LOGGER.error("Invalid continent map", e);
                        c.player().sendOverlayMessage(Component.translatable("atlas.sect.failed"));
                    }
                });
        event.register(
                AtlasPackets.Marks.TYPE,
                (p, c) -> {
                    if (Minecraft.getInstance().screen instanceof ContinentMapScreen s
                            && s.sheet.id().equals(p.id())) s.update(p.entries());
                });
        event.register(
                AtlasPackets.Survey.TYPE,
                (p, c) -> {
                    if (Minecraft.getInstance().screen instanceof ContinentMapScreen s
                            && s.sheet.id().equals(p.id())) s.survey(p);
                });
    }
}
