package com.iafenvoy.mxt.sect.atlas.model;

import com.iafenvoy.mxt.sect.util.MiscCodec;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

public record SectMapChart(Identifier dimension, int centerX, int centerZ, int unitsPerPixel, byte[] pixels,
                           List<SectMapMarker> markers, byte[] elevations) {
    public static final int SIDE = 128, ELEVATION_SIDE = 64, MAX_UNITS_PER_PIXEL = 16;
    // Each elevation sample is a signed, big-endian 16-bit height.
    public static final int ELEVATION_BYTES = ELEVATION_SIDE * ELEVATION_SIDE * Short.BYTES;
    private static final byte[] EMPTY_ELEVATIONS = new byte[0];
    public static final Codec<SectMapChart> CODEC = RecordCodecBuilder.create(i -> i.group(
            Identifier.CODEC.fieldOf("dimension").forGetter(SectMapChart::dimension),
            Codec.INT.fieldOf("center_x").forGetter(SectMapChart::centerX),
            Codec.INT.fieldOf("center_z").forGetter(SectMapChart::centerZ),
            Codec.intRange(1, MAX_UNITS_PER_PIXEL).fieldOf("units_per_pixel").forGetter(SectMapChart::unitsPerPixel),
            MiscCodec.BYTE_ARRAY.validate(pixels -> pixels.length == SIDE * SIDE ? DataResult.success(pixels) : DataResult.error(() -> "Invalid sect map pixel count: " + pixels.length)).fieldOf("pixels").forGetter(SectMapChart::pixels),
            SectMapMarker.LIST_CODEC.fieldOf("markers").forGetter(SectMapChart::markers),
            MiscCodec.BYTE_ARRAY.validate(samples -> samples.length == 0 || samples.length == ELEVATION_BYTES ? DataResult.success(samples) : DataResult.error(() -> "Invalid sect map elevation byte length: " + samples.length)).optionalFieldOf("elevations", EMPTY_ELEVATIONS).forGetter(SectMapChart::elevations)
    ).apply(i, SectMapChart::new));
    public static final StreamCodec<ByteBuf, SectMapChart> STREAM_CODEC = StreamCodec.composite(
            Identifier.STREAM_CODEC, SectMapChart::dimension,
            ByteBufCodecs.INT, SectMapChart::centerX,
            ByteBufCodecs.INT, SectMapChart::centerZ,
            ByteBufCodecs.VAR_INT, SectMapChart::unitsPerPixel,
            ByteBufCodecs.byteArray(SIDE * SIDE), SectMapChart::pixels,
            SectMapMarker.LIST_STREAM_CODEC, SectMapChart::markers,
            ByteBufCodecs.byteArray(ELEVATION_BYTES), SectMapChart::elevations,
            SectMapChart::new);

    public SectMapChart {
        pixels = pixels.clone();
        markers = List.copyOf(markers);
        elevations = elevations.clone();
    }

    @Override
    public byte[] pixels() {
        return this.pixels.clone();
    }

    @Override
    public byte[] elevations() {
        return this.elevations.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof SectMapChart chart
                && this.centerX == chart.centerX && this.centerZ == chart.centerZ && this.unitsPerPixel == chart.unitsPerPixel
                && this.dimension.equals(chart.dimension) && this.markers.equals(chart.markers)
                && Arrays.equals(this.pixels, chart.pixels) && Arrays.equals(this.elevations, chart.elevations);
    }

    @Override
    public int hashCode() {
        int hash = Objects.hash(this.dimension, this.centerX, this.centerZ, this.unitsPerPixel, this.markers);
        hash = 31 * hash + Arrays.hashCode(this.pixels);
        return 31 * hash + Arrays.hashCode(this.elevations);
    }
}
