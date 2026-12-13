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

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;

public record SectMapS2CPayload(Identifier dimension, int centerX, int centerZ, int unitsPerPixel, byte[] pixels,
                                List<SectMapMarker> markers, byte[] elevations,
                                Optional<AtlasName> name) implements CustomPacketPayload {
    public static final Type<SectMapS2CPayload> TYPE = new Type<>(Sect.id("sect_map"));
    public static final StreamCodec<ByteBuf, SectMapS2CPayload> STREAM_CODEC = StreamCodec.composite(
            Identifier.STREAM_CODEC, SectMapS2CPayload::dimension,
            ByteBufCodecs.INT, SectMapS2CPayload::centerX,
            ByteBufCodecs.INT, SectMapS2CPayload::centerZ,
            ByteBufCodecs.VAR_INT, SectMapS2CPayload::unitsPerPixel,
            ByteBufCodecs.byteArray(SectMapChart.SIDE * SectMapChart.SIDE), SectMapS2CPayload::pixels,
            SectMapMarker.LIST_STREAM_CODEC, SectMapS2CPayload::markers,
            ByteBufCodecs.byteArray(SectMapChart.ELEVATION_BYTES), SectMapS2CPayload::elevations,
            ByteBufCodecs.optional(AtlasName.STREAM_CODEC), SectMapS2CPayload::name,
            SectMapS2CPayload::new);

    public SectMapS2CPayload(SectMapChart chart, Optional<AtlasName> name) {
        this(chart.dimension(), chart.centerX(), chart.centerZ(), chart.unitsPerPixel(), bytes(chart.pixels()), chart.markers(), bytes(chart.elevations()), name);
    }

    //FIXME::
    private static byte[] bytes(ByteBuffer buffer) {
        byte[] data = new byte[buffer.remaining()];
        buffer.get(data);
        return data;
    }

    @Override
    public @NonNull Type<SectMapS2CPayload> type() {
        return TYPE;
    }
}
