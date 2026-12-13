package com.iafenvoy.mxt.sect.network.payload;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.model.AtlasSheet;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.NonNull;

public record AtlasSheetS2CPayload(AtlasSheet sheet, byte[] packedPixels) implements CustomPacketPayload {
    public static final Type<AtlasSheetS2CPayload> TYPE = new Type<>(Sect.id("atlas_sheet"));
    public static final StreamCodec<ByteBuf, AtlasSheetS2CPayload> STREAM_CODEC = StreamCodec.composite(
            AtlasSheet.STREAM_CODEC, AtlasSheetS2CPayload::sheet,
            ByteBufCodecs.byteArray(600000), AtlasSheetS2CPayload::packedPixels,
            AtlasSheetS2CPayload::new);

    @Override
    public @NonNull Type<AtlasSheetS2CPayload> type() {
        return TYPE;
    }
}
