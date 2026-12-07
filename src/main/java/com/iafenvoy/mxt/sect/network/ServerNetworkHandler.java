package com.iafenvoy.mxt.sect.network;

import com.iafenvoy.mxt.sect.atlas.AtlasService;
import com.iafenvoy.mxt.sect.network.payload.AtlasCloseC2SPayload;
import com.iafenvoy.mxt.sect.network.payload.AtlasEditC2SPayload;
import com.iafenvoy.mxt.sect.network.payload.AtlasSettlementViewC2SPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

final class ServerNetworkHandler {
    private ServerNetworkHandler() {
    }

    static void handleAtlasEdit(AtlasEditC2SPayload payload, IPayloadContext context) {
        AtlasService.edit((ServerPlayer) context.player(), payload.id(), payload.x(), payload.z(), payload.label());
    }

    static void handleAtlasClose(AtlasCloseC2SPayload payload, IPayloadContext context) {
        AtlasService.close((ServerPlayer) context.player(), payload.id());
    }

    static void handleAtlasSettlementView(AtlasSettlementViewC2SPayload payload, IPayloadContext context) {
        AtlasService.viewSettlements((ServerPlayer) context.player(), payload);
    }
}
