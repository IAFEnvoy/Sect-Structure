package com.iafenvoy.mxt.sect.network.payload;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.NonNull;

public record AtlasCloseC2SPayload(ContinentId id) implements CustomPacketPayload {
    public static final Type<AtlasCloseC2SPayload> TYPE = new Type<>(Sect.id("atlas_close"));
    public static final StreamCodec<ByteBuf, AtlasCloseC2SPayload> STREAM =
            ContinentId.STREAM.map(AtlasCloseC2SPayload::new, AtlasCloseC2SPayload::id);

    @Override
    public @NonNull Type<AtlasCloseC2SPayload> type() {
        return TYPE;
    }
}
