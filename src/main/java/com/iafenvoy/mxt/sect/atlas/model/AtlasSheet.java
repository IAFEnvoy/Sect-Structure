package com.iafenvoy.mxt.sect.atlas.model;

import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmSettings;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.saturn.data.naming.LocalizedName;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

import java.util.List;

public record AtlasSheet(ContinentId id, int centerX, int centerZ, int reach, LocalizedName name,
                         List<LocalizedName> domains,
                         List<AtlasNeighbor> neighbors, List<Identifier> biomes) {
    public static final StreamCodec<ByteBuf, AtlasSheet> STREAM_CODEC = StreamCodec.composite(
            ContinentId.STREAM_CODEC, AtlasSheet::id,
            ByteBufCodecs.INT, AtlasSheet::centerX,
            ByteBufCodecs.INT, AtlasSheet::centerZ,
            ByteBufCodecs.VAR_INT, AtlasSheet::reach,
            LocalizedName.STREAM_CODEC, AtlasSheet::name,
            LocalizedName.STREAM_CODEC.apply(ByteBufCodecs.list(CultivationRealmSettings.MAX_DOMAINS)), AtlasSheet::domains,
            AtlasNeighbor.STREAM_CODEC.apply(ByteBufCodecs.list(8)), AtlasSheet::neighbors,
            Identifier.STREAM_CODEC.apply(ByteBufCodecs.list(CultivationRealmPlan.Zone.values().length)), AtlasSheet::biomes,
            AtlasSheet::new);
}
