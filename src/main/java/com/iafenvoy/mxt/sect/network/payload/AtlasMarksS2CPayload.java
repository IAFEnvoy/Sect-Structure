package com.iafenvoy.mxt.sect.network.payload;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.AtlasMarker;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.NonNull;

import java.util.List;

public record AtlasMarksS2CPayload(ContinentId id, List<AtlasMarker> entries) implements CustomPacketPayload {
    public static final Type<AtlasMarksS2CPayload> TYPE = new Type<>(Sect.id("atlas_marks"));
    public static final StreamCodec<ByteBuf, AtlasMarksS2CPayload> STREAM =
            StreamCodec.composite(
                    ContinentId.STREAM,
                    AtlasMarksS2CPayload::id,
                    AtlasMarker.STREAM.apply(ByteBufCodecs.list(256)),
                    AtlasMarksS2CPayload::entries,
                    AtlasMarksS2CPayload::new);

    @Override
    public @NonNull Type<AtlasMarksS2CPayload> type() {
        return TYPE;
    }
}
