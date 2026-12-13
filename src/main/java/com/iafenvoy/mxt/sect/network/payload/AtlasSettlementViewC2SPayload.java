package com.iafenvoy.mxt.sect.network.payload;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.NonNull;

public record AtlasSettlementViewC2SPayload(ContinentId id, int x, int z, int radius,
                                            int layers) implements CustomPacketPayload {
    public static final int COUNTIES = 1 << 4, ROADS = 1 << 5, ALL = (1 << 6) - 1;
    public static final Type<AtlasSettlementViewC2SPayload> TYPE = new Type<>(Sect.id("atlas_settlement_view"));
    public static final StreamCodec<ByteBuf, AtlasSettlementViewC2SPayload> STREAM_CODEC = StreamCodec.composite(
            ContinentId.STREAM_CODEC, AtlasSettlementViewC2SPayload::id,
            ByteBufCodecs.INT, AtlasSettlementViewC2SPayload::x,
            ByteBufCodecs.INT, AtlasSettlementViewC2SPayload::z,
            ByteBufCodecs.VAR_INT, AtlasSettlementViewC2SPayload::radius,
            ByteBufCodecs.VAR_INT, AtlasSettlementViewC2SPayload::layers,
            AtlasSettlementViewC2SPayload::new);

    @Override
    public @NonNull Type<AtlasSettlementViewC2SPayload> type() {
        return TYPE;
    }
}
