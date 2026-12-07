package com.iafenvoy.mxt.sect.atlas.model;

import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.level.ChunkPos;

import java.util.Optional;

public record AtlasMarker(int x, int z, int kind, String label, Optional<AtlasName> name,
                          long root, boolean estimated, boolean removed, boolean fallback,
                          Optional<AtlasFootprint> footprint,
                          Optional<Long> campusRoot) {
    public static final int PIN = 0;
    public static final int COUNTY = 5;
    public static final int LABEL_LIMIT = 32;
    private static final int LARGE_DISTRICT = 6, ENORMOUS_DISTRICT = 7;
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
                    ByteBufCodecs.optional(AtlasFootprint.STREAM),
                    AtlasMarker::footprint,
                    ByteBufCodecs.optional(ByteBufCodecs.LONG),
                    AtlasMarker::campusRoot,
                    AtlasMarker::new);

    public AtlasMarker(int x, int z, int kind, String label) {
        this(x, z, kind, label, Optional.empty(), 0, false, kind == PIN && label.isEmpty(), false, Optional.empty(), Optional.empty());
    }

    public int displayKind() {
        if (this.isDistrict()) return this.kind == LARGE_DISTRICT ? 3 : 4;
        return this.fallback ? 1 : this.kind;
    }

    public boolean isDistrict() {
        return this.kind == LARGE_DISTRICT || this.kind == ENORMOUS_DISTRICT;
    }

    public static AtlasMarker sect(SectInfo info, Optional<AtlasFootprint> footprint) {
        return new AtlasMarker(info.position().getX(), info.position().getZ(), info.tier().ordinal() + 1, "",
                Optional.of(info.name()), info.id().startChunk().pack(), info.status() == SectInfo.Status.PLANNED, false,
                info.fallback(), footprint, Optional.empty());
    }

    public static AtlasMarker district(long root, BlockPos position, SectInfo.Tier tier,
                                       Optional<AtlasFootprint> footprint, Optional<Long> campusRoot) {
        return new AtlasMarker(position.getX(), position.getZ(), districtKind(tier),
                "", Optional.empty(), root, false, false, false, footprint, campusRoot);
    }

    public static AtlasMarker removeDistrict(long root, SectInfo.Tier tier) {
        return new AtlasMarker(0, 0, districtKind(tier), "", Optional.empty(), root, false, true, false, Optional.empty(), Optional.empty());
    }

    private static int districtKind(SectInfo.Tier tier) {
        return tier == SectInfo.Tier.LARGE ? LARGE_DISTRICT : ENORMOUS_DISTRICT;
    }

    public static AtlasMarker county(BlockPos center, long root, AtlasName name, boolean estimated, Optional<AtlasFootprint> footprint) {
        return new AtlasMarker(center.getX(), center.getZ(), COUNTY, "", Optional.of(name), root, estimated, false, false, footprint, Optional.empty());
    }

    public static AtlasMarker removeCounty(long root) {
        return new AtlasMarker(0, 0, COUNTY, "", Optional.empty(), root, false, true, false, Optional.empty(), Optional.empty());
    }

    public static AtlasMarker removeSect(ChunkPos root, SectInfo.Tier tier) {
        return new AtlasMarker(0, 0, tier.ordinal() + 1, "", Optional.empty(), root.pack(), false, true, false, Optional.empty(), Optional.empty());
    }
}
