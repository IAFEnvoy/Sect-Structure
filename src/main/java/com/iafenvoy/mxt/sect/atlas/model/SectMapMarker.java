package com.iafenvoy.mxt.sect.atlas.model;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.StringRepresentable;

import java.util.List;
import java.util.Locale;

public record SectMapMarker(BlockPos position, Kind kind, String name) {
    public static final int LIMIT = 96;
    private static final Codec<SectMapMarker> CODEC = RecordCodecBuilder.create(i -> i.group(
            BlockPos.CODEC.fieldOf("pos").forGetter(SectMapMarker::position),
            Kind.CODEC.fieldOf("kind").forGetter(SectMapMarker::kind),
            Codec.STRING.optionalFieldOf("name", "").forGetter(SectMapMarker::name)
    ).apply(i, SectMapMarker::new));
    public static final Codec<List<SectMapMarker>> LIST_CODEC = CODEC.listOf(0, LIMIT);
    public static final StreamCodec<ByteBuf, List<SectMapMarker>> LIST_STREAM = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SectMapMarker::position,
            ByteBufCodecs.idMapper(i -> Kind.values()[i], Kind::ordinal), SectMapMarker::kind,
            ByteBufCodecs.stringUtf8(128), SectMapMarker::name,
            SectMapMarker::new
    ).apply(ByteBufCodecs.list(LIMIT));

    public enum Kind implements StringRepresentable {
        GATE, HALL, ANCESTRAL, GARDEN, STEWARD, DINING,
        ALCHEMY, SWORD, SCRIPTURE, MEDITATION, HERBALISM, LANDMARK, COURT, ARENA;

        public static final Codec<Kind> CODEC = StringRepresentable.fromEnum(Kind::values);

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }
}
