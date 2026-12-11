package com.iafenvoy.mxt.sect.network;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.network.payload.*;
import com.iafenvoy.mxt.sect.screen.gui.atlas.AtlasClient;
import com.iafenvoy.mxt.sect.screen.gui.atlas.AtlasSettingsScreen;
import com.iafenvoy.mxt.sect.screen.gui.atlas.ContinentMapScreen;
import com.iafenvoy.mxt.sect.screen.gui.atlas.PlateMapScreen;
import com.iafenvoy.mxt.sect.screen.gui.atlas.SectMapScreen;
import com.iafenvoy.mxt.sect.world.dimension.geography.PlateCartography;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.io.IOException;
import java.util.function.Consumer;

final class ClientNetworkHandler {
    private ClientNetworkHandler() {
    }

    static void handlePlateMap(PlateMapS2CPayload payload, IPayloadContext context) {
        if (payload.land().length == PlateCartography.SIZE * PlateCartography.SIZE && payload.reach() > 0)
            Minecraft.getInstance().setScreen(new PlateMapScreen(payload));
    }

    static void handleSectMap(SectMapS2CPayload payload, IPayloadContext context) {
        if (payload.pixels().length == SectMapS2CPayload.SIDE * SectMapS2CPayload.SIDE && payload.unitsPerPixel() > 0)
            Minecraft.getInstance().setScreen(new SectMapScreen(payload));
    }

    static void handleAtlasSheet(AtlasSheetS2CPayload payload, IPayloadContext context) {
        try {
            AtlasClient.openSheet(payload.sheet(), payload.packedPixels());
        } catch (IOException e) {
            Sect.LOGGER.error("Invalid continent map", e);
            context.player().sendOverlayMessage(Component.translatable("atlas.sect.failed"));
        }
    }

    static void handleAtlasMarks(AtlasMarksS2CPayload payload, IPayloadContext context) {
        executeOnMap(payload.id(), screen -> screen.update(payload.entries()));
    }

    static void handleAtlasSurvey(AtlasSurveyS2CPayload payload, IPayloadContext context) {
        executeOnMap(payload.id(), screen -> screen.survey(payload.tile(), payload.samples()));
    }

    static void handleAtlasRoads(AtlasRoadsS2CPayload payload, IPayloadContext context) {
        executeOnMap(payload.id(), screen -> screen.addRoads(payload.entries()));
    }

    static void handleAtlasRoadPreviews(AtlasRoadPreviewsS2CPayload payload, IPayloadContext context) {
        executeOnMap(payload.id(), screen -> screen.updateRoadPreviews(payload.routes()));
    }

    static void handleAtlasRoadChunks(AtlasRoadChunksS2CPayload payload, IPayloadContext context) {
        executeOnMap(payload.id(), screen -> screen.updateRoadChunks(payload.chunks()));
    }

    static void handleAtlasLoading(AtlasLoadingS2CPayload payload, IPayloadContext context) {
        executeOnMap(payload.id(), screen -> screen.setLoading(payload.loading()));
    }

    private static void executeOnMap(ContinentId id, Consumer<ContinentMapScreen> consumer) {
        Screen screen = Minecraft.getInstance().screen;
        if (screen instanceof AtlasSettingsScreen settings) screen = settings.map();
        if (screen instanceof ContinentMapScreen map && id.equals(map.continentId())) consumer.accept(map);
    }
}
