package com.iafenvoy.mxt.sect.network.payload;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.NonNull;

public record AtlasLoadingS2CPayload(ContinentId id, boolean loading) implements CustomPacketPayload {
    public static final Type<AtlasLoadingS2CPayload> TYPE = new Type<>(Sect.id("atlas_loading"));
    public static final StreamCodec<ByteBuf, AtlasLoadingS2CPayload> STREAM_CODEC = StreamCodec.composite(
            ContinentId.STREAM_CODEC, AtlasLoadingS2CPayload::id,
            ByteBufCodecs.BOOL, AtlasLoadingS2CPayload::loading,
            AtlasLoadingS2CPayload::new);

    @Override
    public @NonNull Type<AtlasLoadingS2CPayload> type() {
        return TYPE;
    }
}
