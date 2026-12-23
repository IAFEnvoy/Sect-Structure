package com.iafenvoy.mxt.sect.network.payload;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.model.SectMapChart;
import com.iafenvoy.saturn.data.naming.LocalizedName;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.NonNull;

import java.util.Optional;

public record SectMapS2CPayload(SectMapChart chart, Optional<LocalizedName> name) implements CustomPacketPayload {
    public static final Type<SectMapS2CPayload> TYPE = new Type<>(Sect.id("sect_map"));
    public static final StreamCodec<ByteBuf, SectMapS2CPayload> STREAM_CODEC = StreamCodec.composite(
            SectMapChart.STREAM_CODEC, SectMapS2CPayload::chart,
            ByteBufCodecs.optional(LocalizedName.STREAM_CODEC), SectMapS2CPayload::name,
            SectMapS2CPayload::new);

    @Override
    public @NonNull Type<SectMapS2CPayload> type() {
        return TYPE;
    }
}
