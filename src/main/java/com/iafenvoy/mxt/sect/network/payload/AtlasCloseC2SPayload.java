package com.iafenvoy.mxt.sect.network.payload;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.NonNull;

public record AtlasCloseC2SPayload(ContinentId id) implements CustomPacketPayload {
    public static final Type<AtlasCloseC2SPayload> TYPE = new Type<>(Sect.id("atlas_close"));
    public static final StreamCodec<ByteBuf, AtlasCloseC2SPayload> STREAM_CODEC = StreamCodec.composite(
            ContinentId.STREAM_CODEC, AtlasCloseC2SPayload::id,
            AtlasCloseC2SPayload::new);

    @Override
    public @NonNull Type<AtlasCloseC2SPayload> type() {
        return TYPE;
    }
}
