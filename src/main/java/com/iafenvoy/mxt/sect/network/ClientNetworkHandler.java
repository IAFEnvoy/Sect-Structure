package com.iafenvoy.mxt.sect.network;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.network.payload.*;
import com.iafenvoy.mxt.sect.screen.gui.atlas.AtlasClient;
import com.iafenvoy.mxt.sect.world.dimension.geography.PlateCartography;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.io.IOException;

final class ClientNetworkHandler {
    private ClientNetworkHandler() {
    }

    static void handlePlateMap(PlateMapS2CPayload payload, IPayloadContext context) {
        if (payload.land().length == PlateCartography.SIZE * PlateCartography.SIZE && payload.reach() > 0)
            AtlasClient.openPlateMap(payload);
    }

    static void handleAtlasSheet(AtlasSheetS2CPayload payload, IPayloadContext context) {
        try {
            AtlasClient.openSheet(payload);
        } catch (IOException e) {
            Sect.LOGGER.error("Invalid continent map", e);
            context.player().sendOverlayMessage(Component.translatable("atlas.sect.failed"));
        }
    }

    static void handleAtlasMarks(AtlasMarksS2CPayload payload, IPayloadContext context) {
        AtlasClient.updateMarks(payload.id(), payload.entries());
    }

    static void handleAtlasSurvey(AtlasSurveyS2CPayload payload, IPayloadContext context) {
        AtlasClient.updateSurvey(payload.id(), payload.tile(), payload.samples());
    }

    static void handleAtlasRoads(AtlasRoadsS2CPayload payload, IPayloadContext context) {
        AtlasClient.updateRoads(payload.id(), payload.entries());
    }

    static void handleAtlasRoadPreviews(AtlasRoadPreviewsS2CPayload payload, IPayloadContext context) {
        AtlasClient.updateRoadPreviews(payload.id(), payload.routes());
    }

    static void handleAtlasRoadChunks(AtlasRoadChunksS2CPayload payload, IPayloadContext context) {
        AtlasClient.updateRoadChunks(payload.id(), payload.chunks());
    }

    static void handleAtlasLoading(AtlasLoadingS2CPayload payload, IPayloadContext context) {
        AtlasClient.setLoading(payload.id(), payload.loading());
    }
}
