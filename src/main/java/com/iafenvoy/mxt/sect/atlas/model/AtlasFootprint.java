package com.iafenvoy.mxt.sect.atlas.model;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.Optional;

public record AtlasFootprint(int minX, int minZ, int maxX, int maxZ) {
    public static final Codec<AtlasFootprint> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("min_x").forGetter(AtlasFootprint::minX),
            Codec.INT.fieldOf("min_z").forGetter(AtlasFootprint::minZ),
            Codec.INT.fieldOf("max_x").forGetter(AtlasFootprint::maxX),
            Codec.INT.fieldOf("max_z").forGetter(AtlasFootprint::maxZ)
    ).apply(i, AtlasFootprint::new));
    public static final StreamCodec<ByteBuf, AtlasFootprint> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, AtlasFootprint::minX,
            ByteBufCodecs.VAR_INT, AtlasFootprint::minZ,
            ByteBufCodecs.VAR_INT, AtlasFootprint::maxX,
            ByteBufCodecs.VAR_INT, AtlasFootprint::maxZ,
            AtlasFootprint::new);

    public static AtlasFootprint of(BoundingBox box) {
        return new AtlasFootprint(box.minX(), box.minZ(), box.maxX(), box.maxZ());
    }

    public boolean near(AtlasFootprint other, int gap) {
        return this.minX <= other.maxX + gap + 1 && other.minX <= this.maxX + gap + 1
                && this.minZ <= other.maxZ + gap + 1 && other.minZ <= this.maxZ + gap + 1;
    }

    public Optional<AtlasFootprint> seamWith(AtlasFootprint other, int maximumGap) {
        int left = Math.max(this.minX, other.minX), right = Math.min(this.maxX, other.maxX);
        int top = Math.max(this.minZ, other.minZ), bottom = Math.min(this.maxZ, other.maxZ);
        int gapX = left - right - 1, gapZ = top - bottom - 1;
        if (gapX > 0 && gapX <= maximumGap && top <= bottom)
            return Optional.of(new AtlasFootprint(right + 1, top, left - 1, bottom));
        if (gapZ > 0 && gapZ <= maximumGap && left <= right)
            return Optional.of(new AtlasFootprint(left, bottom + 1, right, top - 1));
        return Optional.empty();
    }
}
