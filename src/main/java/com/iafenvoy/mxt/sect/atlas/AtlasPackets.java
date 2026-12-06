package com.iafenvoy.mxt.sect.atlas;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.worldgen.dimension.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.worldgen.dimension.CultivationRealmSettings;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jspecify.annotations.NonNull;

import java.util.List;

public final class AtlasPackets {
    public record Neighbor(int dx, int dz, AtlasName name) {
        private static final StreamCodec<ByteBuf, Neighbor> STREAM = StreamCodec.composite(
                ByteBufCodecs.INT, Neighbor::dx,
                ByteBufCodecs.INT, Neighbor::dz,
                AtlasName.STREAM, Neighbor::name,
                Neighbor::new);
    }

    public record Sheet(
            ContinentId id,
            int centerX,
            int centerZ,
            int reach,
            byte[] pixels,
            AtlasName name,
            List<AtlasName> domains,
            List<Neighbor> neighbors,
            List<Identifier> biomes)
            implements CustomPacketPayload {
        public static final Type<Sheet> TYPE = new Type<>(Sect.id("atlas_sheet"));
        static final StreamCodec<ByteBuf, Sheet> STREAM =
                StreamCodec.composite(
                        ContinentId.STREAM,
                        Sheet::id,
                        ByteBufCodecs.INT,
                        Sheet::centerX,
                        ByteBufCodecs.INT,
                        Sheet::centerZ,
                        ByteBufCodecs.VAR_INT,
                        Sheet::reach,
                        ByteBufCodecs.byteArray(600000),
                        Sheet::pixels,
                        AtlasName.STREAM,
                        Sheet::name,
                        AtlasName.STREAM.apply(ByteBufCodecs.list(CultivationRealmSettings.MAX_DOMAINS)),
                        Sheet::domains,
                        Neighbor.STREAM.apply(ByteBufCodecs.list(8)),
                        Sheet::neighbors,
                        Identifier.STREAM_CODEC.apply(ByteBufCodecs.list(CultivationRealmPlan.Zone.values().length)),
                        Sheet::biomes,
                        Sheet::new);

        @Override
        public @NonNull Type<Sheet> type() {
            return TYPE;
        }
    }

    public record Marks(ContinentId id, List<AtlasMarker> entries) implements CustomPacketPayload {
        public static final Type<Marks> TYPE = new Type<>(Sect.id("atlas_marks"));
        static final StreamCodec<ByteBuf, Marks> STREAM =
                StreamCodec.composite(
                        ContinentId.STREAM,
                        Marks::id,
                        AtlasMarker.STREAM.apply(ByteBufCodecs.list(256)),
                        Marks::entries,
                        Marks::new);

        @Override
        public @NonNull Type<Marks> type() {
            return TYPE;
        }
    }

    public record Survey(ContinentId id, int tile, byte[] samples) implements CustomPacketPayload {
        public static final Type<Survey> TYPE = new Type<>(Sect.id("atlas_survey"));
        static final StreamCodec<ByteBuf, Survey> STREAM =
                StreamCodec.composite(
                        ContinentId.STREAM,
                        Survey::id,
                        ByteBufCodecs.VAR_INT,
                        Survey::tile,
                        ByteBufCodecs.byteArray(1024),
                        Survey::samples,
                        Survey::new);

        @Override
        public @NonNull Type<Survey> type() {
            return TYPE;
        }
    }

    public record Edit(ContinentId id, int x, int z, String label) implements CustomPacketPayload {
        static final Type<Edit> TYPE = new Type<>(Sect.id("atlas_edit"));
        static final StreamCodec<ByteBuf, Edit> STREAM =
                StreamCodec.composite(
                        ContinentId.STREAM,
                        Edit::id,
                        ByteBufCodecs.INT,
                        Edit::x,
                        ByteBufCodecs.INT,
                        Edit::z,
                        ByteBufCodecs.stringUtf8(AtlasMarker.LABEL_LIMIT),
                        Edit::label,
                        Edit::new);

        @Override
        public @NonNull Type<Edit> type() {
            return TYPE;
        }
    }

    public record Close(ContinentId id) implements CustomPacketPayload {
        static final Type<Close> TYPE = new Type<>(Sect.id("atlas_close"));
        static final StreamCodec<ByteBuf, Close> STREAM =
                ContinentId.STREAM.map(Close::new, Close::id);

        @Override
        public @NonNull Type<Close> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("7");
        r.playToClient(Sheet.TYPE, Sheet.STREAM);
        r.playToClient(Marks.TYPE, Marks.STREAM);
        r.playToClient(Survey.TYPE, Survey.STREAM);
        r.playToServer(
                Edit.TYPE, Edit.STREAM, (e, c) -> AtlasService.edit((ServerPlayer) c.player(), e));
        r.playToServer(
                Close.TYPE,
                Close.STREAM,
                (e, c) -> AtlasService.close((ServerPlayer) c.player(), e.id()));
    }
}
