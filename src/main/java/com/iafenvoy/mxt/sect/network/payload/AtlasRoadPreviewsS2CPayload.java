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
    public static final int MAX_ROUTES = 8;
    public static final Type<AtlasRoadPreviewsS2CPayload> TYPE = new Type<>(Sect.id("atlas_road_previews"));
    public static final StreamCodec<ByteBuf, AtlasRoadPreviewsS2CPayload> STREAM = StreamCodec.composite(
            ContinentId.STREAM, AtlasRoadPreviewsS2CPayload::id,
            RoadPreview.STREAM.apply(ByteBufCodecs.list(MAX_ROUTES)), AtlasRoadPreviewsS2CPayload::routes, AtlasRoadPreviewsS2CPayload::new);

    @Override
    public @NonNull Type<AtlasRoadPreviewsS2CPayload> type() {
        return TYPE;
    }

    public record RoadPreview(long county, long destination, List<AtlasRoadSegment> segments,
                              List<AtlasRoadSegment> forecast, List<Long> pavedChunks, boolean surveyed) {
        private static final StreamCodec<ByteBuf, RoadPreview> STREAM = StreamCodec.composite(
                ByteBufCodecs.LONG, RoadPreview::county,
                ByteBufCodecs.LONG, RoadPreview::destination,
                AtlasRoadSegment.STREAM_CODEC.apply(ByteBufCodecs.list(16384)), RoadPreview::segments,
                AtlasRoadSegment.STREAM_CODEC.apply(ByteBufCodecs.list(512)), RoadPreview::forecast,
                ByteBufCodecs.LONG.apply(ByteBufCodecs.list(8192)), RoadPreview::pavedChunks,
                ByteBufCodecs.BOOL, RoadPreview::surveyed,
                RoadPreview::new);

        public static RoadPreview remove(long county, long destination) {
            return new RoadPreview(county, destination, List.of(), List.of(), List.of(), false);
        }
    }
}
