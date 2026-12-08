package com.iafenvoy.mxt.sect.network.payload;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.AtlasNeighbor;
import com.iafenvoy.mxt.sect.atlas.model.AtlasSheet;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmSettings;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

public record AtlasSheetS2CPayload(AtlasSheet sheet, byte[] packedPixels) implements CustomPacketPayload {
    public static final Type<AtlasSheetS2CPayload> TYPE = new Type<>(Sect.id("atlas_sheet"));
    public static final StreamCodec<ByteBuf, AtlasSheetS2CPayload> STREAM =
            StreamCodec.composite(
                    ContinentId.STREAM,
                    payload -> payload.sheet().id(),
                    ByteBufCodecs.INT,
                    payload -> payload.sheet().centerX(),
                    ByteBufCodecs.INT,
                    payload -> payload.sheet().centerZ(),
                    ByteBufCodecs.VAR_INT,
                    payload -> payload.sheet().reach(),
                    ByteBufCodecs.byteArray(600000),
                    AtlasSheetS2CPayload::packedPixels,
                    AtlasName.STREAM,
                    payload -> payload.sheet().name(),
                    AtlasName.STREAM.apply(ByteBufCodecs.list(CultivationRealmSettings.MAX_DOMAINS)),
                    payload -> payload.sheet().domains(),
                    AtlasNeighbor.STREAM.apply(ByteBufCodecs.list(8)),
                    payload -> payload.sheet().neighbors(),
                    Identifier.STREAM_CODEC.apply(ByteBufCodecs.list(CultivationRealmPlan.Zone.values().length)),
                    payload -> payload.sheet().biomes(),
                    (id, centerX, centerZ, reach, pixels, name, domains, neighbors, biomes) ->
                            new AtlasSheetS2CPayload(new AtlasSheet(id, centerX, centerZ, reach, name, domains, neighbors, biomes), pixels));

    @Override
    public @NonNull Type<AtlasSheetS2CPayload> type() {
        return TYPE;
    }
}
