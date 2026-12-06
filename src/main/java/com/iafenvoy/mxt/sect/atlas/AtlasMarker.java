package com.iafenvoy.mxt.sect.atlas;

import com.iafenvoy.mxt.sect.api.SectInfo;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.level.ChunkPos;

import java.util.Optional;

public record AtlasMarker(int x, int z, int kind, String label, Optional<AtlasName> name,
                          long root, boolean estimated, boolean removed, boolean fallback) {
    public static final int PIN = 0;
    public static final int LABEL_LIMIT = 32;
    // Annotation saves contain pins and may also contain old root-centered sect marks.
    public static final Codec<AtlasMarker> CODEC =
            RecordCodecBuilder.create(
                    i ->
                            i.group(
                                            Codec.INT.fieldOf("x").forGetter(AtlasMarker::x),
                                            Codec.INT.fieldOf("z").forGetter(AtlasMarker::z),
                                            Codec.intRange(0, 4)
                                                    .fieldOf("kind")
                                                    .forGetter(AtlasMarker::kind),
                                            Codec.string(0, LABEL_LIMIT)
                                                    .fieldOf("label")
                                                    .forGetter(AtlasMarker::label))
                                    .apply(i, AtlasMarker::new));
    public static final StreamCodec<ByteBuf, AtlasMarker> STREAM =
            StreamCodec.composite(
                    ByteBufCodecs.INT,
                    AtlasMarker::x,
                    ByteBufCodecs.INT,
                    AtlasMarker::z,
                    ByteBufCodecs.VAR_INT,
                    AtlasMarker::kind,
                    ByteBufCodecs.stringUtf8(LABEL_LIMIT),
                    AtlasMarker::label,
                    ByteBufCodecs.optional(AtlasName.STREAM),
                    AtlasMarker::name,
                    ByteBufCodecs.LONG,
                    AtlasMarker::root,
                    ByteBufCodecs.BOOL,
                    AtlasMarker::estimated,
                    ByteBufCodecs.BOOL,
                    AtlasMarker::removed,
                    ByteBufCodecs.BOOL,
                    AtlasMarker::fallback,
                    AtlasMarker::new);

    public AtlasMarker(int x, int z, int kind, String label) {
        this(x, z, kind, label, Optional.empty(), 0, false, kind == PIN && label.isEmpty(), false);
    }

    public int displayKind() {
        return this.fallback ? 1 : this.kind;
    }

    static AtlasMarker sect(SectInfo info) {
        return new AtlasMarker(info.position().getX(), info.position().getZ(), info.tier().ordinal() + 1, "",
                Optional.of(info.name()), info.id().startChunk().pack(), info.status() == SectInfo.Status.PLANNED, false,
                info.fallback());
    }

    static AtlasMarker removeSect(ChunkPos root, SectInfo.Tier tier) {
        return new AtlasMarker(0, 0, tier.ordinal() + 1, "", Optional.empty(), root.pack(), false, true, false);
    }
}
