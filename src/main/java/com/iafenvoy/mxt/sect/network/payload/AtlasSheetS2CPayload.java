package com.iafenvoy.mxt.sect.network.payload;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmSettings;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

import java.util.List;

public record AtlasSheetS2CPayload(
        ContinentId id,
        int centerX,
        int centerZ,
        int reach,
        byte[] pixels,
        AtlasName name,
        List<AtlasName> domains,
        List<AtlasNeighbor> neighbors,
        List<Identifier> biomes)
        implements CustomPacketPayload {
    public static final Type<AtlasSheetS2CPayload> TYPE = new Type<>(Sect.id("atlas_sheet"));
    public static final StreamCodec<ByteBuf, AtlasSheetS2CPayload> STREAM =
            StreamCodec.composite(
                    ContinentId.STREAM,
                    AtlasSheetS2CPayload::id,
                    ByteBufCodecs.INT,
                    AtlasSheetS2CPayload::centerX,
                    ByteBufCodecs.INT,
                    AtlasSheetS2CPayload::centerZ,
                    ByteBufCodecs.VAR_INT,
                    AtlasSheetS2CPayload::reach,
                    ByteBufCodecs.byteArray(600000),
                    AtlasSheetS2CPayload::pixels,
                    AtlasName.STREAM,
                    AtlasSheetS2CPayload::name,
                    AtlasName.STREAM.apply(ByteBufCodecs.list(CultivationRealmSettings.MAX_DOMAINS)),
                    AtlasSheetS2CPayload::domains,
                    AtlasNeighbor.STREAM.apply(ByteBufCodecs.list(8)),
                    AtlasSheetS2CPayload::neighbors,
                    Identifier.STREAM_CODEC.apply(ByteBufCodecs.list(CultivationRealmPlan.Zone.values().length)),
                    AtlasSheetS2CPayload::biomes,
                    AtlasSheetS2CPayload::new);

    @Override
    public @NonNull Type<AtlasSheetS2CPayload> type() {
        return TYPE;
    }
}
