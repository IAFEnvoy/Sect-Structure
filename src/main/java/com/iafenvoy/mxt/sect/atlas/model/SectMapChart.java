package com.iafenvoy.mxt.sect.atlas.model;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;

import java.nio.ByteBuffer;
import java.util.List;

public record SectMapChart(Identifier dimension, int centerX, int centerZ, int unitsPerPixel,
                           ByteBuffer pixels, List<SectMapMarker> markers, ByteBuffer elevations) {
    public static final int SIDE = 128;
    public static final int ELEVATION_SIDE = 64;
    public static final int ELEVATION_BYTES = Short.BYTES * ELEVATION_SIDE * ELEVATION_SIDE;
    public static final int MAX_UNITS_PER_PIXEL = 16;
    public static final Codec<SectMapChart> CODEC = RecordCodecBuilder.create(i -> i.group(
            Identifier.CODEC.fieldOf("dimension").forGetter(SectMapChart::dimension),
            Codec.INT.fieldOf("center_x").forGetter(SectMapChart::centerX),
            Codec.INT.fieldOf("center_z").forGetter(SectMapChart::centerZ),
            Codec.intRange(1, MAX_UNITS_PER_PIXEL).fieldOf("units_per_pixel").forGetter(SectMapChart::unitsPerPixel),
            bufferCodec(SIDE * SIDE, false).fieldOf("pixels").forGetter(SectMapChart::pixels),
            SectMapMarker.LIST_CODEC.fieldOf("markers").forGetter(SectMapChart::markers),
            bufferCodec(ELEVATION_BYTES, true).optionalFieldOf("elevations", ByteBuffer.allocate(0).asReadOnlyBuffer())
                    .forGetter(SectMapChart::elevations)
    ).apply(i, SectMapChart::new));

    public SectMapChart {
        pixels = copy(pixels);
        markers = List.copyOf(markers);
        elevations = copy(elevations);
    }

    @Override
    public ByteBuffer pixels() {
        return this.pixels.asReadOnlyBuffer();
    }

    @Override
    public ByteBuffer elevations() {
        return this.elevations.asReadOnlyBuffer();
    }

    private static ByteBuffer copy(ByteBuffer source) {
        return ByteBuffer.allocate(source.remaining()).put(source.duplicate()).flip().asReadOnlyBuffer();
    }

    private static Codec<ByteBuffer> bufferCodec(int size, boolean allowEmpty) {
        return Codec.BYTE_BUFFER.validate(bytes -> bytes.remaining() == size || allowEmpty && !bytes.hasRemaining()
                ? DataResult.success(bytes) : DataResult.error(() -> "Invalid sect map sample size: " + bytes.remaining()));
    }
}
