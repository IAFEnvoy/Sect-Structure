package com.iafenvoy.mxt.sect.atlas.model;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

public record AtlasRoad(int minX, int minZ, int maxX, int maxZ) implements Comparable<AtlasRoad> {
    public static final Codec<AtlasRoad> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("min_x").forGetter(AtlasRoad::minX), Codec.INT.fieldOf("min_z").forGetter(AtlasRoad::minZ),
            Codec.INT.fieldOf("max_x").forGetter(AtlasRoad::maxX), Codec.INT.fieldOf("max_z").forGetter(AtlasRoad::maxZ)
    ).apply(i, AtlasRoad::new));
    public static final StreamCodec<ByteBuf, AtlasRoad> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, AtlasRoad::minX,
            ByteBufCodecs.VAR_INT, AtlasRoad::minZ,
            ByteBufCodecs.VAR_INT, AtlasRoad::maxX,
            ByteBufCodecs.VAR_INT, AtlasRoad::maxZ,
            AtlasRoad::new);

    public static AtlasRoad of(BoundingBox box) {
        return new AtlasRoad(box.minX(), box.minZ(), box.maxX(), box.maxZ());
    }

    @Override
    public int compareTo(AtlasRoad other) {
        int order = Integer.compare(this.minX, other.minX);
        if (order != 0) return order;
        order = Integer.compare(this.minZ, other.minZ);
        if (order != 0) return order;
        order = Integer.compare(this.maxX, other.maxX);
        return order != 0 ? order : Integer.compare(this.maxZ, other.maxZ);
    }
}
