package com.iafenvoy.mxt.sect.util;

import com.mojang.serialization.Codec;

import java.nio.ByteBuffer;

public final class MiscCodec {
    public static final Codec<byte[]> BYTE_ARRAY = Codec.BYTE_BUFFER.xmap(buffer -> {
        byte[] bytes = new byte[buffer.remaining()];
        buffer.duplicate().get(bytes);
        return bytes;
    }, ByteBuffer::wrap);

    private MiscCodec() {
    }
}
