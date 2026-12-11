package com.iafenvoy.mxt.sect.item;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.SectMapDrawing;
import com.iafenvoy.mxt.sect.atlas.model.SectMapChart;
import com.iafenvoy.mxt.sect.network.payload.SectMapS2CPayload;
import com.iafenvoy.mxt.sect.registry.SectDataComponents;
import com.iafenvoy.mxt.sect.world.structure.sect.SectMapSurvey;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.NonNull;

import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

public final class SectMapItem extends Item {
    private final Set<ServerPlayer> surveying = Collections.newSetFromMap(new WeakHashMap<>());

    public SectMapItem(Properties properties) {
        super(properties);
    }

    @Override
    public @NonNull InteractionResult use(@NonNull Level world, @NonNull Player user, @NonNull InteractionHand hand) {
        var stack = user.getItemInHand(hand);
        if (!(user instanceof ServerPlayer player)) return InteractionResult.SUCCESS;
        var chart = stack.get(SectDataComponents.SECT_MAP_CHART.get());
        if (chart != null) {
            open(player, chart);
            return InteractionResult.SUCCESS;
        }
        if (!surveying.add(player)) return InteractionResult.SUCCESS;
        var level = player.level();
        SectMapSurvey.at(level, player.blockPosition()).thenAcceptAsync(pieces -> {
            if (player.isRemoved() || player.level() != level || player.getItemInHand(hand) != stack
                    || stack.has(SectDataComponents.SECT_MAP_CHART.get())) return;
            if (pieces.isEmpty()) {
                player.sendOverlayMessage(Component.translatable("sect_map.sect.outside"));
                return;
            }
            var drawn = SectMapDrawing.draw(level, pieces);
            stack.set(SectDataComponents.SECT_MAP_CHART.get(), drawn);
            open(player, drawn);
        }, level.getServer()).whenCompleteAsync((ignored, error) -> {
            surveying.remove(player);
            if (error != null) {
                Sect.LOGGER.error("Unable to draw sect map", error);
                player.sendOverlayMessage(Component.translatable("sect_map.sect.failed"));
            }
        }, level.getServer());
        return InteractionResult.SUCCESS;
    }

    private static void open(ServerPlayer player, SectMapChart chart) {
        PacketDistributor.sendToPlayer(player, new SectMapS2CPayload(chart.dimension(), chart.centerX(), chart.centerZ(),
                chart.unitsPerPixel(), bytes(chart.pixels()), chart.markers(), bytes(chart.elevations())));
    }

    private static byte[] bytes(ByteBuffer buffer) {
        byte[] data = new byte[buffer.remaining()];
        buffer.get(data);
        return data;
    }
}
