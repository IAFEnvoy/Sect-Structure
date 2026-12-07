package com.iafenvoy.mxt.sect.network.payload;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.NonNull;

public record AtlasSurveyS2CPayload(ContinentId id, int tile, byte[] samples) implements CustomPacketPayload {
    public static final Type<AtlasSurveyS2CPayload> TYPE = new Type<>(Sect.id("atlas_survey"));
    public static final StreamCodec<ByteBuf, AtlasSurveyS2CPayload> STREAM =
            StreamCodec.composite(
                    ContinentId.STREAM,
                    AtlasSurveyS2CPayload::id,
                    ByteBufCodecs.VAR_INT,
                    AtlasSurveyS2CPayload::tile,
                    ByteBufCodecs.byteArray(1024),
                    AtlasSurveyS2CPayload::samples,
                    AtlasSurveyS2CPayload::new);

    @Override
    public @NonNull Type<AtlasSurveyS2CPayload> type() {
        return TYPE;
    }
}
