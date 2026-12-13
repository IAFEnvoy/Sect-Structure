package com.iafenvoy.mxt.sect.network.payload;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoad;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.NonNull;

import java.util.List;

public record AtlasRoadsS2CPayload(ContinentId id, List<AtlasRoad> entries) implements CustomPacketPayload {
    public static final int MAX_ENTRIES = 512;
    public static final Type<AtlasRoadsS2CPayload> TYPE = new Type<>(Sect.id("atlas_roads"));
    public static final StreamCodec<ByteBuf, AtlasRoadsS2CPayload> STREAM_CODEC = StreamCodec.composite(
            ContinentId.STREAM_CODEC, AtlasRoadsS2CPayload::id,
            AtlasRoad.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_ENTRIES)), AtlasRoadsS2CPayload::entries,
            AtlasRoadsS2CPayload::new);

    @Override
    public @NonNull Type<AtlasRoadsS2CPayload> type() {
        return TYPE;
    }
}
