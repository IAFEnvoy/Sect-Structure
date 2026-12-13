package com.iafenvoy.mxt.sect.network.payload;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.NonNull;

import java.util.List;

public record AtlasRoadChunksS2CPayload(ContinentId id, List<Long> chunks) implements CustomPacketPayload {
    public static final int MAX_CHUNKS = 4096;
    public static final Type<AtlasRoadChunksS2CPayload> TYPE = new Type<>(Sect.id("atlas_road_chunks"));
    public static final StreamCodec<ByteBuf, AtlasRoadChunksS2CPayload> STREAM_CODEC = StreamCodec.composite(
            ContinentId.STREAM_CODEC, AtlasRoadChunksS2CPayload::id,
            ByteBufCodecs.LONG.apply(ByteBufCodecs.list(MAX_CHUNKS)), AtlasRoadChunksS2CPayload::chunks,
            AtlasRoadChunksS2CPayload::new);

    @Override
    public @NonNull Type<AtlasRoadChunksS2CPayload> type() {
        return TYPE;
    }
}
