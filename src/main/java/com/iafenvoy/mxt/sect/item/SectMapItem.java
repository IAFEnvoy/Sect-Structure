package com.iafenvoy.mxt.sect.item;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.SectMapDrawing;
import com.iafenvoy.mxt.sect.atlas.model.SectMapChart;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNaming;
import com.iafenvoy.mxt.sect.network.payload.SectMapS2CPayload;
import com.iafenvoy.mxt.sect.registry.SectDataComponents;
import com.iafenvoy.mxt.sect.world.structure.sect.SectMapSurvey;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.NonNull;

import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;

public final class SectMapItem extends Item {
    private final Set<ServerPlayer> surveying = Collections.newSetFromMap(new WeakHashMap<>());

    public SectMapItem(Properties properties) {
        super(properties);
    }

    @Override
    public @NonNull Component getName(@NonNull ItemStack stack) {
        AtlasName name = stack.get(SectDataComponents.ATLAS_NAME);
        return name == null ? super.getName(stack) : Component.translatable("sect_map.sect.named", name.displayName());
    }

    @Override
    public @NonNull InteractionResult use(@NonNull Level world, @NonNull Player user, @NonNull InteractionHand hand) {
        ItemStack stack = user.getItemInHand(hand);
        if (!(user instanceof ServerPlayer player)) return InteractionResult.SUCCESS;
        SectMapChart chart = stack.get(SectDataComponents.SECT_MAP_CHART.get());
        if (chart != null) {
            open(player, chart, stack);
            return InteractionResult.SUCCESS;
        }
        if (!this.surveying.add(player)) return InteractionResult.SUCCESS;
        ServerLevel level = player.level();
        SectMapSurvey.at(level, player.blockPosition()).thenAcceptAsync(survey -> {
            if (player.isRemoved() || player.level() != level || player.getItemInHand(hand) != stack
                    || stack.has(SectDataComponents.SECT_MAP_CHART.get())) return;
            if (survey.pieces().isEmpty()) {
                player.sendOverlayMessage(Component.translatable("sect_map.sect.outside"));
                return;
            }
            SectMapChart drawn = SectMapDrawing.draw(level, survey.pieces());
            stack.set(SectDataComponents.SECT_MAP_CHART.get(), drawn);
            if (survey.id() != null) {
                ChunkPos root = survey.id().startChunk();
                stack.set(SectDataComponents.ATLAS_NAME, AtlasNaming.get(level).rules().sect(level.getSeed(),
                        level.dimension().identifier(), survey.id().structure(), root.x(), root.z()));
            }
            open(player, drawn, stack);
        }, level.getServer()).whenCompleteAsync((ignored, error) -> {
            this.surveying.remove(player);
            if (error != null) {
                Sect.LOGGER.error("Unable to draw sect map", error);
                player.sendOverlayMessage(Component.translatable("sect_map.sect.failed"));
            }
        }, level.getServer());
        return InteractionResult.SUCCESS;
    }

    private static void open(ServerPlayer player, SectMapChart chart, ItemStack stack) {
        PacketDistributor.sendToPlayer(player, new SectMapS2CPayload(chart.dimension(), chart.centerX(), chart.centerZ(),
                chart.unitsPerPixel(), bytes(chart.pixels()), chart.markers(), bytes(chart.elevations()),
                Optional.ofNullable(stack.get(SectDataComponents.ATLAS_NAME))));
    }

    private static byte[] bytes(ByteBuffer buffer) {
        byte[] data = new byte[buffer.remaining()];
        buffer.get(data);
        return data;
    }
}
