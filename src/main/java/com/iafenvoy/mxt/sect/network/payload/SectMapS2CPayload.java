package com.iafenvoy.mxt.sect.network.payload;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.model.SectMapChart;
import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

import java.util.List;
import java.util.Optional;

public record SectMapS2CPayload(Identifier dimension, int centerX, int centerZ, int unitsPerPixel, byte[] pixels,
                                List<SectMapMarker> markers, byte[] elevations, Optional<AtlasName> name) implements CustomPacketPayload {
    public static final int SIDE = SectMapChart.SIDE;
    public static final int ELEVATION_SIDE = SectMapChart.ELEVATION_SIDE;
    public static final int ELEVATION_BYTES = SectMapChart.ELEVATION_BYTES;
    public static final Type<SectMapS2CPayload> TYPE = new Type<>(Sect.id("sect_map"));
    public static final StreamCodec<ByteBuf, SectMapS2CPayload> STREAM = StreamCodec.composite(
            Identifier.STREAM_CODEC, SectMapS2CPayload::dimension,
            ByteBufCodecs.INT, SectMapS2CPayload::centerX,
            ByteBufCodecs.INT, SectMapS2CPayload::centerZ,
            ByteBufCodecs.VAR_INT, SectMapS2CPayload::unitsPerPixel,
            ByteBufCodecs.byteArray(SIDE * SIDE), SectMapS2CPayload::pixels,
            SectMapMarker.LIST_STREAM, SectMapS2CPayload::markers,
            ByteBufCodecs.byteArray(ELEVATION_BYTES), SectMapS2CPayload::elevations,
            ByteBufCodecs.optional(AtlasName.STREAM), SectMapS2CPayload::name,
            SectMapS2CPayload::new
    );

    @Override
    public @NonNull Type<SectMapS2CPayload> type() {
        return TYPE;
    }
}
