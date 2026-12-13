package com.iafenvoy.mxt.sect.atlas.model;

import com.iafenvoy.mxt.sect.atlas.AtlasName;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

public record AtlasNeighbor(int dx, int dz, AtlasName name) {
    public static final StreamCodec<ByteBuf, AtlasNeighbor> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.INT, AtlasNeighbor::dx,
            ByteBufCodecs.INT, AtlasNeighbor::dz,
            AtlasName.STREAM_CODEC, AtlasNeighbor::name,
            AtlasNeighbor::new);
}
