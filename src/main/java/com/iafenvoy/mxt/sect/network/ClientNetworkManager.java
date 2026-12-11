package com.iafenvoy.mxt.sect.network;

import com.iafenvoy.mxt.sect.network.payload.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;

@EventBusSubscriber(Dist.CLIENT)
public final class ClientNetworkManager {
    private ClientNetworkManager() {
    }

    @SubscribeEvent
    public static void register(RegisterClientPayloadHandlersEvent event) {
        event.register(PlateMapS2CPayload.TYPE, ClientNetworkHandler::handlePlateMap);
        event.register(SectMapS2CPayload.TYPE, ClientNetworkHandler::handleSectMap);
        event.register(AtlasSheetS2CPayload.TYPE, ClientNetworkHandler::handleAtlasSheet);
        event.register(AtlasMarksS2CPayload.TYPE, ClientNetworkHandler::handleAtlasMarks);
        event.register(AtlasSurveyS2CPayload.TYPE, ClientNetworkHandler::handleAtlasSurvey);
        event.register(AtlasRoadsS2CPayload.TYPE, ClientNetworkHandler::handleAtlasRoads);
        event.register(AtlasRoadPreviewsS2CPayload.TYPE, ClientNetworkHandler::handleAtlasRoadPreviews);
        event.register(AtlasRoadChunksS2CPayload.TYPE, ClientNetworkHandler::handleAtlasRoadChunks);
        event.register(AtlasLoadingS2CPayload.TYPE, ClientNetworkHandler::handleAtlasLoading);
    }
}
