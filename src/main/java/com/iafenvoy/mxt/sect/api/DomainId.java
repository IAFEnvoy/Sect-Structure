package com.iafenvoy.mxt.sect.api;

import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.Objects;

/**
 * Zero-based atlas index, scoped to one world and layout.
 */
public record DomainId(ContinentId continent, int index) {
    public DomainId {
        Objects.requireNonNull(continent);
        if (index < 0) throw new IllegalArgumentException("Negative domain index");
    }

    public static final Codec<DomainId> CODEC = RecordCodecBuilder.create(i -> i.group(
            ContinentId.CODEC.fieldOf("continent").forGetter(DomainId::continent),
            Codec.intRange(0, Integer.MAX_VALUE).fieldOf("index").forGetter(DomainId::index)
    ).apply(i, DomainId::new));
    public static final StreamCodec<ByteBuf, DomainId> STREAM_CODEC = StreamCodec.composite(
            ContinentId.STREAM_CODEC, DomainId::continent, ByteBufCodecs.VAR_INT, DomainId::index, DomainId::new);
}
