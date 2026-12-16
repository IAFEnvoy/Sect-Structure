package com.iafenvoy.mxt.sect.atlas.model;

import com.iafenvoy.mxt.sect.registry.SectResourceKeys;
import com.iafenvoy.mxt.sect.world.structure.sect.data.SectPeak;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.StringRepresentable;
import org.jspecify.annotations.NonNull;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

public record SectMapMarker(BlockPos position, Kind kind, String name, Optional<ResourceKey<SectPeak>> peak) {
    public static final int LIMIT = 96;
    private static final MapCodec<Pair<Kind, Optional<ResourceKey<SectPeak>>>> KIND_AND_PEAK_CODEC = Codec.mapPair(
            Kind.CODEC.fieldOf("kind"),
            ResourceKey.codec(SectResourceKeys.SECT_PEAK).optionalFieldOf("peak_id")
    ).validate(type -> validPeak(type.getFirst(), type.getSecond())
            ? DataResult.success(type)
            : DataResult.error(() -> "Invalid sect_peak key for sect map marker kind: " + type.getFirst().getSerializedName()));
    private static final Codec<SectMapMarker> CODEC = RecordCodecBuilder.create(i -> i.group(
            BlockPos.CODEC.fieldOf("pos").forGetter(SectMapMarker::position),
            KIND_AND_PEAK_CODEC.forGetter(marker -> Pair.of(marker.kind(), marker.peak())),
            Codec.STRING.optionalFieldOf("name", "").forGetter(SectMapMarker::name)
    ).apply(i, (pos, type, name) -> new SectMapMarker(pos, type.getFirst(), name, type.getSecond())));
    public static final Codec<List<SectMapMarker>> LIST_CODEC = CODEC.listOf(0, LIMIT);
    public static final StreamCodec<ByteBuf, List<SectMapMarker>> LIST_STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SectMapMarker::position,
            Kind.STREAM_CODEC, SectMapMarker::kind,
            ByteBufCodecs.stringUtf8(128), SectMapMarker::name,
            ByteBufCodecs.optional(ResourceKey.streamCodec(SectResourceKeys.SECT_PEAK)), SectMapMarker::peak,
            SectMapMarker::new).apply(ByteBufCodecs.list(LIMIT));

    public SectMapMarker {
        if (!validPeak(kind, peak))
            throw new IllegalArgumentException("A sect_peak key is required for PEAK and forbidden for other marker kinds");
    }

    public SectMapMarker(BlockPos position, Kind kind, String name) {
        this(position, kind, name, Optional.empty());
    }

    private static boolean validPeak(Kind kind, Optional<ResourceKey<SectPeak>> peak) {
        return (kind == Kind.PEAK) == peak.isPresent();
    }

    public enum Kind implements StringRepresentable {
        GATE, HALL, ANCESTRAL, GARDEN, STEWARD, DINING, LANDMARK, COURT, ARENA, PEAK;
        public static final Codec<Kind> CODEC = StringRepresentable.fromValues(Kind::values);
        public static final StreamCodec<ByteBuf, Kind> STREAM_CODEC = ByteBufCodecs.idMapper(i -> values()[i], Kind::ordinal);

        @Override
        public @NonNull String getSerializedName() {
            return this.name().toLowerCase(Locale.ROOT);
        }
    }
}
