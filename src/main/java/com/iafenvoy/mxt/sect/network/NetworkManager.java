package com.iafenvoy.mxt.sect.network;

import com.iafenvoy.mxt.sect.network.payload.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

@EventBusSubscriber
public final class NetworkManager {
    private NetworkManager() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("4");
        registrar.playToClient(PlateMapS2CPayload.TYPE, PlateMapS2CPayload.STREAM);
        registrar.playToClient(SectMapS2CPayload.TYPE, SectMapS2CPayload.STREAM);
        registrar.playToClient(AtlasSheetS2CPayload.TYPE, AtlasSheetS2CPayload.STREAM);
        registrar.playToClient(AtlasMarksS2CPayload.TYPE, AtlasMarksS2CPayload.STREAM);
        registrar.playToClient(AtlasSurveyS2CPayload.TYPE, AtlasSurveyS2CPayload.STREAM);
        registrar.playToClient(AtlasRoadsS2CPayload.TYPE, AtlasRoadsS2CPayload.STREAM);
        registrar.playToClient(AtlasRoadPreviewsS2CPayload.TYPE, AtlasRoadPreviewsS2CPayload.STREAM);
        registrar.playToClient(AtlasRoadChunksS2CPayload.TYPE, AtlasRoadChunksS2CPayload.STREAM);
        registrar.playToClient(AtlasLoadingS2CPayload.TYPE, AtlasLoadingS2CPayload.STREAM);
        registrar.playToServer(AtlasEditC2SPayload.TYPE, AtlasEditC2SPayload.STREAM, ServerNetworkHandler::handleAtlasEdit);
        registrar.playToServer(AtlasCloseC2SPayload.TYPE, AtlasCloseC2SPayload.STREAM, ServerNetworkHandler::handleAtlasClose);
        registrar.playToServer(AtlasSettlementViewC2SPayload.TYPE, AtlasSettlementViewC2SPayload.STREAM, ServerNetworkHandler::handleAtlasSettlementView);
    }
}
