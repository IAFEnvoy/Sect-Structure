package com.iafenvoy.mxt.sect.network.payload;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.AtlasMarker;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.NonNull;

public record AtlasEditC2SPayload(ContinentId id, int x, int z, String label) implements CustomPacketPayload {
    public static final Type<AtlasEditC2SPayload> TYPE = new Type<>(Sect.id("atlas_edit"));
    public static final StreamCodec<ByteBuf, AtlasEditC2SPayload> STREAM =
            StreamCodec.composite(
                    ContinentId.STREAM,
                    AtlasEditC2SPayload::id,
                    ByteBufCodecs.INT,
                    AtlasEditC2SPayload::x,
                    ByteBufCodecs.INT,
                    AtlasEditC2SPayload::z,
                    ByteBufCodecs.stringUtf8(AtlasMarker.LABEL_LIMIT),
                    AtlasEditC2SPayload::label,
                    AtlasEditC2SPayload::new);

    @Override
    public @NonNull Type<AtlasEditC2SPayload> type() {
        return TYPE;
    }
}
