package com.iafenvoy.mxt.sect.network.payload;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.model.AtlasNeighbor;
import com.iafenvoy.mxt.sect.world.dimension.geography.PlateCartography;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.NonNull;

import java.util.List;

public record PlateMapS2CPayload(int centerX, int centerZ, int reach, byte[] land, List<PlateCartography.Edge> edges,
                                 List<AtlasNeighbor> continents) implements CustomPacketPayload {
    public static final Type<PlateMapS2CPayload> TYPE = new Type<>(Sect.id("plate_map"));
    public static final StreamCodec<ByteBuf, PlateMapS2CPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, PlateMapS2CPayload::centerX,
            ByteBufCodecs.VAR_INT, PlateMapS2CPayload::centerZ,
            ByteBufCodecs.VAR_INT, PlateMapS2CPayload::reach,
            ByteBufCodecs.byteArray(PlateCartography.SIZE * PlateCartography.SIZE), PlateMapS2CPayload::land,
            PlateCartography.Edge.STREAM_CODEC.apply(ByteBufCodecs.list(PlateCartography.MAX_EDGES)), PlateMapS2CPayload::edges,
            AtlasNeighbor.STREAM_CODEC.apply(ByteBufCodecs.list(PlateCartography.MAX_LABELS)), PlateMapS2CPayload::continents,
            PlateMapS2CPayload::new);

    @Override
    public @NonNull Type<PlateMapS2CPayload> type() {
        return TYPE;
    }
}
