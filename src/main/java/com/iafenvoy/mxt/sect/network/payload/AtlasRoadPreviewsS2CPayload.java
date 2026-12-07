package com.iafenvoy.mxt.sect.network.payload;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.NonNull;

import java.util.List;

public record AtlasRoadPreviewsS2CPayload(ContinentId id, List<RoadPreview> routes) implements CustomPacketPayload {
    public static final Type<AtlasRoadPreviewsS2CPayload> TYPE = new Type<>(Sect.id("atlas_road_previews"));
    public static final StreamCodec<ByteBuf, AtlasRoadPreviewsS2CPayload> STREAM = StreamCodec.composite(
            ContinentId.STREAM, AtlasRoadPreviewsS2CPayload::id,
            RoadPreview.STREAM.apply(ByteBufCodecs.list(64)), AtlasRoadPreviewsS2CPayload::routes, AtlasRoadPreviewsS2CPayload::new);

    @Override
    public @NonNull Type<AtlasRoadPreviewsS2CPayload> type() {
        return TYPE;
    }

    public record RoadPreview(long county, long destination, List<AtlasRoadSegment> segments, boolean confirmed) {
        private static final StreamCodec<ByteBuf, RoadPreview> STREAM = StreamCodec.composite(
                ByteBufCodecs.LONG, RoadPreview::county,
                ByteBufCodecs.LONG, RoadPreview::destination,
                AtlasRoadSegment.STREAM.apply(ByteBufCodecs.list(512)), RoadPreview::segments,
                ByteBufCodecs.BOOL, RoadPreview::confirmed,
                RoadPreview::new);
    }
}
