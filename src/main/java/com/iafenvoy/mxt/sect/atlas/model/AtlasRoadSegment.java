package com.iafenvoy.mxt.sect.atlas.model;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

public record AtlasRoadSegment(int fromX, int fromZ, int toX, int toZ, boolean ferry) {
    // The serialized coordinates describe the ordered endpoints of the segment.
    public static final Codec<AtlasRoadSegment> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("min_x").forGetter(AtlasRoadSegment::fromX),
            Codec.INT.fieldOf("min_z").forGetter(AtlasRoadSegment::fromZ),
            Codec.INT.fieldOf("max_x").forGetter(AtlasRoadSegment::toX),
            Codec.INT.fieldOf("max_z").forGetter(AtlasRoadSegment::toZ),
            Codec.BOOL.optionalFieldOf("ferry", false).forGetter(AtlasRoadSegment::ferry)
    ).apply(i, AtlasRoadSegment::new));
    public static final StreamCodec<ByteBuf, AtlasRoadSegment> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, AtlasRoadSegment::fromX,
            ByteBufCodecs.VAR_INT, AtlasRoadSegment::fromZ,
            ByteBufCodecs.VAR_INT, AtlasRoadSegment::toX,
            ByteBufCodecs.VAR_INT, AtlasRoadSegment::toZ,
            ByteBufCodecs.BOOL, AtlasRoadSegment::ferry,
            AtlasRoadSegment::new);

    public AtlasRoadSegment(int fromX, int fromZ, int toX, int toZ) {
        this(fromX, fromZ, toX, toZ, false);
    }

    public static AtlasRoadSegment between(BlockPos from, BlockPos to) {
        return new AtlasRoadSegment(from.getX(), from.getZ(), to.getX(), to.getZ());
    }
}
