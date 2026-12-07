package com.iafenvoy.mxt.sect.network.payload;

import com.iafenvoy.mxt.sect.atlas.AtlasName;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

public record AtlasNeighbor(int dx, int dz, AtlasName name) {
    static final StreamCodec<ByteBuf, AtlasNeighbor> STREAM = StreamCodec.composite(
            ByteBufCodecs.INT, AtlasNeighbor::dx,
            ByteBufCodecs.INT, AtlasNeighbor::dz,
            AtlasName.STREAM, AtlasNeighbor::name,
            AtlasNeighbor::new);
}
